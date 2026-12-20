package com.codex.blacklight.client.camera;

/** World-space follow distance, independent of the authoritative movement and aim. */
final class TraversalLens {
    private double pull, dive;

    void reset() { pull = dive = 0; }

    private static double smooth(double x) {
        double t = Math.min(1,Math.max(0,x));
        return t*t*(3-2*t);
    }

    double update(double horizontal, double downward, boolean grounded, boolean allowed, double dt) {
        if (dt <= 0) return pull;
        double sprint = allowed ? smooth((horizontal-.32)/.95) : 0;
        double drop = allowed && !grounded ? smooth((downward-.5)/1.5) : 0;
        double target = Math.max(.63*sprint, 1.22*drop);
        double tau = !allowed ? .10 : drop>0 ? .14 : grounded && dive>.03 ? .063 : .20;
        pull += (target-pull)*-Math.expm1(-dt/tau);
        dive += (drop-dive)*-Math.expm1(-dt/(grounded?.065:.15));
        return pull;
    }

    double dive() { return dive; }

    static float underCeiling(float distance,double headroom){
        if(distance<=2.2F||!Double.isFinite(headroom))return distance;
        return (float)(distance-Math.min(1.4,distance-2.2)*(1-smooth((headroom-.25)/1.25)));
    }

    static int shoulder(double center, double left, double right, int previous) {
        // Discourage swapping shoulders repeatedly near thin geometry.
        double l = left + (previous == -1 ? .12 : 0);
        double r = right + (previous == 1 ? .12 : 0);
        return Math.max(l,r) < center + .16 ? 0 : l > r ? -1 : 1;
    }
}
