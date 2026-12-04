package com.codex.blacklight.apex;

import com.codex.blacklight.compat.ParasiteSupremacy;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.mode.PrototypeModeSystem;
import com.codex.blacklight.network.ApexPayloads;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModItems;
import com.codex.blacklight.state.BlacklightState;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Server authority for Apex Gene Mode activation, intro protection, and world sky broadcasting. */
@EventBusSubscriber(modid = "blacklight")
public final class ApexService {
    public static final String INTRO_PROTECT_UNTIL_TAG = "BlacklightApexIntroSafeUntil";
    private static volatile List<String> cachedParasiteMods;

    private ApexService() {}

    public static List<String> detectParasiteMods() {
        List<String> cached = cachedParasiteMods;
        if (cached != null) return cached;
        List<String> found = new ArrayList<>();
        try {
            for (var mod : ModList.get().getMods()) {
                String id = mod.getModId();
                if (ParasiteSupremacy.isParasiteNamespace(id)) found.add(id);
            }
        } catch (Throwable ignored) {
            // ModList can be absent in isolated JUnit unit tests.
        }
        found.sort(Comparator.naturalOrder());
        if (found.size() > 12) found = new ArrayList<>(found.subList(0, 12));
        cachedParasiteMods = List.copyOf(found);
        return cachedParasiteMods;
    }

    public static void syncPlayer(ServerPlayer player) {
        if (player == null || player instanceof FakePlayer || player.connection == null) return;
        ApexEvolutionState evo = player.getData(ModAttachments.APEX_EVOLUTION);
        if (evo.plunderStacks() > 0) {
            ApexVirusEngine.applyPlunderAttributes(player, evo);
        }
        ApexWorldData data = ApexWorldData.get(player.server);
        PacketDistributor.sendToPlayer(player, new ApexPayloads.ApexWorldSyncPayload(
                data.active(),
                data.stage(),
                data.effectiveSkyStage(),
                data.lastStageUpAt(),
                detectParasiteMods()));
    }

    public static void broadcastWorld(MinecraftServer server, boolean burst, boolean activationCrescendo) {
        if (server == null) return;
        ApexWorldData data = ApexWorldData.get(server);
        var mods = detectParasiteMods();
        var sync = new ApexPayloads.ApexWorldSyncPayload(
                data.active(), data.stage(), data.effectiveSkyStage(), data.lastStageUpAt(), mods);
        var burstPayload = burst
                ? new ApexPayloads.ApexStageBurstPayload(data.effectiveSkyStage(), activationCrescendo)
                : null;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p instanceof FakePlayer || p.connection == null) continue;
            PacketDistributor.sendToPlayer(p, sync);
            if (burstPayload != null) PacketDistributor.sendToPlayer(p, burstPayload);
        }
    }

    public static void onPlayerLogin(ServerPlayer player) {
        syncPlayer(player);
        if (player instanceof FakePlayer || player.connection == null) return;
        ApexEvolutionState evo = player.getData(ModAttachments.APEX_EVOLUTION);
        if (!evo.introResolved()) {
            triggerIntro(player, false);
        }
    }

    public static void triggerIntro(ServerPlayer player, boolean replay) {
        if (player == null || player instanceof FakePlayer || player.connection == null) return;
        player.getPersistentData().putLong(INTRO_PROTECT_UNTIL_TAG, player.level().getGameTime() + 900L);
        PacketDistributor.sendToPlayer(player, new ApexPayloads.ApexIntroTriggerPayload(detectParasiteMods(), replay));
    }

    public static void handleChoice(ServerPlayer player, boolean activate, boolean awakenPrototype) {
        if (player == null || player instanceof FakePlayer) return;
        player.getPersistentData().remove(INTRO_PROTECT_UNTIL_TAG);
        ApexEvolutionState evo = player.getData(ModAttachments.APEX_EVOLUTION).copy();
        evo.setIntroResolved(true);

        if (activate) {
            ApexWorldData data = ApexWorldData.get(player.server);
            boolean newlyActivated = !data.active();
            if (newlyActivated && (player.server.isSingleplayer() || player.hasPermissions(2) || player.getServer() != null)) {
                data.activate(player.server.overworld().getGameTime(), 1);
            }
            evo.setStage(Math.max(evo.stage(), Math.max(1, data.stage())));
            player.setData(ModAttachments.APEX_EVOLUTION, evo);
            player.syncData(ModAttachments.APEX_EVOLUTION);

            if (awakenPrototype) {
                BlacklightState ps = player.getData(ModAttachments.PLAYER_STATE);
                if (!ps.isInfected()) BlacklightInfectionSystem.awaken(player);
                if (!PrototypeModeSystem.isActive(player)) PrototypeModeSystem.handle(player, true);
            }
            broadcastWorld(player.server, true, newlyActivated);
            player.displayClientMessage(
                    Component.translatable("message.blacklight.apex.activated", data.effectiveSkyStage()), false);
        } else {
            player.setData(ModAttachments.APEX_EVOLUTION, evo);
            player.syncData(ModAttachments.APEX_EVOLUTION);
            ItemStack sample = new ItemStack(ModItems.APEX_GENE_SAMPLE.get());
            if (!player.getInventory().contains(sample) && !player.getInventory().add(sample)) {
                player.drop(sample, false);
            }
            syncPlayer(player);
            player.displayClientMessage(Component.translatable("message.blacklight.apex.deferred"), false);
        }
    }

    @SubscribeEvent
    public static void protectDuringIntro(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer) return;
        long safeUntil = player.getPersistentData().getLong(INTRO_PROTECT_UNTIL_TAG);
        if (safeUntil > player.level().getGameTime()) {
            event.setCanceled(true);
        }
    }
}
