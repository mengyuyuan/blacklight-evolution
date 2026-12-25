package com.codex.blacklight.client;

import com.codex.blacklight.disguise.CapturedSkill;
import com.codex.blacklight.disguise.MorphOrgans;
import com.codex.blacklight.disguise.DisguiseIdentity;
import com.codex.blacklight.disguise.DisguiseSystem;
import com.codex.blacklight.disguise.MorphMovementProfile;
import com.codex.blacklight.disguise.MorphStatsSnapshot;
import com.codex.blacklight.registry.ModAttachments;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

/**
 * Top-right compact morphed skill & stats HUD docked cleanly below DisguiseControls,
 * leaving the bottom hotbar and third-party status HUDs unobstructed.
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
        List<CapturedSkill> skills = identity.activeSkills();
        if (!identity.valid()) return;

        GuiGraphics g = event.getGuiGraphics();
        int sw = g.guiWidth();
        int sh = g.guiHeight();
        long now = mc.level.getGameTime();

        MorphStatsSnapshot stats = identity.profile().stats();
        String quality = Component.translatable(stats.fullCapture()
                ? "hud.blacklight.morph.full_gene"
                : "hud.blacklight.morph.pending_gene").getString();
        MorphMovementProfile.Capabilities caps = ClientMorphState.activeCapabilities(mc.player);
        List<String> badges = new ArrayList<>(4);
        if (caps.fullFlier()) {
            badges.add(Component.translatable("hud.blacklight.morph.badge.fly").getString());
        } else if (caps.glider()) {
            badges.add(Component.translatable("hud.blacklight.morph.badge.glide").getString());
        }
        if (caps.wallClimber()) {
            badges.add(Component.translatable("hud.blacklight.morph.badge.climb").getString());
        }
        if (caps.aquatic() || caps.breatheUnderwater()) {
            badges.add(Component.translatable("hud.blacklight.morph.badge.aqua").getString());
        }
        if (caps.fireproof()) {
            badges.add(Component.translatable("hud.blacklight.morph.badge.fireproof").getString());
        }
        String badgeStrip = badges.isEmpty() ? "" : " [" + String.join("/", badges) + "]";
        String leftMeta = "[" + quality + "]" + badgeStrip;
        String hpText = "HP " + Math.round(mc.player.getMaxHealth());
        int hpW = mc.font.width(hpText);

        int count = Math.min(skills.size(), 6);
        int maxSlots = ApexClientState.maxMorphSkillSlots(mc.player);
        String chgLabel = Component.translatable("hud.blacklight.morph.charging").getString();
        int statusBudget = Math.max(18, mc.font.width(chgLabel) + 4);
        int maxRowW = 0;
        for (int i = 0; i < count; i++) {
            CapturedSkill sk = skills.get(i);
            String kLbl = "[" + MorphKeyRouter.keyLabel(sk.boundKeyCode()) + "]";
            int rowW = 5 + 19 + mc.font.width(kLbl) + 4 + mc.font.width(MorphOrgans.skillName(sk)) + 6 + statusBudget;
            maxRowW = Math.max(maxRowW, rowW);
        }
        int top = Math.max(38, DisguiseControls.hudBottom(mc.player) + 4);
        int gap = (sh - top < 180) ? 2 : 3;
        int preferredCardH = count <= 4 ? 19 : 16;
        int availCardsH = Math.max(40, (sh - 58) - top - 15);
        int maxCardH = count > 0
                ? Math.max(11, (availCardsH - Math.max(0, count - 1) * gap) / count)
                : preferredCardH;
        int cardH = Math.min(preferredCardH, maxCardH);
        int iconSize = Math.min(17, cardH - 2);
        int headerW = mc.font.width(leftMeta) + 6 + hpW;
        int maxPanelW = Math.min(187, Math.max(112, sw / 2 - 4));
        int panelW = Mth.clamp(Math.max(headerW + 10, maxRowW), 112, maxPanelW);
        int right = sw - 8;
        int left = Math.max(8, right - panelW);
        int listTop = top + 13;
        int bottom = count > 0 ? listTop + count * cardH + (count - 1) * gap + 2 : top + 12;

        boolean hint = count > 0 && bottom + 12 <= sh - 36 && MorphKeyRouter.showInteractionHint(mc);
        PrototypeHealthHud.reserve(left - 4, top - 3, right + 3, bottom + (hint ? 13 : 2));
        g.fill(left - 4, top - 3, right + 3, bottom + 2, 0xC8110D12);
        g.fill(left - 4, top - 3, left - 2, bottom + 2, 0xFFD93B48);
        g.fill(left - 2, top - 3, right + 3, top - 2, 0xFF9C2937);
        int hpX = right - hpW - 2;
        int metaBudget = Math.max(16, hpX - (left + 2) - 4);
        g.drawString(mc.font, BlacklightUi.fit(mc.font, leftMeta, metaBudget), left + 2, top, 0xFFF4ECEE, true);
        g.drawString(mc.font, hpText, hpX, top, 0xFFF4ECEE, true);

        if (count == 0) return;
        if (hint) {
            String use = mc.options.keyShift.getTranslatedKeyMessage().getString() + " + "
                    + MorphKeyRouter.keyLabel(com.codex.blacklight.disguise.MorphKeyPool.MOUSE_RIGHT)
                    + "  " + Component.translatable("key.use").getString();
            g.fill(left - 4, bottom + 2, right + 3, bottom + 13, 0xC8110D12);
            g.drawString(mc.font, BlacklightUi.fit(mc.font, use, panelW - 4), left + 2, bottom + 3, 0xFFF4ECEE, true);
        }
        for (int i = 0; i < count; i++) {
            CapturedSkill skill = skills.get(i);
            boolean lockedSlot = i >= maxSlots;
            int x = left;
            int cardY = listTop + i * (cardH + gap);
            long cdTicks = lockedSlot ? 0L : ClientMorphState.cooldownRemainingTicks(i, now);
            boolean holdActive = !lockedSlot && MorphKeyRouter.chargingSlot() == i && cdTicks == 0;
            float prog = holdActive ? MorphKeyRouter.chargeProgress() : 0.0F;
            boolean charging = holdActive && prog > 0.01F;
            int bg = lockedSlot ? 0xB8141016 : (cdTicks > 0 ? 0xD0211317 : 0xD81B1217);
            int border = lockedSlot ? 0xFF4A444C : (charging ? 0xFFFFD166 : (holdActive ? 0xFFE8984C : (cdTicks > 0 ? 0xFF6B3A42 : 0xFFB03140)));
            int stripe = lockedSlot ? 0xFF4A444C : (charging ? 0xFFFFD166 : (holdActive ? 0xFFE8984C : (cdTicks > 0 ? 0xFF6B3A42 : 0xFFE84C52)));

            g.fill(x, cardY, x + panelW, cardY + cardH, bg);
            g.fill(x, cardY, x + 2, cardY + cardH, stripe);
            g.fill(x, cardY, x + panelW, cardY + 1, border);
            g.fill(x, cardY + cardH - 1, x + panelW, cardY + cardH, border);

            String rightLabel = "";
            int rightCol = 0xFFFFD166;
            if (lockedSlot) {
                rightLabel = "S" + com.codex.blacklight.apex.ApexMorphLimits.requiredStageForSlot(i);
                rightCol = 0xFF8C7E82;
            } else if (cdTicks > 0) {
                int effectiveMax = switch (skill.kind()) {
                    case NATIVE_MELEE -> Math.min(skill.cooldownTicks(), 18);
                    case RANGED_MOB -> Math.min(skill.cooldownTicks(), 20);
                    case AI_GOAL -> Mth.clamp(skill.cooldownTicks(), 30, 60);
                    case ANIM_ACTION -> Mth.clamp(skill.cooldownTicks(), 25, 45);
                    default -> skill.cooldownTicks();
                };
                float pct = ClientMorphState.cooldownProgress(i, now, effectiveMax);
                int innerTop = cardY + 1;
                int innerBot = cardY + cardH - 1;
                int innerH = Math.max(1, innerBot - innerTop);
                int hCover = Math.max(1, Math.min(innerH, Math.round(innerH * pct)));
                g.fill(x + 2, innerBot - hCover, x + panelW, innerBot, 0x7A000000);
                rightLabel = ((cdTicks + 19L) / 20L) + "s";
            } else if (charging) {
                int fillW = Math.max(2, Math.round((panelW - 3) * prog));
                rightCol = prog >= 0.99F ? 0xFFFFD166 : 0xFFE85D3F;
                g.fill(x + 2, cardY + cardH - 3, x + 2 + fillW, cardY + cardH - 1, rightCol);
                rightLabel = chgLabel;
            } else if (holdActive) {
                g.fill(x + 2, cardY + cardH - 3, x + 5, cardY + cardH - 1, 0xFFE8984C);
            }

            int textY = cardY + (cardH - 8) / 2;
            int statusW = rightLabel.isEmpty() ? 0 : mc.font.width(rightLabel) + 4;
            String keyRaw = "[" + MorphKeyRouter.keyLabel(skill.boundKeyCode()) + "]";
            String keyText = BlacklightUi.fit(mc.font, keyRaw, Math.min(34, Math.max(18, panelW / 3)));
            int keyW = mc.font.width(keyText);
            SkillArt.captured(g, skill, x + 4, cardY + (cardH - iconSize) / 2, iconSize, !lockedSlot);
            int keyX = x + 6 + iconSize;
            g.drawString(mc.font, keyText, keyX, textY, lockedSlot ? 0xFF7D7075 : 0xFFFFB7AE, false);
            int nameX = keyX + keyW + 4;
            int nameBudget = Math.max(0, (x + panelW - 4 - statusW) - nameX);
            if (nameBudget > 4) {
                String sName = BlacklightUi.fit(mc.font, MorphOrgans.skillName(skill), nameBudget);
                g.drawString(mc.font, sName, nameX, textY, lockedSlot ? 0xFF8C8286 : 0xFFF4ECEE, false);
            }
            if (!rightLabel.isEmpty()) {
                g.drawString(mc.font, rightLabel, x + panelW - mc.font.width(rightLabel) - 4, textY, rightCol, false);
            }
        }
    }
}
