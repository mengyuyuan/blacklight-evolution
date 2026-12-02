package com.codex.blacklight.city;

import com.codex.blacklight.combat.ConsumeControl;
import com.codex.blacklight.combat.ImpactControl;
import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.BlacklightHunter;
import com.codex.blacklight.firearms.FirearmsRegistry;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.vehicle.VehicleRegistry;
import com.codex.blacklight.swarm.SwarmController;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.joml.Vector3f;

/**
 * Project Zomboid / Raven Creek + WWZ Living Urban Interior & Building Raid System:
 * 1. District & room-aware scavengeable interiors: ONLY genuine baked FutianMap worldgen barrels/chests
 *    tracked via persistent PzScavengeData SavedData yield one-time supplies (zero infinite break-replace
 *    loot farm, zero corruption of military/crisis/garage/player storage chests).
 * 2. WWZ / PZ Apartment & Office Building Raids: infected packs bash baked Futian wooden doors and
 *    street-level glass windows (excluding protected civic/military landmarks, player bases & bound Swarm
 *    minions, honoring mobGriefing) to pour into lobbies and apartments chasing uninfected residents.
 * 3. PZ Building Burglar Alarms: shattered office/shop windows (only when mobGriefing actually breaks the
 *    window!) can trip a 15-second flashing klaxon alarm pulling nearby loose infected into the building!
 */
@EventBusSubscriber(modid = "blacklight")
public final class UrbanBuildingRaidSystem {
    public enum RoomProfile {
        APARTMENT("apartment"),
        OFFICE("office"),
        MARKET("market"),
        WAREHOUSE("warehouse"),
        SECURITY("security");

        public final String key;
        RoomProfile(String key) { this.key = key; }
    }

    public static final String TAG_PZ_SCAVENGED = "BlacklightPzScavenged";
    private static final int DOOR_BREAK_HITS = 4;
    private static final int WINDOW_BREAK_HITS = 3;
    private static final int ALARM_DURATION_TICKS = 300; // 15 seconds
    private static final int MAX_TRACKED_SCAVENGED = 16384;

    private static final DustParticleOptions ALARM_RED_FLASH =
            new DustParticleOptions(new Vector3f(0.98F, 0.12F, 0.12F), 1.6F);

    /** Persistent per-dimension set of baked Futian container coordinates already scavenged (prevents break/replace infinite farm!). */
    static final class PzScavengeData extends SavedData {
        private final Set<Long> scavenged = new HashSet<>();

        static PzScavengeData get(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(
                    new Factory<>(PzScavengeData::new, PzScavengeData::load), "blacklight_pz_scavenged");
        }

        boolean markIfFresh(long posLong) {
            if (scavenged.contains(posLong)) return false;
            if (scavenged.size() >= MAX_TRACKED_SCAVENGED) return false;
            scavenged.add(posLong);
            setDirty();
            return true;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
            long[] arr = new long[scavenged.size()];
            int i = 0;
            for (long v : scavenged) arr[i++] = v;
            tag.putLongArray("Pos", arr);
            return tag;
        }

        static PzScavengeData load(CompoundTag tag, HolderLookup.Provider provider) {
            PzScavengeData d = new PzScavengeData();
            for (long v : tag.getLongArray("Pos")) {
                if (d.scavenged.size() < MAX_TRACKED_SCAVENGED) d.scavenged.add(v);
            }
            return d;
        }
    }

    private static final class BreachEntry {
        int hits;
        long updatedAt;
        BreachEntry(int hits, long updatedAt) { this.hits = hits; this.updatedAt = updatedAt; }
    }

    private static final class ActiveAlarm {
        final BlockPos origin;
        final long expiresAt;
        ActiveAlarm(BlockPos origin, long expiresAt) { this.origin = origin; this.expiresAt = expiresAt; }
    }

    private static final Map<ServerLevel, Map<Long, BreachEntry>> BREACHES = new WeakHashMap<>();
    private static final Map<ServerLevel, List<ActiveAlarm>> ALARMS = new WeakHashMap<>();
    private static final Map<ServerLevel, Map<Long, Long>> ALARM_COOLDOWNS = new WeakHashMap<>();

    private UrbanBuildingRaidSystem() {}

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        BREACHES.clear();
        ALARMS.clear();
        ALARM_COOLDOWNS.clear();
    }

    /** Pure headless-testable room classifier combining Futian district role with local baked interior cues. */
    public static RoomProfile classifyRoom(FutianDistricts.Role role, boolean hasBedCue, boolean hasBookshelfCue) {
        if (role == FutianDistricts.Role.BORDER_CORDON
                || role == FutianDistricts.Role.MILITARY_BASE
                || role == FutianDistricts.Role.NAVAL_PORT) {
            return RoomProfile.SECURITY;
        }
        if (hasBedCue) return RoomProfile.APARTMENT;
        if (role == FutianDistricts.Role.LOGISTICS) return RoomProfile.WAREHOUSE;
        if (role == FutianDistricts.Role.MARKET_HUB) return RoomProfile.MARKET;
        if (hasBookshelfCue || role == FutianDistricts.Role.COMMERCIAL || role == FutianDistricts.Role.CIVIC) {
            return RoomProfile.OFFICE;
        }
        return RoomProfile.APARTMENT;
    }

    /** Pure headless-testable protected civic/military landmark guard (Stadium, Harbor, Airport, Fortress, Civic Centre, Library/Concert Hall). */
    public static boolean isProtectedLandmark(int x, int z) {
        boolean cultural = x >= 378 && x <= 472 && ((z >= 140 && z <= 267) || (z >= 318 && z <= 439));
        return cultural
                || FutianCivicCentre.inside(x, z)
                || CivicStadiumLayout.bounds(x, z)
                || HarborLayout.bounds(x, z)
                || DualUseAirportLayout.bounds(x, z)
                || FortressBastionLayout.bounds(x, z);
    }

    /** Pure headless-testable check that a baked OSM map state is actually an original worldgen Barrel/Chest. */
    public static boolean isBakedFutianContainer(BlockState bakedState) {
        if (bakedState == null || bakedState.isAir()) return false;
        Block b = bakedState.getBlock();
        return b instanceof BarrelBlock || b instanceof ChestBlock;
    }

    /** Pure headless-testable breachable-window predicate (never matches structural stone/concrete/iron bars). */
    public static boolean isBreachableWindow(BlockState state) {
        if (state == null || state.isAir()) return false;
        Block b = state.getBlock();
        return b == Blocks.GLASS
                || b == Blocks.GLASS_PANE
                || b == Blocks.TINTED_GLASS
                || b instanceof StainedGlassBlock
                || b instanceof StainedGlassPaneBlock
                || (b instanceof TransparentBlock && !(b instanceof IronBarsBlock) && state.is(Blocks.GLASS));
    }

    /** Pure headless-testable wooden-door breach predicate (excludes iron doors & structural blocks). */
    public static boolean isBreachableWoodenDoor(BlockState state) {
        return state != null && state.getBlock() instanceof DoorBlock && state.is(BlockTags.WOODEN_DOORS);
    }

    /** Pure headless-testable player-placed PZ window plank barricade predicate (matches any wooden trapdoor open or closed!). */
    public static boolean isWindowBarricade(BlockState state) {
        return state != null && state.getBlock() instanceof TrapDoorBlock && state.is(BlockTags.WOODEN_TRAPDOORS);
    }

    /** Pure headless-testable hit threshold check. */
    public static boolean shouldBreachComplete(boolean isDoor, int accumulatedHits) {
        return accumulatedHits >= (isDoor ? DOOR_BREAK_HITS : WINDOW_BREAK_HITS);
    }

    /**
     * Lazy Project Zomboid district-loot populator AND player plank window-barricade placement:
     * - Holding >=3 wood planks in Main Hand (non-shift, mayBuild) + right-clicking a baked Futian window bolts a zombie-breakable plank barricade.
     * - Opening a genuine baked FutianMap container yields one-time supplies (persisted in PzScavengeData).
     */
    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        var player = event.getEntity();
        if (player == null || player.isSpectator()) return;
        if (player.isShiftKeyDown() && !player.getMainHandItem().isEmpty()) return;

        var rawLevel = event.getLevel();
        if (rawLevel.dimension() != CityTravel.CITY
                && !CrisisDistrict.lab(rawLevel.dimension())
                && rawLevel.dimension() != CityTravel.WORLD) {
            return;
        }
        BlockPos pos = event.getPos();
        if (!FutianMap.inside(pos.getX(), pos.getZ()) || pos.getY() < 63 || pos.getY() > 160) return;
        if (isProtectedLandmark(pos.getX(), pos.getZ())) return;

        // R13-G Project Zomboid Plank Window Barricading:
        // Supports BOTH clicking an intact baked window AND clicking a sill/frame adjacent to a shattered baked window!
        // Cancels cleanly on client too so there is zero ghost-plank flicker.
        ItemStack held = event.getItemStack();
        if (event.getHand() == InteractionHand.MAIN_HAND && player.mayBuild()
                && !held.isEmpty() && held.is(ItemTags.PLANKS) && (player.isCreative() || held.getCount() >= 3)) {
            BlockPos targetPos = null;
            BlockState clicked = rawLevel.getBlockState(pos);
            if (isBreachableWindow(clicked) && isBreachableWindow(FutianMap.state(pos.getX(), pos.getY(), pos.getZ()))) {
                targetPos = pos;
            } else if (event.getFace() != null) {
                BlockPos adj = pos.relative(event.getFace());
                if (FutianMap.inside(adj.getX(), adj.getZ()) && adj.getY() >= 63 && adj.getY() <= 160
                        && !isProtectedLandmark(adj.getX(), adj.getZ())
                        && rawLevel.getBlockState(adj).isAir()
                        && isBreachableWindow(FutianMap.state(adj.getX(), adj.getY(), adj.getZ()))) {
                    targetPos = adj;
                }
            }
            if (targetPos != null) {
                if (!(rawLevel instanceof ServerLevel level)) {
                    event.setCanceled(true);
                    event.setCancellationResult(InteractionResult.SUCCESS);
                    return;
                }
                if (!UrbanTrafficDisasterSystem.supportsTraffic(level)) return;
                if (!level.mayInteract(player, targetPos)) return;
                BlockState barricade = Blocks.OAK_TRAPDOOR.defaultBlockState()
                        .setValue(TrapDoorBlock.FACING, player.getDirection().getOpposite())
                        .setValue(TrapDoorBlock.OPEN, true);
                if (level.setBlockAndUpdate(targetPos, barricade)) {
                    if (!player.isCreative()) held.shrink(3);
                    level.playSound(null, targetPos, SoundEvents.WOOD_PLACE, SoundSource.BLOCKS, 1.0F, 0.85F);
                    player.displayClientMessage(Component.translatable("message.blacklight.pz.window_barricaded"), true);
                    event.setCanceled(true);
                    event.setCancellationResult(InteractionResult.SUCCESS);
                }
                return;
            }
        }

        if (!(rawLevel instanceof ServerLevel level) || !(player instanceof ServerPlayer serverPlayer)) return;
        if (!UrbanTrafficDisasterSystem.supportsTraffic(level)) return;

        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof BarrelBlockEntity || be instanceof ChestBlockEntity)) return;
        RandomizableContainerBlockEntity container = (RandomizableContainerBlockEntity) be;
        if (container.getPersistentData().getBoolean(TAG_PZ_SCAVENGED)) return;

        // CRITICAL ANTI-EXPLOIT: only original baked FutianMap worldgen barrels/chests can yield PZ loot!
        BlockState baked = FutianMap.state(pos.getX(), pos.getY(), pos.getZ());
        if (!isBakedFutianContainer(baked)) return;

        if (container.hasCustomName() || !container.isEmpty()) {
            PzScavengeData.get(level).markIfFresh(pos.asLong());
            container.getPersistentData().putBoolean(TAG_PZ_SCAVENGED, true);
            container.setChanged();
            return;
        }
        // Skip Crisis facility barrels (market, shelter, cordon, base, quarters) and MilitaryCampaign post boxes
        if (CrisisDistrict.lab(level.dimension())) {
            var ward = CrisisDistrict.get(level).known(pos);
            if (ward != null && (near(ward.market, pos) || near(ward.shelter, pos)
                    || near(ward.cordon, pos) || near(ward.base, pos) || near(ward.quarters, pos))) {
                return;
            }
        }
        var campaign = MilitaryCampaignData.get(level);
        for (var line : campaign.lines) {
            for (var post : line.posts) {
                if (near(post.box, pos)) return;
            }
        }

        // Persistent coordinate lock guarantees breaking & replacing a barrel on the same baked tile NEVER re-rolls!
        if (!PzScavengeData.get(level).markIfFresh(pos.asLong())) {
            container.getPersistentData().putBoolean(TAG_PZ_SCAVENGED, true);
            container.setChanged();
            return;
        }

        container.getPersistentData().putBoolean(TAG_PZ_SCAVENGED, true);
        RoomProfile profile = detectRoomProfile(level, pos);
        populatePzLoot(container, profile, level.random);
        container.setChanged();
        serverPlayer.displayClientMessage(Component.translatable("message.blacklight.pz.scavenged_" + profile.key), true);
    }

    private static boolean near(BlockPos a, BlockPos b) {
        return a != null && b != null && a.distSqr(b) <= 25.0;
    }

    private static RoomProfile detectRoomProfile(ServerLevel level, BlockPos origin) {
        boolean bed = false;
        boolean shelf = false;
        for (int dx = -4; dx <= 4 && (!bed || !shelf); dx += 2) {
            for (int dz = -4; dz <= 4 && (!bed || !shelf); dz += 2) {
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos p = origin.offset(dx, dy, dz);
                    if (!level.hasChunkAt(p)) continue;
                    BlockState s = level.getBlockState(p);
                    if (s.getBlock() instanceof BedBlock || s.is(Blocks.FLOWER_POT)) bed = true;
                    if (s.is(Blocks.BOOKSHELF) || s.is(Blocks.CHISELED_BOOKSHELF) || s.is(Blocks.CARTOGRAPHY_TABLE)) {
                        shelf = true;
                    }
                }
            }
        }
        var district = FutianDistricts.at(origin);
        FutianDistricts.Role role = district != null ? district.role() : FutianDistricts.Role.RESIDENTIAL;
        return classifyRoom(role, bed, shelf);
    }

    private static void populatePzLoot(RandomizableContainerBlockEntity container, RoomProfile profile, RandomSource rng) {
        int size = container.getContainerSize();
        if (size <= 0) return;
        int rolls = 2 + rng.nextInt(4);
        for (int i = 0; i < rolls; i++) {
            ItemStack stack = rollPzItem(profile, rng);
            if (stack.isEmpty()) continue;
            int slot = rng.nextInt(size);
            if (container.getItem(slot).isEmpty()) {
                container.setItem(slot, stack);
            }
        }
    }

    private static ItemStack rollPzItem(RoomProfile profile, RandomSource rng) {
        int r = rng.nextInt(100);
        Item rifleAmmo = safeAmmo("rifle_round");
        Item autoAmmo = safeVehicleItem("autocannon_round");
        Item repairParts = safeVehicleItem("vehicle_repair_parts");

        return switch (profile) {
            case APARTMENT -> {
                if (r < 28) yield new ItemStack(Items.BREAD, 1 + rng.nextInt(3));
                if (r < 48) yield new ItemStack(Items.APPLE, 1 + rng.nextInt(3));
                if (r < 64) yield new ItemStack(Items.HONEY_BOTTLE, 1);
                if (r < 78) yield new ItemStack(Items.OAK_PLANKS, 4 + rng.nextInt(8));
                if (r < 88) yield new ItemStack(Items.COOKED_BEEF, 1 + rng.nextInt(2));
                if (r < 95) yield new ItemStack(Items.TORCH, 3 + rng.nextInt(6));
                yield new ItemStack(Items.IRON_AXE, 1);
            }
            case OFFICE -> {
                if (r < 24) yield new ItemStack(Items.PAPER, 2 + rng.nextInt(5));
                if (r < 44) yield new ItemStack(Items.HONEY_BOTTLE, 1);
                if (r < 62) yield new ItemStack(Items.BREAD, 1 + rng.nextInt(2));
                if (r < 76) yield new ItemStack(Items.COMPASS, 1);
                if (r < 88 && rifleAmmo != Items.AIR) yield new ItemStack(rifleAmmo, 8 + rng.nextInt(12));
                if (r < 95 && repairParts != Items.AIR) yield new ItemStack(repairParts, 1 + rng.nextInt(2));
                yield new ItemStack(Items.GOLDEN_APPLE, 1);
            }
            case MARKET -> {
                if (r < 30) yield new ItemStack(Items.BREAD, 2 + rng.nextInt(4));
                if (r < 52) yield new ItemStack(Items.COOKED_BEEF, 1 + rng.nextInt(3));
                if (r < 68) yield new ItemStack(Items.HONEY_BOTTLE, 1 + rng.nextInt(2));
                if (r < 82) yield new ItemStack(Items.REDSTONE, 2 + rng.nextInt(5));
                if (r < 92) yield new ItemStack(Items.TORCH, 4 + rng.nextInt(8));
                yield new ItemStack(Items.IRON_INGOT, 2 + rng.nextInt(3));
            }
            case WAREHOUSE -> {
                if (r < 28) yield new ItemStack(Items.SPRUCE_PLANKS, 6 + rng.nextInt(10));
                if (r < 50 && repairParts != Items.AIR) yield new ItemStack(repairParts, 2 + rng.nextInt(3));
                if (r < 70) yield new ItemStack(Items.IRON_INGOT, 2 + rng.nextInt(4));
                if (r < 84) yield new ItemStack(Items.COAL, 4 + rng.nextInt(6));
                if (r < 94 && rifleAmmo != Items.AIR) yield new ItemStack(rifleAmmo, 10 + rng.nextInt(14));
                yield new ItemStack(Items.IRON_PICKAXE, 1);
            }
            case SECURITY -> {
                if (r < 38 && rifleAmmo != Items.AIR) yield new ItemStack(rifleAmmo, 12 + rng.nextInt(18));
                if (r < 58) yield new ItemStack(Items.HONEY_BOTTLE, 1 + rng.nextInt(2));
                if (r < 74 && repairParts != Items.AIR) yield new ItemStack(repairParts, 2 + rng.nextInt(3));
                if (r < 88 && autoAmmo != Items.AIR) yield new ItemStack(autoAmmo, 4 + rng.nextInt(8));
                if (r < 96) yield new ItemStack(Items.COOKED_BEEF, 2 + rng.nextInt(3));
                yield new ItemStack(Items.GOLDEN_APPLE, 1);
            }
        };
    }

    private static Item safeAmmo(String id) {
        try {
            Item item = FirearmsRegistry.ammo(id);
            return item != null ? item : Items.AIR;
        } catch (RuntimeException ex) {
            return Items.AIR;
        }
    }

    private static Item safeVehicleItem(String id) {
        try {
            Item item = VehicleRegistry.item(id);
            return item != null ? item : Items.AIR;
        } catch (RuntimeException ex) {
            return Items.AIR;
        }
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!UrbanTrafficDisasterSystem.supportsTraffic(level) || level.players().isEmpty()) return;
        long now = level.getGameTime();

        if (now % 10L == 3L) {
            tickBuildingAlarms(level, now);
        }
        if (now % 10L != 7L) return;

        var rawBoxes = new ArrayList<AABB>(level.players().size());
        for (ServerPlayer p : level.players()) {
            if (!p.isAlive() || p.isSpectator()) continue;
            if (!FutianMap.inside(p.getBlockX(), p.getBlockZ())) continue;
            rawBoxes.add(p.getBoundingBox().inflate(48.0, 16.0, 48.0));
        }
        if (rawBoxes.isEmpty()) return;
        var merged = BodyPileClimbSystem.mergePlayerBoxes(rawBoxes);

        var breachMap = BREACHES.computeIfAbsent(level, k -> new HashMap<>());
        if (breachMap.size() > 256) {
            breachMap.entrySet().removeIf(e -> now - e.getValue().updatedAt > 200L);
        }

        boolean allowGrief = level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING);
        int actionsThisTick = 0;

        for (AABB area : merged) {
            for (Mob mob : level.getEntitiesOfClass(Mob.class, area,
                    m -> (m instanceof BlacklightCommonInfected || m instanceof BlacklightHunter)
                            && m.isAlive() && !m.isRemoved() && !m.isNoAi() && !m.isPassenger()
                            && !SwarmController.bound(m)
                            && !BodyPileClimbSystem.isClingingAny(m)
                            && !ConsumeControl.ownsMotion(m) && !ImpactControl.stunned(m))) {
                if (actionsThisTick >= 10) return;

                var target = mob.getTarget();
                Vec3 dir;
                if (target != null && target.isAlive()) {
                    dir = target.position().subtract(mob.position()).multiply(1, 0, 1);
                } else {
                    var resident = level.getEntitiesOfClass(CityResident.class, mob.getBoundingBox().inflate(14.0, 5.0, 14.0),
                            r -> r.isAlive() && !r.isPassenger() && !BlacklightInfectionSystem.isInfected(r))
                            .stream().findFirst().orElse(null);
                    if (resident == null) continue;
                    mob.setTarget(resident);
                    dir = resident.position().subtract(mob.position()).multiply(1, 0, 1);
                }
                if (dir.lengthSqr() < 0.04) continue;
                Vec3 norm = dir.normalize();

                BlockPos probeFoot = BlockPos.containing(mob.getX() + norm.x * 1.15, Math.floor(mob.getY()), mob.getZ() + norm.z * 1.15);
                BlockPos probeHead = probeFoot.above();
                if (!FutianMap.inside(probeFoot.getX(), probeFoot.getZ())
                        || isProtectedLandmark(probeFoot.getX(), probeFoot.getZ())
                        || !level.hasChunkAt(probeFoot) || probeFoot.getY() < 64 || probeFoot.getY() > 160) {
                    continue;
                }

                BlockPos hitPos = null;
                boolean isDoor = false;
                BlockState sHead = level.getBlockState(probeHead);
                BlockState sFoot = level.getBlockState(probeFoot);
                if (isBreachableWoodenDoor(sFoot) && isBreachableWoodenDoor(FutianMap.state(probeFoot.getX(), probeFoot.getY(), probeFoot.getZ()))) {
                    hitPos = probeFoot;
                    isDoor = true;
                } else if (isBreachableWoodenDoor(sHead) && isBreachableWoodenDoor(FutianMap.state(probeHead.getX(), probeHead.getY(), probeHead.getZ()))) {
                    hitPos = probeHead;
                    isDoor = true;
                } else if (isBreachableWindow(sHead) && isBreachableWindow(FutianMap.state(probeHead.getX(), probeHead.getY(), probeHead.getZ()))) {
                    hitPos = probeHead;
                } else if (isBreachableWindow(sFoot) && isBreachableWindow(FutianMap.state(probeFoot.getX(), probeFoot.getY(), probeFoot.getZ()))) {
                    hitPos = probeFoot;
                } else if (isWindowBarricade(sHead) && isBreachableWindow(FutianMap.state(probeHead.getX(), probeHead.getY(), probeHead.getZ()))) {
                    hitPos = probeHead;
                    isDoor = true; // Barricaded window takes heavier wood-door bash effort!
                } else if (isWindowBarricade(sFoot) && isBreachableWindow(FutianMap.state(probeFoot.getX(), probeFoot.getY(), probeFoot.getZ()))) {
                    hitPos = probeFoot;
                    isDoor = true;
                }
                if (hitPos == null) continue;

                BlockState hitState = level.getBlockState(hitPos);
                if (isDoor && hitState.hasProperty(DoorBlock.OPEN) && hitState.getValue(DoorBlock.OPEN)) {
                    continue;
                }
                if (!allowGrief && !(hitState.getBlock() instanceof DoorBlock)) {
                    // With mobGriefing=false non-door windows/barricades cannot break: skip spammy particle/sound loop!
                    continue;
                }

                boolean isHunter = mob instanceof BlacklightHunter;
                int power = isHunter ? 3 : 1;
                long key = hitPos.asLong();
                BreachEntry entry = breachMap.computeIfAbsent(key, k -> new BreachEntry(0, now));
                if (now - entry.updatedAt > 120L) entry.hits = 0;
                entry.hits += power;
                entry.updatedAt = now;
                actionsThisTick++;

                level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, hitState),
                        hitPos.getX() + 0.5, hitPos.getY() + 0.5, hitPos.getZ() + 0.5,
                        isHunter ? 10 : 5, 0.35, 0.35, 0.35, 0.08);
                level.playSound(null, hitPos,
                        isDoor ? SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR : SoundEvents.GLASS_HIT,
                        SoundSource.HOSTILE, 1.05F, isHunter ? 0.72F : 0.92F);

                if (shouldBreachComplete(isDoor, entry.hits)) {
                    breachMap.remove(key);
                    executeBuildingBreach(level, hitPos, hitState, isDoor, isHunter, allowGrief, now);
                }
            }
        }
    }

    private static void executeBuildingBreach(ServerLevel level, BlockPos pos, BlockState state,
                                              boolean isDoor, boolean isHunter, boolean allowGrief, long now) {
        if (isDoor) {
            level.playSound(null, pos, SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, SoundSource.HOSTILE, 1.35F, 0.85F);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state),
                    pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5, 18, 0.45, 0.55, 0.45, 0.1);
            if (allowGrief && (isHunter || isWindowBarricade(state))) {
                level.destroyBlock(pos, false);
                if (isWindowBarricade(state)) {
                    // Clear paired upper/lower window tile so 2-block-tall zombies never softlock on a windowsill!
                    BlockPos above = pos.above();
                    BlockState sAbove = level.getBlockState(above);
                    if ((isBreachableWindow(sAbove) || isWindowBarricade(sAbove))
                            && isBreachableWindow(FutianMap.state(above.getX(), above.getY(), above.getZ()))) {
                        level.destroyBlock(above, false);
                    }
                    BlockPos below = pos.below();
                    BlockState sBelow = level.getBlockState(below);
                    if (below.getY() >= 64 && (isBreachableWindow(sBelow) || isWindowBarricade(sBelow))
                            && isBreachableWindow(FutianMap.state(below.getX(), below.getY(), below.getZ()))) {
                        level.destroyBlock(below, false);
                    }
                }
            } else if (state.getBlock() instanceof DoorBlock door) {
                door.setOpen(null, level, state, pos, true);
            }
        } else {
            if (!allowGrief) {
                // With mobGriefing=false the glass pane stays intact: play muted knock only, never spam shatter/alarms!
                level.playSound(null, pos, SoundEvents.GLASS_HIT, SoundSource.HOSTILE, 0.65F, 0.75F);
                return;
            }
            level.playSound(null, pos, SoundEvents.GLASS_BREAK, SoundSource.HOSTILE, 1.45F, 0.88F);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state),
                    pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 22, 0.45, 0.5, 0.45, 0.14);
            level.destroyBlock(pos, false);
            BlockPos below = pos.below();
            BlockPos above = pos.above();
            if (below.getY() >= 64 && (isBreachableWindow(level.getBlockState(below)) || isWindowBarricade(level.getBlockState(below)))
                    && isBreachableWindow(FutianMap.state(below.getX(), below.getY(), below.getZ()))) {
                level.destroyBlock(below, false);
            }
            if ((isBreachableWindow(level.getBlockState(above)) || isWindowBarricade(level.getBlockState(above)))
                    && isBreachableWindow(FutianMap.state(above.getX(), above.getY(), above.getZ()))) {
                level.destroyBlock(above, false);
            }
            maybeTriggerBurglarAlarm(level, pos, now);
            UrbanTrafficDisasterSystem.reportNoiseAttraction(level, pos, 34.0);
            UrbanTrafficDisasterSystem.reportCivicIncident(level, pos);
        }

        for (CityResident res : level.getEntitiesOfClass(CityResident.class, new AABB(pos).inflate(16.0),
                r -> r.isAlive() && !r.isPassenger() && !BlacklightInfectionSystem.isInfected(r))) {
            Vec3 away = res.position().subtract(Vec3.atCenterOf(pos)).multiply(1, 0, 1);
            if (away.lengthSqr() > 0.01) {
                away = away.normalize();
                res.getNavigation().moveTo(res.getX() + away.x * 12.0, res.getY(), res.getZ() + away.z * 12.0, 1.32);
            }
        }
    }

    private static void maybeTriggerBurglarAlarm(ServerLevel level, BlockPos pos, long now) {
        if (level.random.nextFloat() >= 0.22F) return;
        var cds = ALARM_COOLDOWNS.computeIfAbsent(level, k -> new HashMap<>());
        long sectorKey = (((long) (pos.getX() >> 6)) << 32) ^ ((pos.getZ() >> 6) & 0xFFFFFFFFL);
        if (cds.getOrDefault(sectorKey, 0L) > now) return;
        cds.put(sectorKey, now + 1200L);
        if (cds.size() > 64) cds.entrySet().removeIf(e -> e.getValue() <= now);

        var list = ALARMS.computeIfAbsent(level, k -> new ArrayList<>());
        if (list.size() >= 4) return;
        list.add(new ActiveAlarm(pos.immutable(), now + ALARM_DURATION_TICKS));

        for (ServerPlayer player : level.players()) {
            if (player.isAlive() && player.blockPosition().distSqr(pos) <= 56.0 * 56.0) {
                player.displayClientMessage(Component.translatable("message.blacklight.pz.burglar_alarm"), true);
            }
        }
    }

    private static void tickBuildingAlarms(ServerLevel level, long now) {
        var list = ALARMS.get(level);
        if (list == null || list.isEmpty()) return;
        Iterator<ActiveAlarm> it = list.iterator();
        while (it.hasNext()) {
            ActiveAlarm alarm = it.next();
            if (alarm.expiresAt < now || !level.hasChunkAt(alarm.origin)) {
                it.remove();
                continue;
            }
            BlockPos p = alarm.origin;
            boolean high = ((now / 10L) & 1L) == 0L;
            level.playSound(null, p, SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.BLOCKS, 1.55F, high ? 1.85F : 1.25F);
            level.sendParticles(ALARM_RED_FLASH, p.getX() + 0.5, p.getY() + 1.2, p.getZ() + 0.5, 8, 0.6, 0.5, 0.6, 0.02);

            if (now % 30L == 3L) {
                int pulled = 0;
                for (Mob mob : level.getEntitiesOfClass(Mob.class, new AABB(p).inflate(44.0, 12.0, 44.0),
                        m -> (m instanceof BlacklightCommonInfected || m instanceof BlacklightHunter)
                                && m.isAlive() && !m.isNoAi() && !m.isPassenger() && m.getTarget() == null
                                && !SwarmController.bound(m)
                                && !BodyPileClimbSystem.isClingingAny(m))) {
                    mob.getNavigation().moveTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 1.28);
                    if (++pulled >= 12) break;
                }
            }
        }
    }
}
