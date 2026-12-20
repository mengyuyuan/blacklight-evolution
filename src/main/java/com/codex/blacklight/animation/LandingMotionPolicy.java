package com.codex.blacklight.animation;

/** Landing feedback braces the impact without leasing a planted pose over live travel. */
public final class LandingMotionPolicy {
    public static final float MOVING_CUSHION_SECONDS=.30F;
    public static final String ROLL="basic_land_roll";
    public static final float ROLL_SECONDS=.65F;
    /** A landing roll is not a dodge. It never spends a charge or grants immunity. */
    public static boolean movingRoll(com.codex.blacklight.movement.LandingImpact.Strength strength,
                                     double speed,boolean forward,boolean clear){
        return (strength==com.codex.blacklight.movement.LandingImpact.Strength.LIGHT
                || strength==com.codex.blacklight.movement.LandingImpact.Strength.HEAVY)
                &&Double.isFinite(speed)&&speed>=.45&&forward&&clear;
    }
    public static float rollBlend(float seconds){
        float t=Math.max(0,Math.min(1,Math.min(seconds/.085F,(ROLL_SECONDS-seconds)/.145F)));
        return t*t*(3-2*t);
    }
    private LandingMotionPolicy() {}

    public static boolean isLanding(String clip) {
        return ROLL.equals(clip)||"basic_land_moving".equals(clip)||"basic_land_light".equals(clip)
                ||"basic_land_heavy".equals(clip)||"basic_land_devastating".equals(clip);
    }

    public static float movingCushionWeight(float seconds) {
        return 1-com.codex.blacklight.util.MathCompat.clamp(seconds/MOVING_CUSHION_SECONDS,0,1);
    }

    public static boolean permitsStride(String clip,float seconds) {
        return switch(clip==null?"":clip) {
            case "basic_land_moving","basic_land_light" -> true;
            case ROLL -> seconds>=.50F;
            case "basic_land_heavy" -> seconds>=.15F;
            case "basic_land_devastating" -> seconds>=.30F;
            default -> false;
        };
    }

    public static float leaseDuration(String clip,float authoredDuration) {
        if(ROLL.equals(clip))return ROLL_SECONDS;
        return "basic_land_moving".equals(clip)?Math.min(authoredDuration,MOVING_CUSHION_SECONDS):authoredDuration;
    }

    public static boolean shouldRelease(String clip,float seconds,boolean grounded,boolean moving) {
        if(!isLanding(clip))return false;
        if(!grounded)return true;
        if(ROLL.equals(clip))return seconds>=ROLL_SECONDS;
        // Moving landings keep their brief upper-body cushion even though the legs run immediately.
        if("basic_land_moving".equals(clip))return seconds>=MOVING_CUSHION_SECONDS;
        // The stride mask already releases the legs. Keep its upper cushion until
        // the fade reaches zero, so a server clear cannot cut the torso blend short.
        return moving&&permitsStride(clip,seconds)&&seconds>=MOVING_CUSHION_SECONDS;
    }
}
