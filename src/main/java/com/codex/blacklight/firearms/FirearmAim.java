package com.codex.blacklight.firearms;

import com.codex.blacklight.combat.CombatTargeting;
import com.codex.blacklight.military.aircraft.HelicopterShotPath;
import com.codex.blacklight.military.vehicle.VehicleDamageBridge;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** The reticle selects a point. A separate physical ray or projectile leaves the muzzle. */
public final class FirearmAim {
    private FirearmAim(){}
    public static Vec3 direction(ServerPlayer player,WeaponDefinition weapon){
        Vec3 eye=player.getEyePosition(),start=eye.add(0,-.18,0);
        var selection=CombatTargeting.lockedSelection(player);
        if(selection!=null && selection.target()!=null && selection.visibleWithinRange(player,weapon.range())){
            Vec3 point=selection.point(player);
            if(start.distanceToSqr(point)>1e-8 && CombatTargeting.clearRay(player,start,point)){
                return OrdnanceTuning.launch(start,point,OrdnanceTuning.leadVelocity(selection.target()),weapon.kind());
            }
        }
        var level=player.serverLevel();
        Vec3 look=player.getLookAngle().normalize();
        Vec3 end=HelicopterShotPath.loadedEnd(level,eye,eye.add(look.scale(weapon.range())));
        var wall=level.clip(new ClipContext(eye,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player));
        if(wall.getType()!=HitResult.Type.MISS)end=wall.getLocation();
        // Never select a body behind the first wall. Intervening allies still stop the live round.
        var body=FirearmsCombat.firstBulletBody(level,player,eye,end);
        if(body!=null)end=body.getLocation();
        var hull=VehicleDamageBridge.nearest(level,player,VehicleDamageBridge.vehicle(player.getVehicle()),eye,end);
        if(hull!=null)end=hull.point();
        if(eye.distanceToSqr(end)<.0025)return look;
        return OrdnanceTuning.launch(start,end,Vec3.ZERO,weapon.kind());
    }
}
