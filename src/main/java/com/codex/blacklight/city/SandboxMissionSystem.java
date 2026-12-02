package com.codex.blacklight.city;

import com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind;
import com.codex.blacklight.city.WardSimRules.WardState;
import com.codex.blacklight.infection.BuildingInfectionData;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Dynamic Sandbox Tactical Mission Chain (R13-H):
 * Gives sandbox players concrete, reactive city objectives driven by live WardSimLedger & outbreak conditions
 * (Rescue Citizens, Destroy Hive, Reinforce Checkpoint, Deliver Rations) with real completion rewards.
 */
@EventBusSubscriber(modid = "blacklight")
public final class SandboxMissionSystem {
    public enum MissionKind {
        RESCUE_SAFEHOUSE,
        DESTROY_HIVE,
        HOLD_CHECKPOINT,
        SUPPLY_RUN;

        public String key() { return name().toLowerCase(Locale.ROOT); }
    }

    public static final long COMPLETION_COOLDOWN_TICKS = 1200L; // 60s anti-farm cooldown between sandbox missions

    public record ActiveMission(MissionKind kind, BlockPos target, long assignedAt, int baselineMetric) {}

    private static final Map<ServerLevel, Map<UUID, ActiveMission>> ACTIVE = new WeakHashMap<>();
    private static final Map<ServerLevel, Map<UUID, Long>> COOLDOWN_UNTIL = new WeakHashMap<>();

    private SandboxMissionSystem() {}

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        ACTIVE.clear();
        COOLDOWN_UNTIL.clear();
    }

    /** Pure headless-testable mission selector matching current urban crisis conditions. */
    public static MissionKind recommendMission(WardState state, boolean hasActiveHive, boolean hasCheckpoint) {
        if (hasActiveHive && (state.hiveLevel() >= 1 || state.infection() >= 450)) {
            return MissionKind.DESTROY_HIVE;
        }
        if (state.food() < 60 || state.order() < 45) {
            return MissionKind.SUPPLY_RUN;
        }
        if (hasCheckpoint && (state.heat() >= 30 || state.infection() >= 250)) {
            return MissionKind.HOLD_CHECKPOINT;
        }
        return MissionKind.RESCUE_SAFEHOUSE;
    }

    /** Pure headless-testable completion predicate for each mission type. */
    public static boolean isMissionComplete(
            MissionKind kind, boolean nearTarget, boolean hiveCleared, int foodDelta, long elapsedTicks) {
        return switch (kind) {
            case DESTROY_HIVE -> hiveCleared;
            case SUPPLY_RUN -> nearTarget && foodDelta >= 1 && elapsedTicks >= 100L;
            case HOLD_CHECKPOINT -> nearTarget && elapsedTicks >= 300L;
            case RESCUE_SAFEHOUSE -> nearTarget && elapsedTicks >= 200L;
        };
    }

    /** Command handler for `/blacklightcity crisis mission`: assigns or reports current dynamic sandbox mission. */
    public static int requestOrReportMission(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        if (!UrbanTrafficDisasterSystem.supportsTraffic(level)
                || !FutianMap.inside(player.getBlockX(), player.getBlockZ())) {
            return 0;
        }
        var map = ACTIVE.computeIfAbsent(level, k -> new HashMap<>());
        ActiveMission cur = map.get(player.getUUID());
        long now = level.getGameTime();
        if (cur != null && now - cur.assignedAt() < 6000L) {
            player.sendSystemMessage(Component.translatable(
                    "message.blacklight.mission.active",
                    Component.translatable("mission.blacklight." + cur.kind().key()),
                    cur.target().getX(), cur.target().getZ()));
            return 1;
        }
        long cdUntil = COOLDOWN_UNTIL.computeIfAbsent(level, k -> new HashMap<>()).getOrDefault(player.getUUID(), 0L);
        if (now < cdUntil) {
            player.sendSystemMessage(Component.translatable(
                    "message.blacklight.mission.cooldown",
                    Math.max(1L, (cdUntil - now + 19L) / 20L)));
            return 0;
        }

        WardState st = WardSimLedger.get(level).stateOf(player.blockPosition(), now);
        BlockPos hivePos = findNearestActiveHive(level, player.blockPosition());
        BlockPos cpPos = findNearestCheckpoint(level, player.blockPosition());
        MissionKind kind = recommendMission(st, hivePos != null, cpPos != null);
        BlockPos stadium = new BlockPos(CivicStadiumLayout.CX, 64, CivicStadiumLayout.CZ);
        int altX = FutianMap.inside(CivicStadiumLayout.CX + 96, CivicStadiumLayout.CZ)
                ? CivicStadiumLayout.CX + 96 : CivicStadiumLayout.CX - 96;
        BlockPos altSafe = new BlockPos(altX, 64, CivicStadiumLayout.CZ);
        BlockPos safehouseTarget = player.blockPosition().distSqr(stadium) < 28 * 28
                ? (cpPos != null && player.blockPosition().distSqr(cpPos) >= 28 * 28 ? cpPos : altSafe)
                : stadium;
        BlockPos target = switch (kind) {
            case DESTROY_HIVE -> hivePos;
            case HOLD_CHECKPOINT -> cpPos != null ? cpPos : new BlockPos(CivicStadiumLayout.CX, 64, CivicStadiumLayout.SOUTH + 4);
            case SUPPLY_RUN, RESCUE_SAFEHOUSE -> safehouseTarget;
        };
        if (target == null) return 0;
        // Snapshot baseline food from the TARGET sector (not player origin) so cross-sector SUPPLY_RUN never auto-completes!
        WardState targetState = WardSimLedger.get(level).stateOf(target, now);
        ActiveMission next = new ActiveMission(kind, target.immutable(), now, targetState.food());
        map.put(player.getUUID(), next);
        player.sendSystemMessage(Component.translatable(
                "message.blacklight.mission.assigned",
                Component.translatable("mission.blacklight." + kind.key()),
                target.getX(), target.getZ()));
        return 1;
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (level.getGameTime() % 40L != 31L) return;
        var map = ACTIVE.get(level);
        if (map == null || map.isEmpty()) return;
        long now = level.getGameTime();

        var it = map.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            ServerPlayer sp = level.getServer().getPlayerList().getPlayer(entry.getKey());
            if (sp == null || !sp.isAlive() || sp.level() != level) {
                it.remove();
                continue;
            }
            ActiveMission m = entry.getValue();
            if (now - m.assignedAt() > 6000L) {
                it.remove();
                continue;
            }
            boolean near = m.target().distSqr(sp.blockPosition()) <= 18 * 18;
            boolean hiveCleared = m.kind() == MissionKind.DESTROY_HIVE && isHiveCleared(level, m.target());
            WardState st = WardSimLedger.get(level).stateOf(m.target(), now);
            int foodDelta = Math.max(0, st.food() - m.baselineMetric());
            long elapsed = now - m.assignedAt();
            if (m.kind() == MissionKind.SUPPLY_RUN && near && elapsed >= 100L && foodDelta < 1) {
                // Survival players must deliver real carried rations (2 edible items); Creative bypasses item cost.
                if (sp.isCreative() || consumeDeliveredRations(sp, 2)) {
                    WardSimLedger.get(level).addFood(m.target(), 40, now);
                    foodDelta = 40;
                }
            }
            if (isMissionComplete(m.kind(), near, hiveCleared, foodDelta, elapsed)) {
                grantReward(level, sp, m);
                COOLDOWN_UNTIL.computeIfAbsent(level, k -> new HashMap<>())
                        .put(sp.getUUID(), now + COMPLETION_COOLDOWN_TICKS);
                it.remove();
            }
        }
    }

    private static boolean consumeDeliveredRations(ServerPlayer sp, int needed) {
        int found = 0;
        var inv = sp.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && s.getFoodProperties(sp) != null) {
                found += s.getCount();
                if (found >= needed) break;
            }
        }
        if (found < needed) return false;
        int rem = needed;
        for (int i = 0; i < inv.getContainerSize() && rem > 0; i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && s.getFoodProperties(sp) != null) {
                int take = Math.min(rem, s.getCount());
                s.shrink(take);
                rem -= take;
            }
        }
        return true;
    }

    private static void grantReward(ServerLevel level, ServerPlayer sp, ActiveMission m) {
        sp.giveExperiencePoints(m.kind() == MissionKind.DESTROY_HIVE ? 80 : 35);
        if (!sp.isCreative()) {
            if (m.kind() == MissionKind.DESTROY_HIVE) {
                sp.getInventory().placeItemBackInInventory(new ItemStack(Items.GOLDEN_APPLE, 1));
            }
            sp.getInventory().placeItemBackInInventory(new ItemStack(Items.COOKED_BEEF, 3));
        }
        WardSimLedger.get(level).addAmmo(m.target(), 60, level.getGameTime());
        level.playSound(null, sp.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 0.85F, 1.0F);
        sp.displayClientMessage(Component.translatable(
                "message.blacklight.mission.complete",
                Component.translatable("mission.blacklight." + m.kind().key())), false);
    }

    private static BlockPos findNearestActiveHive(ServerLevel level, BlockPos from) {
        BlockPos best = null;
        double bestSq = 256.0 * 256.0;
        for (var col : BuildingInfectionData.get(level).colonies) {
            if (col.dead) continue;
            double d2 = col.origin.distSqr(from);
            if (d2 < bestSq) {
                bestSq = d2;
                best = col.origin;
            }
        }
        return best;
    }

    private static boolean isHiveCleared(ServerLevel level, BlockPos hivePos) {
        for (var col : BuildingInfectionData.get(level).colonies) {
            if (!col.dead && col.origin.distSqr(hivePos) <= 16 * 16) return false;
        }
        return true;
    }

    private static BlockPos findNearestCheckpoint(ServerLevel level, BlockPos from) {
        var mcs = MilitaryConstructionSystem.getIfPresent(level);
        if (mcs == null) return null;
        BlockPos best = null;
        double bestSq = 256.0 * 256.0;
        for (var site : mcs.allSites()) {
            if ((site.kind == BlueprintKind.CHECKPOINT_LINE || site.kind == BlueprintKind.BLACKWATCH_OUTPOST)
                    && site.percentComplete() >= 65) {
                double d2 = site.center().distSqr(from);
                if (d2 < bestSq) {
                    bestSq = d2;
                    best = site.center();
                }
            }
        }
        return best;
    }
}
