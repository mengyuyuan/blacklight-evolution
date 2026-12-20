package com.codex.blacklight.client.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.ShapedRecipe;

import java.util.ArrayList;
import java.util.List;

import static com.codex.blacklight.client.BlacklightUi.*;

/** Resolve the server's synchronized recipes once per screen, including data pack substitutions. */
record ManualRecipe(ItemStack output, List<ItemStack[]> slots, boolean shaped) {
    static final int HEIGHT = 86;
    static ManualRecipe read(Minecraft mc, String key) {
        if (mc.level == null || !key.matches("[a-z0-9_]+")) return null;
        var id = ResourceLocation.fromNamespaceAndPath("blacklight", key);
        var found = mc.level.getRecipeManager().byKey(id).orElse(null);
        if (found == null || !(found.value() instanceof CraftingRecipe recipe)) return null;
        int width = recipe instanceof ShapedRecipe pattern ? pattern.getWidth() : 3;
        if (width <= 0 || width > 3 || recipe.getIngredients().size() > width * 3) return null;
        var result = recipe.getResultItem(mc.level.registryAccess());
        if (result.isEmpty()) return null;
        var slots = new ArrayList<ItemStack[]>(9);
        for (int i = 0; i < 9; i++) slots.add(new ItemStack[0]);
        int index = 0;
        for (var ingredient : recipe.getIngredients()) {
            int position = index / width * 3 + index % width;
            if (!ingredient.isEmpty()) slots.set(position, ingredient.getItems());
            index++;
        }
        return new ManualRecipe(result, List.copyOf(slots), recipe instanceof ShapedRecipe);
    }

    String name() { return output.getHoverName().getString(); }

    String draw(GuiGraphics g, int x, int y, int w, int mx, int my) {
        var mc = Minecraft.getInstance();
        int step = (int) (net.minecraft.Util.getMillis() / 1100);
        g.fill(x, y, x + w, y + HEIGHT - 3, 0xFF191B21);
        g.fill(x, y, x + w, y + 1, LINE);
        g.drawString(mc.font, fit(mc.font, name(), w - 10), x + 5, y + 5, GOLD, false);
        int ox = x + 5, oy = y + 21;
        String tip = mx >= x && mx < x + w && my >= y && my < y + 17 ? name() : null;
        for (int i = 0; i < 9; i++) {
            var options = slots.get(i);
            var stack = options.length == 0 ? ItemStack.EMPTY : options[Math.floorMod(step, options.length)];
            int sx = ox + i % 3 * 19, sy = oy + i / 3 * 19;
            if (slot(g, sx, sy, stack, mx, my)) tip = stack.getHoverName().getString();
        }
        int resultX = ox + 82;
        g.drawString(mc.font, "→", ox + 62, oy + 23, RED, false);
        if (slot(g, resultX, oy + 19, output, mx, my)) tip = name();
        var rule = LessonCatalog.tr(shaped ? "shaped" : "anywhere");
        for (var part : mc.font.split(Component.literal(rule), Math.max(40, w - 67))) {
            g.drawString(mc.font, part, ox + 59, oy + 41, MUTED, false);
            oy += 10;
            if (oy > y + 31) break;
        }
        return tip;
    }

    private boolean slot(GuiGraphics g, int x, int y, ItemStack stack, int mouseX, int mouseY) {
        boolean hot = !stack.isEmpty() && mouseX >= x && mouseX < x + 17 && mouseY >= y && mouseY < y + 17;
        g.fill(x - 1, y - 1, x + 17, y + 17, hot ? 0xFF695045 : 0xFF33343A);
        if (!stack.isEmpty()) {
            g.renderItem(stack, x, y);
            g.renderItemDecorations(Minecraft.getInstance().font, stack, x, y);
        }
        return hot;
    }
}
