package com.codex.blacklight.combat;

import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.military.vehicle.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.*;
import java.util.*;

/** A lock is a selectable entity, not necessarily an absorbable living body. */
public final class ExplicitTarget {
    private ExplicitTarget(){}
    public static boolean enabled(Player p){return p!=null&&p.isAlive()&&!p.isSpectator()
            &&(com.codex.blacklight.power.PrototypeMetabolism.active(p)
            ||com.codex.blacklight.firearms.FirearmsCombat.holdingFirearm(p)||p.getVehicle() instanceof MilitaryVehicle
            ||p.getVehicle() instanceof BlackwatchHelicopter craft&&craft.health()>0&&craft.phase()!=BlackwatchHelicopter.Phase.CRASH);}
    public static boolean mechanical(Entity e){return e instanceof MilitaryVehicle||e instanceof BlackwatchHelicopter||ExternalHull.matches(e);}
    public static Entity resolve(Entity e){
        // Cockpit occupants are not competing lock identities. Grabbing and
        // hijacking retain their own living-body interaction path.
        if(e!=null&&e.getRootVehicle() instanceof BlackwatchHelicopter craft)return craft;
        if(e instanceof BlackwatchHelicopter)return e;
        if (e != null && e.isPassenger() && mechanical(e.getRootVehicle())) return e.getRootVehicle();
        if (ExternalHull.matches(e)) return e;
        var vehicle=VehicleDamageBridge.vehicle(e);return vehicle!=null?vehicle:CombatTargeting.resolveTarget(e);
    }
    public static boolean selectable(Player p,Entity e){
        if(p==null||e==null||p.isPassenger()&&e.getRootVehicle()==p.getRootVehicle())return false;
        if(e instanceof LivingEntity living)return CombatTargeting.selectable(p,living);
        if (ExternalHull.matches(e)) return ExternalHull.selectable(p, e);
        if(e instanceof BlackwatchHelicopter craft)return craft.level()==p.level()&&!craft.isRemoved()&&craft.health()>0&&craft.phase()!=BlackwatchHelicopter.Phase.CRASH
                &&craft!=p.getRootVehicle()&&!craft.isInvisibleTo(p)&&!craft.isInvulnerable()&&!VehicleDamageBridge.protectedAircraft(p,craft);
        return e instanceof MilitaryVehicle v&&v.level()==p.level()&&!v.isRemoved()&&v.health()>0
                &&v!=p.getVehicle()&&!v.isInvisibleTo(p)&&!VehicleDamageBridge.protectedHull(p,v);
    }
    public static Vec3 point(Player p,Entity e){
        if(e instanceof LivingEntity living)return CombatTargeting.lockPoint(p,living);
        if(e instanceof MilitaryVehicle v)return closestPoint(p.getEyePosition(),v);
        if(e instanceof BlackwatchHelicopter craft){var point=com.codex.blacklight.military.aircraft.HelicopterSkinContact.visiblePoint(p,craft,Double.MAX_VALUE);return point!=null?point:com.codex.blacklight.military.aircraft.HelicopterSkinContact.closestPoint(craft,p.getEyePosition());}
        if (ExternalHull.matches(e)) return ExternalHull.closest(e, p.getEyePosition());
        return e.getBoundingBox().getCenter();
    }
    static Set<Entity> hullsIn(Player player,AABB area){
        var result=new LinkedHashSet<Entity>();
        for(Entity part:player.level().getEntities(player,area.inflate(4),e->mechanical(e)||VehicleDamageBridge.vehicle(e)!=null)){
            Entity hull=resolve(part);
            if(selectable(player,hull))result.add(hull);
        }
        return result;
    }
    /** Constrain only animation-driven ground travel. A blade can cross a
     * plate, but the player's body stops on this side of it even without a lock. */
    public static Vec3 limitWeaponStep(Player player, Vec3 step) {
        if (!player.onGround() || player.isPassenger() || step.horizontalDistanceSqr() < 1e-10) return step;
        var body = player.getBoundingBox();
        // A rotated plate may deflect the remaining travel sideways.
        double radius = step.horizontalDistance() + .19;
        var sweep = body.inflate(radius, 0, radius);
        var hulls = hullsIn(player, sweep);
        var plates = new ArrayList<HydraContact.Box>();
        for (var hull : hulls) {
            for (var box : hullBoxes(hull)) if (box.bounds.intersects(sweep)) plates.add(box);
        }
        // Vanilla movement clips a wall on entry. It can skip that face if
        // a push left the player slightly inside it before the swing. A long
        // aircraft's root may still be out of range, so check a wall even
        // when the nearby chassis query is empty.
        // Include only shapes already intersecting the body. Ordinary blocks
        // and stairs still use the game's normal movement and step height.
        var interior = body.deflate(1e-5);
        for (var shape : player.level().getBlockCollisions(player, interior)) {
            for (var box : shape.toAabbs()) {
                if (box.intersects(interior)) plates.add(ExternalHull.axisBox(box));
            }
        }
        return plates.isEmpty() ? step : standOff(body, step, plates);
    }

    static Vec3 standOff(AABB body, Vec3 step, List<HydraContact.Box> plates) {
        var center = body.getCenter();
        var half = new Vec3(body.getXsize() * .5 + .18, body.getYsize() * .49, body.getZsize() * .5 + .18);
        var hit = firstPlate(center, step, half, plates);
        if (hit == null) return step;
        // Slide along the struck face, never up a sloped glacis. A second
        // plate can stop that slide at a corner. Leave exits unblocked.
        var advance = step.scale(hit.fraction());
        var normal = hit.normal().multiply(1, 0, 1).normalize();
        var remain = step.subtract(advance);
        var slide = remain.subtract(normal.scale(remain.dot(normal)));
        if (slide.horizontalDistanceSqr() < 1e-10) return advance;
        var next = firstPlate(center.add(advance), slide, half, plates);
        return advance.add(next == null ? slide : slide.scale(next.fraction()));
    }

    private static ProjectileSphereContact.Hit firstPlate(Vec3 from, Vec3 step, Vec3 half,
                                                          List<HydraContact.Box> plates) {
        var to = from.add(step);
        ProjectileSphereContact.Hit best = null;
        for (var plate : plates) {
            var hit = plate.sweepBox(from, to, half);
            if (hit == null || hit.normal().horizontalDistanceSqr() < 1e-8
                    || step.dot(hit.normal()) >= -1e-8) continue;
            if (best == null || hit.fraction() < best.fraction()) best = hit;
        }
        return best;
    }

    static boolean exposed(LivingEntity target) {
        return !target.isPassenger() || !mechanical(target.getRootVehicle());
    }

    static Vec3 hullPoint(Vec3 origin, Entity target) {
        if (target instanceof MilitaryVehicle ground) return closestPoint(origin, ground);
        if (target instanceof BlackwatchHelicopter craft)
            return com.codex.blacklight.military.aircraft.HelicopterSkinContact.closestPoint(craft, origin);
        return ExternalHull.closest(target, origin);
    }

    static List<HydraContact.Box> hullBoxes(Entity hull){
        if(hull instanceof BlackwatchHelicopter craft)return com.codex.blacklight.military.aircraft.HelicopterSkinContact.boxes(craft);
        if (!(hull instanceof MilitaryVehicle vehicle)) return ExternalHull.boxes(hull);
        var shape=VehicleHullShape.from(vehicle.definition(),vehicle.turretYaw(),vehicle.gunPitch());
        var origin=new VehicleDefinition.Vec3(vehicle.getX(),vehicle.getY(),vehicle.getZ());
        var result=new ArrayList<HydraContact.Box>();
        for(var corners:shape.worldCorners(origin,vehicle.getYRot())){
            var low=worldPoint(corners.get(0));
            var right=worldPoint(corners.get(1)).subtract(low);
            var up=worldPoint(corners.get(2)).subtract(low);
            var forward=worldPoint(corners.get(4)).subtract(low);
            var half=new Vec3(right.length()/2,up.length()/2,forward.length()/2);
            result.add(HydraContact.oriented(low.lerp(worldPoint(corners.get(7)),.5),half,right.normalize(),up.normalize(),forward.normalize()));
        }
        return result;
    }
    private static Vec3 worldPoint(VehicleDefinition.Vec3 p){return new Vec3(p.x(),p.y(),p.z());}
    public static Vec3 closestPoint(Vec3 eye,MilitaryVehicle v){
            var at=v.position();
            var hit=VehicleHullShape.from(v.definition(),v.turretYaw(),v.gunPitch()).closestPoint(
                    new VehicleDefinition.Vec3(at.x,at.y,at.z),v.getYRot(),new VehicleDefinition.Vec3(eye.x,eye.y,eye.z));
            return new Vec3(hit.x(),hit.y(),hit.z());
    }
    public static double distanceSquared(Player p,Entity e){
        return e instanceof LivingEntity living?CombatTargeting.distanceSquared(p.getEyePosition(),living):p.getEyePosition().distanceToSqr(point(p,e));
    }
    public static boolean visibleWithinRange(Player p,Entity e,double range){
        if(!selectable(p,e)||range<0)return false;
        if(e instanceof LivingEntity living)return CombatTargeting.visibleWithinRange(p,living,range);
        return visibleHull(p,e,range)!=null;
    }

    /** For an already selectable mechanical target. Return the exact point that passed the ray. */
    static Vec3 visibleHull(Player p,Entity e,double range){
        if(e instanceof BlackwatchHelicopter craft)
            return com.codex.blacklight.military.aircraft.HelicopterSkinContact.visiblePoint(p,craft,range);
        Vec3 from=p.getEyePosition(),hit=point(p,e);
        return from.distanceToSqr(hit)<=range*range+1e-6&&CombatTargeting.clearRay(p,from,hit)?hit:null;
    }
    public static List<Entity> candidates(Player p,double range){
        return candidates(p,range,t->true);
    }
    static List<Entity> candidates(Player p,double range,java.util.function.Predicate<LivingEntity> possible){
        var query=p.getBoundingBox().inflate(range);var result=new LinkedHashSet<Entity>();
        java.util.function.Predicate<LivingEntity> eligible=t->possible.test(t)&&CombatTargeting.selectable(p,t);
        result.addAll(CombatTargeting.candidates(p,query,eligible));
        // High above the world: also search the column below, any depth, for a Bulletdive lock.
        if(!p.onGround()&&p.getY()-p.level().getMinBuildHeight()>range){
            var column=new net.minecraft.world.phys.AABB(p.getX()-range,p.level().getMinBuildHeight(),p.getZ()-range,p.getX()+range,p.getY(),p.getZ()+range);
            result.addAll(CombatTargeting.candidates(p,column,eligible));
        }
        for(var entity:p.level().getEntities(p,query,e->mechanical(e)||VehicleDamageBridge.vehicle(e)!=null)){
            var parent=resolve(entity);
            if(parent!=null)result.add(parent);
        }
        var resolved=new LinkedHashSet<Entity>();
        for(var entity:result){
            var target=resolve(entity);
            if(target==null||resolved.contains(target))continue;
            // Ordinary mobs already passed eligible. Recheck a driver's resolved
            // aircraft or multipart owner under the parent's own protection rules.
            if((target==entity&&target instanceof LivingEntity)||selectable(p,target))resolved.add(target);
        }
        return new ArrayList<>(resolved);
    }
}
