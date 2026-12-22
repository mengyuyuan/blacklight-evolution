package com.codex.blacklight.client.renderer;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.world.phys.Vec3;

/** Read the running pack's orbit when its loader exposes one. No loader classes are linked on vanilla. */
public final class SkyOrbit {
    private static boolean probed;
    private static MethodHandle rotation;
    private static long nextRead;
    private static float degrees;

    private SkyOrbit() {}

    public static Vec3 rotate(Vec3 v, float degrees) {
        double a = Math.toRadians(Float.isFinite(degrees) ? degrees : 0);
        double c = Math.cos(a), s = Math.sin(a);
        return new Vec3(v.x, c*v.y + s*v.z, -s*v.y + c*v.z);
    }

    static float packAngle() {
        if (!probed) {
            probed = true;
            for (String prefix : new String[]{"net.irisshaders.iris.", "net.coderbot.iris."}) {
                try {
                    var lookup = MethodHandles.publicLookup();
                    var manager = lookup.unreflect(Class.forName(prefix+"Iris").getMethod("getPipelineManager"));
                    var pipeline = lookup.unreflect(manager.type().returnType().getMethod("getPipelineNullable"));
                    var getter = lookup.unreflect(pipeline.type().returnType().getMethod("getSunPathRotation"));
                    rotation = MethodHandles.filterReturnValue(MethodHandles.filterReturnValue(manager,pipeline),getter)
                            .asType(MethodType.methodType(float.class));
                    break;
                } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
                    // Other shader loaders and older versions retain the vanilla path.
                }
            }
        }
        if (rotation == null) return 0;
        long now = System.nanoTime();
        if (now - nextRead >= 0) {
            nextRead = now + 500_000_000L;
            try {
                degrees = (float) rotation.invokeExact();
            } catch (Throwable loading) {
                degrees = 0; // A resource reload can temporarily leave the pipeline unset.
            }
        }
        return Float.isFinite(degrees) ? degrees : 0;
    }
}
