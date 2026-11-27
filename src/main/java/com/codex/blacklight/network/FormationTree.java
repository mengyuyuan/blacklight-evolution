package com.codex.blacklight.network;

import com.codex.blacklight.city.FutianForce;
import java.util.ArrayList;
import java.util.List;

/**
 * Dist-independent formation hierarchy math shared by client {@code FormationCanvas}
 * and dedicated-server regression verification.
 */
public final class FormationTree {
    public record BranchEntry(int grade, int id, int size) {}

    private FormationTree() {}

    public static boolean joint(TheaterView.Post post) {
        return post != null && !post.watch() && post.establishment() == 102400;
    }

    public static FutianForce.Layout layout(TheaterView.Post post) {
        return post == null ? null : FutianForce.layout(post.establishment());
    }

    public static boolean reference(TheaterView.Post post) {
        return layout(post) != null;
    }

    public static int size(int g) {
        return 8 << (g * 2);
    }

    public static int totalAuthorized(TheaterView.Post post) {
        return post == null ? 0 : Math.max(post.establishment(), post.authorized());
    }

    public static int totalPools(TheaterView.Post post) {
        if (post == null) return 0;
        if (post.pools() > 0) return post.pools();
        var l = layout(post);
        return l != null ? l.pools : Math.max(1, totalAuthorized(post) / 512);
    }

    public static int extraPools(TheaterView.Post post) {
        var l = layout(post);
        return l != null ? Math.max(0, totalPools(post) - l.pools) : 0;
    }

    public static int baseDivisions(TheaterView.Post post) {
        var l = layout(post);
        return l != null && l.hasDivision() ? 1 : 0;
    }

    public static int node(TheaterView.Post post, int grade, int leaf) {
        var l = layout(post);
        if (l == null) return grade == 6 ? 0 : leaf >> (2 * grade);
        int b = leaf / 64;
        if (b >= 0 && b < l.pools) return l.node(grade, leaf);
        int extra = Math.max(0, b - l.pools);
        return switch (grade) {
            case 6 -> 0;
            case 5 -> (l.hasDivision() ? 1 : 0) + extra / 16;
            case 4 -> l.groupCount() + extra / 4;
            default -> leaf >> (2 * grade);
        };
    }

    public static int ancestor(TheaterView.Post post, int level, int index, int grade) {
        var l = layout(post);
        if (l == null) return grade == 6 ? 0 : index >> (2 * (grade - level));
        if (level == 6) return 0;
        if (level == 5) return grade == 6 ? 0 : index;
        if (level == 4) {
            if (index < l.groupCount()) return l.node(grade, l.firstLeaf(level, index));
            int extraBde = index - l.groupCount();
            return grade == 6 ? 0 : grade == 5 ? (l.hasDivision() ? 1 : 0) + extraBde / 4 : index;
        }
        int leaf = index << (2 * level);
        return node(post, grade, leaf);
    }

    public static boolean skipsDivision(TheaterView.Post post, int level, int index) {
        if (post == null || level > 4) return false;
        var l = layout(post);
        if (l != null) {
            int bde = ancestor(post, level, index, 4);
            return post.watch() ? bde < l.groupCount() : bde == FutianForce.MARINES;
        }
        return joint(post) && (index >> (2 * (4 - level))) >= 40;
    }

    public static int poolStrength(TheaterView.Post post, int b) {
        var l = layout(post);
        if (l == null) return 512;
        if (b >= 0 && b < l.pools) return l.size(3, b);
        int extraIdx = b - l.pools;
        if (extraIdx < 0 || extraIdx >= extraPools(post)) return 0;
        int extraTotal = Math.max(0, totalAuthorized(post) - l.total);
        if (extraTotal == 0) return 512;
        return Math.clamp(extraTotal - extraIdx * 512, 0, 512);
    }

    public static int unitSize(TheaterView.Post post, int g, int i) {
        var l = layout(post);
        if (l == null) return g == 6 ? totalAuthorized(post) : size(g);
        if (g == 6) return totalAuthorized(post);
        if (g == 5) {
            if (i == 0 && l.hasDivision()) return l.size(5, 0);
            int dIdx = i - baseDivisions(post);
            if (dIdx < 0) return 0;
            int start = l.pools + dIdx * 16;
            int end = Math.min(totalPools(post), start + 16);
            int sum = 0;
            for (int p = start; p < end; p++) sum += poolStrength(post, p);
            return sum;
        }
        if (g == 4) {
            if (i < l.groupCount()) return l.size(4, i);
            int bdeIdx = i - l.groupCount();
            int start = l.pools + bdeIdx * 4;
            int end = Math.min(totalPools(post), start + 4);
            int sum = 0;
            for (int p = start; p < end; p++) sum += poolStrength(post, p);
            return sum;
        }
        int b = i >> (2 * (3 - g));
        if (b >= 0 && b < l.pools) return l.size(g, i);
        int strength = poolStrength(post, b);
        if (g == 3) return strength;
        int slots = 1 << (2 * g);
        int firstLeaf = i << (2 * g);
        int start = firstLeaf % 64;
        return (start + slots) * strength / 64 - start * strength / 64;
    }

    /** Ordered clickable child echelons for reference-mode CORPS/DIVISION/BRIGADE drill-down (including escalated pools). */
    public static List<BranchEntry> visibleBranches(TheaterView.Post post, int level, int index) {
        var l = layout(post);
        if (post == null || l == null || level < 4) return List.of();
        var out = new ArrayList<BranchEntry>();
        if (level == 6) {
            int baseCount = post.watch() ? 4 : 2;
            for (int j = 0; j < baseCount; j++) {
                int grade = (post.watch() || j == 1) ? 4 : 5;
                int id = post.watch() ? j : (j == 1 ? FutianForce.MARINES : 0);
                out.add(new BranchEntry(grade, id, l.size(grade, id)));
            }
            int extraDivs = Math.ceilDiv(extraPools(post), 16);
            for (int d = 0; d < extraDivs; d++) {
                int id = baseDivisions(post) + d;
                out.add(new BranchEntry(5, id, unitSize(post, 5, id)));
            }
            return List.copyOf(out);
        }
        if (level == 5) {
            if (index == 0 && l.hasDivision()) {
                for (int j = 0; j < 4; j++) out.add(new BranchEntry(4, j, l.size(4, j)));
                return List.copyOf(out);
            }
            int dIdx = index - baseDivisions(post);
            if (dIdx < 0) return List.of();
            int firstPool = l.pools + dIdx * 16;
            int poolCount = Math.max(0, Math.min(16, totalPools(post) - firstPool));
            int bdeCount = Math.ceilDiv(poolCount, 4);
            for (int j = 0; j < bdeCount; j++) {
                int id = l.groupCount() + dIdx * 4 + j;
                out.add(new BranchEntry(4, id, unitSize(post, 4, id)));
            }
            return List.copyOf(out);
        }
        if (index < l.groupCount()) {
            int cnt = l.count(index);
            for (int j = 0; j < cnt; j++) {
                int id = l.first(index) + j;
                out.add(new BranchEntry(3, id, l.size(3, id)));
            }
            return List.copyOf(out);
        }
        int bdeIdx = index - l.groupCount();
        int firstPool = l.pools + bdeIdx * 4;
        int bnCount = Math.max(0, Math.min(4, totalPools(post) - firstPool));
        for (int j = 0; j < bnCount; j++) {
            int id = firstPool + j;
            out.add(new BranchEntry(3, id, unitSize(post, 3, id)));
        }
        return List.copyOf(out);
    }
}
