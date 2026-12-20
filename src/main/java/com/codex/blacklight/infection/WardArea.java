package com.codex.blacklight.infection;

/** Inclusive block columns. One emitter must lie inside its own footprint. */
public record WardArea(int minX, int minZ, int maxX, int maxZ) {
    public static final int DEFAULT_RADIUS = 32;
    public static final int MAX_REACH = 64;

    public WardArea {
        if (minX > maxX || minZ > maxZ || (long)maxX - minX > MAX_REACH * 2
                || (long)maxZ - minZ > MAX_REACH * 2) throw new IllegalArgumentException("Invalid ward bounds");
    }

    public static WardArea centered(int x, int z) {
        return centered(x, z, DEFAULT_RADIUS);
    }

    public static WardArea centered(int x, int z, int radius) {
        return new WardArea(x - radius, z - radius, x + radius, z + radius);
    }

    public WardArea within(int x, int z, int radius) {
        return new WardArea(Math.max(minX, x - radius), Math.max(minZ, z - radius),
                Math.min(maxX, x + radius), Math.min(maxZ, z + radius));
    }

    public boolean contains(int x, int z) {
        return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
    }

    public boolean intersects(int x1, int z1, int x2, int z2) {
        return minX <= x2 && maxX >= x1 && minZ <= z2 && maxZ >= z1;
    }

    public int width() { return maxX - minX + 1; }
    public int depth() { return maxZ - minZ + 1; }

    public static boolean reachable(int x, int z, int px, int pz) {
        return reachable(x, z, px, pz, MAX_REACH);
    }

    public static boolean reachable(int x, int z, int px, int pz, int radius) {
        return Math.abs((long)px - x) <= radius && Math.abs((long)pz - z) <= radius;
    }

    /** Both corner orderings and single-column strips are valid. Never clamp a user's selection silently. */
    public static WardArea select(int x, int z, int ax, int az, int bx, int bz) {
        if (!reachable(x, z, ax, az) || !reachable(x, z, bx, bz)) return null;
        var area = new WardArea(Math.min(ax, bx), Math.min(az, bz), Math.max(ax, bx), Math.max(az, bz));
        return area.contains(x, z) ? area : null;
    }
}
