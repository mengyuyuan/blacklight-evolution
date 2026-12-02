package com.codex.blacklight.city;

import com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind;
import com.codex.blacklight.city.WardSimRules.WardState;
import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.BlacklightHunter;
import com.codex.blacklight.firearms.FirearmsRegistry;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.infection.BuildingInfectionData;
import com.codex.blacklight.military.vehicle.VehicleRegistry;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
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
    private static final String DATA_NAME = "blacklight_sandbox_missions";

    public record ActiveMission(MissionKind kind, BlockPos target, long assignedAt, int baselineMetric, int dwellTicks) {
        public ActiveMission(MissionKind kind, BlockPos target, long assignedAt, int baselineMetric) {
            this(kind, target, assignedAt, baselineMetric, 0);
        }
        ActiveMission withDwell(int nextDwell) {
            return new ActiveMission(kind, target, assignedAt, baselineMetric, nextDwell);
        }
    }

    /** Persistent SavedData so world reload never wipes active missions or resets anti-farm cooldowns. */
    static final class SandboxMissionData extends SavedData {
        final Map<UUID, ActiveMission> active = new HashMap<>();
        final Map<UUID, Long> cooldownUntil = new HashMap<>();

        static SandboxMissionData get(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(
                    new Factory<>(SandboxMissionData::new, SandboxMissionData::load), DATA_NAME);
        }

        static SandboxMissionData getIfPresent(ServerLevel level) {
            return level.getDataStorage().get(
                    new Factory<>(SandboxMissionData::new, SandboxMissionData::load), DATA_NAME);
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
            ListTag actList = new ListTag();
            for (var e : active.entrySet()) {
                ActiveMission m = e.getValue();
                CompoundTag n = new CompoundTag();
                n.putUUID("Player", e.getKey());
                n.putString("Kind", m.kind().name());
                n.putLong("Target", m.target().asLong());
                n.putLong("AssignedAt", m.assignedAt());
                n.putInt("Baseline", m.baselineMetric());
                n.putInt("Dwell", m.dwellTicks());
                actList.add(n);
            }
            tag.put("Active", actList);
            ListTag cdList = new ListTag();
            for (var e : cooldownUntil.entrySet()) {
                CompoundTag n = new CompoundTag();
                n.putUUID("Player", e.getKey());
                n.putLong("Until", e.getValue());
                cdList.add(n);
            }
            tag.put("Cooldowns", cdList);
            return tag;
        }

        static SandboxMissionData load(CompoundTag tag, HolderLookup.Provider provider) {
            SandboxMissionData d = new SandboxMissionData();
            ListTag actList = tag.getList("Active", Tag.TAG_COMPOUND);
            for (int i = 0; i < Math.min(256, actList.size()); i++) {
                CompoundTag n = actList.getCompound(i);
                if (!n.hasUUID("Player")) continue;
                try {
                    MissionKind k = MissionKind.valueOf(n.getString("Kind"));
                    d.active.put(n.getUUID("Player"), new ActiveMission(
                            k, BlockPos.of(n.getLong("Target")), n.getLong("AssignedAt"),
                            n.getInt("Baseline"), Math.max(0, n.getInt("Dwell"))));
                } catch (IllegalArgumentException ignored) {}
            }
            ListTag cdList = tag.getList("Cooldowns", Tag.TAG_COMPOUND);
            for (int i = 0; i < Math.min(256, cdList.size()); i++) {
                CompoundTag n = cdList.getCompound(i);
                if (n.hasUUID("Player")) d.cooldownUntil.put(n.getUUID("Player"), n.getLong("Until"));
            }
            return d;
        }
    }

    private SandboxMissionSystem() {}

    /** Pure bootstrap-free edible-ration path filter rejecting rotten/toxic/raw, high-value golden apples, and container foods. */
    public static boolean isAcceptableRationPath(String itemPath) {
        if (itemPath == null || itemPath.isBlank() || "air".equals(itemPath)) return false;
        return switch (itemPath) {
            case "rotten_flesh", "spider_eye", "pufferfish", "poisonous_potato",
                    "chorus_fruit", "suspicious_stew", "chicken", "beef", "porkchop",
                    "mutton", "rabbit", "cod", "salmon", "tropical_fish",
                    "golden_apple", "enchanted_golden_apple", "golden_carrot",
                    "mushroom_stew", "rabbit_stew", "beetroot_soup", "honey_bottle" -> false;
            default -> true;
        };
    }

    /** Runtime edible-ration filter rejecting rotten/toxic/raw, golden apples, and container-backed foods. */
    public static boolean isAcceptableRationItem(Item item) {
        if (item == null || item == Items.AIR || item.hasCraftingRemainingItem(new ItemStack(item))) return false;
        var key = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item);
        return key != null && isAcceptableRationPath(key.getPath());
    }

    /** Pure headless-testable fallback safehouse anchor guaranteeing we NEVER land inside Stadium's solid outer bowl. */
    public static BlockPos chooseSafehouseFallback(BlockPos playerPos, BlockPos checkpointPos, boolean hasFutianStadium) {
        if (hasFutianStadium) {
            BlockPos stadium = CivicStadiumLayout.HUB_CENTER;
            if (playerPos.distSqr(stadium) >= 28 * 28) return stadium;
            if (checkpointPos != null && playerPos.distSqr(checkpointPos) >= 28 * 28) return checkpointPos;
            // Open paved South Tactical Apron outside the stadium bowl — never inside solid concrete stands!
            return UrbanTrafficDisasterSystem.STADIUM_DROPOFF;
        }
        if (checkpointPos != null) return checkpointPos;
        return playerPos.offset(36, 0, 0);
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
        var data = SandboxMissionData.get(level);
        ActiveMission cur = data.active.get(player.getUUID());
        long now = level.getGameTime();
        if (cur != null && now - cur.assignedAt() < 6000L) {
            player.sendSystemMessage(Component.translatable(
                    "message.blacklight.mission.active",
                    Component.translatable("mission.blacklight." + cur.kind().key()),
                    cur.target().getX(), cur.target().getZ()));
            return 1;
        }
        long cdUntil = data.cooldownUntil.getOrDefault(player.getUUID(), 0L);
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
        boolean hasStadium = MilitaryConstructionSystem.isFutianTheater(level);
        BlockPos safehouseTarget = chooseSafehouseFallback(player.blockPosition(), cpPos, hasStadium);
        if (!hasStadium && cpPos == null && safehouseTarget != null) {
            BlockPos roadSafe = UrbanTrafficDisasterSystem.findNearestRoad(level, safehouseTarget, 48);
            if (roadSafe != null) {
                safehouseTarget = roadSafe;
            } else if (level.hasChunkAt(safehouseTarget) && level.getWorldBorder().isWithinBounds(safehouseTarget)) {
                int gy = com.codex.blacklight.military.MilitaryRtsServer.resolveGroundY(level, safehouseTarget);
                safehouseTarget = new BlockPos(safehouseTarget.getX(), gy, safehouseTarget.getZ());
            } else {
                safehouseTarget = player.blockPosition();
            }
        }
        BlockPos supplyTarget = findSupplyDropoff(level, player.blockPosition(), cpPos, safehouseTarget);
        BlockPos target = switch (kind) {
            case DESTROY_HIVE -> hivePos;
            case HOLD_CHECKPOINT -> cpPos != null ? cpPos : (hasStadium ? UrbanTrafficDisasterSystem.STADIUM_DROPOFF : player.blockPosition());
            case SUPPLY_RUN -> supplyTarget;
            case RESCUE_SAFEHOUSE -> safehouseTarget;
        };
        if (target == null) return 0;
        // Snapshot baseline food from the TARGET sector (not player origin) so cross-sector SUPPLY_RUN never auto-completes!
        WardState targetState = WardSimLedger.get(level).stateOf(target, now);
        ActiveMission next = new ActiveMission(kind, target.immutable(), now, targetState.food(), 0);
        data.active.put(player.getUUID(), next);
        data.setDirty();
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
        var data = SandboxMissionData.getIfPresent(level);
        if (data == null || (data.active.isEmpty() && data.cooldownUntil.isEmpty())) return;
        long now = level.getGameTime();
        if (data.cooldownUntil.entrySet().removeIf(e -> now >= e.getValue())) {
            data.setDirty();
        }
        if (data.active.isEmpty()) return;

        var it = data.active.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            ActiveMission m = entry.getValue();
            ServerPlayer sp = level.getServer().getPlayerList().getPlayer(entry.getKey());
            if (now - m.assignedAt() > 6000L || now < m.assignedAt()) {
                if (sp != null && sp.level() == level) {
                    sp.displayClientMessage(Component.translatable(
                            "message.blacklight.mission.expired",
                            Component.translatable("mission.blacklight." + m.kind().key())), false);
                }
                it.remove();
                data.setDirty();
                continue;
            }
            if (sp == null || !sp.isAlive() || sp.level() != level) {
                continue; // Keep persisted mission across logout/dimension hop until expiry!
            }
            boolean near = m.target().distSqr(sp.blockPosition()) <= 18 * 18;
            boolean hiveCleared = m.kind() == MissionKind.DESTROY_HIVE && isHiveCleared(level, m.target());
            WardState st = WardSimLedger.get(level).stateOf(m.target(), now);
            int foodDelta = Math.max(0, st.food() - m.baselineMetric());
            long elapsed = now - m.assignedAt();
            int nextDwell = m.dwellTicks();
            if (near) {
                if (m.kind() == MissionKind.HOLD_CHECKPOINT) {
                    nextDwell += 40;
                    entry.setValue(m.withDwell(nextDwell));
                    data.setDirty();
                } else if (m.kind() == MissionKind.RESCUE_SAFEHOUSE) {
                    boolean areaClear = level.getEntitiesOfClass(Mob.class, new AABB(m.target()).inflate(14.0, 6.0, 14.0),
                            mob -> mob.isAlive() && (mob instanceof BlacklightCommonInfected || mob instanceof BlacklightHunter
                                    || BlacklightInfectionSystem.isInfected(mob))).isEmpty();
                    if (areaClear) {
                        nextDwell += 40;
                        entry.setValue(m.withDwell(nextDwell));
                        data.setDirty();
                    }
                }
            }
            if (m.kind() == MissionKind.SUPPLY_RUN && near && elapsed >= 100L && foodDelta < 1) {
                // Survival players must deliver 2 wholesome edible rations (no rotten flesh/raw poisons!); Creative bypasses cost.
                if (sp.isCreative() || consumeDeliveredRations(sp, 2)) {
                    WardSimLedger.get(level).addFood(m.target(), 45, now);
                    foodDelta = 45;
                } else if (now % 160L == 31L) {
                    sp.displayClientMessage(Component.translatable("message.blacklight.mission.need_rations"), true);
                }
            }
            long progressTicks = (m.kind() == MissionKind.HOLD_CHECKPOINT || m.kind() == MissionKind.RESCUE_SAFEHOUSE)
                    ? nextDwell : elapsed;
            if (isMissionComplete(m.kind(), near, hiveCleared, foodDelta, progressTicks)) {
                grantReward(level, sp, m);
                data.cooldownUntil.put(sp.getUUID(), now + COMPLETION_COOLDOWN_TICKS);
                it.remove();
                data.setDirty();
            }
        }
    }

    private static BlockPos findSupplyDropoff(ServerLevel level, BlockPos playerPos, BlockPos cpPos, BlockPos safehouseTarget) {
        // Keep SUPPLY_RUN inside or adjacent to the starving sector when possible (instead of feeding a distant well-fed stadium!)
        long starvingSector = CrisisDistrict.sector(playerPos);
        if (cpPos != null && CrisisDistrict.sector(cpPos) == starvingSector) {
            return cpPos;
        }
        var mcs = MilitaryConstructionSystem.getIfPresent(level);
        if (mcs != null) {
            for (var site : mcs.allSites()) {
                if ((site.kind == BlueprintKind.EVAC_TENT_CAMP || site.kind == BlueprintKind.FIELD_HOSPITAL)
                        && site.percentComplete() >= 65
                        && CrisisDistrict.sector(site.center()) == starvingSector) {
                    return site.center();
                }
            }
        }
        // Pick a validated open-road delivery point inside the starving sector (never inside buildings or hub structures)
        int sx = (playerPos.getX() & ~127) + 64;
        int sz = (playerPos.getZ() & ~127) + 64;
        BlockPos sectorMid = new BlockPos(sx, 64, sz);
        BlockPos road = UrbanTrafficDisasterSystem.findNearestRoad(level, sectorMid, 48);
        if (road != null
                && CrisisDistrict.sector(road) == starvingSector
                && !CivicStadiumLayout.bounds(road.getX(), road.getZ())
                && !DualUseAirportLayout.bounds(road.getX(), road.getZ())
                && !HarborLayout.bounds(road.getX(), road.getZ())
                && !FortressBastionLayout.bounds(road.getX(), road.getZ())
                && playerPos.distSqr(road) >= 24 * 24) {
            return road;
        }
        return safehouseTarget;
    }

    private static boolean consumeDeliveredRations(ServerPlayer sp, int needed) {
        int found = 0;
        var inv = sp.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            var food = s.isEmpty() ? null : s.getFoodProperties(sp);
            if (food != null && food.usingConvertsTo().isEmpty() && isAcceptableRationItem(s.getItem())) {
                found += s.getCount();
                if (found >= needed) break;
            }
        }
        if (found < needed) return false;
        int rem = needed;
        for (int i = 0; i < inv.getContainerSize() && rem > 0; i++) {
            ItemStack s = inv.getItem(i);
            var food = s.isEmpty() ? null : s.getFoodProperties(sp);
            if (food != null && food.usingConvertsTo().isEmpty() && isAcceptableRationItem(s.getItem())) {
                int take = Math.min(rem, s.getCount());
                s.shrink(take);
                rem -= take;
            }
        }
        return true;
    }

    private static void grantReward(ServerLevel level, ServerPlayer sp, ActiveMission m) {
        sp.giveExperiencePoints(m.kind() == MissionKind.DESTROY_HIVE ? 80 : 40);
        if (!sp.isCreative()) {
            if (m.kind() == MissionKind.DESTROY_HIVE) {
                sp.getInventory().placeItemBackInInventory(new ItemStack(Items.GOLDEN_APPLE, 1));
            }
            if (m.kind() == MissionKind.SUPPLY_RUN) {
                // Reward military logistics (ammo / repair parts / iron), NOT self-funding Cooked Beef!
                Item ammo = safeItem(() -> FirearmsRegistry.ammo("rifle_round"));
                if (ammo != Items.AIR) {
                    sp.getInventory().placeItemBackInInventory(new ItemStack(ammo, 16));
                }
                Item repair = safeItem(() -> VehicleRegistry.item("vehicle_repair_parts"));
                sp.getInventory().placeItemBackInInventory(new ItemStack(repair != Items.AIR ? repair : Items.IRON_INGOT, 2));
            } else {
                sp.getInventory().placeItemBackInInventory(new ItemStack(Items.COOKED_BEEF, 2));
                Item ammo = safeItem(() -> FirearmsRegistry.ammo("rifle_round"));
                if (ammo != Items.AIR) {
                    sp.getInventory().placeItemBackInInventory(new ItemStack(ammo, 12));
                }
            }
        }
        WardSimLedger.get(level).addAmmo(m.target(), 60, level.getGameTime());
        level.playSound(null, sp.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 0.85F, 1.0F);
        sp.displayClientMessage(Component.translatable(
                "message.blacklight.mission.complete",
                Component.translatable("mission.blacklight." + m.kind().key())), false);
    }

    private static Item safeItem(java.util.function.Supplier<Item> lookup) {
        try {
            Item i = lookup.get();
            return i != null ? i : Items.AIR;
        } catch (RuntimeException ex) {
            return Items.AIR;
        }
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
