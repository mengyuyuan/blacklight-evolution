package com.codex.blacklight.client.audio;

import com.codex.blacklight.power.PowerForm;

final class AudioDynamics {
    private AudioDynamics(){}
    static float wind(double speed, double drop) {
        if(!Double.isFinite(speed + drop))return 0;
        double x = Math.max(0,Math.min(1,Math.max((speed-.36)/1.48, (drop-.56)/1.5)));
        return (float)(x*x*(3-2*x));
    }
    static float follow(float current,float target) {
        return current + (target-current)*(target>current?.32F:.18F);
    }
    static float reflected(int walls, double distance) {
        if(walls<=0 || distance<0 || !Double.isFinite(distance))return 0;
        return (float)(Math.min(4,walls)*.097*Math.max(0,1-distance/14));
    }
    /** An empty key means to keep the surface provider's contextual hit event. */
    static String groundVoice(boolean water, boolean dirt, com.codex.blacklight.combat.ContactResponse.Surface surface) {
        if (water) return "feel.spray";
        if (dirt) return "feel.loam";
        return switch(surface) {
            case GLASS -> "feel.crystal";
            case STONE -> "feel.shale";
            case EARTH -> "feel.loam";
            case WOOD -> "consume.body_land_wood";
            case METAL -> "consume.body_land_metal";
            default -> "";
        };
    }

    static float pitch(PowerForm form){
        return switch(form) {
            case NONE -> .95F;
            case CLAWS -> 1.38F;
            case HAMMERFISTS -> .64F;
            case MUSCLE_MASS -> .82F;
            case BLADE -> 1.09F;
            case WHIPFIST -> 1.24F;
            case BACKSPINES -> 1.56F;
            case SHIELD, ARMOR -> .74F;
            case TENDRILS -> 1.17F;
            case SOVEREIGN_WINGS -> 1.47F;
            default -> 0;
        };
    }
}
