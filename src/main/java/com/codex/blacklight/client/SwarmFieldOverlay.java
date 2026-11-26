package com.codex.blacklight.client;

import com.codex.blacklight.network.SwarmStatePayload.Member;
import com.codex.blacklight.swarm.SwarmDelegation;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** Client input echoes and squad labels. Picking always uses the screen's original entity points. */
final class SwarmFieldOverlay {
    private static final int LIFETIME = 32, MAX_MARKS = 8;
    private static final int FRIENDLY = 0xA9D8C5, SELECTED = 0xFFD18B, ENEMY = 0xFF7874;
    private static final int MOVE = 0x8AE8C6, HOLD = 0xFFD087, SELECT = 0xCBF4E3;
    private final ArrayDeque<Mark> marks = new ArrayDeque<>();
    private final List<ProjectedMark> projected = new ArrayList<>();
    private final List<Vec3> waypointTrail = new ArrayList<>();
    private final Matrix4f lastView = new Matrix4f(), lastProjection = new Matrix4f();
    private Vec3 lastEye;
    private int screenWidth, screenHeight;
    private float partialTick;

    private record Mark(String order, Vec3 position, long tick) {}
    private record ProjectedMark(String order, WorldHudProjection.Point point, float age) {}

    void setTrail(Vec3 at) {
        waypointTrail.clear();
        if (at != null) waypointTrail.add(at);
    }

    void addTrail(Vec3 at) {
        if (at == null) return;
        if (waypointTrail.size() >= 4) return;
        if (!waypointTrail.isEmpty() && waypointTrail.getLast().distanceToSqr(at) < 0.25) return;
        waypointTrail.add(at);
    }

    void clearTrail() { waypointTrail.clear(); }

    /** Mark the position of input just sent, or the position of a selection click. */
    void mark(String order, Vec3 at, long tick) {
        if (at == null || order == null || !(order.equals("move") || order.equals("attack_move") || order.equals("hold")
                || order.equals("attack") || order.equals("select"))) return;
        marks.removeIf(old -> old.order.equals(order) && old.position.distanceToSqr(at) < .25);
        if (marks.size() == MAX_MARKS) marks.removeFirst();
        marks.addLast(new Mark(order, at, tick));
    }

    /** Use the same view, camera origin and GUI dimensions as the entity projection. */
    void capture(Matrix4f view, Matrix4f projection, Vec3 eye, int width, int height, long tick, float partial) {
        lastView.set(view);
        lastProjection.set(projection);
        lastEye = eye;
        screenWidth = width;
        screenHeight = height;
        partialTick = partial;
        projected.clear();
        marks.removeIf(mark -> tick < mark.tick || tick - mark.tick >= LIFETIME);
        for (var mark : marks) {
            var p = mark.position;
            var point = WorldHudProjection.project(view, projection, eye.x, eye.y, eye.z, p.x, p.y, p.z, width, height);
            if (point.onScreen()) projected.add(new ProjectedMark(mark.order, point, tick - mark.tick + partial));
        }
    }

    void clear() {
        marks.clear();
        projected.clear();
        waypointTrail.clear();
        lastEye = null;
    }

    void render(GuiGraphics g, Font font, Map<Integer, WorldHudProjection.Point> points, List<Member> members,
                Predicate<Member> selected, ScreenRectangle viewport) {
        if (viewport.width() <= 0 || viewport.height() <= 0) return;
        g.enableScissor(viewport.left(), viewport.top(), viewport.right(), viewport.bottom());
        try {
            var occupied = new ArrayList<ScreenRectangle>();
            var clusters = new ArrayList<Cluster>();
            int clusterR = clusterRadiusPx(members.size());
            int clusterDistSq = clusterR * clusterR;
            for (var member : members) {
                var point = points.get(member.entityId());
                if (point == null || !point.onScreen() || member.group() < 1 || member.group() > 4) continue;
                int x = Math.round(point.x()), y = Math.round(point.y());
                if (!viewport.containsPoint(x, y)) continue;
                boolean chosen = selected.test(member);
                var body = bodyBounds(member.entityId(), x, y);
                unitMark(g, x, Math.min(viewport.bottom() - 6, body.bottom() - 3), chosen);
                drawCommandAura(g, member, chosen, viewport);
                drawUnitRoute(g, member, x, y, chosen, viewport);
                occupied.add(body);
                Cluster nearest = null;
                int distance = clusterDistSq;
                for (var cluster : clusters) {
                    int dx = x - cluster.x(), dy = y - cluster.y();
                    int next = dx * dx + dy * dy;
                    if (next < distance) { nearest = cluster; distance = next; }
                }
                if (nearest == null) { nearest = new Cluster(); clusters.add(nearest); }
                nearest.add(x, y, body, member.group(), chosen, isDelegatedVisual(member));
            }
            for (var mark : projected) {
                int x = Math.round(mark.point.x()), y = Math.round(mark.point.y());
                if (!viewport.containsPoint(x, y)) continue;
                commandMark(g, mark, x, y);
                if ("attack".equals(mark.order)) {
                    String age = String.format(java.util.Locale.ROOT, "%.1fs", Math.max(0F, mark.age / 20F));
                    int aw = font.width(age) + 4;
                    if (viewport.containsPoint(x + 9, y - 10)) {
                        g.fill(x + 8, y - 11, x + 8 + aw, y - 1, 0xCC281116);
                        g.drawString(font, age, x + 10, y - 10, 0xFFFFB2A8, false);
                    }
                }
                occupied.add(new ScreenRectangle(x - 10, y - 8, 21, 17));
            }
            if (waypointTrail.size() >= 2 && lastEye != null) {
                var trailPts = new ArrayList<int[]>(waypointTrail.size());
                for (var wp : waypointTrail) {
                    var p = WorldHudProjection.project(lastView, lastProjection, lastEye.x, lastEye.y, lastEye.z,
                            wp.x, wp.y, wp.z, screenWidth, screenHeight);
                    trailPts.add(p.onScreen() ? new int[]{Math.round(p.x()), Math.round(p.y())} : null);
                }
                for (int i = 0; i + 1 < trailPts.size(); i++) {
                    var a = trailPts.get(i);
                    var b = trailPts.get(i + 1);
                    if (a == null || b == null) continue;
                    int steps = Math.max(2, (int) (Math.hypot(b[0] - a[0], b[1] - a[1]) / 6));
                    for (int s = 1; s < steps; s++) {
                        int px = a[0] + (b[0] - a[0]) * s / steps;
                        int py = a[1] + (b[1] - a[1]) * s / steps;
                        if (viewport.containsPoint(px, py)) g.fill(px - 1, py - 1, px + 1, py + 1, 0xCC9BEAD0);
                    }
                }
                for (int i = 0; i < trailPts.size(); i++) {
                    var pt = trailPts.get(i);
                    if (pt == null || !viewport.containsPoint(pt[0], pt[1])) continue;
                    String num = Integer.toString(i + 1);
                    int bw = font.width(num) + 6, bh = font.lineHeight + 2;
                    int bx = pt[0] - bw / 2, by = pt[1] - bh / 2;
                    g.fill(bx, by, bx + bw, by + bh, 0xE6182A27);
                    g.renderOutline(bx, by, bw, bh, 0xFF9BEAD0);
                    g.drawString(font, num, bx + 3, by + 1, 0xFFFFE5A8, false);
                }
            }
            // Give an actively selected formation the first available label position.
            clusters.sort((a, b) -> Boolean.compare(b.selected, a.selected));
            for (var cluster : clusters) drawLabel(g, font, cluster, viewport, occupied);
        } finally {
            g.disableScissor();
        }
    }

    /** Protect the model at the current zoom, while keeping the original click point independent. */
    private ScreenRectangle bodyBounds(int entityId, int x, int y) {
        var level = Minecraft.getInstance().level;
        var unit = level == null ? null : level.getEntity(entityId);
        int left = x - 4, right = x + 4, top = y - 4, bottom = y + 4;
        if (unit != null && lastEye != null) {
            var box = unit.getBoundingBox().move(unit.getPosition(partialTick).subtract(unit.position()));
            for (int corner = 0; corner < 8; corner++) {
                var p = WorldHudProjection.project(lastView, lastProjection, lastEye.x, lastEye.y, lastEye.z,
                        (corner & 1) == 0 ? box.minX : box.maxX, (corner & 2) == 0 ? box.minY : box.maxY,
                        (corner & 4) == 0 ? box.minZ : box.maxZ, screenWidth, screenHeight);
                if (!p.inFront() || !Float.isFinite(p.x()) || !Float.isFinite(p.y())) continue;
                int px = Math.clamp(Math.round(p.x()), 0, screenWidth), py = Math.clamp(Math.round(p.y()), 0, screenHeight);
                left = Math.min(left, px);
                right = Math.max(right, px);
                top = Math.min(top, py);
                bottom = Math.max(bottom, py);
            }
        }
        return new ScreenRectangle(left - 1, top - 1, right - left + 3, bottom - top + 3);
    }

    static int clusterRadiusPx(int memberCount) {
        return memberCount > 24 ? 24 : memberCount > 12 ? 18 : 12;
    }

    static float distanceFade(double blocks, boolean chosen) {
        if (chosen || blocks <= 36.0) return 1.0F;
        if (blocks >= 88.0) return 0.0F;
        return (float) ((88.0 - blocks) / 52.0);
    }

    static int applyAlpha(int argb, float factor) {
        int a = Math.clamp(Math.round(((argb >>> 24) & 0xFF) * factor), 0, 255);
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    private void drawUnitRoute(GuiGraphics g, Member member, int sx, int sy, boolean chosen, ScreenRectangle viewport) {
        if (lastEye == null || member.destination() == null) return;
        var dest = member.destination().getBottomCenter();
        float fade = distanceFade(lastEye.distanceTo(dest), chosen);
        if (fade < 0.15F) return;
        var end = WorldHudProjection.project(lastView, lastProjection, lastEye.x, lastEye.y, lastEye.z,
                dest.x, dest.y, dest.z, screenWidth, screenHeight);
        if (!end.onScreen()) return;
        int ex = Math.round(end.x()), ey = Math.round(end.y());
        double dist = Math.hypot(ex - sx, ey - sy);
        if (dist < 10) return;
        int baseColor = chosen ? (0xAA000000 | SELECTED) : (0x66000000 | SwarmHudVisuals.groupColor(member.group()) & 0x00FFFFFF);
        int color = applyAlpha(baseColor, fade);
        int steps = Math.clamp((int) (dist / 7), 2, 24);
        for (int s = 1; s < steps; s++) {
            int px = sx + (ex - sx) * s / steps;
            int py = sy + (ey - sy) * s / steps;
            if (viewport.containsPoint(px, py)) g.fill(px, py, px + 2, py + 2, color);
        }
        if (viewport.containsPoint(ex, ey)) {
            g.fill(ex - 2, ey - 1, ex + 2, ey + 2, color);
        }
    }

    static boolean isDelegatedVisual(Member member) {
        return member != null && "delegate".equals(member.stance()) && member.anchor() != null;
    }

    static int delegationRingColor(boolean chosen, boolean paused) {
        return paused ? 0x889BA8A2 : chosen ? 0xEEFFD978 : 0xCCF2B249;
    }

    private void drawCommandAura(GuiGraphics g, Member member, boolean chosen, ScreenRectangle viewport) {
        if (lastEye == null) return;
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        var unit = level.getEntity(member.entityId());
        if (isDelegatedVisual(member)) {
            drawDelegatedGarrisonOverlay(g, member, unit, chosen, viewport);
            return;
        }
        boolean commander = unit instanceof com.codex.blacklight.entity.ChoirMind choir && choir.arbiter()
                || unit instanceof com.codex.blacklight.entity.BlacklightInfectedHost host && host.isEvolved();
        if (!commander) return;
        var pos = unit.getPosition(partialTick);
        float fade = distanceFade(lastEye.distanceTo(pos), chosen);
        if (fade < 0.15F) return;
        drawWorldRing(g, pos, 16.0, 16, applyAlpha(chosen ? 0xBBFFD18B : 0x77E85D60, fade), viewport);
    }

    private void drawDelegatedGarrisonOverlay(GuiGraphics g, Member member, net.minecraft.world.entity.Entity unit,
                                              boolean chosen, ScreenRectangle viewport) {
        var anchorPos = member.anchor();
        if (anchorPos == null) return;
        var anchorCenter = anchorPos.getBottomCenter();
        float fade = Math.max(0.35F, distanceFade(lastEye.distanceTo(anchorCenter), chosen));
        int ringColor = applyAlpha(delegationRingColor(chosen, member.paused()), fade);
        int postColor = applyAlpha(member.paused() ? 0xAA9BA8A2 : 0xEEFFE08A, fade);
        drawWorldRing(g, anchorCenter, SwarmDelegation.DEFAULT_LEASH, 24, ringColor, viewport);

        // Draw four cardinal street/junction outpost pips around the garrison anchor.
        for (int slot = 0; slot < 4; slot++) {
            var guardSpot = SwarmDelegation.junctionGuardSlot(anchorPos, slot, SwarmDelegation.DEFAULT_LEASH).getBottomCenter();
            var gp = WorldHudProjection.project(lastView, lastProjection, lastEye.x, lastEye.y, lastEye.z,
                    guardSpot.x, guardSpot.y + 0.2, guardSpot.z, screenWidth, screenHeight);
            if (!gp.onScreen()) continue;
            int gx = Math.round(gp.x()), gy = Math.round(gp.y());
            if (!viewport.containsPoint(gx, gy)) continue;
            g.fill(gx - 2, gy, gx + 3, gy + 1, postColor);
            g.fill(gx, gy - 2, gx + 1, gy + 3, postColor);
        }

        // Draw the golden garrison anchor beacon + tether back to the live delegated commander.
        var ap = WorldHudProjection.project(lastView, lastProjection, lastEye.x, lastEye.y, lastEye.z,
                anchorCenter.x, anchorCenter.y + 0.25, anchorCenter.z, screenWidth, screenHeight);
        if (ap.onScreen()) {
            int ax = Math.round(ap.x()), ay = Math.round(ap.y());
            if (viewport.containsPoint(ax, ay)) {
                g.renderOutline(ax - 3, ay - 3, 7, 7, postColor);
                g.fill(ax - 1, ay - 1, ax + 2, ay + 2, ringColor);
                g.fill(ax, ay - 8, ax + 1, ay - 3, postColor);
                g.fill(ax + 1, ay - 8, ax + 4, ay - 7, postColor);
            }
            if (unit != null && unit.isAlive()) {
                var livePos = unit.getPosition(partialTick);
                if (livePos.distanceToSqr(anchorCenter) > 4.0) {
                    var up = WorldHudProjection.project(lastView, lastProjection, lastEye.x, lastEye.y, lastEye.z,
                            livePos.x, livePos.y + 0.25, livePos.z, screenWidth, screenHeight);
                    if (up.onScreen()) {
                        int ux = Math.round(up.x()), uy = Math.round(up.y());
                        int steps = Math.clamp((int) (Math.hypot(ax - ux, ay - uy) / 6), 2, 20);
                        for (int s = 1; s < steps; s++) {
                            int tx = ux + (ax - ux) * s / steps;
                            int ty = uy + (ay - uy) * s / steps;
                            if (viewport.containsPoint(tx, ty)) g.fill(tx, ty, tx + 2, ty + 1, ringColor);
                        }
                    }
                }
            }
        }
    }

    private void drawWorldRing(GuiGraphics g, Vec3 center, double radius, int segments, int ink, ScreenRectangle viewport) {
        int[] prev = null;
        int[] first = null;
        for (int i = 0; i <= segments; i++) {
            double ang = (Math.PI * 2.0 * i) / segments;
            var p = WorldHudProjection.project(lastView, lastProjection, lastEye.x, lastEye.y, lastEye.z,
                    center.x + Math.cos(ang) * radius, center.y + 0.15, center.z + Math.sin(ang) * radius,
                    screenWidth, screenHeight);
            int[] cur = p.onScreen() ? new int[]{Math.round(p.x()), Math.round(p.y())} : null;
            if (i == 0) first = cur;
            int[] target = i == segments ? first : cur;
            if (prev != null && target != null) {
                int mx = (prev[0] + target[0]) / 2, my = (prev[1] + target[1]) / 2;
                if (viewport.containsPoint(prev[0], prev[1])) g.fill(prev[0], prev[1], prev[0] + 2, prev[1] + 2, ink);
                if (viewport.containsPoint(mx, my)) g.fill(mx, my, mx + 1, my + 1, ink);
            }
            prev = target;
        }
    }

    private static void unitMark(GuiGraphics g, int x, int y, boolean chosen) {
        int ink = 0xFF000000 | (chosen ? SELECTED : FRIENDLY);
        if (chosen) {
            g.fill(x - 5, y + 2, x - 4, y + 6, ink);
            g.fill(x - 5, y + 5, x - 2, y + 6, ink);
            g.fill(x + 4, y + 2, x + 5, y + 6, ink);
            g.fill(x + 2, y + 5, x + 5, y + 6, ink);
        } else {
            g.fill(x - 2, y + 4, x + 2, y + 5, 0xB8232B29);
            g.fill(x - 1, y + 4, x + 1, y + 5, ink);
        }
    }

    private static void commandMark(GuiGraphics g, ProjectedMark mark, int x, int y) {
        float age = Math.max(0, mark.age);
        int alpha = Math.clamp(Math.round(Math.min(1, (LIFETIME - age) / 12F) * 245), 0, 245);
        int pulse = Math.max(0, 4 - (int) (age / 2));
        switch (mark.order) {
            case "move", "attack_move" -> {
                int ink = alpha << 24 | ("attack_move".equals(mark.order) ? ENEMY : MOVE);
                int rx = 7 + pulse, ry = 3 + pulse / 2;
                for (int dx = -rx; dx <= rx; dx++) {
                    int dy = Math.round(ry * (1 - Math.abs(dx) / (float) rx));
                    g.fill(x + dx, y - dy, x + dx + 1, y - dy + 1, ink);
                    if (dy > 0) g.fill(x + dx, y + dy, x + dx + 1, y + dy + 1, ink);
                }
                // A short pin at the back of the ground diamond.
                g.fill(x, y - ry - 4, x + 1, y - ry, ink);
                g.fill(x + 1, y - ry - 4, x + 4, y - ry - 3, ink);
            }
            case "attack" -> {
                int ink = alpha << 24 | ENEMY;
                int r = 6 + pulse;
                corners(g, x, y, r, r, 3, ink);
                g.fill(x, y - r - 2, x + 1, y - r + 1, ink);
                g.fill(x, y + r, x + 1, y + r + 3, ink);
            }
            case "hold" -> {
                int ink = alpha << 24 | HOLD;
                corners(g, x, y, 6 + pulse, 4 + pulse / 2, 3, ink);
                g.fill(x - 2, y - 2, x - 1, y + 2, ink);
                g.fill(x + 1, y - 2, x + 2, y + 2, ink);
            }
            case "select" -> corners(g, x, y, 5 + pulse, 5 + pulse, 2, alpha << 24 | SELECT);
        }
    }

    private static void corners(GuiGraphics g, int x, int y, int rx, int ry, int length, int ink) {
        for (int side = -1; side <= 1; side += 2) {
            int edge = x + side * rx;
            int inner = edge - side * (length - 1);
            for (int vertical = -1; vertical <= 1; vertical += 2) {
                int tip = y + vertical * ry;
                int base = tip - vertical * (length - 1);
                g.fill(Math.min(edge, inner), tip, Math.max(edge, inner) + 1, tip + 1, ink);
                g.fill(edge, Math.min(tip, base), edge + 1, Math.max(tip, base) + 1, ink);
            }
        }
    }

    private static final class Cluster {
        private final int[] groups = new int[4];
        private int total, sx, sy;
        private int left = Integer.MAX_VALUE, top = Integer.MAX_VALUE, right = Integer.MIN_VALUE, bottom = Integer.MIN_VALUE;
        private boolean selected, delegated;
        int x() { return sx / total; }
        int y() { return sy / total; }
        void add(int x, int y, ScreenRectangle body, int group, boolean chosen, boolean isDelegated) {
            groups[group - 1]++;
            total++;
            sx += x;
            sy += y;
            left = Math.min(left, body.left());
            top = Math.min(top, body.top());
            right = Math.max(right, body.right());
            bottom = Math.max(bottom, body.bottom());
            selected |= chosen;
            delegated |= isDelegated;
        }
        String label() {
            var text = new StringBuilder();
            if (delegated) text.append("★ ");
            for (int i = 0; i < groups.length; i++) {
                if (groups[i] == 0) continue;
                if (text.length() > (delegated ? 2 : 0)) text.append(" / ");
                text.append(i + 1);
                if (groups[i] > 1) text.append('×').append(groups[i]);
            }
            return text.toString();
        }
    }

    private static void drawLabel(GuiGraphics g, Font font, Cluster cluster, ScreenRectangle viewport,
                                  List<ScreenRectangle> occupied) {
        String text = cluster.label();
        int width = font.width(text) + 7, height = font.lineHeight + 2;
        int x = cluster.x(), y = cluster.y();
        int[][] candidates = {{x - width / 2, cluster.top - height - 2}, {x - width / 2, cluster.bottom + 4},
                {cluster.right + 2, y - height / 2}, {cluster.left - width - 2, y - height / 2},
                {x - width / 2, cluster.top - height * 2 - 4}, {x - width / 2, cluster.bottom + height + 6}};
        for (var pos : candidates) {
            var box = new ScreenRectangle(pos[0], pos[1], width, height);
            if (box.left() < viewport.left() || box.top() < viewport.top()
                    || box.right() > viewport.right() || box.bottom() > viewport.bottom()
                    || occupied.stream().anyMatch(box::overlaps)) continue;
            int ink = 0xFF000000 | (cluster.delegated ? 0xF2C05A : cluster.selected ? SELECTED : FRIENDLY);
            g.fill(box.left(), box.top(), box.right(), box.bottom(), cluster.delegated ? 0xE6262014 : 0xDA171C1C);
            g.fill(box.left(), box.top() + 2, box.left() + 1, box.bottom() - 2, ink);
            g.drawString(font, text, box.left() + 4, box.top() + 1, ink, false);
            occupied.add(box);
            return;
        }
    }
}
