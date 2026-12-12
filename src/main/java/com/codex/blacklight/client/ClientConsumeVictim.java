package com.codex.blacklight.client;

import com.codex.blacklight.combat.ConsumeSystem;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.forge.PacketDistributor;
import com.codex.blacklight.network.PvpStrugglePayload;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

/** Handles victim-side jump struggle input and actionbar hints while gripped by another player. */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class ClientConsumeVictim {
    private static boolean jumpWasDown;
    private static long lastHintTick = Long.MIN_VALUE;

    private ClientConsumeVictim() {}

    public static void clearClientState() {
        jumpWasDown = false;
        lastHintTick = Long.MIN_VALUE;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || mc.level == null) {
            clearClientState();
            return;
        }
        if (!ConsumeSystem.isHeldVictim(player)) {
            jumpWasDown = false;
            return;
        }
        ConsumeVisual visual = ModAttachments.peekData(player, ModAttachments.CONSUME_VISUAL, ConsumeVisual.EMPTY);
        player.setDeltaMovement(0.0D, 0.0D, 0.0D);
        player.fallDistance = 0.0F;
        if (ConsumeVisual.holding(visual.stage())) {
            boolean jumpDown = SkillBindings.down(mc.options.keyJump);
            if (jumpDown && !jumpWasDown && mc.screen == null) {
                PacketDistributor.sendToServer(PvpStrugglePayload.INSTANCE);
            }
            jumpWasDown = jumpDown;
            long now = mc.level.getGameTime();
            if (now - lastHintTick >= 15L) {
                lastHintTick = now;
                player.displayClientMessage(
                        Component.translatable("message.blacklight.pvp_struggle_hint", Component.keybind("key.jump")),
                        true);
            }
        } else {
            jumpWasDown = false;
        }
    }

    @SubscribeEvent
    public static void lockVictimInput(net.minecraftforge.client.event.MovementInputUpdateEvent event) {
        if (!ConsumeSystem.isHeldVictim(event.getEntity())) return;
        var input = event.getInput();
        input.forwardImpulse = 0.0F;
        input.leftImpulse = 0.0F;
        input.up = false;
        input.down = false;
        input.left = false;
        input.right = false;
        input.jumping = false;
        input.shiftKeyDown = false;
    }
}
