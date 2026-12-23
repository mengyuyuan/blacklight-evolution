package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.entity.VehicleHullPart;
import com.codex.blacklight.firearms.FirearmsCombat;
import com.codex.blacklight.firearms.WeaponDefinition;
import java.util.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.AttackEntityEvent;

/** Mechanical candidates stay outside infection, consume and LivingEntity target identities. */
public final class VehicleDamageBridge {
    public record MechanicalHit(MilitaryVehicle vehicle,Vec3 point,double distance){}
    private VehicleDamageBridge(){}
    private static final ThreadLocal<AttackEntityEvent> ATTACK_EVENT=new ThreadLocal<>();
    public static boolean ownsAttackEvent(AttackEntityEvent event) {
        return event != null && ATTACK_EVENT.get() == event
                && (vehicle(event.getTarget()) != null || com.codex.blacklight.combat.ExplicitTarget.mechanical(event.getTarget()));
    }
    public static boolean allowWeaponEvent(ServerPlayer player, Entity target) {
        var event = new AttackEntityEvent(player, target);
        var previous = ATTACK_EVENT.get();
        ATTACK_EVENT.set(event);
        try {
            MinecraftForge.EVENT_BUS.post(event);
            return !event.isCanceled();
        } finally {
            if (previous == null) ATTACK_EVENT.remove(); else ATTACK_EVENT.set(previous);
        }
    }
    public static float meleeMultiplier(MilitaryVehicle target) {
        return switch(target.definition().armor()){case LIGHT->1F;case ARMORED->.75F;case HEAVY->.5F;};
    }
    public static MilitaryVehicle vehicle(Entity entity){return entity instanceof MilitaryVehicle v?v:entity instanceof VehicleHullPart part?part.getParent():null;}
    private static VehicleDefinition.Vec3 point(Vec3 p){return new VehicleDefinition.Vec3(p.x,p.y,p.z);}
    public static boolean valid(LivingEntity actor,ServerLevel level){return actor!=null&&actor.isAlive()&&!actor.isRemoved()&&actor.level()==level;}
    public static boolean loaded(ServerLevel level,Vec3 from,Vec3 to){return VehicleKinematics.loaded(level,new AABB(from,to).inflate(.001));}
    public static MechanicalHit nearest(ServerLevel level,Entity except,MilitaryVehicle ignored,Vec3 from,Vec3 to){
        double distance=from.distanceTo(to);if(distance<1e-6)return null;
        Vec3 direction=to.subtract(from).scale(1/distance);var seen=new HashSet<UUID>();MechanicalHit nearest=null;
        for(Entity entity:level.getEntities(except,new AABB(from,to).inflate(.3),entity->vehicle(entity)!=null)){
            var v=vehicle(entity);if(v==ignored||v.isRemoved()||v.health()<=0||!seen.add(v.getUUID()))continue;
            var hit=VehicleHullShape.from(v.definition(),v.turretYaw(),v.gunPitch()).raycast(point(v.position()),v.getYRot(),point(from),point(direction),distance);
            if(hit.isPresent()&&(nearest==null||hit.getAsDouble()<nearest.distance))nearest=new MechanicalHit(v,from.add(direction.scale(hit.getAsDouble())),hit.getAsDouble());
        }
        return nearest;
    }
    public static boolean militaryEnemy(MilitarySoldier soldier,LivingEntity target){
        return soldier.validTarget(target)&&(com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(target)
                ||soldier.getTarget()==target
                ||soldier.getVehicle() instanceof com.codex.blacklight.entity.BlackwatchHelicopter origin
                    &&origin.combat().designatesTargetFor(soldier,target));
    }
    public static boolean protectedHull(LivingEntity actor,MilitaryVehicle target){
        boolean legitimateCrew=false;
        for(Entity passenger:target.getPassengers())if(passenger instanceof LivingEntity living){
            if(FirearmsCombat.protectedTarget(actor,living))return true;
            if(actor instanceof Player player&&living instanceof Player other&&(!player.canHarmPlayer(other)
                    ||target.level() instanceof ServerLevel level&&!level.getServer().isPvpAllowed()))return true;
            if(actor instanceof MilitarySoldier soldier&&militaryEnemy(soldier,living))legitimateCrew=true;
        }
        // A troop does not acquire an empty or allied native chassis as a new proactive enemy.
        return actor instanceof MilitarySoldier&&!legitimateCrew;
    }
    public static boolean aircraftPermitted(LivingEntity actor,com.codex.blacklight.entity.BlackwatchHelicopter target){
        if(!(target.level() instanceof ServerLevel level)||!valid(actor,level)||target.isRemoved()||target.health()<=0||protectedAircraft(actor,target))return false;
        if(actor instanceof ServerPlayer player){
            if(player.isSpectator()||!level.mayInteract(player,target.blockPosition()))return false;
            var event=new AttackEntityEvent(player,target);var previous=ATTACK_EVENT.get();ATTACK_EVENT.set(event);
            try{MinecraftForge.EVENT_BUS.post(event);}finally{if(previous==null)ATTACK_EVENT.remove();else ATTACK_EVENT.set(previous);}
            if(event.isCanceled())return false;
        }
        return true;
    }
    /** Aircraft share the occupant allegiance/PvP boundary of ground hulls.
     * A saved player-owner UUID alone is not a live enemy crew. */
    public static boolean protectedAircraft(LivingEntity actor,com.codex.blacklight.entity.BlackwatchHelicopter target){
        boolean legitimateCrew=false;
        for(Entity passenger:target.getIndirectPassengers())if(passenger instanceof LivingEntity living){
            if(FirearmsCombat.protectedTarget(actor,living))return true;
            if(actor instanceof Player player&&living instanceof Player other&&(!player.canHarmPlayer(other)
                    ||target.level() instanceof ServerLevel level&&!level.getServer().isPvpAllowed()))return true;
            if(actor instanceof MilitarySoldier soldier&&militaryEnemy(soldier,living))legitimateCrew=true;
        }
        return actor instanceof MilitarySoldier&&!legitimateCrew;
    }
    private static boolean permitted(LivingEntity actor,MilitaryVehicle target,float damage){
        if(!(target.level() instanceof ServerLevel level)||!valid(actor,level)||target.isRemoved()||!Float.isFinite(damage)||damage<=0||protectedHull(actor,target))return false;
        if(actor instanceof ServerPlayer player){
            if(player.isSpectator()||!level.mayInteract(player,target.blockPosition()))return false;
            var event=new AttackEntityEvent(player,target);var previous=ATTACK_EVENT.get();ATTACK_EVENT.set(event);
            try{MinecraftForge.EVENT_BUS.post(event);}finally{if(previous==null)ATTACK_EVENT.remove();else ATTACK_EVENT.set(previous);}
            if(event.isCanceled())return false;
        }
        return true;
    }
    /** Heavy contact has its own explicit gameplay armor balance, never a fabricated firearm identity. */
    public static boolean hurtPhysical(LivingEntity actor,MilitaryVehicle target,float damage,Entity projectile){
        return hurtPhysical(actor,target,damage,projectile,null);
    }
    public static boolean hurtPhysical(LivingEntity actor,MilitaryVehicle target,float damage,Entity projectile,Vec3 contact){
        if(projectile!=null&&(projectile.isRemoved()||projectile.level()!=target.level()))return false;
        if(!permitted(actor,target,damage))return false;
        float coefficient=meleeMultiplier(target);
        var source=projectile!=null?actor.damageSources().thrown(projectile,actor)
                :actor instanceof Player player?actor.damageSources().playerAttack(player):actor.damageSources().mobAttack(actor);
        return target.hurtAt(source,damage*coefficient*prototypeScale(actor),contact,incoming(actor,projectile,contact),VehicleFeedbackMotion.Impact.HEAVY);
    }
    /** Same player event/occupant policy and health-unit scale as mechanical
     * melee. Aircraft have no invented native firearm/armor profile here. */
    public static boolean hurtPhysicalAircraft(ServerPlayer actor,com.codex.blacklight.entity.BlackwatchHelicopter target,float damage,java.util.function.BooleanSupplier current){
        return hurtPhysicalAircraft(actor,target,damage,null,current);
    }
    public static boolean hurtPhysicalAircraft(ServerPlayer actor,com.codex.blacklight.entity.BlackwatchHelicopter target,float damage,Entity projectile,java.util.function.BooleanSupplier current){
        return hurtPhysicalAircraft(actor,target,damage,projectile,null,current);
    }
    public static boolean hurtPhysicalAircraft(ServerPlayer actor,com.codex.blacklight.entity.BlackwatchHelicopter target,float damage,Entity projectile,Vec3 point,java.util.function.BooleanSupplier current){
        return hurtAircraft(actor,target,damage*prototypeScale(actor),projectile,point,current);
    }
    public static boolean hurtSpecialAircraft(ServerPlayer actor,com.codex.blacklight.entity.BlackwatchHelicopter target,float damage,java.util.function.BooleanSupplier current){
        return hurtSpecialAircraft(actor,target,damage,null,current);
    }
    public static boolean hurtSpecialAircraft(ServerPlayer actor,com.codex.blacklight.entity.BlackwatchHelicopter target,float damage,Vec3 point,java.util.function.BooleanSupplier current){
        return hurtAircraft(actor,target,damage,null,point,current);
    }
    private static boolean hurtAircraft(ServerPlayer actor,com.codex.blacklight.entity.BlackwatchHelicopter target,float damage,Entity projectile,Vec3 point,java.util.function.BooleanSupplier current){
        if(!(target.level() instanceof ServerLevel level)||!valid(actor,level)||actor.isSpectator()||target.isRemoved()||target.health()<=0
                ||!Float.isFinite(damage)||damage<=0||protectedAircraft(actor,target)||!level.mayInteract(actor,target.blockPosition())||!current.getAsBoolean())return false;
        var actorAt=actor.position();var targetAt=target.position();float targetYaw=target.getYRot(),targetBank=target.bank();
        var event=new AttackEntityEvent(actor,target);var previous=ATTACK_EVENT.get();ATTACK_EVENT.set(event);
        try{MinecraftForge.EVENT_BUS.post(event);}finally{if(previous==null)ATTACK_EVENT.remove();else ATTACK_EVENT.set(previous);}
        if(event.isCanceled()||!current.getAsBoolean()||!valid(actor,level)||target.isRemoved()||target.health()<=0||protectedAircraft(actor,target)
                ||!actorAt.equals(actor.position())||!targetAt.equals(target.position())||targetYaw!=target.getYRot()||targetBank!=target.bank())return false;
        var source=projectile==null?actor.damageSources().playerAttack(actor):actor.damageSources().thrown(projectile,actor);
        return target.hurtAt(source,damage,point);
    }
    /** Living targets receive prototype melee in CombatScale units; hulls use the same scale so a claw is not five times weaker on steel. */
    public static float prototypeScale(LivingEntity actor){
        return actor instanceof Player p&&com.codex.blacklight.power.PrototypeMetabolism.active(p)?com.codex.blacklight.power.CombatScale.UNITS:1F;
    }
    /** Devastators use their already-resolved true damage, with identical protection checks. */
    public static boolean hurtSpecial(ServerPlayer actor,MilitaryVehicle target,float damage){
        return hurtSpecial(actor,target,damage,null);
    }
    public static boolean hurtSpecial(ServerPlayer actor,MilitaryVehicle target,float damage,Vec3 point){
        return permitted(actor,target,damage)&&target.hurtAt(actor.damageSources().playerAttack(actor),damage,point,incoming(actor,null,point),VehicleFeedbackMotion.Impact.HEAVY);
    }
    public static boolean hurt(LivingEntity actor,MilitaryVehicle target,WeaponDefinition definition,float damage,Entity projectile){
        return hurt(actor,target,definition,damage,projectile,null);
    }
    private static Vec3 incoming(LivingEntity actor,Entity projectile,Vec3 contact){
        return projectile!=null&&projectile.getDeltaMovement().lengthSqr()>1e-8?projectile.getDeltaMovement():contact==null||actor==null?null:contact.subtract(actor.getEyePosition());
    }
    public static boolean hurt(LivingEntity actor,MilitaryVehicle target,WeaponDefinition definition,float damage,Entity projectile,Vec3 contact){
        return hurt(actor,target,definition,damage,projectile,contact,incoming(actor,projectile,contact));
    }
    public static boolean hurt(LivingEntity actor,MilitaryVehicle target,WeaponDefinition definition,float damage,Entity projectile,Vec3 contact,Vec3 direction){
        if(!permitted(actor,target,damage))return false;
        VehicleWeaponDefinition specific=VehicleWeaponDefinition.ALL.stream().filter(value->value.weapon().id().equals(definition.id())).findFirst().orElse(null);
        float amount;
        if(specific!=null)amount=specific.mechanicalDamage(damage,target.definition().armor());
        else {
            boolean bullet=definition.kind()==WeaponDefinition.Kind.BULLET;var armor=target.definition().armor();
            amount=damage*(armor==VehicleDefinition.Armor.LIGHT?1:bullet?(armor==VehicleDefinition.Armor.ARMORED?.25F:.10F):(armor==VehicleDefinition.Armor.ARMORED?.75F:.50F));
        }
        return target.hurtAt(actor.damageSources().mobProjectile(projectile==null?actor:projectile,actor),amount,contact,direction,
                definition.kind()==WeaponDefinition.Kind.BULLET?VehicleFeedbackMotion.Impact.BULLET:VehicleFeedbackMotion.Impact.EXPLOSIVE);
    }
    public static int blast(ServerLevel level,LivingEntity actor,WeaponDefinition definition,Vec3 center,Entity projectile,Entity direct){
        if(!valid(actor,level)||definition.radius()<=0)return 0;
        double radius=Math.min(6,definition.radius());var seen=new HashSet<UUID>();int hits=0;
        for(Entity entity:level.getEntities(projectile,new AABB(center,center).inflate(radius),entity->vehicle(entity)!=null)){
            var target=vehicle(entity);if(target==direct||target.isRemoved()||!seen.add(target.getUUID()))continue;
            var closest=VehicleHullShape.from(target.definition(),target.turretYaw(),target.gunPitch()).closestPoint(point(target.position()),target.getYRot(),point(center));
            var surface=new Vec3(closest.x(),closest.y(),closest.z());
            double distance=center.distanceTo(surface);if(distance>radius||!loaded(level,center,surface))continue;
            var wall=level.clip(new ClipContext(center,surface,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,projectile));
            if(wall.getType()!=HitResult.Type.MISS)continue;
            if(hurt(actor,target,definition,definition.damage()*com.codex.blacklight.firearms.OrdnanceTuning.falloff(definition,distance),projectile,surface,surface.subtract(center)))hits++;
            if(seen.size()>=64)break;
        }
        for(var craft:level.getEntitiesOfClass(com.codex.blacklight.entity.BlackwatchHelicopter.class,new AABB(center,center).inflate(radius),c->c!=direct&&c.health()>0)){
            if(!aircraftPermitted(actor,craft))continue;
            Vec3 surface=com.codex.blacklight.military.aircraft.HelicopterSkinContact.closestPoint(craft,center);
            double distance=surface.distanceTo(center);if(distance>radius||!loaded(level,center,surface))continue;
            if(level.clip(new ClipContext(center,surface,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,projectile)).getType()!=HitResult.Type.MISS)continue;
            if(craft.hurtAt(actor.damageSources().explosion(projectile,actor),definition.damage()*com.codex.blacklight.firearms.OrdnanceTuning.falloff(definition,distance),surface))hits++;
        }
        return hits;
    }
    /** Adds a nearer real mechanical hull to the existing ordinary bullet path without replacing living-target policy. */
    public static boolean interceptOrdinaryBullet(LivingEntity actor,WeaponDefinition definition,Vec3 direction,float scale){
        if(definition.kind()!=WeaponDefinition.Kind.BULLET||!(actor.level() instanceof ServerLevel level)||!valid(actor,level)
                ||!Double.isFinite(direction.lengthSqr())||direction.lengthSqr()<1e-8||!Float.isFinite(scale)||scale<=0)return false;
        Vec3 from=actor.getEyePosition().add(0,-.18,0),to=com.codex.blacklight.military.aircraft.HelicopterShotPath.loadedEnd(level,from,from.add(direction.normalize().scale(definition.range())));
        var ignored=vehicle(actor.getVehicle());var hit=nearest(level,actor,ignored,from,to);if(hit==null)return false;
        var living=com.codex.blacklight.firearms.FirearmsCombat.firstBulletBody(level,actor,from,hit.point);
        if(living!=null&&living.getLocation().distanceTo(from)<hit.distance-.001)return false;
        if(level.clip(new ClipContext(from,hit.point,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,actor)).getType()!=HitResult.Type.MISS)return false;
        boolean accepted=hurt(actor,hit.vehicle,definition,definition.damage()*scale,null,hit.point,direction);
        int feedback=accepted&&actor.distanceToSqr(hit.point)<=96*96?0:3;
        com.codex.blacklight.firearms.GunplayEffects.shot(actor,definition,com.codex.blacklight.firearms.GunplayEffects.muzzle(actor,direction),hit.point,feedback,direction.normalize().scale(-1));
        return true;
    }
}
