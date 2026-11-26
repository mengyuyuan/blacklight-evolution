package com.codex.blacklight.client;

import com.codex.blacklight.config.BattlefieldVisualConfig.DhPolicy;
import com.codex.blacklight.config.BattlefieldVisualConfig.MassingMode;
import net.neoforged.fml.ModList;

/**
 * Pure reflection soft-compatibility probe for Distant Horizons (zero hard dependency).
 * When DH is present, AUTO_COMPAT yields Blacklight's static City Massing LOD to DH
 * while preserving Blacklight's unique dynamic war skyline, distant crowds, and crisis atmosphere.
 */
public final class DistantHorizonsCompat {
    private static final boolean FORCED = "1".equals(System.getenv("BLACKLIGHT_FORCE_DH_COMPAT"));
    private static boolean probed;
    private static boolean installed;

    private DistantHorizonsCompat() {}

    /** True if Distant Horizons mod or API class is present at runtime. Never throws. */
    public static boolean installed() {
        if (FORCED) return true;
        if (probed) return installed;
        probed = true;
        try {
            if (ModList.get() != null && ModList.get().isLoaded("distanthorizons")) {
                installed = true;
                return true;
            }
        } catch (Throwable ignored) {}
        try {
            Class.forName("com.seibel.distanthorizons.api.DhApi", false, DistantHorizonsCompat.class.getClassLoader());
            installed = true;
        } catch (Throwable absent) {
            installed = false;
        }
        return installed;
    }

    /** Pure deterministic policy resolver for City Massing LOD vs Distant Horizons. */
    public static boolean shouldRenderCityMassing(MassingMode mode, DhPolicy policy, boolean dhInstalled) {
        if (mode == null || mode == MassingMode.OFF) return false;
        if (mode == MassingMode.FORCE_ON) return true;
        // AUTO mode: yield static building massing when DH is present unless bridge is disabled.
        if (!dhInstalled) return true;
        return policy == DhPolicy.DISABLE_BRIDGE;
    }

    /** Convenience overload reading live DH detection state. */
    public static boolean shouldRenderCityMassing(MassingMode mode, DhPolicy policy) {
        return shouldRenderCityMassing(mode, policy, installed());
    }

    /** Dynamic war FX (smoke, tracers, searchlights, crowds, atmosphere) stay active under DH unless user turns them off. */
    public static boolean shouldRenderDynamicWarLayer(boolean warEnabled, DhPolicy policy, boolean dhInstalled) {
        return warEnabled;
    }
}
