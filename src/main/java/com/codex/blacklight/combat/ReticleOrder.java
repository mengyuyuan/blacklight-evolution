package com.codex.blacklight.combat;

import java.util.Comparator;
import net.minecraft.world.phys.Vec3;

/** Geometry in camera space, evaluated only on an explicit key press. The
 * reticle's tolerance is a fraction of the image, including when zoomed. */
final class ReticleOrder {
    private ReticleOrder() {}

    record Rank(double x, double y, double cost, double depth, boolean direct, int id, int region) {}
    record View(Vec3 origin, Vec3 forward, Vec3 right, Vec3 up, double halfHeight, double aspect) {
        Rank project(Vec3 point, double contactDepth, boolean switchTarget,
                     boolean passive, int id, int region) {
            return project(point,contactDepth,switchTarget,passive,id,region,false);
        }

        /** Sights may catch a nearby section of a hull. Only a real ray
         * intersection gets priority over a centred infantry target. */
        Rank hull(Vec3 point, double contactDepth, boolean switchTarget, int id) {
            return project(point,contactDepth,switchTarget,false,id,-1,true);
        }

        /** Conservative sphere test before permissions and multipart lookups.
         * Includes the original (wider) cycling cone and any direct intercept. */
        boolean nearCone(Vec3 center,double radius,boolean switching) {
            var v=center.subtract(origin);
            double z=v.dot(forward);
            if(z+radius<=0)return false;
            double reach=radius+(z+radius)*(switching?.85:.31);
            return v.lengthSqr()-z*z<=reach*reach+1e-6;
        }

        private Rank project(Vec3 point,double contactDepth,boolean switchTarget,
                             boolean passive,int id,int region,boolean hull) {
            Vec3 delta = point.subtract(origin);
            double z = delta.dot(forward);
            if (!(z > 1e-5) || !(halfHeight > 0)) return null;
            double x = delta.dot(right) / z;
            double y = delta.dot(up) / z;
            double error = Math.hypot(x,y);
            boolean direct = contactDepth >= 0 && Double.isFinite(contactDepth);
            if (!Double.isFinite(error)) return null;
            if (!direct) {
                if (Math.abs(x) > halfHeight*aspect || Math.abs(y) > halfHeight) return null;
                // 9.5 degrees at 70 FOV. Relax just enough to catch the shoulders
                // of a close runner. Switching deliberately reaches farther.
                double cone = switchTarget ? Math.min(.85,halfHeight*.93)
                        : Math.min(.31,halfHeight*(.24+.14*Math.max(0,1-z/6)));
                // At 70 degrees FOV the cabin has about 13 degrees of tolerance.
                // Scale down with a zoomed view. Do not change normal mob acquisition.
                if(hull&&!switchTarget)cone=Math.max(cone,Math.min(.27,halfHeight*.34));
                if (error > cone) return null;
            }
            // Inside the soft cone distance is a tie-breaker, never a reason for
            // a close peripheral animal to steal a centrally aimed hostile.
            double score = error / halfHeight + .042 * z / (z+23) + (passive ? .046 : 0);
            return new Rank(x,y,score,direct ? contactDepth : z,direct,id,region);
        }
    }

    private static final Comparator<Rank> BY_RETICLE = Comparator
            .comparingInt((Rank r) -> r.direct ? 0 : 1)
            .thenComparingDouble(r -> r.direct ? r.depth : r.cost)
            .thenComparingDouble(Rank::depth).thenComparingInt(Rank::id)
            .thenComparingInt(Rank::region);
    private static final Comparator<Rank> ACROSS = Comparator.comparingDouble(Rank::x)
            .thenComparingDouble(Rank::y).thenComparingDouble(Rank::depth)
            .thenComparingInt(Rank::id).thenComparingInt(Rank::region);

    /** If the player points away from the old subject, honor that intention.
     * Otherwise step across the screen, wrapping, rather than bouncing between
     * the two most centered members of a group. */
    static Comparator<Rank> order(Rank current, boolean manualLook) {
        if (current == null) return BY_RETICLE;
        boolean moved = manualLook && Math.hypot(current.x,current.y) > .075;
        return Comparator.comparingInt((Rank r) -> {
            if (moved && (r.direct || Math.hypot(r.x,r.y)<.042)) return 0;
            return ACROSS.compare(r,current)>0 ? 1 : 2;
        }).thenComparing((a,b) -> moved && (a.direct || Math.hypot(a.x,a.y)<.042)
                ? BY_RETICLE.compare(a,b) : ACROSS.compare(a,b));
    }
}
