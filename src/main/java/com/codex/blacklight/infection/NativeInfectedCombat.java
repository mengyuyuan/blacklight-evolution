package com.codex.blacklight.infection;

import com.codex.blacklight.entity.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.*;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.*;
import net.minecraft.world.entity.projectile.windcharge.BreezeWindCharge;
import net.minecraft.world.item.*;
import net.minecraft.world.item.alchemy.*;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import org.joml.Vector3f;

/** Real server abilities, finite recovery, physical projectiles and synchronized action clocks.
 * Detached appearance mobs are never ticked as server AI and cannot spawn unowned attacks. */
public final class NativeInfectedCombat {
    private final BlacklightInfectedHost host;
    private int cooldown=12,movementCooldown,sequence,repathAt;
    private boolean contacted,withdrawn;
    private int windupBranch=-1;
    private Vec3 lockedPoint;
    private java.util.UUID windupAircraft;
    public NativeInfectedCombat(BlacklightInfectedHost host){this.host=host;}
    public NativeInfectedProfile profile(){
        var id=host.speciesId();
        var basic=NativeInfectedProfile.saved(id,host.hostData().getString("NativeCapability"));
        return id.equals("minecraft:iron_golem")?basic.forBranch(id,InfectionBranch.index(host)):basic;
    }
    private int branch(NativeInfectedProfile kind){
        return switch(kind){
            case IRON_RUSH -> 1;
            case IRON_SLAM -> 2;
            case WITHER,DRAGON,SONIC,SNOW -> InfectionBranch.index(host);
            default -> -1;
        };
    }
    public CompoundTag save(){var tag=new CompoundTag();tag.putInt("Cooldown",Math.max(cooldown,host.nativeAction().isEmpty()?0:profile().recovery(windupBranch)));tag.putInt("Sequence",sequence);return tag;}
    public void load(CompoundTag tag){cooldown=Math.clamp(tag.getInt("Cooldown"),12,200);sequence=Math.max(0,tag.getInt("Sequence"));contacted=false;windupBranch=-1;lockedPoint=null;windupAircraft=null;host.setNativeAction("",null);}
    public void interrupt(){if(!host.nativeAction().isEmpty()){host.setNativeAction("",null);cooldown=Math.max(cooldown,windupBranch>0?Math.max(20,profile().recovery(windupBranch)):20);}contacted=false;windupBranch=-1;lockedPoint=null;windupAircraft=null;}
    public static boolean enemy(BlacklightInfectedHost host,LivingEntity e){return e!=host&&e.isAlive()&&!e.isRemoved()&&e.level()==host.level()&&!host.isAlliedTo(e)
            &&!(e instanceof Player p&&(p.isCreative()||p.isSpectator()))
            &&(!(host.speciesId().equals("minecraft:snow_golem")||host.hasMultipartBody()&&InfectionBranch.index(host)>0)
                    ||branchEnemy(host,e))
            &&(!(e instanceof Mob m)||!BlacklightInfectionSystem.isInfected(m)||host.getTarget()==e||TissueCompetition.contender(host,e));}
    public boolean ownsGroundCombat(){
        var kind=profile();
        return !host.isEvolved()&&(kind.iron()||kind.ranged()&&kind!=NativeInfectedProfile.SONIC);
    }
    private boolean operational(){
        return !host.isEvolved()&&!host.isMetamorphosing()&&host.isAlive()&&!host.isNoAi()&&!host.isPassenger()
                &&host.level().getDifficulty()!=net.minecraft.world.Difficulty.PEACEFUL;
    }
    private boolean inRange(NativeInfectedProfile kind,double distance){
        return Double.isFinite(distance)&&distance>=(kind==NativeInfectedProfile.SONIC?4:0)
                &&distance<=kind.range+(kind.iron()?0:Math.min(8,host.getBbWidth()));
    }
    /** Finish a committed attack, but release the airborne target during recovery. */
    public boolean canEngageAir(LivingEntity target,boolean helicopter,double distance){
        var kind=profile();
        return operational()&&kind.airTarget(helicopter)&&inRange(kind,distance)
                &&(host.nativeAction().isEmpty()?cooldown==0:host.nativeActionTarget()==target.getId());
    }
    public boolean tick(){
        if(host.level().isClientSide)return false;
        if(cooldown>0)cooldown--;if(movementCooldown>0)movementCooldown--;
        if(!operational()){interrupt();return false;}
        var target=host.getTarget();var kind=profile();
        int branch=branch(kind);
        if(target==null||!enemy(host,target)){
            interrupt();
            // Don't fall through to the older aerial basic shot at a rejected target.
            return target!=null&&branch>0&&host.family().equals("air");
        }
        var aircraft=InfectedAirContact.aircraft(target);
        Entity body=aircraft==null?target:aircraft;
        double distance=aircraft==null?host.distanceTo(target)
                :host.getBoundingBox().getCenter().distanceTo(body.getBoundingBox().getCenter());
        boolean airborne=aircraft!=null||InfectedAirTargets.airborne(target);
        if(airborne&&(!kind.airTarget(aircraft!=null)||!inRange(kind,distance))){
            interrupt();return false;
        }
        if(aircraft!=null){
            // The operator is an AI handle only. An unsuitable native attack must
            // yield to another eligible organ, never fall back to the crew.
            if(!InfectedAirContact.hostile(host,aircraft)||aircraft.combat().operator()!=target
                    ||!visible((ServerLevel)host.level(),origin(),body.getBoundingBox().getCenter())){
                interrupt();return false;
            }
        }
        if(aircraft==null&&kind==NativeInfectedProfile.SONIC&&host.tickCount%80==0){
            if(branch<=0)net.minecraft.world.entity.monster.warden.Warden.applyDarknessAround((ServerLevel)host.level(),host.position(),host,16);
            else if(host.distanceToSqr(target)<=256&&host.hasLineOfSight(target))
                target.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DARKNESS,100,0,false,false),host);
        }
        if(kind==NativeInfectedProfile.WITHER&&host.tickCount%40==0)host.heal(1);
        if(!host.nativeAction().isEmpty()){
            float age=host.nativeActionElapsed(0);
            if(target.getId()!=host.nativeActionTarget()||age>=kind.duration||distance>kind.range+12
                    ||!java.util.Objects.equals(windupAircraft,aircraft==null?null:aircraft.getUUID())
                    ||branch!=windupBranch||!kind.name().equals(host.nativeAction())){
                int recovery=kind.recovery(windupBranch);
                interrupt();cooldown=Math.max(1,recovery);return true;
            }
            host.getNavigation().stop();host.setXxa(0);host.setZza(0);face(body);
            brace(target);
            // Only the original warden ignores walls. A failed windup cannot
            // hit a replacement target or immediately skip the recovery clock.
            if(aircraft==null&&(kind!=NativeInfectedProfile.SONIC||branch>0)&&!host.hasLineOfSight(target)){
                interrupt();if(branch>0)cooldown=Math.max(cooldown,kind.recovery(branch));return true;
            }
            if(!contacted&&age<kind.contact&&branch>0)anticipate(kind,branch,body,age);
            if(age>=kind.contact&&!contacted){
                contacted=true;
                if(branch<=0||distance<=kind.range+Math.min(8,host.getBbWidth()))release(kind,target,body);
            }
            if(contacted&&!withdrawn&&age>=kind.contact+5){withdrawn=true;com.codex.blacklight.registry.ModInfectedSounds.play(host,InfectedSoundCue.RETRACT);}
            return true;
        }
        movement(target);
        if(kind==NativeInfectedProfile.MELEE)return false;
        // A restored ranged weapon must not starve acquired close-combat organs.
        // Native recovery is still counted while an organ owns the action.
        if(!airborne&&kind.ranged()&&cooldown>0&&host.distanceToSqr(target)<36&&host.organActionCore()==null&&host.tissueStrikeElapsed(0)<0&&host.organAbilities().tryStart(target))return false;
        if(host.organActionCore()!=null||host.tissueStrikeElapsed(0)>=0)return false;
        if(cooldown==0&&inRange(kind,distance)
                &&(aircraft!=null||kind==NativeInfectedProfile.SONIC&&branch<=0||host.hasLineOfSight(target))){
            windupAircraft=aircraft==null?null:aircraft.getUUID();
            windupBranch=branch;lockedPoint=branch==2?lockPoint(body):null;
            contacted=false;withdrawn=false;host.setNativeAction(kind.name(),target);host.getNavigation().stop();face(body);
            com.codex.blacklight.registry.ModInfectedSounds.play(host,kind==NativeInfectedProfile.SONIC||kind==NativeInfectedProfile.GUARDIAN?InfectedSoundCue.RESONANCE_CHARGE:InfectedSoundCue.TENSION);
            if(kind==NativeInfectedProfile.SONIC)sound(SoundEvents.WARDEN_SONIC_CHARGE,.55F,.85F);
            return true;
        }
        if(kind.iron()){
            // We own both chase and recovery. Vanilla MeleeAttackGoal cannot
            // sneak a second attack into the same swing.
            face(target);
            if(!host.hasLineOfSight(target)||!host.isWithinMeleeAttackRange(target)){
                if(host.tickCount>=repathAt){
                    host.getNavigation().moveTo(target,branch==1?1.26:1.02);
                    repathAt=host.tickCount+6;
                }
            }else host.getNavigation().stop();
            return true;
        }
        if(kind.ranged()){
            face(body);
            if(aircraft==null&&!host.hasLineOfSight(target)||distance>kind.range*.82){
                if(host.family().equals("ground")){
                    if(host.tickCount>=repathAt||host.getNavigation().isDone()){host.getNavigation().moveTo(target,1.15*host.tissuePursuit(target));repathAt=host.tickCount+5;}
                }
                else steer(target,false);
            }else{
                host.getNavigation().stop();
                if(!host.family().equals("ground"))steer(target,true);
                else if(distance<3&&kind!=NativeInfectedProfile.SONIC)host.setDeltaMovement(host.getDeltaMovement().add(horizontal(target).scale(-.035)));
            }
            return true;
        }return false;
    }
    private static Vec3 lockPoint(Entity body){
        return body instanceof BlackwatchHelicopter?body.getBoundingBox().getCenter():body.position();
    }
    private void face(Entity target){host.getLookControl().setLookAt(target,25,25);var d=target.position().subtract(host.position());float yaw=(float)(Math.atan2(-d.x,d.z)*Mth.RAD_TO_DEG);host.setYRot(Mth.approachDegrees(host.getYRot(),yaw,14));host.yBodyRot=host.getYRot();}
    private Vec3 horizontal(Entity target){return target.position().subtract(host.position()).multiply(1,0,1).normalize();}
    private void brace(LivingEntity target){
        host.setDeltaMovement(host.getDeltaMovement().multiply(.6,host.family().equals("ground")?1:.6,.6));
        if(host.family().equals("air"))steer(target,true);
    }
    private void steer(LivingEntity target,boolean orbit){
        var d=target.getBoundingBox().getCenter().subtract(host.getBoundingBox().getCenter());
        if(host.family().equals("air")){
            double preferred=host.speciesId().equals("minecraft:ender_dragon")?10:4;
            var h=horizontal(target);double sign=(host.getUUID().getLeastSignificantBits()&1)==0?1:-1;
            var acceleration=orbit?new Vec3(h.z*sign*.025,Mth.clamp((target.getY()+preferred-host.getY())*.008,-.04,.04),-h.x*sign*.025):d.normalize().scale(.06*host.tissuePursuit(target)).add(0,.015,0);
            var next=host.getDeltaMovement().scale(.90).add(acceleration);
            if(host.horizontalCollision)next=next.add(0,.1,0);
            host.setDeltaMovement(limit(next,.55));
        }else if(host.isInWater())host.setDeltaMovement(limit(host.getDeltaMovement().scale(.8).add(d.normalize().scale(orbit?.015:.065*host.tissuePursuit(target))),.4));
    }
    private static Vec3 limit(Vec3 v,double max){return v.lengthSqr()>max*max?v.normalize().scale(max):v;}
    private void movement(LivingEntity target){
        var id=host.speciesId();
        if((NativeInfectedProfile.climbs(id)||host.hostData().getBoolean("NativeClimbs"))&&host.horizontalCollision){host.setDeltaMovement(host.getDeltaMovement().x,.20,host.getDeltaMovement().z);host.fallDistance=0;}
        if((NativeInfectedProfile.hops(id)||host.hostData().getBoolean("NativeHops"))&&host.onGround()&&movementCooldown==0&&host.hasLineOfSight(target)){
            host.setDeltaMovement(horizontal(target).scale(id.equals("minecraft:breeze")?.55:.28).add(0,id.equals("minecraft:breeze")?.65:.45,0));host.hurtMarked=true;movementCooldown=18;
        }
        if(id.equals("minecraft:enderman")&&movementCooldown==0&&host.distanceToSqr(target)>100){
            var goal=target.position().subtract(horizontal(target).scale(3));
            for(int y=2;y>=-2;y--)if(host.randomTeleport(goal.x,goal.y+y,goal.z,true)){movementCooldown=90;sound(SoundEvents.ENDERMAN_TELEPORT,.7F,.8F);break;}
            movementCooldown=Math.max(movementCooldown,25);
        }
        if(NativeInfectedProfile.swoops(id)&&host.family().equals("air")){
            host.getNavigation().stop();var d=target.getBoundingBox().getCenter().subtract(host.getBoundingBox().getCenter());
            int phase=Math.floorMod(host.tickCount+host.getId()*13,100);boolean dive=phase>=52&&phase<82;
            var h=horizontal(target);var wish=dive?d.normalize().scale(.14):new Vec3(h.z*.045,Mth.clamp((target.getY()+5-host.getY())*.012,-.06,.08),-h.x*.045);
            host.setDeltaMovement(limit(host.getDeltaMovement().scale(.88).add(wish),dive?.9:.42));face(target);
        }
    }
    private Vec3 origin(){
        if(host.bossProfile()!=null)return host.position().add(0,host.bossProfile().visualHeight()*host.bodyScale()*.77,0);
        return host.position().add(0,host.getBbHeight()*.7,0);
    }
    private float damage(float factor){return (float)Math.clamp(host.getAttributeValue(Attributes.ATTACK_DAMAGE)*factor,1,1000000);}
    private void release(NativeInfectedProfile kind,LivingEntity target,Entity body){
        if(!(host.level() instanceof ServerLevel level))return;
        com.codex.blacklight.registry.ModInfectedSounds.play(host,InfectedSoundCue.LAUNCH);
        var from=origin();var aim=body.getBoundingBox().getCenter().subtract(from);
        if(windupBranch>0&&(kind==NativeInfectedProfile.WITHER||kind==NativeInfectedProfile.DRAGON)){
            launchTumors(level,kind,body,windupBranch);
            sequence++;return;
        }
        switch(kind){
            case IRON_RUSH,IRON_SLAM -> ironImpact(level,kind,target);
            case SNOW -> snow(level,target,windupBranch);
            case BOW,CROSSBOW->{
                var arrow=new Arrow(level,host,new ItemStack(Items.ARROW),null);arrow.setPos(from);arrow.pickup=AbstractArrow.Pickup.DISALLOWED;arrow.setBaseDamage(damage(.55F));
                if(host.speciesId().equals("minecraft:stray"))arrow.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN,100));
                if(host.speciesId().equals("minecraft:bogged"))arrow.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.POISON,70));
                arrow.shoot(aim.x,aim.y+Math.sqrt(aim.horizontalDistanceSqr())*.12,aim.z,1.65F,1);level.addFreshEntity(arrow);sound(SoundEvents.SKELETON_SHOOT,1,.75F);
            }
            case BLAZE,GHAST,WITHER,DRAGON->{
                // Keep recognisable native weapons; flesh is an additional infection layer.
                Vec3 direction=aim.normalize();
                Projectile nativeShot=switch(kind){
                    case BLAZE->new SmallFireball(level,host,direction);
                    case GHAST->new LargeFireball(level,host,direction,2);
                    case WITHER->new WitherSkull(level,host,direction);
                    default->new DragonFireball(level,host,direction);
                };
                nativeShot.setPos(from.add(direction.scale(Math.max(.8,host.getBbWidth()*.6))));level.addFreshEntity(nativeShot);
                int count=kind==NativeInfectedProfile.WITHER?(host.getHealth()<host.getMaxHealth()*.5?3:1):kind==NativeInfectedProfile.DRAGON?2:sequence%2==0?1:0;
                for(int i=0;i<count;i++){
                    var right=horizontal(body).cross(new Vec3(0,1,0));
                    var muzzle=from.add(right.scale((i-(count-1)/2D)*(kind==NativeInfectedProfile.WITHER?Math.max(.6,host.getBbWidth()*.6):.3)));
                    var tumor=new InfectedTumor(level,host);tumor.configure(damage(kind==NativeInfectedProfile.WITHER?1.35F:kind==NativeInfectedProfile.DRAGON?1.8F:.9F),kind==NativeInfectedProfile.WITHER||kind==NativeInfectedProfile.DRAGON?5.5F:3.3F);
                    muzzle=muzzle.add(aim.normalize().scale(Math.max(.8,host.getBbWidth()*.6)));
                    tumor.setPos(muzzle);var a=body.getBoundingBox().getCenter().add(body.getDeltaMovement().scale(5)).subtract(muzzle);tumor.shoot(a.x,a.y,a.z,kind==NativeInfectedProfile.WITHER?1.0F:.8F,kind==NativeInfectedProfile.BLAZE?2:0);level.addFreshEntity(tumor);
                }sound(kind==NativeInfectedProfile.WITHER?SoundEvents.WITHER_SHOOT:SoundEvents.GHAST_SHOOT,1.3F,.65F);
            }
            case SONIC,GUARDIAN->{
                var to=body.getBoundingBox().getCenter();var delta=to.subtract(from);int count=Math.min(48,(int)delta.length()+2);
                for(int i=0;i<count;i++){var p=from.lerp(to,i/(double)Math.max(1,count-1));level.sendParticles(kind==NativeInfectedProfile.SONIC?ParticleTypes.SONIC_BOOM:ParticleTypes.BUBBLE,p.x,p.y,p.z,1,0,0,0,0);}
                var source=kind==NativeInfectedProfile.SONIC?host.damageSources().sonicBoom(host):host.damageSources().indirectMagic(host,host);
                float amount=damage(kind==NativeInfectedProfile.SONIC?1.6F:1.4F);
                if(body!=target)InfectedAirContact.hit(host,body,source,amount,to);
                else if(target.hurt(source,amount)){
                    EvolvedCombatEffects.impact(host,target);var d=horizontal(target);
                    double push=windupBranch==2?1.05:windupBranch==1?.38:.65;
                    target.push(d.x*push,.2,d.z*push);target.hurtMarked=true;
                    if(windupBranch==2)wave(level,target,target.position(),3.35,true);
                }
                sound(kind==NativeInfectedProfile.SONIC?SoundEvents.WARDEN_SONIC_BOOM:SoundEvents.GUARDIAN_ATTACK,1.4F,.7F);
            }
            case FANGS->{
                var h=horizontal(target);for(int i=1;i<=8;i++){var p=host.position().add(h.scale(i*1.5));spawnFang(level,p,i*2);}
                for(int i=0;i<6;i++){double a=i*Math.PI/3;spawnFang(level,target.position().add(Math.cos(a)*1.7,0,Math.sin(a)*1.7),14+i);}
                sound(SoundEvents.EVOKER_CAST_SPELL,1,.6F);
            }
            case POTION->{var potion=new ThrownPotion(level,host);potion.setPos(from);var item=new ItemStack(Items.SPLASH_POTION);item.set(DataComponents.POTION_CONTENTS,new PotionContents(sequence%2==0?Potions.HARMING:Potions.SLOWNESS));potion.setItem(item);potion.shoot(aim.x,aim.y+Math.sqrt(aim.horizontalDistanceSqr())*.2,aim.z,.8F,1);level.addFreshEntity(potion);sound(SoundEvents.WITCH_THROW,.8F,.7F);}
            case SHULKER->{var bullet=new ShulkerBullet(level,host,body,Direction.Axis.Y);bullet.setPos(from);level.addFreshEntity(bullet);sound(SoundEvents.SHULKER_SHOOT,1,.8F);}
            case TRIDENT->{var trident=new ThrownTrident(level,host,new ItemStack(Items.TRIDENT));trident.setPos(from);trident.pickup=AbstractArrow.Pickup.DISALLOWED;trident.shoot(aim.x,aim.y+Math.sqrt(aim.horizontalDistanceSqr())*.1,aim.z,1.5F,1);level.addFreshEntity(trident);sound(SoundEvents.DROWNED_SHOOT,1,.8F);}
            case WIND->{var charge=new BreezeWindCharge(EntityType.BREEZE_WIND_CHARGE,level);charge.setOwner(host);charge.setPos(from);charge.shoot(aim.x,aim.y,aim.z,1.2F,0);level.addFreshEntity(charge);sound(SoundEvents.BREEZE_SHOOT,1,.8F);}
            case CREEPER->{var tumor=new InfectedTumor(level,host);tumor.configure(damage(1.8F),4);tumor.setPos(host.position().add(0,.2,0));level.addFreshEntity(tumor);tumor.burst();sound(SoundEvents.CREEPER_PRIMED,.9F,.65F);}
            default->{}
        }sequence++;
    }
    // These checks also run at physical projectile impact, not just at aim time.
    private static boolean branchEnemy(BlacklightInfectedHost actor,LivingEntity target){
        if(target.isInvulnerable()||target.isSpectator()||target.isAlliedTo(actor)
                ||target instanceof Player p&&p.getAbilities().invulnerable
                ||target instanceof Mob mob&&BlacklightInfectionSystem.isInfected(mob)&&!TissueCompetition.contender(actor,mob)
                ||com.codex.blacklight.disguise.MorphBodyManager.isAnyMorphProxy(target))return false;
        var owner=com.codex.blacklight.disguise.MorphBodyManager.ownerOf(actor);
        if(owner==null)return true;
        return actor.level() instanceof ServerLevel level&&level.getPlayerByUUID(owner) instanceof net.minecraft.server.level.ServerPlayer player
                &&com.codex.blacklight.combat.CombatTargeting.damageableFrom(player,target,actor);
    }
    private void anticipate(NativeInfectedProfile kind,int branch,Entity target,float age){
        if(!(host.level() instanceof ServerLevel level))return;
        int left=kind.contact-(int)age;
        if(branch==1){
            if(kind==NativeInfectedProfile.IRON_RUSH||kind==NativeInfectedProfile.SONIC){
                double gap=host.distanceTo(target)-(host.getBbWidth()+target.getBbWidth())*.5;
                if(left<=8&&left>1&&host.onGround()&&gap>1){
                    Vec3 step=horizontal(target).scale(Math.min(gap-.8,kind.iron()?.45:.35));
                    var ahead=host.getBoundingBox().move(step);
                    if(level.noCollision(host,ahead)&&!level.noCollision(host,ahead.move(0,-.32,0)))
                        host.setDeltaMovement(step.x,host.getDeltaMovement().y,step.z);
                }
            }else if(kind==NativeInfectedProfile.DRAGON||kind==NativeInfectedProfile.WITHER){
                boolean dragon=kind==NativeInfectedProfile.DRAGON;
                var h=horizontal(target);
                double turn=(sequence&1)==0?1:-1;
                double dive=dragon?Mth.clamp((target.getY()+3-host.getY())*.054,-.24,.13):0;
                var wish=dragon&&host.distanceToSqr(target)>64?h.scale(.31).add(0,dive,0)
                        :new Vec3(h.z*.22*turn,dive,-h.x*.22*turn);
                host.setDeltaMovement(limit(host.getDeltaMovement().add(wish),dragon?.68:.51));
            }
        }else if(kind==NativeInfectedProfile.DRAGON&&host.getY()<target.getY()+12){
            host.setDeltaMovement(limit(host.getDeltaMovement().add(0,.12,0),.45));
        }
        if(branch==2&&left>8)lockedPoint=lockPoint(target);
        if(branch==2&&(left==8||left==3)){
            Vec3 at=kind==NativeInfectedProfile.IRON_SLAM?host.position():lockedPoint;
            if(at!=null)warningRing(level,at,kind==NativeInfectedProfile.IRON_SLAM?4:kind==NativeInfectedProfile.SNOW?.72:3.35,kind==NativeInfectedProfile.SNOW);
        }
        if(kind.iron()&&left==kind.contact-1)sound(SoundEvents.IRON_GOLEM_ATTACK,.65F,branch==1?1.28F:.62F);
    }
    private void warningRing(ServerLevel level,Vec3 point,double size,boolean snow){
        var mote=snow?ParticleTypes.SNOWFLAKE:ParticleTypes.CRIT;
        for(int i=0;i<8;i++){
            double a=i*Math.PI/4;
            level.sendParticles(mote,point.x+size*Math.cos(a),point.y+.13,point.z+size*Math.sin(a),1,0,0,0,0);
        }
    }
    private boolean visible(ServerLevel level,Vec3 start,Vec3 end){
        return level.clip(new ClipContext(start,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,host)).getType()==HitResult.Type.MISS;
    }
    private void ironImpact(ServerLevel level,NativeInfectedProfile kind,LivingEntity target){
        boolean slam=kind==NativeInfectedProfile.IRON_SLAM;
        host.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        sound(slam?SoundEvents.IRON_GOLEM_STEP:SoundEvents.IRON_GOLEM_ATTACK,.9F,slam?.62F:1.13F);
        if(!enemy(host,target)||!host.hasLineOfSight(target))return;
        if(slam){
            if(Math.abs(target.getY()-host.getY())>1.8||host.distanceToSqr(target)>16)return;
            level.sendParticles(ParticleTypes.CLOUD,host.getX(),host.getY()+.18,host.getZ(),7,1.5,.1,1.5,.01);
        }else if(!host.isWithinMeleeAttackRange(target))return;
        if(!host.doHurtTarget(target))return;
        var h=horizontal(target);double force=slam?.77:.31;
        target.push(h.x*force,slam?.21:.46,h.z*force);
        target.hurtMarked=true;
        if(slam)wave(level,target,host.position(),4,false);
    }
    // Only additional combatants already attacking this host can be caught.
    // The primary target has already resolved a normal hit, including shielding.
    private void wave(ServerLevel level,LivingEntity primary,Vec3 center,double radius,boolean sonic){
        if(!host.isAlive())return;
        Vec3 from=center.add(0,.65,0);
        int remaining=3;
        var zone=new AABB(center,center).inflate(radius,1.8,radius);
        for(Mob other:level.getEntitiesOfClass(Mob.class,zone,m->m!=primary&&m.getTarget()==host&&!InfectedAirContact.intercepts(host,m)&&enemy(host,m))){
            if(other.position().distanceToSqr(center)>radius*radius||!host.hasLineOfSight(other)
                    ||!visible(level,from,other.getBoundingBox().getCenter()))continue;
            if(!other.hurt(sonic?host.damageSources().sonicBoom(host):host.damageSources().mobAttack(host),damage(.52F)))continue;
            Vec3 d=other.position().subtract(center).multiply(1,0,1).normalize();
            other.push(d.x*.56,.19,d.z*.56);other.hurtMarked=true;
            if(--remaining==0||!host.isAlive())break;
        }
    }
    private void launchTumors(ServerLevel level,NativeInfectedProfile kind,Entity target,int branch){
        boolean dragon=kind==NativeInfectedProfile.DRAGON,heavy=branch==2;
        Vec3 from=origin();
        var h=horizontal(target);
        var right=new Vec3(h.z,0,-h.x);
        int shots=heavy?(dragon?1:3):1;
        double speed=heavy?(dragon?.99:1.11):(dragon?1.42:1.58);
        float radius=heavy?(dragon?6F:3.6F):3.35F;
        float amount=damage(heavy?(dragon?1.8F:.91F):(dragon?1.48F:1.22F));
        // Heavy fire commits to the marked point eight ticks before contact.
        // No fireballs, terrain explosions or instantaneous hits in these branches.
        var aim=heavy&&lockedPoint!=null?lockedPoint.add(0,windupAircraft==null?.19:0,0):
                target.getBoundingBox().getCenter().add(limit(target.getDeltaMovement().scale(4),1.8));
        for(int i=0;i<shots;i++){
            int lane=i-shots/2;
            Vec3 muzzle=from.add(right.scale(lane*.51)).add(aim.subtract(from).normalize().scale(.65));
            if(!visible(level,from,muzzle))continue;
            Vec3 shot=aim.add(right.scale(lane*2.53)).subtract(muzzle);
            double flight=Math.min(68,shot.length()/speed);
            var tumor=new InfectedTumor(level,host);tumor.configure(amount,radius);
            tumor.setPos(muzzle);
            tumor.shoot(shot.x,shot.y+.0015*flight*flight,shot.z,(float)speed,0);
            level.addFreshEntity(tumor);
        }
        sound(dragon?SoundEvents.ENDER_DRAGON_SHOOT:SoundEvents.WITHER_SHOOT,1,heavy?.68F:1.18F);
    }
    private void snow(ServerLevel level,LivingEntity target,int branch){
        // Preserve the vanilla snowball's physical trajectory, interception and
        // damage rules. Only a direct hit with the heavy strain carries a chill.
        var ball=new Snowball(level,host){
            @Override protected boolean canHitEntity(Entity e){
                return super.canHitEntity(e)&&(!(e instanceof LivingEntity l)||getOwner()!=host||enemy(host,l));
            }
            @Override protected void onHitEntity(EntityHitResult hit){
                if(getOwner()==null)return;
                if(getOwner()!=host||!(hit.getEntity() instanceof LivingEntity victim)){
                    super.onHitEntity(hit);return;
                }
                if(!host.isAlive()||!enemy(host,victim))return;
                boolean guarded=victim.isBlocking()||victim instanceof Player p&&com.codex.blacklight.power.UtilityPowerSystem.shieldReady(p);
                super.onHitEntity(hit);
                if(branch==2&&!guarded&&getOwner()==host&&host.isAlive()&&enemy(host,victim))
                    victim.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN,28,0),host);
            }
        };
        Vec3 start=origin(),point=target.getBoundingBox().getCenter();
        if(branch==1)point=point.add(limit(target.getDeltaMovement().scale(3),1.25));
        Vec3 aim=point.subtract(start);
        float speed=branch==1?1.72F:branch==2?1.17F:1.32F;
        double flight=aim.length()/speed;
        ball.setPos(start);
        ball.shoot(aim.x,aim.y+.015*flight*flight,aim.z,speed,branch==0?1F:0F);
        level.addFreshEntity(ball);
        sound(SoundEvents.SNOW_GOLEM_SHOOT,.74F,branch==2?.77F:1.15F);
    }
    private void spawnFang(ServerLevel level,Vec3 at,int delay){
        for(int y=2;y>=-4;y--){var pos=BlockPos.containing(at).offset(0,y,0);if(!level.hasChunkAt(pos))return;
            var below=pos.below();if(level.getBlockState(below).isFaceSturdy(level,below,Direction.UP)&&level.getBlockState(pos).getCollisionShape(level,pos).isEmpty()){
                level.addFreshEntity(new EvokerFangs(level,at.x,pos.getY(),at.z,host.getYRot()*Mth.DEG_TO_RAD,delay,host));break;
            }
        }
    }
    private void sound(SoundEvent sound,float volume,float pitch){host.level().playSound(null,host.blockPosition(),sound,SoundSource.HOSTILE,volume,pitch);}
}
