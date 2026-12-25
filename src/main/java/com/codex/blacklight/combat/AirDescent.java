package com.codex.blacklight.combat;

import net.minecraft.world.phys.Vec3;

/** Flight uses blocks/tick. Animation only takes over at real contact. */
public final class AirDescent {
    private AirDescent() {}

    public static boolean owns(WeaponMove move) {
        return move != null && (move.divingStrike() || move == WeaponMove.AIR_GROUND_POUND);
    }

    static boolean release(WeaponMove move, boolean released, boolean grounded, boolean full,
                           int age, int minimum) {
        return full || (owns(move) ? released || grounded : released && age >= minimum);
    }

    // A held wind-up can still crest a jump. It must never pin the feet to an invisible ledge.
    static Vec3 gather(Vec3 v, double previousY, boolean first) {
        double y = first ? Math.max(-.69, Math.min(.46, v.y)) : previousY;
        if (y > 0) y -= .145;
        else if (y < -.32) y = Math.min(-.32, y + .04);
        else y = Math.max(-.32,Math.min(-.105,y-.047));
        double carry = .91 / Math.max(1,v.horizontalDistance());
        return new Vec3(v.x * carry,y,v.z * carry);
    }

    // While holding a short dive, the player keeps falling. Commit before the
    // remaining drop is too small to close the horizontal gap. The normal
    // release path still decides charge, visibility, collision and damage.
    static boolean lastDiveWindow(WeaponMove move, Vec3 delta, double fallY) {
        if (!move.divingStrike() || fallY >= 0 || !inReach(delta)) return false;
        double margin = .55 + .60 * delta.horizontalDistance() + Math.min(.65, -2 * fallY);
        return -delta.y <= margin;
    }

    /** Enter the actual sweep above the target, before an ordinary pursuit would brake. */
    static boolean inReach(Vec3 delta) {
        return delta.horizontalDistanceSqr() <= 3.25*3.25 && delta.y <= .55;
    }

    // A vehicle's collision roof is flat, even above the low engine deck.
    // Approach the high center when locked from above, leaving the last
    // fraction of a block to the player. A low side hit stays on the side.
    static Vec3 roofAim(Vec3 feet, Vec3 roof) {
        if (feet.y < roof.y) return null;
        Vec3 offset=feet.subtract(roof).multiply(1,0,1);
        double length=offset.horizontalDistance();
        return length<=.32 ? roof.add(offset) : roof.add(offset.scale(.32/length));
    }

    // Keep height in reserve to drive through the last few blocks of a
    // long diagonal. Don't enter a level glide just outside the drop.
    static double roofStep(Vec3 delta,double speed){
        return -Math.min(speed,Math.max(.11,-delta.y*speed*.76 / Math.max(1,delta.horizontalDistance())));
    }

    static Vec3 drive(WeaponMove move, Vec3 facing, float pitch, Vec3 velocity, Vec3 target,
                      double previousY, double observedY, double previousSpeed, float charge, boolean blocked) {
        boolean blade = move == WeaponMove.BLADE_DIVE;
        double carry = Math.max(-previousY,Math.max(-observedY,-velocity.y));
        double down = Math.min((blade ? 2.32 : 2.55) + .25*charge,
                Math.max((blade ? .49 : .56) + .12*charge,carry + (blade ? .172 : .215)));
        Vec3 horizontal = Vec3.ZERO;
        if (!blocked && target != null) {
            double distance = target.horizontalDistance();
            double speed = Math.min(Math.min(CombatMotion.speed(move,charge),1.58),
                    Math.max(.48,Math.max(previousSpeed,velocity.horizontalDistance())+.21));
            // A shallow approach still makes progress. Never lift toward an elevated aim anchor.
            if (distance > .88 && target.y < -.25) {
                double slope = -target.y*speed / Math.max(.6,distance-.45);
                down = Math.min(down, Math.max(.31, Math.max(slope,carry*.78)));
            }
            if (distance > .01) horizontal = target.multiply(1,0,1).scale(Math.min(speed,distance*.63)/distance);
        } else if (!blocked && move.divingStrike()) {
            double steep = Math.max(0, Math.min(1,(pitch-25)/55));
            double cap = Math.min(CombatMotion.speed(move,charge),blade ? 1.08 : .83) * (1-.95*steep);
            double speed = Math.min(cap,Math.max(.15,Math.max(previousSpeed,velocity.horizontalDistance()))+.12);
            horizontal = facing.scale(speed);
        }
        return horizontal.add(0,-down,0);
    }

    /** The client can be a step behind the server on a short hop. Don't
     * send zero Y while the landing packet is still crossing that gap. */
    // Once the damage and trailing edge windows have both closed, a
    // deliberate input may leave a planted armor strike. Standing still
    // plays the full recovery. Never shorten the approaching or falling leg.
    static int followThrough(WeaponMove move) {
        int rest=move==WeaponMove.HAMMER_DROP?9:move==WeaponMove.BLADE_DIVE?7:5;
        return Math.min(move.duration,move.end+rest);
    }

    static double settle(double y) {
        return Math.max(-1.68,Math.min(-.42,y));
    }

    public static float approach(float offset, float age, float hold) {
        float t=Math.max(0,age-offset);
        float phase=Math.min(1,t*1.16F/(t+.72F));
        return offset+Math.max(0,hold-offset)*phase;
    }

    /** Continuous anticipation during a long fall. Never play the downbeat before touchdown. */
    public static float pose(float offset, float elapsed, float hold) {
        double t = Math.max(0,elapsed);
        double phase = 1.0 - 1.0 / (1.0 + t*(3.85+1.5*t));
        return (float)(offset+(hold-offset)*phase);
    }
}
