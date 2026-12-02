package com.codex.blacklight.city;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** A commander fighting in person can see the arriving wave without opening the tactical screen. */
@EventBusSubscriber(modid = "blacklight")
public final class HordeFrontHud {
    private static final java.util.Set<UUID> ACTIVE=new java.util.HashSet<>();
    private HordeFrontHud() {}

    @SubscribeEvent public static void update(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount % 20 != 0) return;
        var level = player.serverLevel();
        if (!player.isAlive() || !MilitaryCampaignSystem.supported(level)) {
            hide(player);
            return;
        }
        var data = MilitaryCampaignData.get(level);
        var army = data.hordes.values().stream().flatMap(root->root.wings().stream()).filter(w->w.operation!=null && !w.stationed&&w.travel==0 && StrategicHordeSystem.destination(data,w)!=null)
                .min(java.util.Comparator.comparingDouble(w->player.distanceToSqr(StrategicHordeSystem.destination(data,w).getCenter()))).orElse(null);
        BlockPos target = null;
        if (army != null && army.operation != null) {
            target = StrategicHordeSystem.destination(data,army);
        }
        if (target == null || player.distanceToSqr(target.getCenter()) > 144 * 144) {
            // Fall back to organic R14 Macro-Horde Proxy front (56..140m CrowdProxySimulation vista!)
            var macroFront = HordeHydrationBridge.nearestActiveMacroFront(level, player.position());
            if (macroFront != null && !(player instanceof net.neoforged.neoforge.common.util.FakePlayer)) {
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                        new com.codex.blacklight.network.HordeVistaPayload(
                                level.dimension().location(), macroFront.anchor, macroFront.sectorKey,
                                macroFront.hydrated, macroFront.reserve));
                ACTIVE.add(player.getUUID());
                return;
            }
            hide(player);
            return;
        }
        var center = target.getCenter();
        int live = 0;
        for (UUID id : army.field) {
            if (level.getEntity(id) instanceof BlacklightCommonInfected member && member.isAlive()
                    && member.distanceToSqr(center) <= 96 * 96 && StrategicHordeSystem.onMission(member, army)) live++;
        }
        if(player instanceof net.neoforged.neoforge.common.util.FakePlayer)return;
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,new com.codex.blacklight.network.HordeVistaPayload(
                level.dimension().location(),target,army.operation.getLeastSignificantBits(),live,army.marching));
        ACTIVE.add(player.getUUID());
    }

    private static void hide(ServerPlayer player) {
        if(ACTIVE.remove(player.getUUID())&&player.connection!=null&&!(player instanceof net.neoforged.neoforge.common.util.FakePlayer))
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,new com.codex.blacklight.network.HordeVistaPayload(
                    player.level().dimension().location(),BlockPos.ZERO,0,0,0));
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) ACTIVE.remove(player.getUUID());
    }
    @SubscribeEvent public static void changeWorld(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) hide(player);
    }
    @SubscribeEvent public static void respawn(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer original) hide(original);
    }
}
