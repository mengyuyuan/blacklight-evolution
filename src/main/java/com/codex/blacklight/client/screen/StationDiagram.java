package com.codex.blacklight.client.screen;

import com.codex.blacklight.infection.StationPlan;
import com.codex.blacklight.registry.ModItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** The three layers and the in-world construction guide use the same slot offsets. */
final class StationDiagram {
    private final ItemStack controller = ModItems.TERRAIN_INHIBITOR.get().getDefaultInstance();
    private final ItemStack tank = ModItems.INHIBITOR_TANK.get().getDefaultInstance();
    private final ItemStack pipe = ModItems.INHIBITOR_CONDUIT.get().getDefaultInstance();
    private final ItemStack[][][] plans = new ItemStack[2][3][25];
    private int orientation;
    private static final int GAP = 6;

    StationDiagram() {
        for (int i = 0; i < 2; i++) {
            plans[i][0][12] = controller;
            int enabled = StationPlan.TANKS | (i == 0 ? StationPlan.EAST_WEST : StationPlan.NORTH_SOUTH);
            for (var slot : StationPlan.SLOTS) if ((enabled & slot.bit()) != 0)
                plans[i][slot.y()][(slot.z() + 2) * 5 + slot.x() + 2] = slot.pipe() ? pipe : tank;
        }
    }

    void rotate() { orientation = 1 - orientation; }
    private static int cell(int w) { return Math.min(19, Math.max(1, (w - GAP * 2) / 15)); }
    int height(int w) { return cell(w) * 5 + 21; }

    String draw(GuiGraphics g, int x, int y, int width, int mx, int my) {
        var font = Minecraft.getInstance().font;
        int size = cell(width);
        int side = size * 5;
        String tip = null;
        for (int row = 0; row < 3; row++) {
            int left = x + row * (side + GAP);
            var label = Component.translatable("ward.blacklight.layer." + row);
            g.fill(left, y, left + side, y + 13, 0xFF223235);
            g.drawCenteredString(font, label, left + side / 2, y + 2, 0xFFBDEEE4);
            for (int i = 0; i < 25; i++) {
                int cx = left + i % 5 * size, cy = y + 14 + i / 5 * size;
                ItemStack stack = plans[orientation][row][i];
                boolean hot = stack != null && mx >= cx && mx < cx + size && my >= cy && my < cy + size;
                int color = stack == null ? 0xFF28272C : stack == pipe ? 0xFF764C2D :
                        stack == tank ? 0xFF176260 : 0xFFA55548;
                g.fill(cx, cy, cx + size - 1, cy + size - 1, hot ? 0xFFECC276 : color);
                if (stack == null) continue;
                if (hot) tip = stack.getHoverName().getString();
                if (size < 8) continue;
                float scale = Math.min(1F, (size - 2) / 16F);
                float gap = (size - 1 - 16 * scale) * .5F;
                g.pose().pushPose();
                try {
                    g.pose().translate(cx + gap, cy + gap, 0);
                    g.pose().scale(scale, scale, 1);
                    g.renderItem(stack, 0, 0);
                } finally { g.pose().popPose(); }
            }
        }
        return tip;
    }
}
