package com.codex.blacklight.apex;

import com.codex.blacklight.compat.ParasiteSupremacy;
import com.codex.blacklight.forge.PacketDistributor;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.infection.WorldOutbreakSystem;
import com.codex.blacklight.mode.PrototypeModeSystem;
import com.codex.blacklight.network.ApexPayloads;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModItems;
import com.codex.blacklight.state.BlacklightState;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

/** Server authority for Apex Gene Mode activation, intro protection, and world sky broadcasting. */
@EventBusSubscriber(modid = "blacklight")
public final class ApexService {
    public static final String INTRO_PROTECT_UNTIL_TAG = "BlacklightApexIntroSafeUntil";
    public static final String INTRO_PROTECT_USED_TAG = "BlacklightApexIntroSafeUsed";
    private static final Set<UUID> PENDING_CHOICE = ConcurrentHashMap.newKeySet();
    private static volatile List<String> cachedParasiteMods;

    private ApexService() {}

    public static boolean shouldAutoStartOutbreak(boolean apexActive) { return apexActive; }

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
        ApexWorldData data = ApexWorldData.get(player.server);
        ApexEvolutionState evo = ModAttachments.getData(player, ModAttachments.APEX_EVOLUTION);
        if (evo.worldEpoch() != data.worldEpoch()) {
            evo = new ApexEvolutionState(evo.introResolved(), 0, 0, 0, 0, 0,
                    java.util.Map.of(), 0L, 0L, data.worldEpoch());
            ModAttachments.setData(player, ModAttachments.APEX_EVOLUTION, evo);
        }
        ApexVirusEngine.applyPlunderAttributes(player, data.active() ? evo.plunderStacks() : 0);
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
            if (burstPayload != null) PacketDistributor.sendToPlayer(p, burstPayload);
            PacketDistributor.sendToPlayer(p, sync);
        }
    }

    public static void onPlayerLogin(ServerPlayer player) {
        syncPlayer(player);
        if (player instanceof FakePlayer || player.connection == null) return;
        if (shouldAutoStartOutbreak(ApexWorldData.get(player.server).active())
                && !WorldOutbreakSystem.active(player.serverLevel())) {
            WorldOutbreakSystem.startRemoteOutbreak(player.serverLevel());
        }
        ApexEvolutionState evo = ModAttachments.getData(player, ModAttachments.APEX_EVOLUTION);
        if (!evo.introResolved() && !player.isSpectator()) {
            triggerIntro(player, false);
        }
    }

    public static void triggerIntro(ServerPlayer player, boolean replay) {
        if (player == null || player instanceof FakePlayer || player.connection == null) return;
        PENDING_CHOICE.add(player.getUUID());
        ApexEvolutionState evo = ModAttachments.getData(player, ModAttachments.APEX_EVOLUTION);
        if (!replay && !evo.introResolved() && !player.getPersistentData().getBoolean(INTRO_PROTECT_USED_TAG)) {
            player.getPersistentData().putBoolean(INTRO_PROTECT_USED_TAG, true);
            player.getPersistentData().putLong(INTRO_PROTECT_UNTIL_TAG, player.server.overworld().getGameTime() + 900L);
        }
        PacketDistributor.sendToPlayer(player, new ApexPayloads.ApexIntroTriggerPayload(detectParasiteMods(), replay));
    }

    public static void handleChoice(ServerPlayer player, boolean activate, boolean awakenPrototype) {
        if (player == null || player instanceof FakePlayer || player.connection == null) return;
        if (!PENDING_CHOICE.remove(player.getUUID())) return;
        player.getPersistentData().remove(INTRO_PROTECT_UNTIL_TAG);
        ApexWorldData data = ApexWorldData.get(player.server);
        ApexEvolutionState evo = ModAttachments.getData(player, ModAttachments.APEX_EVOLUTION).copy();
        boolean wasResolved = evo.introResolved();
        evo.setIntroResolved(true);
        evo.setWorldEpoch(data.worldEpoch());

        if (activate) {
            boolean newlyActivated = !data.active();
            boolean canActivateWorld = player.server.isSingleplayerOwner(player.getGameProfile()) || player.hasPermissions(2);
            if (newlyActivated) {
                if (!canActivateWorld) {
                    ModAttachments.setData(player, ModAttachments.APEX_EVOLUTION, evo);
                    if (!wasResolved) {
                        ItemStack sample = new ItemStack(ModItems.APEX_GENE_SAMPLE.get());
                        if (!player.getInventory().contains(sample) && !player.getInventory().add(sample)) {
                            player.drop(sample, false);
                        }
                    }
                    syncPlayer(player);
                    player.displayClientMessage(Component.translatable("message.blacklight.apex.op_required"), false);
                    return;
                }
                data.activate(player.server.overworld().getGameTime(), 1);
            }
            evo.setStage(Math.max(evo.stage(), Math.max(1, data.stage())));
            ModAttachments.setData(player, ModAttachments.APEX_EVOLUTION, evo);

            if (awakenPrototype) {
                BlacklightState ps = ModAttachments.getData(player, ModAttachments.PLAYER_STATE);
                if (!ps.isInfected()) BlacklightInfectionSystem.awaken(player);
                if (!PrototypeModeSystem.isActive(player)) PrototypeModeSystem.handle(player, true);
            }
            if (shouldAutoStartOutbreak(data.active())) {
                WorldOutbreakSystem.startRemoteOutbreak(player.serverLevel());
            }
            if (newlyActivated) {
                broadcastWorld(player.server, true, true);
            } else {
                syncPlayer(player);
            }
            player.displayClientMessage(
                    Component.translatable("message.blacklight.apex.activated", data.effectiveSkyStage()), false);
        } else {
            ModAttachments.setData(player, ModAttachments.APEX_EVOLUTION, evo);
            if (!wasResolved) {
                ItemStack sample = new ItemStack(ModItems.APEX_GENE_SAMPLE.get());
                if (!player.getInventory().contains(sample) && !player.getInventory().add(sample)) {
                    player.drop(sample, false);
                }
            }
            syncPlayer(player);
            player.displayClientMessage(Component.translatable("message.blacklight.apex.deferred"), false);
        }
    }

    @SubscribeEvent
    public static void protectDuringIntro(LivingAttackEvent event) {
        if (event.getSource().getEntity() instanceof ServerPlayer attacker && !(attacker instanceof FakePlayer)) {
            attacker.getPersistentData().remove(INTRO_PROTECT_UNTIL_TAG);
        }
        if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer) return;
        if (com.codex.blacklight.combat.CrossModCombat.administrative(event.getSource())) return;
        long safeUntil = player.getPersistentData().getLong(INTRO_PROTECT_UNTIL_TAG);
        if (safeUntil > player.server.overworld().getGameTime()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onPlayerDeath(net.minecraftforge.event.entity.living.LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !(player instanceof FakePlayer)) {
            player.getPersistentData().remove(INTRO_PROTECT_UNTIL_TAG);
            PENDING_CHOICE.remove(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onPlayerRespawn(net.minecraftforge.event.entity.player.PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !(player instanceof FakePlayer) && player.connection != null) {
            player.getPersistentData().remove(INTRO_PROTECT_UNTIL_TAG);
            ApexEvolutionState evo = ModAttachments.getData(player, ModAttachments.APEX_EVOLUTION);
            if (!evo.introResolved() && !player.isSpectator()) {
                triggerIntro(player, false);
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() != null) {
            PENDING_CHOICE.remove(event.getEntity().getUUID());
        }
    }

    @SubscribeEvent
    public static void onServerStopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        PENDING_CHOICE.clear();
    }
}
