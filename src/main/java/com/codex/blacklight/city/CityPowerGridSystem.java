package com.codex.blacklight.city;

import com.codex.blacklight.city.EngineerBlueprintCatalog.BlueprintKind;
import com.codex.blacklight.city.UrbanApocalypseRules.PowerState;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.level.PistonEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * R14 M5 Zoned City Electrical Grid, Rolling Blackouts & Military Emergency Generator Islands (SavedData).
 * - Tracks all 10 Futian urban districts' substation integrity & power state (POWERED / BROWNOUT / BLACKOUT).
 * - Feeds TheaterSkylineSync authoritatively so CityMassingRenderer darkens distant blackout skyscrapers at night
 *   without touching external shaderpacks!
 * - Budgeted local lamp toggling (<=16 blocks/pulse around players): switches streetlamps & interior ceiling
 *   SEA_LANTERN blocks to unlit GRAY_STAINED_GLASS during blackout and restores them cleanly when power returns
 *   OR when covered by an operational 44m Military Emergency Power Island (HQ / Airport / Fortress / Field Hospital / Base).
 */
@EventBusSubscriber(modid = "blacklight")
public final class CityPowerGridSystem extends SavedData {
    private static final String DATA_NAME = "blacklight_city_power_grid";
    public static final int DISTRICT_COUNT = 10;
    public static final double MILITARY_ISLAND_RADIUS = 44.0;
    private static final int MAX_TRACKED_LAMPS = 4096;
    private static final int MAX_BLOCK_EDITS_PER_PULSE = 16;

    private static final int SCAN_RADIUS = 26;
    private static final int[][] RADIAL_OFFSETS = buildRadialOffsets(SCAN_RADIUS);

    private static int[][] buildRadialOffsets(int radius) {
        List<int[]> list = new ArrayList<>((2 * radius + 1) * (2 * radius + 1));
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz <= radius * radius) {
                    list.add(new int[]{dx, dz, dx * dx + dz * dz});
                }
            }
        }
        list.sort(java.util.Comparator.comparingInt(a -> a[2]));
        return list.toArray(new int[0][]);
    }

    private final int[] substationIntegrity = new int[DISTRICT_COUNT];
    private final PowerState[] districtPower = new PowerState[DISTRICT_COUNT];
    private final PowerState[] manualOverrides = new PowerState[DISTRICT_COUNT];
    /** Reversible ledger of extinguished municipal lamps: BlockPos.asLong() -> lampKind (0 = SEA_LANTERN). */
    private final Map<Long, Integer> extinguishedLamps = new LinkedHashMap<>();
    private int scanCursor;

    public CityPowerGridSystem() {
        for (int i = 0; i < DISTRICT_COUNT; i++) {
            substationIntegrity[i] = 100;
            districtPower[i] = PowerState.POWERED;
            manualOverrides[i] = null;
        }
    }

    public static CityPowerGridSystem get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new Factory<>(CityPowerGridSystem::new, CityPowerGridSystem::load),
                DATA_NAME);
    }

    public static CityPowerGridSystem getIfPresent(ServerLevel level) {
        return level.getDataStorage().get(
                new Factory<>(CityPowerGridSystem::new, CityPowerGridSystem::load),
                DATA_NAME);
    }

    public PowerState districtState(int districtIndexZeroBased) {
        if (districtIndexZeroBased < 0 || districtIndexZeroBased >= DISTRICT_COUNT) return PowerState.POWERED;
        return districtPower[districtIndexZeroBased];
    }

    public int substationIntegrity(int districtIndexZeroBased) {
        if (districtIndexZeroBased < 0 || districtIndexZeroBased >= DISTRICT_COUNT) return 100;
        return substationIntegrity[districtIndexZeroBased];
    }

    public int extinguishedLampCount() {
        return extinguishedLamps.size();
    }

    public boolean hasManualOverride(int districtIndexZeroBased) {
        if (districtIndexZeroBased < 0 || districtIndexZeroBased >= DISTRICT_COUNT) return false;
        return manualOverrides[districtIndexZeroBased] != null;
    }

    public boolean isBlackoutAt(BlockPos pos) {
        if (pos == null) return false;
        var d = FutianDistricts.at(pos.getX(), pos.getZ());
        if (d == null) return false;
        int idx = d.id() - 1;
        return idx >= 0 && idx < DISTRICT_COUNT && districtPower[idx] == PowerState.BLACKOUT;
    }

    /** Sets or clears a manual grid override (e.g. BLACKOUT or POWERED) for a 1-based district ID (or 0 for all 10). */
    public void setManualOverride(int districtIdOneBased, PowerState state) {
        if (districtIdOneBased == 0) {
            for (int i = 0; i < DISTRICT_COUNT; i++) {
                manualOverrides[i] = state;
                if (state != null) {
                    districtPower[i] = state;
                    if (state == PowerState.POWERED) substationIntegrity[i] = 100;
                    else if (state == PowerState.BLACKOUT) substationIntegrity[i] = 10;
                }
            }
        } else {
            int idx = districtIdOneBased - 1;
            if (idx < 0 || idx >= DISTRICT_COUNT) return;
            manualOverrides[idx] = state;
            if (state != null) {
                districtPower[idx] = state;
                if (state == PowerState.POWERED) substationIntegrity[idx] = 100;
                else if (state == PowerState.BLACKOUT) substationIntegrity[idx] = 10;
            }
        }
        // Reset radial sweep cursor so nearby lamps around the viewer immediately reflect the state change!
        scanCursor = 0;
        setDirty();
    }

    /** Removes tracked lamp entry at LOWEST priority (post-cancellation) so restoration never regenerates mined blocks. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel sl)) return;
        CityPowerGridSystem grid = getIfPresent(sl);
        if (grid == null) return;
        if (grid.extinguishedLamps.remove(event.getPos().asLong()) != null) {
            grid.setDirty();
        }
    }

    /** Purges lamps destroyed by explosions so players cannot place cheap glass and get free SEA_LANTERN on restore. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        CityPowerGridSystem grid = getIfPresent(sl);
        if (grid == null || grid.extinguishedLamps.isEmpty()) return;
        boolean changed = false;
        for (BlockPos p : event.getAffectedBlocks()) {
            if (grid.extinguishedLamps.remove(p.asLong()) != null) changed = true;
        }
        if (changed) grid.setDirty();
    }

    /** Purges lamps pushed/pulled by pistons so displaced glass never turns into duplicated SEA_LANTERN. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPistonPre(PistonEvent.Pre event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel sl)) return;
        CityPowerGridSystem grid = getIfPresent(sl);
        if (grid == null || grid.extinguishedLamps.isEmpty()) return;
        var helper = event.getStructureHelper();
        if (helper == null || !helper.resolve()) return;
        boolean changed = false;
        for (BlockPos p : helper.getToPush()) {
            if (grid.extinguishedLamps.remove(p.asLong()) != null) changed = true;
        }
        for (BlockPos p : helper.getToDestroy()) {
            if (grid.extinguishedLamps.remove(p.asLong()) != null) changed = true;
        }
        if (changed) grid.setDirty();
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (level.getGameTime() % 20L != 7L || level.players().isEmpty()) return;
        if (!level.dimension().equals(CityTravel.CITY) || !CitySystem.futian(level)) return;
        CityPowerGridSystem grid = get(level);
        grid.syncOrganicGridStates(level);
        grid.tickLocalLamps(level, collectPlayerAnchors(level));
    }

    /** Syncs all 10 Futian district power states from WardSimLedger & StrategicHubSystem with rolling neighbor cascade. */
    public void syncOrganicGridStates(ServerLevel level) {
        boolean dirty = false;
        var wardSim = WardSimLedger.getIfPresent(level);
        var districts = FutianDistricts.all();
        int[] infByDistrict = new int[DISTRICT_COUNT];

        for (int i = 0; i < Math.min(DISTRICT_COUNT, districts.size()); i++) {
            var d = districts.get(i);
            int targetIntegrity = 100;
            int inf = 0;
            if (wardSim != null) {
                var ws = wardSim.peek(CrisisDistrict.sector(new BlockPos(d.hubX(), 64, d.hubZ())));
                if (ws != null) {
                    targetIntegrity = ws.power();
                    inf = ws.infection();
                }
            }
            infByDistrict[i] = inf;
            if (manualOverrides[i] == null && substationIntegrity[i] != targetIntegrity) {
                substationIntegrity[i] = Mth.clamp(targetIntegrity, 0, 100);
                dirty = true;
            }
        }

        // Evaluate cascading blackouts from a snapshot so district index order 0..9 never skews propagation!
        PowerState[] prevStates = districtPower.clone();
        for (int i = 0; i < Math.min(DISTRICT_COUNT, districts.size()); i++) {
            var di = districts.get(i);
            int adjOutages = 0;
            for (int j = 0; j < Math.min(DISTRICT_COUNT, districts.size()); j++) {
                if (i == j) continue;
                if (prevStates[j] == PowerState.BLACKOUT && FutianDistricts.adjacent(di, districts.get(j))) {
                    adjOutages++;
                }
            }
            PowerState next = UrbanApocalypseRules.evaluateDistrictPower(
                    substationIntegrity[i], infByDistrict[i], adjOutages, manualOverrides[i]);
            if (districtPower[i] != next) {
                if (next != PowerState.POWERED) scanCursor = 0;
                districtPower[i] = next;
                dirty = true;
            }
        }
        if (dirty) setDirty();
    }

    /** Public budgeted lamp pass callable from both live ticks and GameTests (strictly <=16 block edits/call!). */
    public int tickLocalLamps(ServerLevel level, List<BlockPos> anchors) {
        if (level == null || anchors == null || anchors.isEmpty()) return 0;
        List<BlockPos> islands = collectEmergencyPowerIslands(level);
        int edits = 0;
        boolean dirty = false;

        // Pass 1: Restore tracked extinguished lamps that are now in POWERED districts OR inside an active military power island!
        if (!extinguishedLamps.isEmpty()) {
            Iterator<Map.Entry<Long, Integer>> it = extinguishedLamps.entrySet().iterator();
            while (it.hasNext() && edits < MAX_BLOCK_EDITS_PER_PULSE) {
                var entry = it.next();
                BlockPos lp = BlockPos.of(entry.getKey());
                if (!level.hasChunkAt(lp) || !level.isPositionEntityTicking(lp)) continue;
                if (isCoveredByIsland(lp, islands) || !shouldExtinguishAt(level, lp)) {
                    BlockState cur = level.getBlockState(lp);
                    if (cur.is(Blocks.GRAY_STAINED_GLASS)) {
                        level.setBlock(lp, Blocks.SEA_LANTERN.defaultBlockState(), Block.UPDATE_CLIENTS);
                        edits++;
                    }
                    it.remove();
                    dirty = true;
                }
            }
        }

        // Pass 2: Budgeted sweep around viewer anchors to extinguish streetlamps (Y=69) & low interior ceiling lamps in BLACKOUT districts!
        boolean futian = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        for (BlockPos anchor : anchors) {
            if (edits >= MAX_BLOCK_EDITS_PER_PULSE) break;
            if (futian) {
                var d = FutianDistricts.at(anchor.getX(), anchor.getZ());
                int idx = d == null ? -1 : d.id() - 1;
                if (idx >= 0 && idx < DISTRICT_COUNT && districtPower[idx] == PowerState.POWERED
                        && !hasAdjacentUnpoweredDistrict(d)) {
                    continue; // fast-path skip only when neither current nor adjacent border districts are darkened!
                }
            }
            int ax = anchor.getX();
            int az = anchor.getZ();
            int baseY = Mth.clamp(anchor.getY(), -58, 160);
            // Scan radially outward around the viewer anchor (closest streetlamps dim first; bounded <=192 cols/pulse!)
            int samples = Math.min(192, RADIAL_OFFSETS.length);
            for (int s = 0; s < samples && edits < MAX_BLOCK_EDITS_PER_PULSE; s++) {
                int[] off = RADIAL_OFFSETS[Math.floorMod(scanCursor++, RADIAL_OFFSETS.length)];
                int wx = ax + off[0];
                int wz = az + off[1];
                BlockPos colBase = new BlockPos(wx, baseY, wz);
                if (!level.hasChunkAt(colBase) || !level.isPositionEntityTicking(colBase)
                        || !level.getWorldBorder().isWithinBounds(colBase)) {
                    continue;
                }
                if (isCoveredByIsland(colBase, islands)) continue;
                if (!shouldExtinguishAt(level, colBase)) continue;
                // Check Futian streetlamp height (Y=69) + nearby building ceiling rows (including upper skyscraper floors!)
                int[] yCandidates;
                if (futian) {
                    if (baseY > 80) {
                        int floorBase = 64 + ((baseY - 64) / 5) * 5;
                        yCandidates = new int[]{69, floorBase - 1, floorBase + 4, floorBase + 9, floorBase - 6};
                    } else {
                        yCandidates = new int[]{69, 68, 73, 78, 83};
                    }
                } else {
                    yCandidates = new int[]{baseY - 1, baseY, baseY + 1, baseY + 2, baseY + 3, baseY + 4};
                }
                for (int y : yCandidates) {
                    if (edits >= MAX_BLOCK_EDITS_PER_PULSE) break;
                    if (y < level.getMinBuildHeight() || y >= level.getMaxBuildHeight()) continue;
                    BlockPos lp = new BlockPos(wx, y, wz);
                    if (extinguishedLamps.size() >= MAX_TRACKED_LAMPS) break;
                    if (level.getBlockState(lp).is(Blocks.SEA_LANTERN)) {
                        level.setBlock(lp, Blocks.GRAY_STAINED_GLASS.defaultBlockState(), Block.UPDATE_CLIENTS);
                        extinguishedLamps.put(lp.asLong(), 0);
                        edits++;
                        dirty = true;
                    }
                }
            }
        }
        if (dirty) setDirty();
        return edits;
    }

    private boolean shouldExtinguishAt(ServerLevel level, BlockPos pos) {
        if (level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level)) {
            var d = FutianDistricts.at(pos.getX(), pos.getZ());
            if (d == null) return false;
            int idx = d.id() - 1;
            if (idx < 0 || idx >= DISTRICT_COUNT) return false;
            PowerState st = districtPower[idx];
            if (st == PowerState.BLACKOUT) return true;
            if (st == PowerState.BROWNOUT) {
                // Deterministic 50% brownout pattern (every alternate streetlamp/ceiling row goes dark!)
                return ((pos.getX() >> 3) + (pos.getZ() >> 3)) % 2 == 0;
            }
            return false;
        }
        // Non-Futian test dimensions honor manualOverrides[0] for deterministic GameTests!
        return districtPower[0] == PowerState.BLACKOUT;
    }

    private boolean hasAdjacentUnpoweredDistrict(FutianDistricts.District d) {
        if (d == null) return false;
        var all = FutianDistricts.all();
        for (int j = 0; j < Math.min(DISTRICT_COUNT, all.size()); j++) {
            if (districtPower[j] != PowerState.POWERED && FutianDistricts.adjacent(d, all.get(j))) {
                return true;
            }
        }
        return false;
    }

    /** Collects all operational military emergency generator power islands (44m lit zones even in total blackout!). */
    public static List<BlockPos> collectEmergencyPowerIslands(ServerLevel level) {
        List<BlockPos> islands = new ArrayList<>();
        boolean futian = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        if (futian) {
            var hubs = StrategicHubSystem.get(level);
            if (hubs.state(StrategicHubSystem.Hub.STADIUM) != StrategicHubSystem.ControlState.INFECTED) {
                islands.add(CivicStadiumLayout.HUB_CENTER);
            }
            if (hubs.state(StrategicHubSystem.Hub.FORTRESS) != StrategicHubSystem.ControlState.INFECTED) {
                islands.add(FortressBastionLayout.HUB_CENTER);
            }
            if (hubs.state(StrategicHubSystem.Hub.AIRPORT) != StrategicHubSystem.ControlState.INFECTED) {
                islands.add(DualUseAirportLayout.HUB_CENTER);
            }
            if (!HarborCondition.isShipLost(level, false)) {
                islands.add(HarborLayout.pad(true, 0));
            }
            var ledger = com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.getIfPresent(level);
            var shoreAir = ledger == null ? null : ledger.node(com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.NODE_HARBOR_AIRFIELD);
            if (shoreAir == null || (shoreAir.operational && !shoreAir.destroyed)) {
                islands.add(HarborLayout.pad(false, 0));
            }
        }
        var mcs = MilitaryConstructionSystem.getIfPresent(level);
        if (mcs != null) {
            for (var site : mcs.allSites()) {
                boolean op = level.isPositionEntityTicking(site.origin)
                        ? mcs.isSiteOperational(level, site)
                        : (site.isComplete() || site.everCompleted || site.prebuiltAppliedPercent >= 100);
                if (!op) continue;
                if (site.kind == BlueprintKind.FIELD_HOSPITAL
                        || site.kind == BlueprintKind.MILITARY_BARRACKS
                        || site.kind == BlueprintKind.BLACKWATCH_OUTPOST
                        || site.kind == BlueprintKind.HELIPAD
                        || site.kind == BlueprintKind.EVAC_TENT_CAMP) {
                    islands.add(site.center());
                }
            }
        }
        return islands;
    }

    private static boolean isCoveredByIsland(BlockPos pos, List<BlockPos> islands) {
        for (BlockPos c : islands) {
            double dx = pos.getX() - c.getX();
            double dz = pos.getZ() - c.getZ();
            if (UrbanApocalypseRules.isInsideEmergencyPowerIsland(dx * dx + dz * dz, MILITARY_ISLAND_RADIUS)) {
                return true;
            }
        }
        return false;
    }

    private static List<BlockPos> collectPlayerAnchors(ServerLevel level) {
        List<BlockPos> out = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (p.isAlive() && !p.isSpectator()) out.add(p.blockPosition());
        }
        return out;
    }

    public static int reportPowerToPlayer(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        boolean futian = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        CityPowerGridSystem grid = futian ? get(level) : getIfPresent(level);
        if (grid == null) {
            player.sendSystemMessage(Component.translatable("message.blacklight.logistics.no_ledger"));
            return 0;
        }
        int blackoutCount = 0;
        int brownoutCount = 0;
        for (PowerState s : grid.districtPower) {
            if (s == PowerState.BLACKOUT) blackoutCount++;
            else if (s == PowerState.BROWNOUT) brownoutCount++;
        }
        int islands = collectEmergencyPowerIslands(level).size();
        player.sendSystemMessage(Component.translatable("message.blacklight.logistics.power_header",
                DISTRICT_COUNT - blackoutCount - brownoutCount, brownoutCount, blackoutCount,
                grid.extinguishedLamps.size(), islands));
        var districts = FutianDistricts.all();
        for (int i = 0; i < Math.min(DISTRICT_COUNT, districts.size()); i++) {
            var d = districts.get(i);
            player.sendSystemMessage(Component.literal(String.format(java.util.Locale.ROOT,
                    "  #%d %s: %s (Integrity=%d%%)%s",
                    d.id(), d.key(), grid.districtPower[i].name(), grid.substationIntegrity[i],
                    grid.manualOverrides[i] != null ? " [OVERRIDE]" : "")));
        }
        return DISTRICT_COUNT;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putIntArray("Integrity", substationIntegrity.clone());
        int[] states = new int[DISTRICT_COUNT];
        int[] ov = new int[DISTRICT_COUNT];
        for (int i = 0; i < DISTRICT_COUNT; i++) {
            states[i] = districtPower[i].ordinal();
            ov[i] = manualOverrides[i] == null ? -1 : manualOverrides[i].ordinal();
        }
        tag.putIntArray("States", states);
        tag.putIntArray("Overrides", ov);
        if (!extinguishedLamps.isEmpty()) {
            int n = Math.min(MAX_TRACKED_LAMPS, extinguishedLamps.size());
            long[] posArr = new long[n];
            int idx = 0;
            for (Long p : extinguishedLamps.keySet()) {
                if (idx >= n) break;
                posArr[idx++] = p;
            }
            tag.putLongArray("ExtinguishedLamps", posArr);
        }
        return tag;
    }

    public static CityPowerGridSystem load(CompoundTag tag, HolderLookup.Provider registries) {
        CityPowerGridSystem grid = new CityPowerGridSystem();
        int[] integ = tag.getIntArray("Integrity");
        int[] states = tag.getIntArray("States");
        int[] ov = tag.getIntArray("Overrides");
        PowerState[] vals = PowerState.values();
        for (int i = 0; i < DISTRICT_COUNT; i++) {
            if (i < integ.length) grid.substationIntegrity[i] = Mth.clamp(integ[i], 0, 100);
            if (i < states.length) grid.districtPower[i] = vals[Mth.clamp(states[i], 0, vals.length - 1)];
            if (i < ov.length && ov[i] >= 0 && ov[i] < vals.length) grid.manualOverrides[i] = vals[ov[i]];
        }
        for (long lp : tag.getLongArray("ExtinguishedLamps")) {
            if (grid.extinguishedLamps.size() >= MAX_TRACKED_LAMPS) break;
            grid.extinguishedLamps.put(lp, 0);
        }
        return grid;
    }
}
