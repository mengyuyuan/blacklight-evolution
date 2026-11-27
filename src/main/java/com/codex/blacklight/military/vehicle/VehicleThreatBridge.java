package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.firearms.FirearmsCombat;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import java.util.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;

/** The existing soldier/ally/disguise rules remain authoritative; CLEAR never adds civilian targets. */
public final class VehicleThreatBridge {
    private static MilitarySoldier actor(MilitaryVehicle vehicle){
        return vehicle.weaponOperator() instanceof MilitarySoldier soldier&&soldier.faction()==vehicle.faction()&&MilitaryVehicle.crewOperational(soldier)?soldier:null;
    }
    public static boolean legalTarget(MilitaryVehicle vehicle,LivingEntity target){
        var actor=actor(vehicle);
        return actor!=null&&!vehicle.controlLocked()&&vehicle.playerOwner()==null&&vehicle.getPassengers().stream().noneMatch(Player.class::isInstance)
                &&target!=null&&vehicle.fieldEquipment().accepts(target)&&target.getVehicle()!=vehicle&&BlacklightInfectionSystem.isInfected(target)&&actor.validTarget(target)
                &&!FirearmsCombat.protectedTarget(actor,target)&&vehicle.distanceToSqr(target)<=32*32
                &&VehicleKinematics.loaded(vehicle.level(),new AABB(actor.getEyePosition(),target.getBoundingBox().getCenter()).inflate(.1))
                &&actor.hasLineOfSight(target);
    }
    public static Optional<LivingEntity> find(MilitaryVehicle vehicle){
        if(!(vehicle.level() instanceof ServerLevel level)||actor(vehicle)==null)return Optional.empty();
        var candidates=level.getEntitiesOfClass(LivingEntity.class,vehicle.getBoundingBox().inflate(32),target->legalTarget(vehicle,target));
        if(candidates.isEmpty())return Optional.empty();
        boolean watch=vehicle.faction()==com.codex.blacklight.military.MilitaryFaction.BLACKWATCH;
        var scores=new HashMap<UUID,Double>(candidates.size());
        for(var target:candidates){
            boolean recon=com.codex.blacklight.military.ReconFireNet.isMarked(level,target.getUUID(),watch);
            boolean juggernaut=target instanceof com.codex.blacklight.entity.EncounterMob em
                    &&em.kind()==com.codex.blacklight.entity.EncounterKind.JUGGERNAUT;
            boolean brute=target instanceof com.codex.blacklight.entity.BlacklightMutant bm
                    &&bm.kind()==com.codex.blacklight.entity.BlacklightMutant.Kind.BRUTE;
            boolean spitterOrSpine=(target instanceof com.codex.blacklight.entity.BlacklightMutant bm2
                    &&bm2.kind()==com.codex.blacklight.entity.BlacklightMutant.Kind.SPITTER)
                    ||target instanceof com.codex.blacklight.entity.SpineBeast;
            boolean commandNode=target instanceof com.codex.blacklight.entity.ChoirMind
                    ||target instanceof com.codex.blacklight.entity.RelayHost;
            int cluster=1;
            for(var other:candidates){
                if(other!=target&&other.distanceToSqr(target)<=9.0&&++cluster>=8)break;
            }
            scores.put(target.getUUID(),com.codex.blacklight.city.EmbodiedTactics.armorTargetScore(
                    recon,juggernaut,brute,spitterOrSpine,commandNode,cluster,vehicle.distanceToSqr(target)));
        }
        return candidates.stream()
                .sorted(Comparator.comparingDouble((LivingEntity target)->scores.getOrDefault(target.getUUID(),0.0)).reversed()
                        .thenComparingDouble(vehicle::distanceToSqr)
                        .thenComparing(LivingEntity::getUUID))
                .filter(t->selectable(vehicle,t)).findFirst();
    }
    static boolean selectable(MilitaryVehicle vehicle,LivingEntity target){
        return vehicle.fieldEquipment()!=FieldEquipment.HOWITZER||clearSplash(vehicle,target,VehicleWeaponDefinition.require("tank_he").weapon().radius());
    }
    private static boolean clearSplash(MilitaryVehicle vehicle,LivingEntity target,float radius){
        return vehicle.distanceToSqr(target)>=100&&vehicle.level().getEntitiesOfClass(LivingEntity.class,target.getBoundingBox().inflate(radius+2),
                other->other!=target&&!legalTarget(vehicle,other)).isEmpty();
    }
    public static boolean engage(MilitaryVehicle vehicle,LivingEntity target){
        if(!legalTarget(vehicle,target))return false;var actor=actor(vehicle);
        boolean armored=target.getVehicle() instanceof MilitaryVehicle;
        boolean largeOrGroup=target.getBbWidth()>1.4F||target.getBbHeight()>3
                ||vehicle.level().getEntitiesOfClass(LivingEntity.class,target.getBoundingBox().inflate(3),other->other!=target&&legalTarget(vehicle,other)).size()>=2;
        var weapons=new ArrayList<>(vehicle.definition().weapons().keySet());
        weapons.sort(Comparator.comparingInt((String id)->VehicleFireControl.priority(VehicleWeaponDefinition.require(id),armored,largeOrGroup)).thenComparing(Comparator.naturalOrder()));
        for(var id:weapons){
            if(!vehicle.fieldEquipment().supports(id))continue;
            var spec=VehicleWeaponDefinition.require(id);var weapon=spec.weapon();if(vehicle.inventory().ammunition(weapon.ammoId())==0)continue;
            if(vehicle.level().getGameTime()<vehicle.inventory().cooldownUntil(id))continue;
            // Select one safe weapon before rotating. Never turn the turret several times per tick.
            var end=target.getBoundingBox().getCenter();
            if(weapon.radius()>0&&!clearSplash(vehicle,target,weapon.radius()))continue;
            if(!vehicle.aimAiWeapon(actor,target,id))return false;
            var origin=new VehicleDefinition.Vec3(vehicle.getX(),vehicle.getY(),vehicle.getZ());var mount=vehicle.definition().mountWorld(spec.muzzle(),origin,vehicle.getYRot(),vehicle.turretYaw(),vehicle.gunPitch());
            var muzzle=new Vec3(mount.x(),mount.y(),mount.z());
            if(!VehicleKinematics.loaded(vehicle.level(),new AABB(muzzle,end).inflate(1))||vehicle.level().clip(new ClipContext(muzzle,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,actor)).getType()!=HitResult.Type.MISS)return false;
            var hull=VehicleDamageBridge.nearest((ServerLevel)vehicle.level(),actor,vehicle,muzzle,end);
            if(hull!=null&&(hull.vehicle()!=target.getVehicle()||VehicleDamageBridge.protectedHull(actor,hull.vehicle())))return false;
            var hit=net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(vehicle.level(),actor,muzzle,end,new AABB(muzzle,end).inflate(.4),entity->entity instanceof LivingEntity&&entity!=actor&&entity.getVehicle()!=vehicle);
            if(hit!=null&&hit.getEntity()!=target)return false;
            return VehicleAttackService.fire(vehicle,actor,id);
        }
        return false;
    }
    private VehicleThreatBridge(){}
}
