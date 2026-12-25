package com.codex.blacklight.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

/** Pixel art + thin functional accents shared by Blacklight menus. Coordinates are GUI pixels. */
public final class MenuSkin {
    private MenuSkin() {}
    private static final ResourceLocation ATLAS = ResourceLocation.fromNamespaceAndPath("blacklight", "textures/gui/strain.png");
    public static final int SCARLET = 0xFFF16D61, AMBER = 0xFFFFC681, ICE = 0xFF8CDBEA;
    public static final int SELECTED = 96, INACTIVE = 128, RUBY = 160, GOLD = 224;
    public static final int LOCK = 23, KNOWN = 24, STAR = 26;

    private static void vertex(VertexConsumer quad, Matrix4f m, int x, int y, int color, float u, float v) {
        quad.addVertex(m, x, y, 0).setColor(color).setUv(u, v).setLight(0xF000F0);
    }

    // Tinted, full-bright GUI quads. Do not leak shader color or blend state into previews.
    private static void sprite(GuiGraphics g, int x, int y, int w, int h,
                               int u, int v, int sw, int sh, int color) {
        sprite(g, ATLAS, 512, 512, x, y, w, h, u, v, sw, sh, color);
    }

    static void sprite(GuiGraphics g, ResourceLocation atlas, float aw, float ah,
                       int x, int y, int w, int h, int u, int v, int sw, int sh, int color) {
        if (w <= 0 || h <= 0 || (color >>> 24) == 0) return;
        var quad = g.bufferSource().getBuffer(RenderType.text(atlas));
        var m = g.pose().last().pose();
        float l = u / aw, t = v / ah, r = (u + sw) / aw, b = (v + sh) / ah;
        vertex(quad, m, x, y, color, l, t);
        vertex(quad, m, x, y + h, color, l, b);
        vertex(quad, m, x + w, y + h, color, r, b);
        vertex(quad, m, x + w, y, color, r, t);
    }

    public static int tint(int color, float alpha) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, Math.round(255 * alpha))) << 24);
    }
    public static void veins(GuiGraphics g, int x, int y, int w, int h, float opacity) {
        sprite(g, x, y, w, h, 0, 0, 256, 96, tint(-1, opacity));
    }
    public static void ribbon(GuiGraphics g, int x, int y, int w, int h, float opacity) {
        sprite(g, x, y, w, h, 256, 224, 256, 32, tint(-1, opacity));
    }
    public static void horizon(GuiGraphics g, int x, int y, int w, int h, boolean active, float alpha) {
        sprite(g, x, y, w, h, active ? 0 : 256, 256, 256, 64, tint(-1, alpha));
    }
    public static void specimen(GuiGraphics g, int x, int y, int w, int h, float alpha) {
        sprite(g, x, y, w, h, 128, 320, 256, 96, tint(-1, alpha));
    }
    public static void hub(GuiGraphics g, int cx, int cy, int radius) {
        sprite(g, cx - radius, cy - radius, radius * 2, radius * 2, 0, 320, 128, 128, -1);
        g.flush();
    }
    public static void centered(GuiGraphics g, net.minecraft.client.gui.Font font, String name,
                                int cx, int y, int width, int color) {
        int measured = Math.min(width, font.width(name));
        label(g, font, name, cx - measured / 2, y, width, color);
    }
    public static void seal(GuiGraphics g, int x, int y, int size, int variant) {
        sprite(g, x, y, size, size, 256, 64 * variant, 64, 64, -1);
    }
    public static void crown(GuiGraphics g, int cx, int cy, int radius, float opacity) {
        sprite(g, cx - radius, cy - radius, 2 * radius, 2 * radius, 320, 0, 192, 192, tint(-1, opacity));
    }
    public static void plate(GuiGraphics g, int x, int y, int w, int h, int kind) {
        sprite(g, x, y, w, h, 0, kind, 256, 32, -1);
    }
    public static void icon(GuiGraphics g, int index, int x, int y, int size, boolean selected) {
        sprite(g, x, y, size, size, index * 16, selected ? 208 : 192, 16, 16, -1);
    }
    public static void corners(GuiGraphics g, int x, int y, int r, int b, int color) {
        int len = Math.min(6, Math.min(r - x, b - y) / 3);
        if (len <= 0) return;
        g.fill(x, y, x + len, y + 1, color);
        g.fill(x, y + 1, x + 1, y + len, color);
        g.fill(r - len, y, r, y + 1, color);
        g.fill(r - 1, y + 1, r, y + len, color);
        g.fill(x, b - 1, x + len, b, color);
        g.fill(x, b - len, x + 1, b - 1, color);
        g.fill(r - len, b - 1, r, b, color);
        g.fill(r - 1, b - len, r, b - 1, color);
    }
    public static void glint(GuiGraphics g, int x, int y, int width, MenuMotion motion, int color) {
        float t = motion.sweep();
        if (t >= 1 || width < 8) return;
        int length = Math.min(34, width / 3);
        int front = Math.round((width + length) * t);
        for (int i = 0; i < 4; i++) {
            int l = Math.max(0, front - length * (i + 1) / 4);
            int r = Math.min(width, front - length * i / 4);
            if (l < r) g.fill(x + l, y, x + r, y + 1, tint(color, motion.strength() * (1 - i * .23F)));
        }
    }
    /** Preserve a compact translated label at up to 20% reduction before clipping it. */
    public static void label(GuiGraphics g, net.minecraft.client.gui.Font font, String text,
                             int x, int y, int width, int color) {
        if (width < 4) return;
        int length = font.width(text);
        if (length <= width) {
            g.drawString(font, text, x, y, color, false);
            return;
        }
        float scale = Math.max(.80F, (float) width / length);
        g.pose().pushPose();
        g.pose().translate(x, y + (1 - scale) * 4.5F, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, BlacklightUi.fit(font, text, (int) (width / scale)), 0, 0, color, false);
        g.pose().popPose();
    }
    public static void button(GuiGraphics g, int x, int y, int w, int h, boolean active, boolean hover,
                              boolean focus, MenuMotion motion) {
        plate(g, x, y, w, h, !active ? INACTIVE : hover ? SELECTED : RUBY);
        int accent = !active ? 0xFF42434C : hover ? 0xFFFF9D87 : 0xFF8E5456;
        if (hover) g.fill(x, y, x + w, y + h, tint(SCARLET, .17F * motion.focus()));
        g.fill(x, y, x + w, y + 1, accent);
        g.fill(x, y + h - 1, x + w, y + h, 0xFF101115);
        if (hover) {
            int len = Math.round((h - 2) * motion.focus());
            g.fill(x, y + 1, x + 2, y + 1 + len, SCARLET);
            g.fill(x + w - 2, y + h - 1 - len, x + w, y + h - 1, SCARLET);
            glint(g, x, y, w, motion, 0xFFFFE1AF);
        }
        if (motion.flash() > 0) g.fill(x, y, x + w, y + h, tint(0xFFFF9C7A, motion.flash() * .26F));
        if (focus) g.renderOutline(x, y, w, h, 0xFFFFB69D);
    }
}
