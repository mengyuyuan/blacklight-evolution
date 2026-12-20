package com.codex.blacklight.world;

/** Worldgen decisions depend only on the seed and chunk, never on which neighbor generates first. */
public final class HiveSiting {
    private static final long SURFACE_SALT = 0x5db41de584bba951L;
    private static final long COLOSSAL_SALT = 0x275785ab26403b67L;
    private HiveSiting() {}

    // SplitMix64 finalizer on a bijective packing of the two signed chunk coordinates.
    private static long rank(long seed, int cx, int cz, long salt) {
        long value = (seed ^ salt) + (((long) cx << 32) | (cz & 0xffffffffL));
        value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
        return value ^ (value >>> 31);
    }

    private static boolean passes(long rank, double chance) {
        return (rank >>> 11) * 0x1.0p-53 < chance;
    }

    public static boolean colossal(long seed, int cx, int cz, double chance) {
        return chance >= 1 || (chance > 0 && passes(rank(seed, cx, cz, COLOSSAL_SALT), chance));
    }

    /** Returns packed local coordinates (low nibble X, high nibble Z), or -1.
     * A lower unsigned rank wins any conflict. That neighbor necessarily also passed
     * the chance gate. Its terrain may still veto the site, leaving extra open space.
     * No adjacent chunk, biome or structure data is queried here. */
    public static int surface(long seed, int cx, int cz, double chance, int distance) {
        if (!(chance > 0)) return -1;
        long own = rank(seed, cx, cz, SURFACE_SALT);
        if (!passes(own, chance)) return -1;
        int x = (int) own & 15, z = (int) (own >>> 4) & 15;
        // Only inspect chunks intersecting the open square around the actual centre.
        int reach = distance - 1;
        int squared = distance * distance;
        for (int dz = (z - reach) >> 4; dz <= (z + reach) >> 4; dz++) {
            for (int dx = (x - reach) >> 4; dx <= (x + reach) >> 4; dx++) {
                if (dx == 0 && dz == 0) continue;
                long other = rank(seed, cx + dx, cz + dz, SURFACE_SALT);
                if (Long.compareUnsigned(other, own) >= 0) continue;
                int ox = dx * 16 + ((int) other & 15) - x;
                int oz = dz * 16 + ((int) (other >>> 4) & 15) - z;
                if (ox * ox + oz * oz < squared) return -1;
            }
        }
        return x | (z << 4);
    }
}
