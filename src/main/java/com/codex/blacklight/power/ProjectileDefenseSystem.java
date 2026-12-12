package com.codex.blacklight.power;

import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.*;
import net.minecraft.world.phys.*;
import net.minecraft.world.level.ClipContext;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.*;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;

/** Server-authoritative physical deflection; projectile impact is canceled only after a successful block. */
public final class ProjectileDefenseSystem {
    private static final String AMPLIFY="blacklight_reflected_power", BOUNCES="blacklight_reflections";
    private ProjectileDefenseSystem() {}
    public static long level(Player p){return Math.max(0,ModAttachments.getData(p,ModAttachments.RICOCHET_LEVEL));}
    public static boolean unlocked(Player p){var s=ModAttachments.getData(p,ModAttachments.PLAYER_STATE);return s.isInfected()&&(s.hasUnlocked(PowerForm.ARMOR)||s.hasUnlocked(PowerForm.SHIELD));}
    public static void purchase(ServerPlayer p){
        long level=level(p);int cost=RicochetRules.cost(level);var state=ModAttachments.getData(p,ModAttachments.PLAYER_STATE);
        if(!p.isAlive()||p.isSpectator()||!unlocked(p)||level==Long.MAX_VALUE||state.getEvolutionPoints()<cost)return;
        state.addEvolutionPoints(-cost);ModAttachments.syncData(p,ModAttachments.PLAYER_STATE);
        ModAttachments.setData(p,ModAttachments.RICOCHET_LEVEL,level+1);
        p.displayClientMessage(Component.translatable("message.blacklight.ricochet_upgrade",level+1),true);
        p.level().playSound(null,p.blockPosition(),SoundEvents.SCULK_CATALYST_BLOOM,SoundSource.PLAYERS,.65F,1.05F);
    }
    private static boolean shield(Player p,Vec3 incoming){return UtilityPowerSystem.shieldReady(p)
            &&!ModAttachments.getData(p,ModAttachments.CONSUMING)&&UtilityPowerSystem.shieldFaces(p,incoming.scale(-1));}
    /** Outside the precision window, side and rear catches shed momentum down and across the plate. No targeting or parry bonus. */
    private static Vec3 shed(Vec3 incoming) {
        Vec3 outside=incoming.multiply(-1,0,-1);
        if(outside.lengthSqr()<1e-6)return incoming.scale(-1);
        outside=outside.normalize();
        return new Vec3(outside.x*.28-outside.z*.72,-.82,outside.z*.28+outside.x*.72).normalize();
    }
    private static double estimate(Projectile projectile,double speed){
        if(projectile instanceof ThrownTrident)return 8;
        if(projectile instanceof AbstractArrow arrow)return Math.max(.1,arrow.getBaseDamage()*speed);
        if(projectile instanceof WitherSkull)return 8;
        if(projectile instanceof LargeFireball)return 12;
        if(projectile instanceof AbstractHurtingProjectile)return 6;
        if(projectile instanceof ThrownPotion)return 6;
        if(projectile instanceof Snowball||projectile instanceof ThrownEgg)return .5;
        return 4;
    }
    @SubscribeEvent public static void impact(ProjectileImpactEvent event){
        var projectile=event.getProjectile();
        if(event.isCanceled()||projectile.level().isClientSide||projectile.isRemoved()
                ||!(event.getRayTraceResult() instanceof EntityHitResult hit)||!(hit.getEntity() instanceof ServerPlayer p)
                ||p.isSpectator()||projectile.getOwner()==p||projectile instanceof ThrownEnderpearl
                ||projectile instanceof ThrownExperienceBottle||projectile instanceof FishingHook)return;
        Vec3 velocity=projectile.getDeltaMovement();double speed=velocity.length();
        if(!Double.isFinite(speed)||speed<.01)return;
        Vec3 incoming=velocity.normalize();boolean shield=shield(p,incoming);
        if(!shield&&!UtilityPowerSystem.active(p,PowerForm.ARMOR))return;
        double previous=projectile.getPersistentData().getDouble(AMPLIFY);
        double damage=estimate(projectile,speed)*(Double.isFinite(previous)&&previous>0?previous:1);
        if(!Double.isFinite(damage)||damage<=0)return;
        double power=RicochetRules.power(damage,speed),capacity=RicochetRules.capacity(level(p),shield);
        Vec3 point=p.getBoundingBox().inflate(.05).clip(projectile.position(),projectile.position().add(velocity)).orElse(projectile.position());
        boolean passive=shield&&!UtilityPowerSystem.shieldFront(p,incoming.scale(-1));
        boolean perfectParry=shield&&ShieldGuard.accepts(p,!passive);
        if (projectile.getPersistentData().getInt(BOUNCES)>=8) return;
        if (projectile.getOwner() instanceof Player shooter &&
                !com.codex.blacklight.combat.MultiplayerRules.canPvpDamage(shooter,p)) return;
        if (projectile.getOwner() instanceof LivingEntity shooter && !ShieldGuard.allowReturn(p,shooter)) perfectParry=false;
        passive=passive&&!perfectParry;
        boolean canReflect=perfectParry||(Double.isFinite(power)&&power<=capacity);
        if(shield&&!perfectParry&&RicochetRules.shieldCost(damage,CombatScale.units(p),level(p))>ModAttachments.getData(p,ModAttachments.UTILITY_STATE).shield())canReflect=false;
        Vec3 normal=shield?UtilityPowerSystem.shieldForward(p):point.subtract(p.getBoundingBox().getCenter()).normalize();
        if(normal.lengthSqr()<.1||incoming.dot(normal)>-.08)normal=incoming.scale(-1);
        Vec3 outgoing=incoming.subtract(normal.scale(2*incoming.dot(normal))).normalize();
        if(perfectParry){
            var attacker=projectile.getOwner();
            if(attacker instanceof LivingEntity shooter&&shooter.isAlive()&&shooter!=p)
                outgoing=shooter.getEyePosition().subtract(point).normalize();
            else outgoing=incoming.scale(-1);
            normal=incoming.scale(-1);
        }
        if(passive) {
            normal=incoming.scale(-1);
            outgoing=shed(incoming);
        }
        feedback(p,point,incoming,outgoing,power,capacity,speed,shield,canReflect&&!passive);
        if(!canReflect)return; // Shield durability absorbs the hit; only overflow reaches health. Armor retains resistance.
        if(perfectParry){
            UtilityPowerSystem.completeParry(p,HellerWeaponRules.PARRY_SHIELD_REFUND,incoming.scale(-1),damage*CombatScale.units(p)>=10,true);
            p.level().playSound(null,point.x,point.y,point.z,SoundEvents.SCULK_CATALYST_BLOOM,SoundSource.PLAYERS,.38F,1.82F);
            p.serverLevel().sendParticles(ParticleTypes.CRIMSON_SPORE,point.x,point.y,point.z,12,.2,.2,.2,.08);
            com.codex.blacklight.world.FieldNotes.record(p,Component.translatable("message.blacklight.shield_perfect_parry"));
        }else if(shield)UtilityPowerSystem.spendShield(p,RicochetRules.shieldCost(damage,CombatScale.units(p),level(p)));
        event.setCanceled(true);
        double reflectedSpeed=perfectParry
                ?Math.min(4.5,Math.max(1.4,speed*HellerWeaponRules.PARRY_PROJECTILE_SPEED_MULT))
                :Math.max(.15,Math.min(4,speed*(.72+.18*Math.min(1,capacity/Math.max(1,power)))));
        Vec3 reflected=outgoing.scale(passive?Math.min(1.45,reflectedSpeed*.62):reflectedSpeed);
        // Keep the original trident owner so Loyalty cannot transfer someone else's item.
        if(!(projectile instanceof ThrownTrident))projectile.setOwner(p);
        projectile.setDeltaMovement(reflected);
        projectile.setPos(point.x+normal.x*.2,point.y+normal.y*.2,point.z+normal.z*.2);
        projectile.setYRot((float)Math.toDegrees(Math.atan2(reflected.x,reflected.z)));
        projectile.setXRot((float)Math.toDegrees(Math.atan2(reflected.y,reflected.horizontalDistance())));
        projectile.yRotO=projectile.getYRot();projectile.xRotO=projectile.getXRot();
        projectile.hasImpulse=true;projectile.hurtMarked=true;
        double mult=passive?1:perfectParry?Math.max(RicochetRules.multiplier(level(p)),HellerWeaponRules.PARRY_PROJECTILE_DAMAGE_MULT):RicochetRules.multiplier(level(p));
        projectile.getPersistentData().putDouble(AMPLIFY,mult);
        projectile.getPersistentData().putInt(BOUNCES,projectile.getPersistentData().getInt(BOUNCES)+1);
        if(projectile instanceof AbstractHurtingProjectile fireball){
            fireball.xPower=outgoing.x*.1;fireball.yPower=outgoing.y*.1;fireball.zPower=outgoing.z*.1;
        }
        if(projectile instanceof ShulkerBullet bullet){
            var access=(com.codex.blacklight.mixin.ShulkerReflectionAccess)bullet;
            access.blacklight$clearTarget(null);access.blacklight$clearTargetId(null);
        }
        p.serverLevel().getChunkSource().broadcastAndSend(projectile,new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(projectile));
    }
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.HIGHEST)
    public static void reflectedDamage(LivingHurtEvent event){
        if(event.isCanceled()||!(event.getSource().getDirectEntity() instanceof Projectile projectile))return;
        if(projectile.getPersistentData().getInt(BOUNCES)>0 && projectile.getOwner() instanceof Player defender
                && event.getEntity() instanceof Player target && !com.codex.blacklight.combat.MultiplayerRules.canPvpDamage(defender,target)) {
            event.setCanceled(true);
            return;
        }
        double factor=projectile.getPersistentData().getDouble(AMPLIFY);
        if(Double.isFinite(factor)&&factor>1&&Float.isFinite(event.getAmount())&&event.getAmount()>0)
            event.setAmount((float)Math.min(Float.MAX_VALUE/16D,event.getAmount()*factor));
    }
    /** Blackwatch rifles are hitscan, so their existing ray calls the same defense policy explicitly. */
    public static boolean hitscan(ServerPlayer p,Vec3 origin,Vec3 point,float damage,double speed){
        return hitscan(p,null,origin,point,damage,speed);
    }
    public static boolean hitscan(ServerPlayer p,LivingEntity shooter,Vec3 origin,Vec3 point,float damage,double speed){
        // Rejected contacts must not spend or arm a parry, even via a vehicle or an indirect hit.
        if(shooter instanceof Player other && !com.codex.blacklight.combat.MultiplayerRules.canPvpDamage(other,p))return true;
        if(!Float.isFinite(damage)||damage<=0F||!Double.isFinite(speed)||speed<=0D
                ||origin==null||point==null||!Double.isFinite(origin.x)||!Double.isFinite(origin.y)||!Double.isFinite(origin.z)
                ||!Double.isFinite(point.x)||!Double.isFinite(point.y)||!Double.isFinite(point.z))return false;
        Vec3 delta=point.subtract(origin);
        if(delta.lengthSqr()<1.0E-8D)return false;
        Vec3 incoming=delta.normalize();boolean shield=shield(p,incoming);
        if(!shield&&!UtilityPowerSystem.active(p,PowerForm.ARMOR))return false;
        double power=RicochetRules.power(damage,speed),capacity=RicochetRules.capacity(level(p),shield);
        boolean passive=shield&&!UtilityPowerSystem.shieldFront(p,incoming.scale(-1));
        boolean perfectParry=shield&&ShieldGuard.accepts(p,!passive)&&(shooter==null||ShieldGuard.allowReturn(p,shooter));
        passive=passive&&!perfectParry;
        boolean accepted=perfectParry||(power<=capacity&&(!shield||RicochetRules.shieldCost(damage,CombatScale.units(p),level(p))<=ModAttachments.getData(p,ModAttachments.UTILITY_STATE).shield()));
        Vec3 normal=shield?UtilityPowerSystem.shieldForward(p):incoming.scale(-1);
        Vec3 outgoing=perfectParry?origin.subtract(point).normalize():incoming.subtract(normal.scale(2*incoming.dot(normal))).normalize();
        if(passive)outgoing=shed(incoming);
        feedback(p,point,incoming,outgoing,power,capacity,speed,shield,accepted&&!passive);
        if(!accepted)return false; // Existing shield durability / armor resistance handles the damage.
        if(perfectParry){
            UtilityPowerSystem.completeParry(p,HellerWeaponRules.PARRY_SHIELD_REFUND,incoming.scale(-1),damage*CombatScale.units(p)>=10,true);
            p.level().playSound(null,point.x,point.y,point.z,SoundEvents.SCULK_CATALYST_BLOOM,SoundSource.PLAYERS,.38F,1.82F);
            com.codex.blacklight.world.FieldNotes.record(p,Component.translatable("message.blacklight.shield_perfect_parry"));
        }else if(shield)UtilityPowerSystem.spendShield(p,RicochetRules.shieldCost(damage,CombatScale.units(p),level(p)));
        if(passive)return true;
        Vec3 start=point.add(outgoing.scale(.2)),end=start.add(outgoing.scale(28));
        var wall=p.level().clip(new ClipContext(start,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p));
        if(wall.getType()!=HitResult.Type.MISS)end=wall.getLocation();
        var hit=ProjectileUtil.getEntityHitResult(p.level(),p,start,end,new AABB(start,end).inflate(.2),e->e!=p&&e instanceof LivingEntity living&&e.isPickable()&&ShieldGuard.allowReturn(p,living));
        double mult=passive?1:perfectParry?Math.max(RicochetRules.multiplier(level(p)),HellerWeaponRules.PARRY_PROJECTILE_DAMAGE_MULT):RicochetRules.multiplier(level(p));
        if(hit!=null){end=hit.getEntity().getBoundingBox().clip(start,end).orElse(hit.getLocation());if(!(hit.getEntity() instanceof Player other)||com.codex.blacklight.combat.MultiplayerRules.canPvpDamage(p,other))
            hit.getEntity().hurt(p.damageSources().mobProjectile(p,p),(float)Math.min(Float.MAX_VALUE/16D,damage*mult));}
        for(double d=0;d<start.distanceTo(end);d+=3.5){var q=start.add(outgoing.scale(d));p.serverLevel().sendParticles(ParticleTypes.ELECTRIC_SPARK,q.x,q.y,q.z,1,0,0,0,0);}
        return true;
    }
    private static void feedback(ServerPlayer p,Vec3 point,Vec3 incoming,Vec3 outgoing,double power,double capacity,double speed,boolean shield,boolean reflected){
        float strength=RicochetRules.strength(power,capacity);
        boolean fresh=recordContact(p,point,incoming,strength,shield,!reflected);
        // Successful deflections stand firm. Overloads use the existing reduced-damage knockback only.
        if(fresh){
            com.codex.blacklight.registry.ModWeaponSounds.defense(p,shield?PowerForm.SHIELD:PowerForm.ARMOR,
                    reflected?"deflect":"heavy",point,strength);
            p.serverLevel().sendParticles(reflected?ParticleTypes.CRIT:ParticleTypes.POOF,point.x,point.y,point.z,reflected?8:6,.16,.16,.16,reflected?.22:.08);
            com.codex.blacklight.forge.PacketDistributor.sendToPlayer(p,new com.codex.blacklight.network.PhysicalFeedbackPayload(
                    reflected?com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.SHIELD_PARRY:com.codex.blacklight.network.PhysicalFeedbackPayload.Effect.SHIELD_BRACE,
                    reflected?net.minecraft.util.Mth.clamp(.75F*strength,.55F,1.15F):.95F));
        }
    }
    static boolean recordContact(ServerPlayer p,Vec3 point,Vec3 incoming,float strength,boolean shield,boolean braced) {
        long now=p.level().getGameTime();
        var previous=ModAttachments.getData(p,ModAttachments.DEFENSE_IMPACT);
        long age=now-previous.at();boolean fresh=age<0||age>=3;
        // A harmless follow-up must not interrupt the loaded guard's return stroke.
        if(previous.braced()&&!braced&&age>=0&&age<18)return false;
        // Batch a short volley into its strongest contact. Reflection and damage still run for every projectile.
        boolean redirected=shield&&ShieldGuard.dual(p)&&previous.shield()
                &&incoming.dot(new Vec3(previous.x(),previous.y(),previous.z()))<.5;
        // A genuine second block must replace the contact consumed by a parry,
        // even inside the audio batching interval. Leave the sound budget intact.
        boolean takeover=!fresh&&age>0&&braced&&shield&&previous.shield()
                &&ShieldGuard.dual(p)&&ParryPulse.owns(p,previous.at());
        if(!fresh&&!redirected&&!takeover&&previous.braced()==braced&&strength<=previous.strength()*1.4F)return false;
        ModAttachments.setData(p,ModAttachments.DEFENSE_IMPACT,new DefenseImpact(now,strength,(float)incoming.x,(float)incoming.y,(float)incoming.z,shield,(float)(point.x-p.getX()),(float)(point.y-p.getY()),(float)(point.z-p.getZ()),braced));
        return fresh;
    }

}
