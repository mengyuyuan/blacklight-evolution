package com.codex.blacklight.infection;

import com.codex.blacklight.config.GameplayBalanceConfig;
import static com.codex.blacklight.config.GameplayBalanceConfig.value;

/** Exposure balance. Explicit infection commands and direct vial hits remain reliable. */
public final class InfectionRules {
    public static final float CONTACT_CHANCE = 0.08F;
    public static final int CONTACT_COOLDOWN_TICKS = 10 * 20;
    public static final String NEXT_CONTACT_EXPOSURE = "BlacklightNextContactExposure";
    public static final double VIAL_RADIUS = 16.0;
    public static final float SPLASH_CENTER_CHANCE = 1.0F;
    public static final float SPLASH_EDGE_CHANCE = 0.50F;

    private InfectionRules() {}
    /** A zero master chance disables every contact route, including guaranteed rolls. */
    static double contactChance(double base, double hostileFloor, double parasiteChance,
                                boolean externalEnemy, boolean parasite, double multiplier) {
        if (base <= 0.0D || multiplier <= 0.0D) return 0.0D;
        double chance = parasite ? parasiteChance : externalEnemy ? Math.max(base, hostileFloor) : base;
        return OutbreakData.scaleChance(chance, multiplier);
    }

    static int capacityRetry(int cooldown, int retry) {
        return Math.max(1, Math.min(cooldown, retry));
    }

    public static double radius(){return value(GameplayBalanceConfig.VIAL_RADIUS);}

    public static float splashChance(double distance) {
        double fraction = com.codex.blacklight.forge.WingMath.clamp(distance / radius(), 0, 1);
        double center=value(GameplayBalanceConfig.VIAL_CENTER),edge=value(GameplayBalanceConfig.VIAL_EDGE);
        return (float)(center+(edge-center)*fraction);
    }
}
