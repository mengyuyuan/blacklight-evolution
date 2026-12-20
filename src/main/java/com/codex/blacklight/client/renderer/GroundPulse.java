package com.codex.blacklight.client.renderer;

import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** One travelling wave in blocks per game tick, sampled at fractional render time. */
final class GroundPulse {
    private GroundPulse() {}

    /** A dive opens the ground after the client receives the contact. Retire
     * each unsupported segment independently, without a new raycast per frame. */
    static final class Footing {
        private final BlockPos[] blocks;
        private int count;
        private boolean intact=true;

        Footing(Vec3 from,Vec3 to) {
            // Decals lie 0.016-0.018 above the collision surface. Probe just
            // underneath, including the middle of long segments and slab tops.
            int steps=Math.max(1,Math.min(64,(int)Math.ceil(from.distanceTo(to)*2)));
            blocks=new BlockPos[steps+1];
            for(int i=0;i<=steps;i++){
                double t=i/(double)steps;
                var at=BlockPos.containing(from.x+(to.x-from.x)*t,from.y+(to.y-from.y)*t-.04,from.z+(to.z-from.z)*t);
                if(count==0||!blocks[count-1].equals(at))blocks[count++]=at;
            }
        }

        boolean supported(Predicate<BlockPos> solid) {
            // A block update can arrive between frames of the same client tick.
            // Only cache loss of support. An expired segment never reappears.
            if(!intact)return false;
            for(int i=0;i<count;i++)if(!solid.test(blocks[i])){
                intact=false;
                break;
            }
            return intact;
        }
    }

    static double speed(double strength) {
        return .8 + .35 * Math.max(0, Math.min(1, strength));
    }

    // Large impacts still reach the rim before the crack and dust fade out.
    static double speed(double strength,double radius) {
        return Math.max(speed(strength),radius/12);
    }

    static double reveal(double front, double from, double to) {
        return Math.max(0, Math.min(1, (front - from) / Math.max(1e-6, to - from)));
    }

    // Leave a low contact patch under the fist. The displaced ring carries the mass.
    static double liftScale(double distance, double radius) {
        double t = Math.min(1, distance / Math.min(1.55, radius * .60));
        return .10 + .85 * t * t * (3 - 2 * t);
    }

    static double heat(double elapsed) {
        if (elapsed < 0 || elapsed >= 5) return 0;
        double cool = 1 - elapsed / 5;
        return cool * cool;
    }

    // Thin the outer region before looking up blocks or clipping against terrain.
    // Deterministic local coordinates keep the pattern stable across render passes.
    static boolean sample(int x, int z, double distance, double radius, int budget) {
        if (distance <= 1.5 || Math.PI * radius * radius <= budget) return true;
        int h = x * 0x1f1f1f1f ^ z * 0x5b56c4e9;
        h = (h ^ (h >>> 16)) * 0x7feb352d;
        h ^= h >>> 15;
        return (h & 65535) / 65536.0 < (budget - 8) / (Math.PI * radius * radius - 7);
    }
}
