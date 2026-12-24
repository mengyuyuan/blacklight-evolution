package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.combat.AnimatedHurtBody;
import com.codex.blacklight.combat.CombatTargeting;
import com.codex.blacklight.combat.HydraHurtContact;
import com.codex.blacklight.firearms.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;

/** Server-owned shot boundary. Caller cannot supply a hit, position, ammunition or damage. */
public final class VehicleAttackService {
    private VehicleAttackService(){}
    public static boolean fire(MilitaryVehicle vehicle,LivingEntity actor,String weapon){
        if(vehicle==null||!(vehicle.level() instanceof ServerLevel level)||!VehicleDamageBridge.valid(actor,level)
                ||vehicle.isRemoved()||vehicle.controlLocked()||vehicle.health()<=0||vehicle.weaponOperator()!=actor||actor.getVehicle()!=vehicle
                ||!vehicle.getPassengers().contains(actor)||!MilitaryVehicle.crewOperational(actor)||!vehicle.definition().weapons().containsKey(weapon))return false;
        if(actor instanceof ServerPlayer player&&vehicle.controlLease(player.getUUID())==null)return false;
        VehicleWeaponDefinition specification;
        try{specification=VehicleWeaponDefinition.require(weapon);}catch(IllegalArgumentException invalid){return false;}
        var definition=specification.weapon();var origin=new VehicleDefinition.Vec3(vehicle.getX(),vehicle.getY(),vehicle.getZ());
        var a=vehicle.definition().mountWorld(specification.breech(),origin,vehicle.getYRot(),vehicle.turretYaw(),vehicle.gunPitch());
        var b=vehicle.definition().mountWorld(specification.muzzle(),origin,vehicle.getYRot(),vehicle.turretYaw(),vehicle.gunPitch());
        Vec3 breech=new Vec3(a.x(),a.y(),a.z()),muzzle=new Vec3(b.x(),b.y(),b.z()),direction=muzzle.subtract(breech).normalize();
        if(direction.lengthSqr()<.99||!VehicleDamageBridge.loaded(level,breech,muzzle.add(direction.scale(.15)))
                ||level.clip(new ClipContext(breech,muzzle.add(direction.scale(.15)),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,actor)).getType()!=HitResult.Type.MISS)return false;
        var before=vehicle.inventory().snapshot();
        if(!vehicle.inventory().tryFire(weapon,level.getGameTime()))return false;
        var debited=vehicle.inventory().snapshot();
        if(definition.kind()==WeaponDefinition.Kind.BULLET)hitscan(vehicle,actor,definition,muzzle,direction);
        else{
            var projectile=new VehicleOrdnanceProjectile(level,actor,vehicle,weapon);
            projectile.setPos(muzzle);projectile.shoot(direction.x,direction.y,direction.z,(float)specification.speed(),0);
            if(!level.addFreshEntity(projectile)){vehicle.restoreResourcesIfUnchanged(before,debited);return false;}
            GunplayEffects.shot(actor,vehicle,definition,muzzle,muzzle.add(direction.scale(12)),0,direction.scale(-1));
        }
        vehicle.recordShot(weapon);
        return true;
    }
    private static void hitscan(MilitaryVehicle origin,LivingEntity actor,WeaponDefinition definition,Vec3 start,Vec3 direction){
        var level=(ServerLevel)actor.level();Vec3 end=start;int impact=0;Vec3 normal=direction.scale(-1);
        // The visual ray stops before a missing chunk instead of asking it to generate.
        end=com.codex.blacklight.military.aircraft.HelicopterShotPath.loadedEnd(level,start,start.add(direction.scale(definition.range())));
        var wall=level.clip(new ClipContext(start,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,actor));
        if(wall.getType()!=HitResult.Type.MISS)end=wall.getLocation();
        var mechanical=VehicleDamageBridge.nearest(level,actor,origin,start,end);
        // Shared native picking includes animated proxies and aircraft. Protected
        // bodies stay in the query: permission never lets a bullet pass through them.
        var surface=FirearmsCombat.firstBulletBody(level,actor,origin,start,end,entity->
                entity.getRootVehicle()!=origin
                        &&!(entity.getRootVehicle() instanceof MilitaryVehicle)
                        &&(entity instanceof com.codex.blacklight.entity.BlackwatchHelicopter
                            ||!(entity.getRootVehicle() instanceof com.codex.blacklight.entity.BlackwatchHelicopter)));
        if(wall.getType()==HitResult.Type.BLOCK){
            double wallDistance=start.distanceTo(end);
            if(surface!=null&&start.distanceTo(surface.getLocation())>=wallDistance-1e-6)surface=null;
            if(mechanical!=null&&mechanical.distance()>=wallDistance-1e-6)mechanical=null;
        }
        if(mechanical!=null&&(surface==null||mechanical.distance()<=start.distanceTo(surface.getLocation()))){
            end=mechanical.point();
            boolean accepted=VehicleDamageBridge.hurt(actor,mechanical.vehicle(),definition,definition.damage(),null,end,direction);
            impact=accepted&&actor.distanceToSqr(end)<=96*96?0:3;
        }else if(surface!=null){
            end=surface.getLocation();impact=2;var target=CombatTargeting.resolveTarget(surface.getEntity());
            if (actor instanceof ServerPlayer player && com.codex.blacklight.combat.ExternalHull.matches(surface.getEntity())) {
                impact = 3;
                com.codex.blacklight.combat.ExternalOrdnance.hit(player, surface.getEntity(), origin, start, end, definition.damage(), false);
            } else if(surface.getEntity() instanceof com.codex.blacklight.entity.BlackwatchHelicopter craft){
                impact=3;
                if(!VehicleDamageBridge.protectedAircraft(actor,craft))craft.hurtAt(actor.damageSources().mobProjectile(origin,actor),definition.damage(),end);
            }else if(target!=null&&!FirearmsCombat.protectedTarget(actor,target)&&(!(actor instanceof Player p)||!(target instanceof Player q)||p.canHarmPlayer(q)&&level.getServer().isPvpAllowed()))
                if(!(target instanceof ServerPlayer defender)||!com.codex.blacklight.power.ProjectileDefenseSystem.hitscan(defender,actor,start,end,definition.damage(),4))
                    hurtContact(origin,actor,surface.getEntity(),target,start,end,definition);
        }else if(wall.getType()==HitResult.Type.BLOCK){
            impact=1;normal=Vec3.atLowerCornerOf(wall.getDirection().getNormal());
            com.codex.blacklight.combat.ContactAudio.bulletBlock(actor,definition,wall,direction);
            FirearmBlockDamage.bullet(actor,definition,wall);
        }
        GunplayEffects.shot(actor,origin,definition,start,end,impact,normal);
    }
    private static void hurtContact(MilitaryVehicle origin,LivingEntity actor,net.minecraft.world.entity.Entity first,
                                    LivingEntity target,Vec3 from,Vec3 to,WeaponDefinition gun){
        float damage=gun.damage();
        var source=actor.damageSources().mobProjectile(origin,actor);
        boolean damaged;
        var body=AnimatedHurtBody.of(target);
        if(body!=null){
            // The vehicle muzzle and native narrowed surface are authoritative, not the driver's eye/look ray.
            var contact=HydraHurtContact.ray(body.hurtRegions(0),from,to.add(to.subtract(from).normalize().scale(.0001)),
                    com.codex.blacklight.infection.InfectedAttackStyle.PIERCE);
            damaged=contact!=null&&body.hurtAt(source,damage,contact);
        }else damaged=AutomaticFire.hit(first,source,gun,damage);
        if(damaged)com.codex.blacklight.combat.ContactAudio.bulletBody(actor,gun,target,to);
    }
}
