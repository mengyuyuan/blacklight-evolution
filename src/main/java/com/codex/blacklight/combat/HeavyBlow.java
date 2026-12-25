package com.codex.blacklight.combat;

import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import java.util.*;

/**
 * Heavy blows after Prototype's hit reactions: launched bodies trail a motion streak,
 * hit walls (hitreaction .../float/hit_wall) for a second impact, bowl over bystanders,
 * then lie down before getting up. Overkill heavy hits burst the body into flesh.
 */
@EventBusSubscriber(modid="blacklight")
public final class HeavyBlow {
    private static final class Flight {
        final java.lang.ref.WeakReference<ServerPlayer> owner;
        final UUID attacker;final Vec3 direction;final float damage;final long started;final boolean full;
        final Set<UUID> bowled=new HashSet<>();Vec3 before=Vec3.ZERO;boolean walled;
        AABB previousBox;
        float vitality;
        Flight(ServerPlayer attacker,Vec3 direction,float damage,long started,boolean full){
            this.owner=new java.lang.ref.WeakReference<>(attacker);this.attacker=attacker.getUUID();this.direction=direction;this.damage=damage;this.started=started;this.full=full;}
    }
    private static final Map<LivingEntity,Flight> FLYING=new WeakHashMap<>();
    record Landing(long at,int motion,Vec3 incoming) {
        float yaw(float fallback){
            return motion==ImpactProfile.DOWN?fallback:(float)Math.toDegrees(Math.atan2(-incoming.x,incoming.z));
        }
    }
    private static final Map<LivingEntity,Landing> LANDED=new WeakHashMap<>();
    private HeavyBlow(){}

    /** Extra lie-down time for a body that was just thrown by a heavy blow. */
    public static boolean recentlyThrown(LivingEntity v){return FLYING.containsKey(v)||landing(v)!=null;}
    static Landing landing(LivingEntity v){
        var at=LANDED.get(v);
        return at!=null&&v.level().getGameTime()-at.at()<6?at:null;
    }

    /** Called after the ordinary impact; returns true when the heavy launch took over the knockback. */
    public static boolean apply(ServerPlayer p,LivingEntity v,WeaponMove move,ImpactTier tier,float charge,Vec3 direction,boolean controlled){
        return apply(p,v,move,tier,charge,direction,controlled,true);
    }
    static boolean apply(ServerPlayer p,LivingEntity v,WeaponMove move,ImpactTier tier,float charge,Vec3 direction,boolean controlled,boolean first){
        boolean full=charge>=.9F;
        boolean killed=!v.isAlive()||v.getHealth()<=0;
        float dealt=move.contactDamage(p,QuillHarvest.state(p).getActivePower(),charge);
        // Supported human and pig rigs retain a physical corpse; other rigs keep their previous effects.
        if(killed){
            boolean sharp=move.form==com.codex.blacklight.power.PowerForm.CLAWS||move.form==com.codex.blacklight.power.PowerForm.BLADE||move.form==com.codex.blacklight.power.PowerForm.WHIPFIST;
            if(!sharp&&!RagdollImpact.supportedBody(v)&&(tier.atLeast(ImpactTier.HEAVY)||full)
                    &&!burst(p,v,direction,tier,full,dealt))dismember(p,v,move,direction);
            return false;
        }
        if(!controlled||!(tier.atLeast(ImpactTier.HEAVY)||full)||CombatTargeting.anchoredBody(v)||v instanceof Player)return false;
        double resistance=Math.max(0,Math.min(1,1-v.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE)));
        double volume=v.getBbWidth()*v.getBbWidth()*v.getBbHeight();
        if(volume>=4||resistance<.05)return false;
        double mass=Math.max(.25,Math.min(1,.8/Math.max(.6,volume)));
        var flat=new Vec3(direction.x,0,direction.z);if(flat.lengthSqr()<1e-4)flat=Vec3.directionFromRotation(0,p.getYRot());flat=flat.normalize();
        double speed=(full?1.75:tier==ImpactTier.FINISHER?1.35:.95)*mass*resistance;
        double lift=(full?.42:tier==ImpactTier.FINISHER?.36:.28)*Math.sqrt(mass)*resistance;
        if(move.uncharged()==WeaponMove.COMBO_FLOAT||move.uncharged()==WeaponMove.MUSCLE_UPPERCUT||ImpactProfile.of(move).lift()<0)return false; // launchers/slams keep their own arc
        var impulse = CollisionResponse.launch(flat, speed, lift, p.getDeltaMovement(), v.getDeltaMovement().y,
                move.form == com.codex.blacklight.power.PowerForm.HAMMERFISTS,
                move.form == com.codex.blacklight.power.PowerForm.TENDRILS);
        v.setDeltaMovement(impulse);v.setOnGround(false);v.hurtMarked=true;
        LANDED.remove(v);FLYING.put(v,new Flight(p,flat,dealt,v.level().getGameTime(),full));
        // Re-store the launch inside any running contact freeze, so it survives the hold.
        if(HitStop.held(v)||full)HitStop.victim(v,full?8:tier.hitstop);
        if(full&&first){
            // Prototype's slowMotion/small: a short slow window once the contact freeze lets go.
            HeavySlowMotion.trigger(p,8);
            // WeaponImpact sends the one form-specific cue shared by this whole sweep.
            v.level().playSound(null,v.getX(),v.getY(),v.getZ(),SoundEvents.GENERIC_EXPLODE,SoundSource.PLAYERS,.55F,1.35F);
        }
        return true;
    }

    // Read the restored launch on the very first simulation tick after hitstop.
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.LOW) public static void before(ForgeEntityTickEvent.Pre e){
        if(FLYING.isEmpty()||!(e.getEntity() instanceof LivingEntity v)||v.level().isClientSide)return;
        var f = FLYING.get(v);
        if (f != null && !HitStop.held(v)) {
            f.before = v.getDeltaMovement();
            f.previousBox = v.getBoundingBox();
            f.vitality = v.getHealth() + v.getAbsorptionAmount();
        }
    }
    // Resolve wall/floor contact before ImpactControl selects a synchronized pose.
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.HIGH) public static void after(ForgeEntityTickEvent.Post e){
        BattleWounds.tick(e.getEntity());
        if(FLYING.isEmpty()||!(e.getEntity() instanceof LivingEntity v)||!(v.level() instanceof ServerLevel level))return;
        var f=FLYING.get(v);if(f==null)return;
        long age=level.getGameTime()-f.started;
        if(!v.isAlive()||v.isRemoved()||age>45){FLYING.remove(v);return;}
        var attacker=level.getServer().getPlayerList().getPlayer(f.attacker);
        if(attacker==null)attacker=f.owner.get();
        if(attacker==null||attacker.isRemoved()||attacker.level()!=level||!CombatTargeting.damageable(attacker,v)
                ||GroundSpikePin.held(v)||NativeBossBodyControl.ownsPose(v)){
            FLYING.remove(v);return;
        }
        if(HitStop.held(v))return;
        double speed=Math.sqrt(f.before.x*f.before.x+f.before.z*f.before.z);
        var mid=v.position().add(0,v.getBbHeight()*.5,0);
        // Knockback motion trail.
        if(speed>.25&&age%3==0)level.sendParticles(ParticleTypes.CLOUD,mid.x,mid.y,mid.z,1,.08,.08,.08,.005);
        if (!f.walled && speed > .35 && v.horizontalCollision) {
            var surface = ThrownBodyWall.find(level, v, f.before);
            if (surface != null) wall(level, v, f, attacker, surface);
        }
        if(!v.isAlive()||v.isRemoved()||FLYING.get(v)!=f)return;
        if(speed>.3)bowl(level,v,f,attacker,speed);
        if(age>3&&v.onGround()){
            FLYING.remove(v);
            int motion=GroundReaction.landing(speed,-f.before.y,f.walled);
            LANDED.put(v,new Landing(level.getGameTime(),motion,f.before));
            var floor = level.clip(new ClipContext(v.position().add(0, .04, 0), v.position().add(0, -.10, 0),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, v));
            if (floor.getType() == HitResult.Type.BLOCK) {
                var point = floor.getLocation();
                var state = level.getBlockState(floor.getBlockPos());
                var material = state.getSoundType(level, floor.getBlockPos(), v);
                float speedDown = (float)Math.max(0, -f.before.y);
                level.playSound(null, point.x, point.y, point.z, material.getFallSound(), SoundSource.HOSTILE,
                        Math.min(.9F, .25F + speedDown * .65F) * material.getVolume(), .8F * material.getPitch());
                if (speedDown > .55F) {
                    level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state), point.x, point.y + .03, point.z,
                            12, v.getBbWidth() * .32, .045, v.getBbWidth() * .32, .075);
                    // Vanilla may already have applied fall damage in the movement tick.
                    boolean hurt = f.previousBox != null && v.getHealth()+v.getAbsorptionAmount()<f.vitality;
                    if (f.previousBox != null && !hurt) {
                        float landingDamage = f.damage * Math.min(.65F, (speedDown - .45F) * .55F);
                        if (v.isAlive()) {
                            if (attacker != null) landingDamage *= com.codex.blacklight.power.InfiniteEvolutionSystem.strengthMultiplier(attacker);
                            hurt=v.hurt(level.damageSources().fall(), com.codex.blacklight.power.CombatScale.weaponContact(v,landingDamage));
                        }
                    }
                    if (hurt && attacker!=null)
                        PlayerHitEffects.surface(attacker,v,com.codex.blacklight.infection.InfectedAttackStyle.CRUSH,
                                Math.min(1.4F,speedDown),FleshStrike.HAMMER,false,point.add(0,.045,0),new Vec3(0,-1,0),0);
                }
            }
        }
    }
    private static void wall(ServerLevel level, LivingEntity v, Flight f, ServerPlayer attacker, ThrownBodyWall surface) {
        f.walled = true;
        var normal = surface.normal();
        var at = surface.point().add(normal.scale(.025));
        var state = level.getBlockState(surface.block());
        var material = state.getSoundType(level, surface.block(), v);
        var response = CollisionResponse.surface(state, material);
        float severity = response.severity(surface.speed());
        int chips = response.debris(surface.speed());
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state), at.x, at.y, at.z,
                3 + (int)(17 * severity), .12, .17, .12, .035 + .075 * severity);
        for (int i = 0; i < chips; i++) {
            var out = normal.scale(.11 + .035 * i).add((level.random.nextDouble() - .5) * .12,
                    .12 + .035 * i, (level.random.nextDouble() - .5) * .12);
            com.codex.blacklight.movement.LandingDebrisSystem.fragment(level, at, state, out, .13F + .03F * i, 14);
        }
        level.playSound(null, at.x, at.y, at.z, material.getHitSound(), SoundSource.PLAYERS,
                (.32F + .61F * severity) * material.getVolume(), (.97F - .24F * severity) * material.getPitch());
        level.playSound(null, at.x, at.y, at.z, SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, .68F * severity, .98F - .33F * severity);
        float damage = (float)(f.damage * response.damage(surface.speed()));
        int immunity=v.invulnerableTime;
        if (!BossSkillDamage.applies(v)) v.invulnerableTime=0;
        boolean hurt=com.codex.blacklight.compat.ParasiteSupremacy.hurt(v,attacker!=null?attacker.damageSources().playerAttack(attacker):level.damageSources().flyIntoWall(),com.codex.blacklight.power.CombatScale.weaponContact(v,damage));
        if(!hurt&&v.invulnerableTime==0)v.invulnerableTime=immunity;
        if(FLYING.get(v)!=f||v.isRemoved())return;
        if (hurt && attacker!=null)
            PlayerHitEffects.surface(attacker,v,com.codex.blacklight.infection.InfectedAttackStyle.CRUSH,
                    (.26F + 1.18F * severity),FleshStrike.HAMMER,false,at,normal.scale(-1),0);
        v.setDeltaMovement(response.rebound(f.before, normal));
        v.hurtMarked = true;
        if (response != CollisionResponse.SPRING) HitStop.victim(v,1 + Math.round(2 * severity));
        if(v.isAlive()&&v instanceof Mob mob&&ImpactControl.knockedDown(mob)){
            // Cancel inward momentum on the connected rig. The separate tangent remains in vanilla motion.
            var impulse=normal.scale(Math.min(.82, Math.max(.16, v.getDeltaMovement().dot(normal) + severity * .46))).add(0,-.08,0);
            RagdollImpact.send(v,GroundReaction.WALL,14,false,impulse);
        }
        if(attacker!=null)com.codex.blacklight.forge.PacketDistributor.sendToPlayer(attacker,new com.codex.blacklight.network.PhysicalFeedbackPayload(com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.HAMMER_SLAM,.20F + .96F * severity));
    }
    private static void bowl(ServerLevel level,LivingEntity v,Flight f,ServerPlayer attacker,double speed){
        if (f.previousBox == null) return;
        var from = f.previousBox.getCenter();
        var current = v.getBoundingBox();
        var to = current.getCenter();
        var travel = to.subtract(from);
        if (travel.horizontalDistanceSqr() < .09) return;
        var bounds = f.previousBox.minmax(current).inflate(.001);
        for (var other : level.getEntitiesOfClass(LivingEntity.class, bounds,
                actor -> actor != v && actor != attacker && actor.isAlive() && !f.bowled.contains(actor.getUUID()))) {
            if (!CombatTargeting.damageable(attacker, other) || CombatTargeting.anchoredBody(other)) continue;
            var target = other.getBoundingBox();
            var sweep = target.inflate(f.previousBox.getXsize() * .5, f.previousBox.getYsize() * .5, f.previousBox.getZsize() * .5);
            if (target.getCenter().subtract(from).dot(travel) <= 0) continue;
            var centerAtHit = sweep.contains(from) ? from : sweep.clip(from, to).orElse(null);
            if (centerAtHit == null) continue;
            var point = target.clip(centerAtHit, target.getCenter()).orElse(target.getCenter());
            if (level.clip(new ClipContext(centerAtHit, point, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, v)).getType() == HitResult.Type.BLOCK) continue;
            f.bowled.add(other.getUUID());
            int immunity = other.invulnerableTime;
            if (!BossSkillDamage.applies(other)) other.invulnerableTime=0;
            if (!com.codex.blacklight.compat.ParasiteSupremacy.hurt(other, attacker.damageSources().playerAttack(attacker), com.codex.blacklight.power.CombatScale.weaponContact(other,f.damage * .35F))) {
                if(other.invulnerableTime==0)other.invulnerableTime = immunity;
                continue;
            }
            double resist=Math.max(0,1-other.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE));
            if(ImpactControl.begin(other,new ImpactProfile(HitReaction.HEAVY,ImpactProfile.FALL,30,.6,.3,true),attacker.getYRot())){
                var push=f.direction.scale(speed*.7*resist);other.setDeltaMovement(push.x,.32*resist,push.z);other.setOnGround(false);other.hurtMarked=true;
                if(other instanceof Mob mob)mob.getNavigation().stop();
            }
            PlayerHitEffects.surface(attacker,other,com.codex.blacklight.infection.InfectedAttackStyle.CRUSH,
                    (float)Math.min(1.2,.38+speed*.47),FleshStrike.MUSCLE,false,point,travel.normalize().scale(-1),0);
            level.playSound(null, point.x, point.y, point.z, PlayerHitEffects.metalAt(other, point)
                    ? SoundEvents.ANVIL_HIT : SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, .68F, .79F);
            // The thrown body loses part of its momentum to the one it hit.
            var d=v.getDeltaMovement();v.setDeltaMovement(d.x*.7,d.y,d.z*.7);v.hurtMarked=true;
        }
    }
    /** Overkill: no ordinary collapse, the body bursts into flesh chunks along the blow. */
    private static boolean burst(ServerPlayer p,LivingEntity v,Vec3 direction,ImpactTier tier,boolean full,float dealt){
        if(!(v.level() instanceof ServerLevel level)||v instanceof Player||CombatTargeting.anchoredBody(v))return false;
        // Only blows that clearly outweigh the body: full charge, finishers, or a heavy hit on a small creature.
        if(!full&&tier!=ImpactTier.FINISHER&&v.getMaxHealth()>dealt*1.5F)return false;
        var flat=new Vec3(direction.x,0,direction.z);if(flat.lengthSqr()<1e-4)flat=Vec3.directionFromRotation(0,p.getYRot());
        return shatter(v,flat);
    }
    /** Bursts a dead, ordinary body into flesh chunks flying along {@code direction}. Thrown bodies and blocks share it. */
    public static boolean shatter(LivingEntity v,Vec3 direction){
        return shatter(v,direction,true);
    }
    static boolean shatter(LivingEntity v,Vec3 direction,boolean playCrush){
        if(!(v.level() instanceof ServerLevel level)||v instanceof Player||CombatTargeting.anchoredBody(v)||v.isAlive()&&v.getHealth()>0||v.isInvisible())return false;
        var c=v.position().add(0,v.getBbHeight()*.55,0);double size=Math.max(.6,Math.min(2.2,v.getBbHeight()));
        var flat=new Vec3(direction.x,0,direction.z);if(flat.lengthSqr()<1e-4)flat=Vec3.directionFromRotation(0,v.getYRot());flat=flat.normalize();
        int chunks=(int)Math.round(5+size*3);
        var flesh=new net.minecraft.world.level.block.state.BlockState[]{Blocks.NETHER_WART_BLOCK.defaultBlockState(),Blocks.CRIMSON_HYPHAE.defaultBlockState(),Blocks.RED_MUSHROOM_BLOCK.defaultBlockState(),Blocks.BONE_BLOCK.defaultBlockState()};
        for(int i=0;i<chunks;i++){
            var rnd=new Vec3(level.random.nextDouble()-.5,level.random.nextDouble()*.6+.2,level.random.nextDouble()-.5);
            var vel=flat.scale(.25+level.random.nextDouble()*.35).add(rnd.scale(.45));
            var state=flesh[i%7==6?3:level.random.nextInt(3)];
            com.codex.blacklight.movement.LandingDebrisSystem.fragment(level,c.add(rnd.scale(size*.4)),state,vel,(float)(.12+level.random.nextDouble()*.16*size),26+level.random.nextInt(14));
        }
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK,Blocks.REDSTONE_BLOCK.defaultBlockState()),c.x,c.y,c.z,(int)(30*size),size*.3,size*.35,size*.3,.25);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK,Blocks.NETHER_WART_BLOCK.defaultBlockState()),c.x,c.y,c.z,(int)(20*size),size*.25,size*.3,size*.25,.2);
        level.sendParticles(ParticleTypes.DAMAGE_INDICATOR,c.x,c.y,c.z,6,.3,.3,.3,.15);
        if(playCrush)level.playSound(null,c.x,c.y,c.z,com.codex.blacklight.registry.ModWeaponSounds.event("consume.crush"),SoundSource.HOSTILE,.40F,1.04F);
        // Loot and death events already ran; only the collapsing body is hidden.
        v.setInvisible(true);
        return true;
    }
    /** Prototype's dismember: a heavy killing blow that does not burst the body tears off the struck limb.
     * Purely visual: the client hides the part on the corpse and throws it along the blow. */
    private static void dismember(ServerPlayer p,LivingEntity v,WeaponMove move,Vec3 direction){
        if(!(v.level() instanceof ServerLevel level)||v.isRemoved()||!com.codex.blacklight.registry.ModAttachments.available(v)||v instanceof Player||CombatTargeting.anchoredBody(v))return;
        if(v.getBbHeight()<1.3F||v.getBbHeight()>2.7F||v.getBbWidth()>1.1F)return; // humanoid-sized rigs only
        var flat=new Vec3(direction.x,0,direction.z);if(flat.lengthSqr()<1e-4)flat=Vec3.directionFromRotation(0,p.getYRot());flat=flat.normalize();
        // Full charge and finishers burst the body before this point, so this is a heavy blow
        // on a sturdier body: launchers and rising blows take the head, others the arm on the struck side.
        int mask;
        var kind=ImpactProfile.of(move).kind();
        if(kind==HitReaction.LAUNCH||kind==HitReaction.SLAM)mask=DISMEMBER_HEAD;
        else{
            var facing=Vec3.directionFromRotation(0,v.getYRot());
            double side=facing.x*flat.z-facing.z*flat.x;
            mask=side>0?DISMEMBER_LEFT_ARM:DISMEMBER_RIGHT_ARM;
        }
        com.codex.blacklight.registry.ModAttachments.setData(v,com.codex.blacklight.registry.ModAttachments.DISMEMBER,mask);
        var at=v.position().add(0,v.getBbHeight()*(mask==DISMEMBER_HEAD?.88:.7),0);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK,Blocks.REDSTONE_BLOCK.defaultBlockState()),at.x,at.y,at.z,24,.12,.12,.12,.18);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK,Blocks.NETHER_WART_BLOCK.defaultBlockState()),at.x,at.y,at.z,12,.1,.1,.1,.12);
        level.sendParticles(ParticleTypes.DAMAGE_INDICATOR,at.x,at.y,at.z,3,.15,.15,.15,.1);
        for(int i=0;i<3;i++){
            var vel=flat.scale(.2+level.random.nextDouble()*.15).add((level.random.nextDouble()-.5)*.25,.2+level.random.nextDouble()*.2,(level.random.nextDouble()-.5)*.25);
            com.codex.blacklight.movement.LandingDebrisSystem.fragment(level,at,Blocks.NETHER_WART_BLOCK.defaultBlockState(),vel,.1F+.04F*i,22);
        }
        level.playSound(null,at.x,at.y,at.z,com.codex.blacklight.registry.ModWeaponSounds.event("consume.tear"),SoundSource.HOSTILE,.40F,1.04F);
    }
    public static final int DISMEMBER_HEAD=1,DISMEMBER_RIGHT_ARM=2,DISMEMBER_LEFT_ARM=4;
}
