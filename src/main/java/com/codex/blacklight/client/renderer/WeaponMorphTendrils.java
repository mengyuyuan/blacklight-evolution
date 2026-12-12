package com.codex.blacklight.client.renderer;

import com.codex.blacklight.animation.PlayerMotionController;
import com.codex.blacklight.client.animation.WeaponMorphTiming;
import com.codex.blacklight.client.animation.BiomassSurface;
import com.codex.blacklight.power.PowerForm;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Surface fibres travel with the animated limb, including the bend at the elbow. */
public final class WeaponMorphTendrils {
    private static final Vec3 SIDE = new Vec3(1, 0, 0);
    private static final int STEPS = 18;
    private WeaponMorphTendrils() {}

    public static void arms(WeaponMorphTracker.Sample morph, Matrix4f[] pose, PoseStack stack,
                            MultiBufferSource buffers, int light, int viewSide, float fit) {
        if (!morph.transitioning() || morph.flow() < .01F || VisionPowerRenderer.drawingSilhouettes()) return;
        var rig = PlayerMotionController.skeleton();
        for (int side = 0; side < 2; side++) {
            if (viewSide >= 0 && viewSide != side) continue;
            boolean left = side == 1;
            // The target can change mid-frame. Derive the surface entirely from
            // continuous amounts; never reset the winding angle or strand count.
            double uncoated=1, swell=0, mass=0, heavy=0, whip=0;
            for (var part:morph.parts()) {
                if (!WeaponMorphTiming.arm(part.form(),left)) continue;
                double w=part.surface().growth();
                uncoated*=1-w;
                mass+=w;
                if (part.form()==PowerForm.HAMMERFISTS) heavy+=w;
                if (part.form()==PowerForm.WHIPFIST) whip+=w;
                swell+=w*(part.form()==PowerForm.HAMMERFISTS?.14:part.form()==PowerForm.MUSCLE_MASS?.085:.045);
            }
            if (mass<.001) continue;
            swell/=mass;
            double coverage=1-uncoated, front=coverage+.44*coverage*(1-coverage);
            float time=(float)(morph.materialTime()%1024.0);
            var upper = pose[(left ? rig.armL : rig.armR).getId()];
            var elbow = pose[(left ? rig.handL : rig.handR).getId()];
            var out = buffers.getBuffer(RenderType.entityCutoutNoCull(ConsumeTendrilSegmentMesh.TEXTURE));
            int strands = heavy > .001 ? 7 : 5;
            for (int lane = 0; lane < strands; lane++) {
                double thickness = lane >= 5 ? heavy : lane == 4 ? 1-whip : 1;
                if (thickness < .01) continue;
                double reach = Math.min(1, front * (1.30 - .055 * (lane % 4)));
                if (reach < .015) continue;
                var path = new Vec3[STEPS + 1];
                var widths = new double[path.length];
                for (int i = 0; i <= STEPS; i++) {
                    double u = i / (double) STEPS, t = u * reach;
                    double strandAngle = lane<5 ? lane+.3 : lane==5 ? .8 : 2.8;
                    double pulse=BiomassSurface.pressure(time,(float)t,lane);
                    double turn = strandAngle * 2 * Math.PI / 5 + t * (5.6 + lane % 3)
                            + .38 * Math.sin(6 * t + lane * 1.9) + .34 * coverage + .12*pulse;
                    if (left) turn = -turn;
                    double x = Math.cos(turn), z = Math.sin(turn);
                    double radius = fit * (.13 / Math.max(Math.abs(x), Math.abs(z)) + swell * coverage * t
                            + morph.flow() * (.028 + .028 * Math.sin(Math.PI * u) + .011 * pulse));
                    path[i] = armPoint(upper, elbow, t, radius * x, radius * z, fit);
                    widths[i] = fit * morph.flow() * (lane % 3 == 0 ? .039 : .025)
                            * Math.pow(Math.sin(Math.PI * u), .62) * (1.25 - .45 * u) * thickness * (.86+.32*pulse);
                }
                draw(stack, out, light, lane, path, widths);
            }
        }
    }

    private static Vec3 armPoint(Matrix4f upper, Matrix4f elbow, double t, double x, double z, float fit) {
        Vec3 bend = point(elbow, x, 0, z);
        if (t < .46) return point(upper, x, .018, z).lerp(bend, t / .46);
        return point(elbow, x, (t - .46) / .54 * .44 * fit, z);
    }

    static void socket(PoseStack stack, MultiBufferSource buffers, int light, float growth, float flow) {
        if (flow < .01F || VisionPowerRenderer.drawingSilhouettes()) return;
        var out = buffers.getBuffer(RenderType.entityCutoutNoCull(ConsumeTendrilSegmentMesh.TEXTURE));
        for (int lane = 0; lane < 2; lane++) {
            var path = new Vec3[11];
            var widths = new double[path.length];
            for (int i = 0; i < path.length; i++) {
                double u = i / 10.0, t = u * growth, angle = lane * Math.PI + t * 7.4;
                double radius = .05 + .026 * Math.sin(Math.PI * u);
                path[i] = new Vec3(Math.cos(angle) * radius, -.06 + .31 * t, Math.sin(angle) * radius);
                widths[i] = .023 * flow * Math.sin(Math.PI * u);
            }
            draw(stack, out, light, lane, path, widths);
        }
    }

    private static Vec3 point(Matrix4f matrix, double x, double y, double z) {
        var v = matrix.transformPosition((float)x, (float)y, (float)z, new Vector3f());
        return new Vec3(v.x, v.y, v.z);
    }

    private static void draw(PoseStack stack, VertexConsumer out, int light, int lane, Vec3[] path, double[] widths) {
        int tint = lane % 4 == 1 ? 0xffbd9692 : 0xffe6e2e5;
        ConsumeTendrilSegmentMesh.draw(stack, out, light, path, widths, SIDE, tint, false);
    }
}
