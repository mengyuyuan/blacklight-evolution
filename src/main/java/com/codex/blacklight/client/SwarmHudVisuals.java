package com.codex.blacklight.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** Pixel-aligned command deck controls. Input, focus traversal and narration stay with the vanilla button. */
final class SwarmHudVisuals {
    private static final int WARM_WHITE = 0xFFF3EAE0, AMBER = 0xFFF3C381, CORAL = 0xFFF09686;
    private static final int MUTED = 0xFF9B9390;
    private SwarmHudVisuals() {}

    static Button button(Component message, Button.OnPress onPress, String icon) {
        return new CommandButton(message,onPress,icon);
    }
    static void organic(Button b,boolean value){if(b instanceof CommandButton c)c.organic=value;}
    static void readingScale(Button b,float scale){if(b instanceof CommandButton c)c.readingScale=scale;}

    /** A negative or nonfinite health ratio means that health has not been observed. */
    static void style(Button button, boolean selected, Integer group, int count, float healthRatio) {
        if (button instanceof CommandButton control) {
            control.selected = selected;
            control.group = group == null ? 0 : group;
            control.count = Math.max(0, count);
            control.health = Float.isFinite(healthRatio) && healthRatio >= 0 ? Math.min(1, healthRatio) : -1;
        }
    }

    /** Opaque ARGB for a squad number, stripe or world annotation. */
    static int groupColor(int group) {
        return switch (group) {
            case 1 -> CORAL;
            case 2 -> AMBER;
            case 3 -> 0xFF99D7C6;
            case 4 -> 0xFFC3ABDF;
            default -> WARM_WHITE;
        };
    }

    static void panel(GuiGraphics g, int left, int top, int right, int bottom) {
        if (right - left < 18 || bottom - top < 12) return;
        int width=right-left,height=bottom-top;
        g.fill(left+2,top+2,right-2,bottom-2,0xd9151115);
        g.fill(left+2,top+2,right-2,top+4,0xffd85349);
        g.fill(left+2,top+4,left+4,bottom-2,0xff754049);
        g.fill(left+4,bottom-4,right-2,bottom-2,0xff362229);
        int corner=Math.min(10,Math.min(width/4,height/3));
        g.hLine(left,left+corner,top,0xffffaa7d);
        g.vLine(left,top,top+corner,0xffffaa7d);
        g.hLine(right-corner,right-1,top,0xffffaa7d);
        g.vLine(right-1,top,top+corner,0xffffaa7d);
        g.hLine(left,left+corner,bottom-1,0xff754049);
        g.vLine(left,bottom-corner,bottom-1,0xff754049);
        g.hLine(right-corner,right-1,bottom-1,0xff754049);
        g.vLine(right-1,bottom-corner,bottom-1,0xff754049);
        int pulse=Math.floorMod(Minecraft.getInstance().level==null?0:
                (int)Minecraft.getInstance().level.getGameTime(),80);
        int signal=left+6+(width-14)*pulse/80;
        g.fill(signal,bottom-3,Math.min(right-5,signal+4),bottom-2,0xfff09686);
    }

    private static final class CommandButton extends Button {
        private final Glyph glyph;
        private final CommandArt emblem;
        private boolean selected,organic;
        private int group, count;
        private float health = -1;
        private float readingScale=1;

        CommandButton(Component message, Button.OnPress onPress, String symbol) {
            super(0, 0, 54, 18, message, onPress, DEFAULT_NARRATION);
            this.glyph=Glyph.forName(symbol);
            this.emblem=switch(symbol){case "nerve"->CommandArt.PROTOTYPE;case "hq"->CommandArt.HQ;case "post"->CommandArt.POST;
                case "radio"->CommandArt.RADIO;case "supply"->CommandArt.SUPPLY;case "atlas"->CommandArt.ATLAS;case "link"->CommandArt.LINK;default->null;};
        }

        @Override protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            if (w < 1 || h < 1 || alpha <= .02F) return;
            boolean hover = active && isHovered(), focus = active && isFocused();
            int fill=selected?CommandDesk.PAPER:!active?0xff252e30:hover||focus?0xff3e5355:0xff2c3d40;
            if(organic)fill=selected?0xffa82936:!active?0xff2e2124:hover||focus?0xff67252d:0xff42242b;
            g.fill(x,y,x+w,y+h,fade(fill));
            if(selected)g.fill(x,y+h-2,x+w,y+h,fade(organic?CORAL:CommandDesk.AMBER));
            if(focus)g.renderOutline(x,y,w,h,fade(WARM_WHITE));

            var font = Minecraft.getInstance().font;
            g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
            try {
                if (group > 0) drawSquad(g, font, x, y, w, h);
                else if(readingScale==1)drawAction(g, font, x, y, w, h);
                else{
                    g.pose().pushPose();
                    try{
                        g.pose().translate(x,y,0);
                        g.pose().scale(readingScale,readingScale,1);
                        drawAction(g,font,0,0,Math.round(w/readingScale),Math.round(h/readingScale));
                    }finally{g.pose().popPose();}
                }
            } finally {
                g.disableScissor();
            }
        }

        private void drawAction(GuiGraphics g, Font font, int x, int y, int w, int h) {
            Glyph icon = glyph == Glyph.TACTICAL && selected ? Glyph.BODY : glyph;
            int ink = selected&&!organic?CommandDesk.INK_ON_PAPER:active ? WARM_WHITE : MUTED;
            int accent = selected?(organic?WARM_WHITE:CommandDesk.INK_ON_PAPER):!active ? 0xFF8D8387 : isHoveredOrFocused() ? AMBER
                    : icon == Glyph.ATTACK || icon == Glyph.RELEASE ? CORAL : 0xFFE0B6A6;
            int padding = w < 50 ? 3 : 4;
            int left = x + padding + (selected ? 1 : 0);
            if(emblem!=null){
                emblem.draw(g,left,y+(h-13)/2,13,accent);left+=15;
            }else if (icon != Glyph.NONE) {
                icon.draw(g, left, y + (h - 9) / 2, fade(accent));
                left += 12;
            }
            int right = x + w - padding;
            if (right <= left) return;
            int baseline = y + (h - font.lineHeight) / 2 + 1;
            if (font.width(getMessage()) <= right - left) {
                g.drawString(font, getMessage(), left, baseline, fade(ink), false);
            } else if (readingScale==1 && isHoveredOrFocused() && active) {
                renderScrollingString(g, font, getMessage(), left, y + 1, right, y + h - 1, fade(ink));
            } else {
                String end = "…";
                String text = font.plainSubstrByWidth(getMessage().getString(), Math.max(0, right - left - font.width(end)));
                g.drawString(font, text + end, left, baseline, fade(ink), false);
            }
        }

        private void drawSquad(GuiGraphics g, Font font, int x, int y, int w, int h) {
            int tint = groupColor(group);
            int ink = !active || count == 0 ? MUTED : WARM_WHITE;
            boolean meter = h >= 15 && w >= 22 && (count == 0 || health >= 0);
            int row = y + Math.max(1, (h - font.lineHeight - (meter ? 3 : 0)) / 2);
            int left = x + (selected ? 5 : 4), right = x + w - 4;
            if (w >= 27) {
                g.fill(left, row + 1, left + 2, row + font.lineHeight - 1, fade(active ? tint : MUTED));
                left += 4;
            }
            String number = Integer.toString(group);
            g.drawString(font, number, left, row, fade(active ? tint : MUTED), false);
            String total = "×" + count;
            if (left + font.width(number) + 2 + font.width(total) <= right) {
                g.drawString(font, total, right - font.width(total), row, fade(ink), false);
            }
            if (meter) {
                int start = x + 4, end = x + w - 4, top = y + h - 4;
                g.fill(start, top, end, top + 2, fade(0xFF50464A));
                if (count > 0 && health > 0) {
                    int pixels = Math.max(1, Math.round((end - start) * health));
                    int color = !active ? MUTED : health <= .25F ? 0xFFFF8477 : health <= .5F ? AMBER : tint;
                    g.fill(start, top, start + pixels, top + 2, fade(color));
                }
            }
        }

        private int fade(int argb) {
            return Math.round((argb >>> 24) * Math.clamp(alpha, 0F, 1F)) << 24 | argb & 0xFFFFFF;
        }
    }

    /** Horizontal runs are compiled once; icon silhouettes remain crisp at every integer GUI scale. */
    private enum Glyph {
        HOST(
                "...###...", "...#.#...", "...###...", "....#....", ".#######.",
                ".#..#..#.", "##..#..##", "##.###.##", "........."),
        DIRECT(
                "#........", "##.......", "###......", "####.....", "#####....",
                "###......", "#.##.....", "...##....", "........."),
        AUTO(
                "....#....", "..#.#.#..", ".##.#.##.", "..#####..", "....#....",
                "...###...", "..#.#.#..", ".#..#..#.", "........."),
        STANCE_GUARD(
                "..#####..", ".#.....#.", ".#..#..#.", ".#.###.#.", ".#..#..#.",
                "..#...#..", "...#.#...", "....#....", "........."),
        STANCE_DEFEND(
                "..##.##..", ".#######.", ".#.....#.", ".#..#..#.", ".#.....#.",
                ".#######.", "...#.#...", "..##.##..", "........."),
        STANCE_ADVANCE(
                "..#...#..", "...#...#.", "....#...#", "...#...#.", "..#...#..",
                ".#...#...", "##..##...", ".........", "........."),
        STANCE_RESUME(
                ".###.....", "#...#....", "#....#...", "#..####..", ".........",
                "...##....", "...####..", "...##....", "........."),
        STANCE_OFF(
                "...#.#...", "..#...#..", ".#.....#.", ".#.....#.", ".#.....#.",
                "..#...#..", "...###...", ".........", "........."),
        MAP(
                ".##...##.", ".#.###.#.", ".#..#..#.", ".#..#..#.", ".#..#..#.",
                ".#..#..#.", ".#.###.#.", ".##...##.", "........."),
        FOLLOW (
                ".........", ".#...#...", "..#...#..", "...#...#.", "....#...#",
                "...#...#.", "..#...#..", ".#...#...", "........."),
        HOLD (
                ".........", "..##.##..", "..##.##..", "..##.##..", "..##.##..",
                "..##.##..", "..##.##..", "..##.##..", "........."),
        MOVE (
                ".........", "...#####.", "......##.", ".....#.#.", "....#..#.",
                "...#...#.", "..#......", ".#.......", "........."),
        ATTACK (
                "....#....", ".##.#.##.", ".#.....#.", ".........", "##..#..##",
                ".........", ".#.....#.", ".##.#.##.", "....#...."),
        RECRUIT (
                ".........", "..##.....", "..##.....", "......#..", ".####.###",
                ".####.#..", ".####....", ".........", "........."),
        GROUP (
                ".........", ".##..##..", ".##..##..", ".........", "####.####",
                ".##...##.", ".##...##.", ".........", "........."),
        RELEASE (
                ".........", ".###.....", ".#....#..", ".#.....#.", ".#..#####",
                ".#.....#.", ".#....#..", ".###.....", "........."),
        TACTICAL (
                "..#####..", ".#.....#.", "#..#....#", "#.......#", "#....#..#",
                "#.......#", "#.#.....#", ".#.....#.", "..#####.."),
        EXPEDITION (
                ".........", ".######..", ".#####...", ".######..", ".#.......",
                ".#....#..", ".#...#...", ".#..#....", "........."),
        SELECT (
                "###...###", "#.......#", "#.......#", "...#.....", "...##....",
                "...###...", "#..##...#", "#....#..#", "###...###"),
        MORE (
                ".........", ".........", ".........", ".........", "##.##.##.",
                "##.##.##.", ".........", ".........", "........."),
        BODY (
                ".........", "...###...", "...###...", "....#....", "..#####..",
                 ".#.....#.", ".#.....#.", "..#####..", "........."),
        WORKS("...##....","..####...","...###...","....#.#..","...#...#.","..#.....#",".#.......",".........","........."),
        REFIT(".######..",".....###.","......#..",".........","..#......",".###.....","..######.",".........","........."),
        WINGS("....#....","....#....","..#####..","#########","..#####..","....#....","...###...","..#.#.#..","........."),
        FRENZY(".#...#.#.","..#.#.#..","...###...","..#####..",".#..#..#.","#...#...#","..#...#..",".#.....#.","........."),
        AMBUSH("...###...","..#...#..",".#..#..#.","#..###..#",".#..#..#.","..#...#..","...###...","....#....","........."),
        NONE();

        private record Run(int x, int y, int width) {}
        private final List<Run> runs = new ArrayList<>();

        Glyph(String... rows) {
            for (int y = 0; y < rows.length; y++) {
                String row = rows[y];
                for (int x = 0; x < row.length();) {
                    if (row.charAt(x) != '#') { x++; continue; }
                    int start = x++;
                    while (x < row.length() && row.charAt(x) == '#') x++;
                    runs.add(new Run(start, y, x - start));
                }
            }
        }

        static Glyph forName(String name) {
            if (name == null) return NONE;
            if ("attack_move".equals(name)) return ATTACK;
            if ("stance_delegate".equals(name)) return STANCE_DEFEND;
            try { return valueOf(name.toUpperCase(Locale.ROOT)); }
            catch (IllegalArgumentException unused) { return NONE; }
        }

        void draw(GuiGraphics g, int x, int y, int color) {
            for (var run : runs) g.fill(x + run.x, y + run.y, x + run.x + run.width, y + run.y + 1, color);
        }
    }
}
