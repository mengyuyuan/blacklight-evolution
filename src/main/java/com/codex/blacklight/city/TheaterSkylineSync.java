package com.codex.blacklight.city;

import com.codex.blacklight.network.TheaterSkylinePayload;
import com.codex.blacklight.network.TheaterSkylinePayload.Hotspot;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Low-frequency (every 40 ticks / 2s) read-only theater summary broadcaster
 * powering Living City Massing lights, Tier 3 skyline battle FX, and crisis atmosphere.
 * Reuses one cached snapshot per dimension per 40-tick window and skips construction/sends
 * completely when zero players in that dimension subscribe to battlefield visuals.
 */
@EventBusSubscriber(modid = "blacklight")
public final class TheaterSkylineSync {
    public static final long SYNC_INTERVAL_TICKS = 40L;
    private record CachedSnapshot(long bucket, TheaterSkylinePayload payload) {}

    private static final Map<UUID, Boolean> SUBSCRIBED = new ConcurrentHashMap<>();
    private static final Map<ServerLevel, CachedSnapshot> CACHE = new WeakHashMap<>();
    private static int snapshotBuildCount;
    private static int packetsSentCount;

    private TheaterSkylineSync() {}

    public static void setSubscribed(UUID playerId, boolean subscribed) {
        if (playerId != null) SUBSCRIBED.put(playerId, subscribed);
    }

    public static boolean isSubscribed(UUID playerId) {
        return playerId != null && SUBSCRIBED.getOrDefault(playerId, Boolean.TRUE);
    }

    /** Exact eligibility check used by syncLevel (separates FakePlayer rejection from real player subscription gate). */
    public static boolean isEligibleSubscriber(UUID playerId, boolean fakePlayer, boolean alive) {
        return !fakePlayer && alive && isSubscribed(playerId);
    }

    public static int snapshotBuildCount() { return snapshotBuildCount; }
    public static int packetsSentCount() { return packetsSentCount; }
    public static void invalidate(ServerLevel level) {
        if (level != null) CACHE.remove(level);
    }
    public static void resetMetricsForTest() {
        snapshotBuildCount = 0;
        packetsSentCount = 0;
        CACHE.clear();
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            SUBSCRIBED.remove(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (level.getGameTime() % SYNC_INTERVAL_TICKS != 0L) return;
        syncLevel(level);
    }

    /** Broadcasts one dimension-cached snapshot to all subscribed players; returns packets sent (0 when nobody subscribes). */
    public static int syncLevel(ServerLevel level) {
        if (level == null || level.players().isEmpty()) return 0;
        if (!MilitaryCampaignSystem.supported(level) && !CityTravel.isCity(level.dimension())
                && !CrisisDistrict.lab(level.dimension())) return 0;
        var targets = new ArrayList<ServerPlayer>();
        for (var player : level.players()) {
            boolean isFake = player instanceof net.neoforged.neoforge.common.util.FakePlayer;
            if (!isEligibleSubscriber(player.getUUID(), isFake, player.isAlive())) continue;
            targets.add(player);
        }
        if (targets.isEmpty()) return 0;
        var payload = getOrBuildSnapshot(level);
        for (var player : targets) {
            PacketDistributor.sendToPlayer(player, payload);
            packetsSentCount++;
        }
        return targets.size();
    }

    public static TheaterSkylinePayload getOrBuildSnapshot(ServerLevel level) {
        long bucket = level.getGameTime() / SYNC_INTERVAL_TICKS;
        var cached = CACHE.get(level);
        if (cached != null && cached.bucket() == bucket) {
            return cached.payload();
        }
        var built = buildSnapshot(level);
        CACHE.put(level, new CachedSnapshot(bucket, built));
        return built;
    }

    public static TheaterSkylinePayload buildSnapshot(ServerLevel level) {
        snapshotBuildCount++;
        var data = MilitaryCampaignData.get(level);
        int[] states = new int[12];
        var hotspots = new ArrayList<Hotspot>();

        int crisisStage = 0;
        if (CrisisDistrict.lab(level.dimension())) {
            for (var ward : CrisisDistrict.get(level).allWards()) {
                crisisStage = Math.max(crisisStage, ward.stage + 1);
            }
        }
        var outbreak = com.codex.blacklight.infection.OutbreakData.get(level.getServer());
        if (outbreak.active()) {
            long ageMinutes = outbreak.elapsed(level.getServer().overworld().getGameTime()) / 1200L;
            crisisStage = Math.max(crisisStage, Math.clamp(1 + (int) (ageMinutes / 10L), 1, 5));
        }

        // Highest priority: Fortress Mega-Siege hotspot on blacklight:city Futian (emitted first so MAX_HOTSPOTS never starves it!)
        BlockPos navalOrigin = HarborLayout.post(true);
        boolean isFutianCity = level.dimension().equals(CityTravel.CITY) && CitySystem.futian(level);
        if (isFutianCity) {
            var hubs = StrategicHubSystem.get(level);
            if (hubs.isFortressUnderMegaSiege()) {
                hotspots.add(new Hotspot(FortressBastionLayout.CX, FortressBastionLayout.GROUND + 1,
                        FortressBastionLayout.WALL_Z, TheaterSkylinePayload.HOTSPOT_FORTRESS_SIEGE,
                        Math.max(50, hubs.fortressSiegeIntensity()), navalOrigin.getX(), navalOrigin.getZ()));
            }
        }

        // Evaluate 12 Futian districts from live territories, posts, and active operations.
        int fallenDistricts = 0;
        for (var territory : data.territories.values()) {
            if (territory.anchor == null) continue;
            var d = FutianDistricts.at(territory.anchor.getX(), territory.anchor.getZ());
            int idx = d == null ? -1 : d.id() - 1;
            if (territory.occupied) {
                if (idx >= 0 && idx < states.length) {
                    states[idx] = TheaterSkylinePayload.DISTRICT_RED;
                }
                if (hotspots.size() < TheaterSkylinePayload.MAX_HOTSPOTS) {
                    hotspots.add(new Hotspot(territory.anchor.getX(), Math.max(76, territory.anchor.getY() + 18),
                            territory.anchor.getZ(), TheaterSkylinePayload.HOTSPOT_RED_SPORE, 90, 0, 0));
                }
            }
        }

        for (var post : data.posts().toList()) {
            var d = FutianDistricts.at(post.box.getX(), post.box.getZ());
            int idx = d == null ? -1 : d.id() - 1;
            var army = data.theaters.get(post.watch);
            var front = army == null ? null : army.fronts.get(post.id);
            boolean strained = front != null && (front.pressure > 0 || !"HEALTHY".equals(front.supplyState));
            boolean underAttack = StrategicHordeSystem.committed(data, post.id) || post.retreat > 0 || strained;
            if (underAttack) {
                if (idx >= 0 && idx < states.length && states[idx] < TheaterSkylinePayload.DISTRICT_CONTESTED) {
                    states[idx] = TheaterSkylinePayload.DISTRICT_CONTESTED;
                }
                if (hotspots.size() < TheaterSkylinePayload.MAX_HOTSPOTS) {
                    hotspots.add(new Hotspot(post.box.getX(), Math.max(78, post.box.getY() + 16), post.box.getZ(),
                            TheaterSkylinePayload.HOTSPOT_BATTLE_SMOKE, 85, navalOrigin.getX(), navalOrigin.getZ()));
                }
                if (hotspots.size() < TheaterSkylinePayload.MAX_HOTSPOTS && CitySystem.futian(level)) {
                    hotspots.add(new Hotspot(post.box.getX(), Math.max(82, post.box.getY() + 20), post.box.getZ(),
                            TheaterSkylinePayload.HOTSPOT_ARTILLERY, 80, navalOrigin.getX(), navalOrigin.getZ()));
                }
            } else if (idx >= 0 && idx < states.length && states[idx] == TheaterSkylinePayload.DISTRICT_GREEN
                    && post.stock == 0 && post.waiting > 0) {
                states[idx] = TheaterSkylinePayload.DISTRICT_YELLOW;
            }
        }

        // Active marching strategic horde wings trigger contested smoke + heli patrol hotspots.
        for (var army : data.hordes.values()) {
            for (var wing : army.wings()) {
                if (wing.operation == null || (wing.marching <= 0 && wing.field.isEmpty())) continue;
                var dest = StrategicHordeSystem.destination(data, wing);
                if (dest == null) continue;
                var d = FutianDistricts.at(dest.getX(), dest.getZ());
                int idx = d == null ? -1 : d.id() - 1;
                if (idx >= 0 && idx < states.length && states[idx] < TheaterSkylinePayload.DISTRICT_CONTESTED) {
                    states[idx] = TheaterSkylinePayload.DISTRICT_CONTESTED;
                }
                int intensity = Math.clamp(40 + (int) Math.min(60, Math.log10(Math.max(10, wing.marching + wing.field.size())) * 12), 40, 100);
                if (hotspots.size() < TheaterSkylinePayload.MAX_HOTSPOTS) {
                    hotspots.add(new Hotspot(dest.getX(), Math.max(84, dest.getY() + 18), dest.getZ(),
                            TheaterSkylinePayload.HOTSPOT_HELI_PATROL, intensity, navalOrigin.getX(), navalOrigin.getZ()));
                }
            }
        }

        // Infrastructure power blackout check on Futian (Strategic Hub control states travel authoritatively in TheaterView!)
        if (CitySystem.futian(level)) {
            for (int s : states) if (s >= TheaterSkylinePayload.DISTRICT_RED) fallenDistricts++;
            if (fallenDistricts >= 3) crisisStage = Math.max(crisisStage, 3);
            if (fallenDistricts >= 6) crisisStage = Math.max(crisisStage, 4);
            if (fallenDistricts >= 9) crisisStage = Math.max(crisisStage, 5);
            // Infrastructure power blackout check on Futian (preserve DISTRICT_RED crimson glow & honor manual POWERED overrides!)
            var powerGrid = CityPowerGridSystem.getIfPresent(level);
            for (int i = 0; i < 10; i++) {
                boolean hasManual = powerGrid != null && powerGrid.hasManualOverride(i);
                if (powerGrid != null && powerGrid.districtState(i) == UrbanApocalypseRules.PowerState.BLACKOUT) {
                    if (states[i] < TheaterSkylinePayload.DISTRICT_RED) {
                        states[i] = TheaterSkylinePayload.DISTRICT_BLACKOUT;
                    }
                } else if (!hasManual && crisisStage >= 4 && states[i] == TheaterSkylinePayload.DISTRICT_YELLOW) {
                    states[i] = TheaterSkylinePayload.DISTRICT_BLACKOUT;
                }
            }
        }

        return new TheaterSkylinePayload(level.dimension().location(), crisisStage, states, hotspots);
    }
}
