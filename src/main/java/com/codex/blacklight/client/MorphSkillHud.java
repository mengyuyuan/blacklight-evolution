package com.codex.blacklight.client;

import com.codex.blacklight.disguise.CapturedSkill;
import com.codex.blacklight.disguise.DisguiseIdentity;
import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.disguise.MorphStatsSnapshot;
import com.codex.blacklight.registry.ModAttachments;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

/**
 * Bottom-right morphed skill & stats HUD shown ONLY while actively morphed (avoids top-left HUD overlap).
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class MorphSkillHud {
    private MorphSkillHud() {}

    @SubscribeEvent
    public static void render(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null
                || mc.options.hideGui || !DisguiseSystem.active(mc.player)) {
            return;
        }
        DisguiseIdentity identity = ModAttachments.getData(mc.player, ModAttachments.DISGUISE_IDENTITY);
        List<CapturedSkill> skills = identity.profile().skills();
        if (!identity.valid()) return;

        GuiGraphics g = event.getGuiGraphics();
        int sw = g.guiWidth();
        int sh = g.guiHeight();
        long now = mc.level.getGameTime();

        MorphStatsSnapshot stats = identity.profile().stats();
        String quality = stats.fullCapture() ? "完整基因" : "基础基因";
        String name = identity.displayName().getString();
        String header = name + " [" + quality + "]  HP " + Math.round(mc.player.getMaxHealth());

        int count = Math.min(skills.size(), 6);
        int cardW = 54;
        int gap = 4;
        int totalW = Math.max(mc.font.width(header) + 12, count * cardW + Math.max(0, count - 1) * gap);
        int right = sw - 10;
        int left = right - totalW;
        int bottom = sh - 12;
        int cardH = 30;
        int top = bottom - (count > 0 ? cardH + 16 : 16);

        g.fill(left - 4, top - 3, right + 4, bottom + 3, 0xAA120D10);
        g.fill(left - 4, top - 3, right + 4, top - 2, 0xFF8C2432);
        g.drawString(mc.font, header, left + 2, top, 0xFFEFE6E8, true);

        if (count == 0) return;
        int rowStart = right - (count * cardW + (count - 1) * gap);
        int cardY = top + 14;
        for (int i = 0; i < count; i++) {
            CapturedSkill skill = skills.get(i);
            int x = rowStart + i * (cardW + gap);
            boolean locked = false;
            long cdTicks = ClientMorphState.cooldownRemainingTicks(i, now);
            int bg = cdTicks > 0 ? 0xCC26141A : 0xCC1E1015;
            int border = cdTicks > 0 ? 0xFF6B3A42 : 0xFFA62C3B;
            g.fill(x, cardY, x + cardW, cardY + cardH, bg);
            g.fill(x, cardY, x + cardW, cardY + 1, border);
            g.fill(x, cardY + cardH - 1, x + cardW, cardY + cardH, border);

            String keyText = "[" + MorphKeyRouter.keyLabel(skill.boundKeyCode()) + "]";
            g.drawString(mc.font, keyText, x + 3, cardY + 3, 0xFFFFB7AE, false);

            String sName = trimToWidth(mc.font, skill.displayName(), cardW - 6);
            g.drawString(mc.font, sName, x + 3, cardY + 15, 0xFFEDE2E4, false);

            if (cdTicks > 0) {
                float pct = Math.min(1.0F, (float) cdTicks / Math.max(1.0F, skill.cooldownTicks()));
                int hCover = Math.max(1, Math.round(cardH * pct));
                g.fill(x, cardY + cardH - hCover, x + cardW, cardY + cardH, 0x77000000);
                String secStr = ((cdTicks + 19L) / 20L) + "s";
                g.drawString(mc.font, secStr, x + cardW - mc.font.width(secStr) - 3, cardY + 3, 0xFFFFD166, false);
            } else if (MorphKeyRouter.chargingSlot() == i) {
                float prog = MorphKeyRouter.chargeProgress();
                if (prog > 0.01F) {
                    int fillW = Math.max(2, Math.round((cardW - 2) * prog));
                    int barCol = prog >= 0.99F ? 0xFFFFD166 : 0xFFE85D3F;
                    g.fill(x + 1, cardY + cardH - 4, x + 1 + fillW, cardY + cardH - 1, barCol);
                    g.drawString(mc.font, "蓄力", x + cardW - mc.font.width("蓄力") - 2, cardY + 3, barCol, false);
                }
            }
        }
    }

    private static String trimToWidth(net.minecraft.client.gui.Font font, String s, int maxPx) {
        if (s == null || font.width(s) <= maxPx) return s == null ? "" : s;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            sb.append(s.charAt(i));
            if (font.width(sb + "..") > maxPx) {
                if (sb.length() > 1) sb.setLength(sb.length() - 1);
                return sb + "..";
            }
        }
        return s;
    }
}
