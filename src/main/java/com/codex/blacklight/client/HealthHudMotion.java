package com.codex.blacklight.client;

/** Presentation only. Sample on game time including partial ticks, with no change to combat timing. */
final class HealthHudMotion {
    private static final double OLD = -1e9;
    private static final double DAMAGE_HOLD = 7, CHARGE_FADE = 4;
    private double previousTick=OLD, hitAt=OLD, healedAt=OLD, chargedAt=OLD, spentAt=OLD;
    private float maximum, health, trail, reserve, spentFrom;
    private int capacity;
    record Frame(float health, float trail, float reserve, float spentFrom,
                 float hit, float heal, float charge, float spend, float beat) {}

    void reset() { previousTick=OLD; }

    private static float fade(double age, double length) {
        float remaining=(float)Math.min(1,Math.max(0,1-age/length));
        return remaining*remaining;
    }

    Frame sample(double tick, float hp, float max, int slots, float blue) {
        if(!Double.isFinite(tick)) tick=0;
        max=Float.isFinite(max)?Math.max(1,max):1;
        hp=Float.isFinite(hp)?Math.max(0,Math.min(max,hp)):0;
        blue=Float.isFinite(blue)?Math.max(0,Math.min(slots,blue)):0;
        if(previousTick==OLD || tick<previousTick || tick-previousTick>20 || max!=maximum || hp<=0 || health<=0) {
            trail=hp;
            spentFrom=blue;
            hitAt=healedAt=chargedAt=spentAt=OLD;
        } else {
            // Only integrate the time beyond the hold. Repainting at another FPS
            // or drawing a second GUI pass at the same time must not advance it.
            double elapsed=Math.max(0,tick-Math.max(previousTick,hitAt+DAMAGE_HOLD));
            trail=Math.max(health,(float)(trail-max*elapsed*(.65/20)));
            if(hp<health) {
                trail=Math.max(trail,health);
                hitAt=tick;
                healedAt=OLD;
            } else if(hp>health) {
                trail=Math.max(trail,hp);
                if(tick-healedAt>=7) healedAt=tick;
            }
            if(slots!=capacity) {
                spentFrom=blue;
                chargedAt=spentAt=OLD;
            } else if(blue>reserve) {
                if(reserve==0 || (int)blue>(int)reserve || tick-chargedAt>=7) chargedAt=tick;
                spentAt=OLD;
                spentFrom=blue;
            } else if(blue<reserve) {
                spentFrom=tick-spentAt<CHARGE_FADE?Math.max(spentFrom,reserve):reserve;
                spentAt=tick;
                chargedAt=OLD;
            }
        }
        previousTick=tick;
        health=hp;
        maximum=max;
        capacity=slots;
        reserve=blue;
        // A subtle double beat only on the portrait and lower edge at low health.
        double phase=tick%26;
        float beat=hp>0 && hp<max*.25F
                ? Math.max(fade(phase,4),phase>=5?.56F*fade(phase-5,4):0) : 0;
        return new Frame(hp/max,trail/max,blue,spentFrom,
                fade(tick-hitAt,5),fade(tick-healedAt,7),fade(tick-chargedAt,7),
                fade(tick-spentAt,CHARGE_FADE),beat);
    }
}
