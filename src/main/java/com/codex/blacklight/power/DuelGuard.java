package com.codex.blacklight.power;

import com.codex.blacklight.config.MultiplayerConfig;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/** Costs are in shield units. Convert overflow back to incoming damage before vanilla armor. */
final class DuelGuard {
    private DuelGuard() {}

    static double pressure(boolean heavyWeapon, boolean axe, double incoming, double configured) {
        if (!Double.isFinite(incoming) || !Double.isFinite(configured) || incoming < 10) return 1;
        if (!heavyWeapon && !axe) return 1;
        double leverage = heavyWeapon ? 1 : .65;
        return 1 + Math.max(0, configured - 1) * leverage * Math.min(1, incoming / 25);
    }

    // Shield durability is a float. A conversion such as 6f * .3f * 5d has
    // a smaller error than one representable point at 9f. Do not turn an
    // exact break into phantom body contact or leave an invisible sliver.
    private static boolean exactBreak(double incoming, double guard, double pressure) {
        return guard > 0 && guard == (float)(incoming * pressure);
    }

    static float shieldLeft(double incoming, float guard, double pressure) {
        return exactBreak(incoming,guard,pressure) ? 0F : (float)Math.max(0, guard - incoming * pressure);
    }

    static double overflow(double incoming, double guard, double pressure) {
        return exactBreak(incoming,guard,pressure) ? 0 : Math.max(0, incoming - guard / pressure);
    }

    static float counter(Entity victim, double raw) {
        if (victim instanceof Player p) {
            return cap(raw, CombatScale.originalMaximum(p), MultiplayerConfig.counterMaxFraction());
        }
        return cap(raw, 0, 0);
    }

    static float cap(double raw, float max, double fraction) {
        if (!Double.isFinite(raw) || raw <= 0) return 0;
        if (max > 0 && fraction > 0) raw = Math.min(raw, max * fraction);
        return (float)Math.min(Float.MAX_VALUE / 16D, raw);
    }
}
