package com.codex.blacklight.client;

import com.codex.blacklight.city.CommandAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

/**
 * Contextual 1-line crosshair prompt for physical military field interactions (ConvoySurvey).
 * Completely invisible unless the player is aiming directly at a valid interactive block with matching gear.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class FieldContextHintHud {
    private FieldContextHintHud() {}

    /** Pure hint resolver for offline testing and HUD rendering. */
    public static String resolveHintKey(boolean officer, boolean emptyHand, boolean holdingCompass,
                                        boolean holdingOakFence, boolean smithingTable,
                                        boolean cartographyTable, boolean containerBlock) {
        if (officer && (smithingTable || cartographyTable)) {
            if (holdingCompass) return "hud.blacklight.hint_staff_bench";
            if (emptyHand) return "hud.blacklight.hint_release_bench";
        }
        if (officer && holdingOakFence) {
            return "hud.blacklight.hint_stake_defense";
        }
        if (holdingCompass && containerBlock) {
            return "hud.blacklight.hint_survey_supply";
        }
        return null;
    }

    @SubscribeEvent
    public static void render(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null || mc.options.hideGui
                || mc.player.isSpectator() || ClientSwarmCommands.tactical() || TacticalCameraController.active()) return;
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return;
        var pos = hit.getBlockPos();
        if (pos.distToCenterSqr(mc.player.position()) > 6.5 * 6.5) return;

        ItemStack main = mc.player.getMainHandItem();
        boolean officer = CommandAccess.wearingOfficer(mc.player);
        var state = mc.level.getBlockState(pos);
        boolean smithing = state.is(Blocks.SMITHING_TABLE);
        boolean cartography = state.is(Blocks.CARTOGRAPHY_TABLE);
        boolean container = mc.level.getBlockEntity(pos) instanceof Container;
        String key = resolveHintKey(officer, main.isEmpty(), main.is(Items.COMPASS), main.is(Items.OAK_FENCE),
                smithing, cartography, container);
        if (key == null) return;

        GuiGraphics g = event.getGuiGraphics();
        var font = mc.font;
        String text = Component.translatable(key).getString();
        int tw = font.width(text);
        int cx = g.guiWidth() / 2;
        int y = g.guiHeight() / 2 + 16;
        g.fill(cx - tw / 2 - 5, y - 2, cx + tw / 2 + 5, y + font.lineHeight + 2, 0xB810181C);
        g.fill(cx - tw / 2 - 5, y - 2, cx - tw / 2 - 3, y + font.lineHeight + 2, 0xFF9BE8CC);
        g.drawCenteredString(font, text, cx, y, 0xFFF2ECE2);
    }
}
