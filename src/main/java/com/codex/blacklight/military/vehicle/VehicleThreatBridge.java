package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.firearms.FirearmsCombat;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.ArtilleryFireSupport;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.military.ReconFireNet;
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

    /** Role-specific combat engagement radius: 64m armor/APC/Humvee, 80m AA Flak, 145m Curved-Arc Howitzer. */
    public static double engagementRange(FieldEquipment equipment){
        if(equipment==FieldEquipment.HOWITZER)return ArtilleryFireSupport.HOWITZER_MAX_RANGE;
        if(equipment==FieldEquipment.AIR_DEFENCE)return 80.0;
        return 64.0;
    }

    public static boolean legalTarget(MilitaryVehicle vehicle,LivingEntity target){
        var actor=actor(vehicle);
        if(actor==null||vehicle.controlLocked()||vehicle.playerOwner()!=null
                ||vehicle.getPassengers().stream().anyMatch(Player.class::isInstance)
                ||target==null||!vehicle.fieldEquipment().accepts(target)||target.getVehicle()==vehicle
                ||!BlacklightInfectionSystem.isInfected(target)||!actor.validTarget(target)
                ||FirearmsCombat.protectedTarget(actor,target))return false;
        double range=engagementRange(vehicle.fieldEquipment());
        double distSq=vehicle.distanceToSqr(target);
        if(distSq>range*range)return false;
        if(vehicle.fieldEquipment()==FieldEquipment.HOWITZER&&distSq>=ArtilleryFireSupport.HOWITZER_MIN_RANGE*ArtilleryFireSupport.HOWITZER_MIN_RANGE){
            // Curved-arc artillery can fire indirectly onto ReconFireNet marks without direct LOS, or onto direct-LOS targets within loaded chunks.
            if(vehicle.level() instanceof ServerLevel sl){
                boolean watch=vehicle.faction()==MilitaryFaction.BLACKWATCH;
                if(ReconFireNet.isMarked(sl,target.getUUID(),watch))return true;
                return VehicleKinematics.loaded(vehicle.level(),new AABB(actor.getEyePosition(),target.getBoundingBox().getCenter()).inflate(.1))
                        &&actor.hasLineOfSight(target);
            }
        }
        return VehicleKinematics.loaded(vehicle.level(),new AABB(actor.getEyePosition(),target.getBoundingBox().getCenter()).inflate(.1))
                &&actor.hasLineOfSight(target);
    }

    public static Optional<LivingEntity> find(MilitaryVehicle vehicle){
        if(!(vehicle.level() instanceof ServerLevel level)||actor(vehicle)==null)return Optional.empty();
        double range=engagementRange(vehicle.fieldEquipment());
        boolean watch=vehicle.faction()==MilitaryFaction.BLACKWATCH;
        if(vehicle.fieldEquipment()==FieldEquipment.HOWITZER){
            // Iterate sorted ReconFireNet marks so a single flying/too-close/civilian-adjacent mark never shadows valid 24-145m artillery targets!
            for(var mark : ReconFireNet.sortedMarksNear(level,vehicle.position(),range,watch)){
                if(level.getEntity(mark.targetId()) instanceof LivingEntity living
                        &&legalTarget(vehicle,living)&&selectable(vehicle,living)){
                    return Optional.of(living);
                }
            }
            // Fallback direct-LOS scan is capped to 64m so unspotted distant mobs never trigger 290x290 scans.
            range=Math.min(range,64.0);
        }
        var candidates=new ArrayList<>(level.getEntitiesOfClass(LivingEntity.class,vehicle.getBoundingBox().inflate(range),target->legalTarget(vehicle,target)));
        if(candidates.isEmpty())return Optional.empty();
        var scores=new HashMap<UUID,Double>(candidates.size());
        for(var target:candidates){
            boolean recon=ReconFireNet.isMarked(level,target.getUUID(),watch);
            boolean juggernaut=target instanceof com.codex.blacklight.entity.EncounterMob em
                    &&em.kind()==com.codex.blacklight.entity.EncounterKind.JUGGERNAUT;
            boolean brute=target instanceof com.codex.blacklight.entity.BlacklightMutant bm
                    &&bm.kind()==com.codex.blacklight.entity.BlacklightMutant.Kind.BRUTE;
            boolean spitterOrSpine=(target instanceof com.codex.blacklight.entity.BlacklightMutant bm2
                    &&bm2.kind()==com.codex.blacklight.entity.BlacklightMutant.Kind.SPITTER)
                    ||target instanceof com.codex.blacklight.entity.SpineBeast;
            boolean commandNode=target instanceof com.codex.blacklight.entity.ChoirMind
                    ||target instanceof com.codex.blacklight.entity.RelayHost
                    ||target instanceof com.codex.blacklight.entity.BlacklightHive;
            int cluster=1;
            for(var other:candidates){
                if(other!=target&&other.distanceToSqr(target)<=16.0&&++cluster>=8)break;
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

    /** Friendly-fire blast safety: vetoes when an allied soldier, civilian, non-infected player, or undercover disguised player is in blast radius. */
    private static boolean clearSplash(MilitaryVehicle vehicle,LivingEntity target,float radius){
        if(vehicle.fieldEquipment()==FieldEquipment.HOWITZER){
            double horiz=Math.hypot(target.getX()-vehicle.getX(),target.getZ()-vehicle.getZ());
            if(horiz<ArtilleryFireSupport.HOWITZER_MIN_RANGE||horiz>ArtilleryFireSupport.HOWITZER_MAX_RANGE)return false;
        }else if(vehicle.distanceToSqr(target)<36.0){
            return false;
        }
        var actor=actor(vehicle);
        return vehicle.level().getEntitiesOfClass(LivingEntity.class,target.getBoundingBox().inflate(radius+1.5),
                other->other!=target&&other.isAlive()
                        &&!(other instanceof com.codex.blacklight.entity.BlacklightHive)
                        &&(!BlacklightInfectionSystem.isInfected(other)
                                ||(other instanceof Player p&&actor!=null&&com.codex.blacklight.disguise.DisguiseSystem.fooled(actor,p)))).isEmpty();
    }

    public static boolean engage(MilitaryVehicle vehicle,LivingEntity target){
        if(!legalTarget(vehicle,target))return false;var actor=actor(vehicle);
        if(!(vehicle.level() instanceof ServerLevel serverLevel))return false;
        // Curved-arc indirect Howitzer / SPG barrage path (24-145m 2D horizontal, arcs over rooftops onto spotted/ReconFireNet targets!)
        double horizDist = Math.hypot(target.getX() - vehicle.getX(), target.getZ() - vehicle.getZ());
        if(vehicle.fieldEquipment()==FieldEquipment.HOWITZER
                && horizDist >= ArtilleryFireSupport.HOWITZER_MIN_RANGE
                && horizDist <= ArtilleryFireSupport.HOWITZER_MAX_RANGE){
            var spec=VehicleWeaponDefinition.require("tank_he");var weapon=spec.weapon();
            if(vehicle.inventory().ammunition(weapon.ammoId())>0
                    &&serverLevel.getGameTime()>=vehicle.inventory().cooldownUntil("tank_he")
                    &&clearSplash(vehicle,target,(float)ArtilleryFireSupport.HOWITZER_RADIUS)){
                if(!vehicle.aimHowitzerToward(target.position()))return false;
                var before=vehicle.inventory().snapshot();
                if(vehicle.inventory().tryFire("tank_he",serverLevel.getGameTime())){
                    var debited=vehicle.inventory().snapshot();
                    if(ArtilleryFireSupport.launchHowitzerShell(serverLevel,vehicle,actor,target.position())){
                        vehicle.recordShot("tank_he");
                        return true;
                    }
                    vehicle.restoreResourcesIfUnchanged(before,debited);
                }
            }
            return false;
        }
        boolean armored=target.getVehicle() instanceof MilitaryVehicle
                ||target instanceof com.codex.blacklight.entity.BlacklightHive
                ||(target instanceof com.codex.blacklight.entity.EncounterMob em&&em.kind().armored());
        boolean largeOrGroup=target.getBbWidth()>1.4F||target.getBbHeight()>3
                ||vehicle.level().getEntitiesOfClass(LivingEntity.class,target.getBoundingBox().inflate(3.5),
                        other->other!=target&&other.isAlive()&&BlacklightInfectionSystem.isInfected(other)).size()>=2;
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
            float ds=VehicleDisplayScale.militaryChassis(vehicle.chassisId());
            var muzzle=vehicle.position().add((mount.x()-vehicle.getX())*ds,(mount.y()-vehicle.getY())*ds,(mount.z()-vehicle.getZ())*ds);
            if(!VehicleKinematics.loaded(vehicle.level(),new AABB(muzzle,end).inflate(1))||vehicle.level().clip(new ClipContext(muzzle,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,actor)).getType()!=HitResult.Type.MISS)return false;
            var hull=VehicleDamageBridge.nearest(serverLevel,actor,vehicle,muzzle,end);
            if(hull!=null&&(hull.vehicle()!=target.getVehicle()||VehicleDamageBridge.protectedHull(actor,hull.vehicle())))return false;
            // Only veto if a FRIENDLY/civilian blocks line of fire; another zombie walking in front of the target is fair game!
            var hit=net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(vehicle.level(),actor,muzzle,end,new AABB(muzzle,end).inflate(.4),
                    entity->entity instanceof LivingEntity living&&entity!=actor&&entity.getVehicle()!=vehicle
                            &&(!BlacklightInfectionSystem.isInfected(living)
                                    ||(living instanceof Player p&&com.codex.blacklight.disguise.DisguiseSystem.fooled(actor,p))));
            if(hit!=null&&hit.getEntity()!=target)return false;
            return VehicleAttackService.fire(vehicle,actor,id);
        }
        return false;
    }
    private VehicleThreatBridge(){}
}
