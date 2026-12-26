package com.codex.blacklight.movement;

/** Wall-local traversal shared by server authority and client prediction. Units: blocks/tick. */
public final class WallTraversal {
    public enum Mode { NONE, CLING, CLIMB, RUN, LEAP, MANTLE, VAULT, TOP, PARKOUR }
    public record Input(int forward, int sideways, boolean sprint, boolean jump, boolean detach) {
        public Input { forward = Integer.signum(forward); sideways = Integer.signum(sideways); }
        public boolean moving() { return forward != 0 || sideways != 0; }
    }
    /** A short, collision-checked run-up. Unit direction keeps the incoming diagonal. */
    public record Crossing(double dx, double dz, double approach, double across, int steps,
                           double endX, double endZ, double floorY, boolean descent) { }

    public record Surface(boolean torso, boolean lower, boolean blockedAbove,
                          double normalX, double normalZ, double approachDot,
                          boolean grounded, boolean centerSupported, double ledgeY,
                          double overhangOutward, boolean hurdle, Crossing crossing) {
        public Surface(boolean torso, boolean lower, boolean blockedAbove, double normalX, double normalZ,
                       double approachDot, boolean grounded, boolean centerSupported, double ledgeY,
                       double overhangOutward, boolean hurdle) {
            this(torso, lower, blockedAbove, normalX, normalZ, approachDot, grounded, centerSupported,
                    ledgeY, overhangOutward, hurdle, null);
        }
        public Surface(boolean torso, boolean lower, boolean blockedAbove, double normalX, double normalZ,
                       double approachDot, boolean grounded, boolean centerSupported, double ledgeY, double overhangOutward) {
            this(torso,lower,blockedAbove,normalX,normalZ,approachDot,grounded,centerSupported,ledgeY,overhangOutward,false);
        }
        public Surface(boolean torso, boolean lower, boolean blockedAbove,
                       double normalX, double normalZ, double approachDot) {
            this(torso, lower, blockedAbove, normalX, normalZ, approachDot, false, false, Double.NaN, 0.0);
        }
        public Surface(boolean torso, boolean lower, boolean blockedAbove,
                       double normalX, double normalZ, double approachDot,
                       boolean grounded, boolean centerSupported, double ledgeY) {
            this(torso, lower, blockedAbove, normalX, normalZ, approachDot, grounded, centerSupported, ledgeY, 0.0);
        }
    }
    public record Frame(Mode mode, boolean handled, double x, double y, double z) { }

    private Mode mode = Mode.NONE;
    private double normalX, normalZ, lastY = Double.NaN, runSpeed;
    private int leapTicks, arcTicks, stallTicks, detachTicks;
    private boolean previousJump;
    private int chargeTicks;
    private double leapCharge;
    private double mantleTop = Double.NaN, carrySpeed;
    private boolean finishedOnTop, hurdle;
    private int overLipTicks,chainTicks,cornerTicks;
    private Crossing crossing;
    Crossing crossing() { return crossing; }
    double hurdleRise(double feet) { return mantleTop + .07 - feet; }
    boolean canTurn(Input input){
        return input!=null && mode==Mode.RUN && cornerTicks==0 && input.sprint()
                && input.sideways()!=0 && !input.detach() && !input.jump();
    }
    static double linkedSpeed(double incoming, double exit, double dot) {
        if (!Double.isFinite(exit) || !Double.isFinite(dot) || dot <= .78) return incoming;
        // The previous vault can restore lost speed, but never grant speed for chaining.
        double retained = Math.min(.82, exit) * (.82 + .18 * Math.min(1, dot));
        return Math.max(incoming, retained);
    }
    private double exitSpeed,exitX,exitZ;
    private void clearedObstacle(){
        chainTicks=14;exitSpeed=Math.min(.82,carrySpeed);
        exitX=normalX;exitZ=normalZ;
    }
    /** Back + jump on a wall turns away and springs off. Unlimited: wall running already climbs freely. */
    public static final double KICK_OUT=.62,KICK_UP=.95;
    static final int VAULT_OUT_TICKS = 3;
    static final double VAULT_OUT = .36, VAULT_UP = .72;
    boolean needsVaultProbe() { return stallTicks >= 2; }
    private boolean kickedOff;
    public boolean kickedOff(){return kickedOff;}
    public int chargeTicks(){return chargeTicks;}
    public int visualChargeTicks(){return Math.round(chargeTicks/20F*MovementTuningSettings.jumpChargeTicks());}

    public Mode mode() { return mode; }
    public boolean attached() { return mode != Mode.NONE; }
    public double normalX() { return normalX; }
    public double normalZ() { return normalZ; }
    public boolean finishedOnTop() { return finishedOnTop; }
    public static boolean crossingTop(Mode mode) {
        return mode == Mode.MANTLE || mode == Mode.VAULT || mode == Mode.TOP || mode == Mode.PARKOUR;
    }

    public Frame tick(Input input, Surface surface, double y, double incomingSpeed,
                      double configuredRun, double upgrade) {
        if(!input.sprint()||input.forward()<=0||input.detach()||input.jump()||surface.blockedAbove())chainTicks=0;
        else if(chainTicks>0)chainTicks--;
        if(cornerTicks>0)cornerTicks--;
        finishedOnTop = false;
        kickedOff = false;
        boolean jumpPressed = input.jump() && !previousJump;
        boolean jumpReleased = !input.jump() && previousJump;
        previousJump = input.jump();
        if (input.detach()) {
            boolean wasAttached = attached();
            double x = normalX * .18, z = normalZ * .18;
            clearSurface(); detachTicks = 8;
            return new Frame(Mode.NONE, wasAttached, x, -.08, z);
        }
        if (detachTicks > 0) { detachTicks--; return idle(); }
        if (crossingTop(mode)) {
            return finishMantle(input, surface, y);
        }
        boolean wasAttached = attached();
        if (!wasAttached && (!surface.torso() || input.forward() <= 0 || surface.approachDot() > -.28)) return idle();
        if (surface.torso() || surface.lower()) {
            double length = Math.hypot(surface.normalX(), surface.normalZ());
            if (!Double.isFinite(length) || length < .001) { clearSurface(); return idle(); }
            double nx=surface.normalX()/length, nz=surface.normalZ()/length;
            if(wasAttached && mode==Mode.RUN && input.sideways()!=0 && Math.abs(normalX*nx+normalZ*nz)<.1) {
                cornerTicks=4;
                stallTicks=0;
            }
            normalX=nx; normalZ=nz;
        }
        if (wasAttached && jumpPressed && input.forward() < 0) {
            double x = normalX * KICK_OUT, z = normalZ * KICK_OUT;
            clearSurface(); detachTicks = 3; kickedOff = true;
            return new Frame(Mode.NONE, true, x, KICK_UP, z);
        }
        boolean reachableTop = Double.isFinite(surface.ledgeY());
        boolean lowObstacle = !wasAttached && surface.grounded() && input.sprint() && !input.jump()
                && reachableTop && !surface.blockedAbove() && surface.ledgeY() <= y + 2.05
                && (surface.ledgeY() > y + 1.0 || surface.hurdle() && surface.ledgeY() >= y + .88);
        boolean wallTop = wasAttached && !surface.torso() && surface.lower() && reachableTop
                && surface.ledgeY() >= y - 1.5 && surface.ledgeY() <= y + .85
                && (input.forward() > 0 || mode == Mode.LEAP);
        if (lowObstacle || wallTop) {
            hurdle = lowObstacle && surface.hurdle();
            crossing = hurdle ? surface.crossing() : null;
            overLipTicks = 0;
            mode = lowObstacle ? Mode.PARKOUR : input.sprint() ? Mode.TOP : Mode.MANTLE;
            arcTicks = leapTicks = stallTicks = chargeTicks = 0;
            mantleTop = surface.ledgeY();
            carrySpeed = input.sprint() ? com.codex.blacklight.util.MathCompat.clamp(Math.max(incomingSpeed, runSpeed * .75), .40, .90) : .24;
            // Only a completed vault in the same travel direction carries cadence.
            if(lowObstacle && chainTicks>0)
                carrySpeed=linkedSpeed(carrySpeed,exitSpeed,normalX*exitX+normalZ*exitZ);
            if (crossing != null) carrySpeed = crossing.across();
            chainTicks=0;
            return finishMantle(input, surface, y);
        }
        double shallowOut = Double.isFinite(surface.overhangOutward())
                ? com.codex.blacklight.util.MathCompat.clamp(surface.overhangOutward(), 0.0, 0.65) : 0.0;
        if (!surface.torso() && !surface.lower()) {
            if (mode == Mode.LEAP && leapTicks > 0) return leap(shallowOut);
            clearSurface(); return idle();
        }
        double multiplier = Double.isFinite(upgrade) ? com.codex.blacklight.util.MathCompat.clamp(upgrade, .25, 3) : 1;
        double target = Math.min(1.75, WallRunPhysics.climbVelocity(configuredRun,
                Math.max(incomingSpeed, runSpeed)) * 2.15 * multiplier);
        runSpeed = wasAttached ? runSpeed + com.codex.blacklight.util.MathCompat.clamp(target - runSpeed, -.16, .16) : target;
        if (jumpPressed || !wasAttached&&input.jump()) chargeTicks=1;
        else if(input.jump()&&chargeTicks>0)chargeTicks=Math.min(20,chargeTicks+1);
        if (jumpReleased && chargeTicks>0) {
            leapCharge=chargeTicks/20.0;chargeTicks=0;
            mode = Mode.LEAP; leapTicks = 8; stallTicks = 0;
            return leap(shallowOut);
        }
        if (mode == Mode.LEAP && leapTicks > 0) return leap(shallowOut);
        mode = !input.moving() ? Mode.CLING : input.sprint() ? Mode.RUN : Mode.CLIMB;
        double speed = mode == Mode.RUN ? runSpeed : Math.min(.22, Math.max(.08, configuredRun*.32)*multiplier);
        double length = Math.max(1, Math.hypot(input.forward(),input.sideways()));
        double vertical = input.forward()*speed/length;
        double lateral = input.sideways()*speed/length;
        if(cornerTicks>0 && mode==Mode.RUN) {
            // Ease the initial change in tangent without interpolating a normal through a solid block.
            lateral*=1-.085*cornerTicks;
            vertical*=1-.035*cornerTicks;
        }
        if (shallowOut > 0.005 && (vertical > 0.05 || Math.abs(lateral) > 0.05)) {
            stallTicks = 0; lastY = y;
            double outward = (vertical > 0.05 && surface.blockedAbove())
                    ? Math.min(0.45, shallowOut + 0.05)
                    : Math.min(0.28, shallowOut + 0.02);
            return frame(-outward, vertical, lateral);
        }
        boolean stuck = vertical > .05 && surface.blockedAbove() && Double.isFinite(lastY) && y-lastY < .02;
        stallTicks = stuck ? stallTicks+1 : 0; lastY = y;
        if (stallTicks >= 3 && reachableTop) {
            mode = Mode.VAULT; arcTicks = 0; stallTicks = 0;
            mantleTop = surface.ledgeY();
            carrySpeed = input.sprint() ? com.codex.blacklight.util.MathCompat.clamp(runSpeed * .75, .40, .90) : .24;
            return finishMantle(input, surface, y);
        }
        return frame(.055, vertical, lateral);
    }

    private Frame finishMantle(Input input, Surface surface, double y) {
        if (hurdle) {
            // A thin rail will never support the player's center. Release the
            // motor after crossing it rather than levitating at the lip height.
            int steps = crossing == null ? 3 : crossing.steps();
            boolean cancel = input.forward() <= 0 || !input.sprint() || input.jump() || surface.blockedAbove();
            if (cancel || ++arcTicks > 9 || overLipTicks >= steps) {
                if (!cancel && overLipTicks >= steps) clearedObstacle();
                clearSurface(); detachTicks=2;
                return idle();
            }
            double rise = hurdleRise(y);
            if (rise > .08) return hurdleFrame(crossing == null ? .035 : crossing.approach(), Math.min(.50,rise));
            overLipTicks++;
            double speed = crossing == null ? Math.max(.62,Math.min(.82,carrySpeed)) : crossing.across();
            return hurdleFrame(speed,Math.max(-.10,Math.min(.08,rise)));
        }
        // Finish when the center of the body has genuinely landed on the platform.
        // A timeout only releases a failed/stale route; it never declares a landing.
        boolean supported = surface.centerSupported() && Math.abs(y - mantleTop) < .18;
        if (surface.grounded() && supported) {
            if(mode==Mode.PARKOUR&&input.forward()>0&&input.sprint())clearedObstacle();
            clearSurface();
            finishedOnTop = true;
            return idle();
        }
        // Cancelling before the hips pass the edge must give gravity back immediately.
        // Once over solid ground, keep the brief settling step until actual contact.
        if (input.forward() <= 0 && !supported) {
            clearSurface(); detachTicks = 2;
            return idle();
        }
        if (++arcTicks > 20) {
            clearSurface(); detachTicks = 4;
            return idle();
        }
        if (mode == Mode.VAULT && arcTicks <= VAULT_OUT_TICKS) return frame(-VAULT_OUT, VAULT_UP, 0);
        double rise = mantleTop + .06 - y;
        boolean feetBelowLip = y < mantleTop - 1.0e-5;
        if (feetBelowLip && surface.blockedAbove()) {
            clearSurface(); detachTicks = 4;
            return idle();
        }
        // Minecraft resolves Y before horizontal movement. Dropping below the edge
        // here makes the following inward step collide with the same face again.
        double vertical = feetBelowLip ? com.codex.blacklight.util.MathCompat.clamp(rise * .7, .08, .55)
                : surface.centerSupported() ? -.10 : Math.max(-.10, Math.min(0, mantleTop - y));
        double inward = input.forward() > 0 && !(mode == Mode.VAULT && feetBelowLip) ? carrySpeed : 0;
        return frame(inward, vertical, 0);
    }

    private Frame hurdleFrame(double speed, double vertical) {
        return crossing == null ? frame(speed, vertical, 0)
                : new Frame(mode, true, crossing.dx()*speed, vertical, crossing.dz()*speed);
    }

    private Frame leap(double overhangOutward) {
        mode = Mode.LEAP;
        double vertical = Math.max(runSpeed + 0.25, 1.05 + leapCharge * .70 + runSpeed * .22 - (8 - leapTicks) * .065);
        leapTicks--;
        double inward = overhangOutward > 0.005 ? -Math.min(0.32, overhangOutward + 0.02) : 0.055;
        return frame(inward, vertical, 0);
    }
    private Frame frame(double inward, double vertical, double lateral) {
        // Looking into the wall: D follows its right tangent, W goes upward.
        return new Frame(mode, true, -normalX*inward + normalZ*lateral,
                vertical, -normalZ*inward - normalX*lateral);
    }
    private Frame idle() { return new Frame(Mode.NONE, false, 0, 0, 0); }
    private void clearSurface() {
        mode=Mode.NONE;normalX=normalZ=runSpeed=0;lastY=Double.NaN;leapTicks=arcTicks=stallTicks=chargeTicks=0;leapCharge=0;
        mantleTop=Double.NaN;carrySpeed=0;hurdle=false;crossing=null;overLipTicks=0;
    }
    public void reset() { cornerTicks=chainTicks=0;clearSurface();previousJump=false;detachTicks=0;finishedOnTop=false;kickedOff=false; }
}
