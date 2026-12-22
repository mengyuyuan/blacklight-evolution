package com.codex.blacklight.client.model;

import com.codex.blacklight.client.vehicle.VehicleWreckPhysics;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.phys.Vec3;

/** Centre each independent mesh on its moving mass centre. The visual test clients
 * apply this same transform when checking individual cubes against the ground. */
public final class VehicleWreckPose {
    private VehicleWreckPose() {}
    public static void apply(PoseStack stack,VehicleWreckPhysics body,Vec3 eye,float alpha) {
        var center=body.shape().center;
        var pos=body.position(alpha).subtract(eye);
        stack.translate(pos.x,pos.y,pos.z);
        stack.mulPose(body.orientation(alpha));
        stack.translate(-center.x,-center.y,-center.z);
    }
}
