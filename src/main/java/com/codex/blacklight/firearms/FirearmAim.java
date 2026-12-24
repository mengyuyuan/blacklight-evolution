package com.codex.blacklight.firearms;

import com.codex.blacklight.combat.CombatTargeting;
import com.codex.blacklight.combat.TargetSelection;
import com.codex.blacklight.military.aircraft.HelicopterShotPath;
import com.codex.blacklight.military.vehicle.VehicleDamageBridge;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** The reticle selects a point. A separate physical ray or projectile leaves the muzzle. */
public final class FirearmAim {
    private FirearmAim(){}
    private static final double LOCK_COS = Math.cos(Math.toRadians(35));

    public static Vec3 view(ServerPlayer player) {
        if (!com.codex.blacklight.power.PrototypeMetabolism.active(player)) return player.getLookAngle().normalize();
        return Vec3.directionFromRotation(player.getXRot(),
                com.codex.blacklight.movement.TraversalSteering.cameraYaw(player)).normalize();
    }

    /** Free look wins once the marked actor is outside the forward sight. */
    public static boolean insideLockCone(Vec3 view, Vec3 offset) {
        double dot=view.dot(offset);
        double norm=view.lengthSqr()*offset.lengthSqr();
        return Double.isFinite(norm) && norm>1e-8 && dot>0 && dot*dot>=LOCK_COS*LOCK_COS*norm;
    }

    static boolean mayGuide(ServerPlayer player,Vec3 view,Vec3 start,Vec3 point) {
        return insideLockCone(view,point.subtract(player.getEyePosition()))
                && start.distanceToSqr(point)>1e-8 && CombatTargeting.clearRay(player,start,point);
    }
    /** Ephemeral result passed directly from the player's trigger to this projectile. */
    record Shot(Vec3 direction,Vec3 origin,TargetSelection lock,Vec3 aim) {}

    public static Vec3 direction(ServerPlayer player,WeaponDefinition weapon){
        return resolve(player,weapon).direction();
    }

    static Shot resolve(ServerPlayer player,WeaponDefinition weapon){
        Vec3 eye=player.getEyePosition(),start=eye.add(0,-.18,0);
        Vec3 look=view(player);
        var selection=CombatTargeting.lockedSelection(player);
        Vec3 point=selection==null?null:selection.visibleAimPoint(player,weapon.range());
        if(point!=null){
            // A shot placed on an ordinary target keeps its reticle height. Multi-part
            // locks and guided ordnance still use the selected joint and ballistic lead.
            boolean placed=weapon.kind()==WeaponDefinition.Kind.BULLET && !selection.regional()
                    && selection.target() instanceof net.minecraft.world.entity.LivingEntity living
                    && !CombatTargeting.multipart(living)
                    && living.getBoundingBox().clip(eye,eye.add(look.scale(weapon.range()))).isPresent();
            if(!placed && mayGuide(player,look,start,point)){
                Vec3 direction=OrdnanceTuning.launch(start,point,OrdnanceTuning.leadVelocity(selection.target()),weapon.kind());
                return new Shot(direction,start,selection,point);
            }
        }
        var level=player.serverLevel();
        Vec3 end=HelicopterShotPath.loadedEnd(level,eye,eye.add(look.scale(weapon.range())));
        var wall=level.clip(new ClipContext(eye,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player));
        if(wall.getType()!=HitResult.Type.MISS)end=wall.getLocation();
        // Never select a body behind the first wall. Intervening allies still stop the live round.
        var body=FirearmsCombat.firstBulletBody(level,player,eye,end);
        if(body!=null)end=body.getLocation();
        var hull=VehicleDamageBridge.nearest(level,player,VehicleDamageBridge.vehicle(player.getVehicle()),eye,end);
        if(hull!=null)end=hull.point();
        Vec3 direction=eye.distanceToSqr(end)<.0025?look:OrdnanceTuning.launch(start,end,Vec3.ZERO,weapon.kind());
        return new Shot(direction,start,null,null);
    }
}
