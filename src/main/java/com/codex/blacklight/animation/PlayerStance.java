package com.codex.blacklight.animation;

import com.codex.blacklight.power.PowerForm;

/** One shared P1 locomotion cycle. Changing an organic limb must not restart the feet. */
public final class PlayerStance {
    private PlayerStance() {}
    public static final String REST = "basic_idle";

    // This is a reference for wrist orientation during a stride, never a standing clip.
    static String runningGrip(PowerForm power) {
        return switch(power) {
            case CLAWS, BACKSPINES, TENDRILS -> "basic_idle_claw";
            case BLADE -> "basic_idle_blade";
            case HAMMERFISTS -> "basic_idle_hammer";
            case WHIPFIST -> "basic_idle_whip";
            default -> REST;
        };
    }
}
