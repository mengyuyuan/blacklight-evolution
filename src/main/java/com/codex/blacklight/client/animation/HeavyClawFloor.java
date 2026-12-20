package com.codex.blacklight.client.animation;

import com.codex.blacklight.entity.BioHorrorKind;
import com.codex.blacklight.entity.BlacklightBioHorror;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.util.RenderUtils;

import java.lang.ref.WeakReference;
import java.util.LinkedHashSet;

/** Cache the rest vertices, never the live pose. The cache owns no entity or
 * baked rig, and a resource reload replaces each slot on its first draw. */
public final class HeavyClawFloor {
    private HeavyClawFloor() {}
    private record Tips(WeakReference<GeoBone> source, Vector3f[] points) {}
    private static final String[] SHELL = {"abdomen", "brood_vent", "head", "left_claw", "right_claw",
            "belly_tendril_0", "belly_tendril_1", "belly_tendril_2", "belly_tendril_3"};
    private static final Tips[] TIPS = new Tips[4 + SHELL.length];

    /** Test only the moving underside. The leg solver will receive this
     * correction in its body transform, so support points do not move. */
    public static float shellLift(GeoModel<?> model) {
        var chain = new Matrix4f();
        var local = new Matrix4f();
        float low = 0;
        for (int i = 0; i < SHELL.length; i++) {
            low = Math.min(low, lowest(model, SHELL[i], 4 + i, chain, local));
        }
        return Math.min(6, -low);
    }

    static void fit(GeoModel<?> model, LivingEntity victim) {
        if (!(victim instanceof BlacklightBioHorror mob)) return;
        int slot = switch (mob.kind()) {
            case REAVER -> 0;
            case AMALGAM -> 2;
            default -> -1;
        };
        if (slot < 0) return;
        correct(model, "left_claw", slot);
        correct(model, "right_claw", slot + 1);
    }

    private static void correct(GeoModel<?> model, String name, int slot) {
        var tip = model.getAnimationProcessor().getBone(name);
        if (tip == null || tip.getParent() == null) return;
        var elbow = tip.getParent();
        if (!elbow.getName().endsWith("_forearm")) return;
        var chain = new Matrix4f();
        var local = new Matrix4f();
        float correction = 0;
        for (int pass = 0; pass < 6; pass++) {
            float low = lowest(model, name, slot, chain, local);
            if (low >= -.04F || correction >= 1F) break;
            float change = Math.min(1F - correction, .047F*(.12F - low));
            elbow.setRotX(elbow.getRotX() + change);
            correction += change;
        }
    }

    private static float lowest(GeoModel<?> model, String name, int slot, Matrix4f chain, Matrix4f local) {
        var tip = model.getAnimationProcessor().getBone(name);
        if (!((Object)tip instanceof GeoBone part)) return Float.POSITIVE_INFINITY;
        var tips = TIPS[slot];
        if (tips == null || tips.source.get() != part) tips = TIPS[slot] = bake(part);
        chain.identity();
        for (var b = tip; b != null; b = b.getParent()) {
            float x = b.getPivotX(), y = b.getPivotY(), z = b.getPivotZ();
            local.translation(x - b.getPosX(), y + b.getPosY(), z + b.getPosZ())
                    .rotateZYX(b.getRotZ(), b.getRotY(), b.getRotX())
                    .scale(b.getScaleX(), b.getScaleY(), b.getScaleZ()).translate(-x, -y, -z);
            chain.mulLocal(local);
        }
        float low = Float.POSITIVE_INFINITY;
        for (var p : tips.points) {
            low = Math.min(low, chain.m01()*p.x + chain.m11()*p.y + chain.m21()*p.z + chain.m31());
        }
        return low;
    }

    private static Tips bake(GeoBone claw) {
        var points = new LinkedHashSet<Vector3f>();
        var stack = new PoseStack();
        for (var cube : claw.getCubes()) {
            stack.pushPose();
            RenderUtils.translateToPivotPoint(stack, cube);
            RenderUtils.rotateMatrixAroundCube(stack, cube);
            RenderUtils.translateAwayFromPivotPoint(stack, cube);
            for (var quad : cube.quads()) if (quad != null) for (var vertex : quad.vertices()) {
                points.add(stack.last().pose().transformPosition(new Vector3f(vertex.position())).mul(16));
            }
            stack.popPose();
        }
        return new Tips(new WeakReference<>(claw), points.toArray(Vector3f[]::new));
    }
}
