package com.codex.blacklight.city;

import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;

/**
 * Tracks real-time strategic control over Futian's three monumental hubs:
 * 1) Dual-Use International Airport — military airlift bonus vs CVN-78 Harbor fallback when lost.
 * 2) Civic Stadium Evacuation Bastion — shelter protection vs 30s quarantine-breach chain outbreak
 *    surging strategic horde reserves by +5,000..20,000.
 * 3) South Fortress Bastion — active Resident Evil 5-scale mega-siege front & defense intensity.
 */
public final class StrategicHubSystem extends SavedData {
    public enum Hub {
        AIRPORT(0, DualUseAirportLayout.HUB_CENTER),
        STADIUM(1, CivicStadiumLayout.HUB_CENTER),
        FORTRESS(2, FortressBastionLayout.HUB_CENTER);

        public final int id;
        public final BlockPos center;

        Hub(int id, BlockPos center) {
            this.id = id;
            this.center = center;
        }
    }

    public enum ControlState { MILITARY, CONTESTED, INFECTED }

    public static final int BREACH_TICKS_REQUIRED = 600; // 30 seconds sustained breach
    public static final long BREACH_COOLDOWN_TICKS = 6000L; // 5 minutes between chain outbreaks
    public static final int MIN_BREACH_RESERVE_INJECT = 5000;
    public static final int MAX_BREACH_RESERVE_INJECT = 20000;
    private static final String DATA_NAME = "blacklight_strategic_hubs";

    private final Map<Hub, ControlState> states = new EnumMap<>(Hub.class);
    private int stadiumBreachTicks;
    private long lastStadiumBreachTick = Long.MIN_VALUE;
    private transient long lastStadiumSecuredBroadcastTick = Long.MIN_VALUE;
    private int fortressSiegeIntensity;
    private boolean forcedFortressSiege;

    public StrategicHubSystem() {
        for (Hub h : Hub.values()) states.put(h, ControlState.MILITARY);
    }

    public static StrategicHubSystem get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new Factory<>(StrategicHubSystem::new, StrategicHubSystem::load),
                DATA_NAME);
    }

    public ControlState state(Hub hub) { return states.getOrDefault(hub, ControlState.MILITARY); }
    public boolean isAirportAirliftActive() { return state(Hub.AIRPORT) == ControlState.MILITARY; }
    public boolean isHarborFallbackRequired() { return state(Hub.AIRPORT) == ControlState.INFECTED; }
    public int stadiumBreachTicks() { return stadiumBreachTicks; }
    public int fortressSiegeIntensity() { return fortressSiegeIntensity; }
    public boolean isFortressUnderMegaSiege() { return forcedFortressSiege || fortressSiegeIntensity >= 40; }

    /** Pure headless-testable hub control transition rule from live local military vs infected presence. */
    public static ControlState evaluateControl(int militaryCount, int infectedCount, ControlState current) {
        if (infectedCount <= 0 && militaryCount <= 0) return current;
        if (infectedCount >= 8 && infectedCount >= militaryCount * 2) return ControlState.INFECTED;
        if (militaryCount >= 4 && militaryCount >= infectedCount * 2) return ControlState.MILITARY;
        if (infectedCount >= 3) return ControlState.CONTESTED;
        return current;
    }

    /** Pure headless-testable stadium breach horde reserve injection calculator (5,000..20,000). */
    public static int computeBreachInjection(int crisisStage, int breachedAttackers) {
        int stageBonus = Math.clamp(crisisStage, 0, 5) * 2000;
        int attackerBonus = Math.clamp(breachedAttackers, 1, 50) * 100;
        return Math.clamp(MIN_BREACH_RESERVE_INJECT + stageBonus + attackerBonus,
                MIN_BREACH_RESERVE_INJECT, MAX_BREACH_RESERVE_INJECT);
    }

    /** Pure headless-testable theater airlift supply multiplier (1.35 when airport held, 0.70 on harbor fallback). */
    public static double theaterSupplyMultiplier(ControlState airportState) {
        return switch (airportState) {
            case MILITARY -> 1.35;
            case CONTESTED -> 1.00;
            case INFECTED -> 0.70;
        };
    }

    /** Quantizes scaled reinforcement interval to a multiple of 20 ticks so MilitaryCampaignSystem's 20-tick loop stays aligned. */
    public static int scaledReinforcementInterval(int baseInterval, ControlState airportState) {
        double scaled = Math.max(20.0, baseInterval / theaterSupplyMultiplier(airportState));
        return Math.max(20, (int) (Math.round(scaled / 20.0) * 20L));
    }

    public void setControl(Hub hub, ControlState next) {
        if (hub != null && next != null && states.put(hub, next) != next) {
            setDirty();
        }
    }

    public void setForcedFortressSiege(boolean active, int intensity) {
        forcedFortressSiege = active;
        fortressSiegeIntensity = active ? Math.clamp(intensity, 55, 100) : 0;
        if (active) {
            states.put(Hub.FORTRESS, ControlState.CONTESTED);
        } else {
            states.put(Hub.FORTRESS, ControlState.MILITARY);
        }
        setDirty();
    }

    public int triggerStadiumBreach(ServerLevel level, int attackers) {
        long now = level.getGameTime();
        states.put(Hub.STADIUM, ControlState.INFECTED);
        stadiumBreachTicks = 0;
        lastStadiumBreachTick = now;
        int crisisStage = 3;
        var outbreak = com.codex.blacklight.infection.OutbreakData.get(level.getServer());
        if (outbreak.active()) {
            long ageMin = outbreak.elapsed(level.getServer().overworld().getGameTime()) / 1200L;
            crisisStage = Math.clamp(1 + (int) (ageMin / 10L), 1, 5);
        }
        int injected = computeBreachInjection(crisisStage, attackers);
        var data = MilitaryCampaignData.get(level);
        int totalAdded = 0;
        int hordeCount = data.hordes.size();
        if (hordeCount > 0) {
            int remaining = injected;
            int idx = 0;
            for (var horde : data.hordes.values()) {
                int share = (idx == hordeCount - 1) ? remaining : Math.max(1, injected / hordeCount);
                int room = Math.max(0, StrategicHorde.CAPACITY - horde.living());
                int add = Math.min(room, Math.min(remaining, share));
                if (add > 0) {
                    horde.ready += add;
                    horde.brood.born(add);
                    totalAdded += add;
                    remaining -= add;
                }
                idx++;
                if (remaining <= 0) break;
            }
        }
        if (totalAdded > 0) {
            data.setDirty();
            broadcast(level, Component.translatable("message.blacklight.hub_stadium_breach", totalAdded));
        }
        setDirty();
        return totalAdded;
    }

    public static void tick(ServerLevel level) {
        if (level == null || !level.dimension().equals(CityTravel.CITY) || !CitySystem.futian(level) || level.players().isEmpty()) return;
        var hubData = get(level);
        long now = level.getGameTime();

        // 1) Dual-Use International Airport evaluation
        if (level.isPositionEntityTicking(DualUseAirportLayout.HUB_CENTER)) {
            int[] counts = countPresence(level, DualUseAirportLayout.HUB_CENTER, 96.0);
            ControlState prev = hubData.state(Hub.AIRPORT);
            ControlState next = evaluateControl(counts[0], counts[1], prev);
            if (next != prev) {
                hubData.setControl(Hub.AIRPORT, next);
                if (next == ControlState.INFECTED) {
                    broadcast(level, Component.translatable("message.blacklight.hub_airport_captured"));
                } else if (next == ControlState.MILITARY) {
                    broadcast(level, Component.translatable("message.blacklight.hub_airport_reclaimed"));
                }
            }
        }

        // 2) Civic Stadium Quarantine Breach monitoring (30s sustained breach triggers chain outbreak!)
        if (level.isPositionEntityTicking(CivicStadiumLayout.HUB_CENTER)) {
            int[] counts = countPresence(level, CivicStadiumLayout.HUB_CENTER, 84.0);
            ControlState prev = hubData.state(Hub.STADIUM);
            ControlState next = evaluateControl(counts[0], counts[1], prev);
            if (counts[1] >= 4 && counts[1] > counts[0]) {
                int nextTicks = Math.min(BREACH_TICKS_REQUIRED + 40, hubData.stadiumBreachTicks + 40);
                if (nextTicks != hubData.stadiumBreachTicks) {
                    hubData.stadiumBreachTicks = nextTicks;
                    hubData.setDirty();
                }
                if (hubData.stadiumBreachTicks >= BREACH_TICKS_REQUIRED
                        && (hubData.lastStadiumBreachTick == Long.MIN_VALUE || now - hubData.lastStadiumBreachTick >= BREACH_COOLDOWN_TICKS)) {
                    hubData.triggerStadiumBreach(level, counts[1]);
                } else if (prev != ControlState.INFECTED) {
                    hubData.setControl(Hub.STADIUM, ControlState.CONTESTED);
                }
            } else {
                if (hubData.stadiumBreachTicks > 0) {
                    hubData.stadiumBreachTicks = Math.max(0, hubData.stadiumBreachTicks - 40);
                    hubData.setDirty();
                }
                if (next != prev) {
                    boolean hadActiveCrisis = prev == ControlState.INFECTED || hubData.stadiumBreachTicks > 0;
                    hubData.setControl(Hub.STADIUM, next);
                    if (next == ControlState.MILITARY && hadActiveCrisis
                            && (hubData.lastStadiumSecuredBroadcastTick == Long.MIN_VALUE
                                    || now - hubData.lastStadiumSecuredBroadcastTick >= 2400L)) {
                        hubData.lastStadiumSecuredBroadcastTick = now;
                        broadcast(level, Component.translatable("message.blacklight.hub_stadium_secured"));
                    }
                }
            }
        }

        // 3) South Fortress Bastion Mega-Siege monitoring (scans BOTH kill-zone and fortress courtyard/walls/HQ)
        if (hubData.forcedFortressSiege) {
            hubData.fortressSiegeIntensity = Math.max(85, hubData.fortressSiegeIntensity);
        } else {
            int liveSiege = 0;
            if (level.isPositionEntityTicking(FortressBastionLayout.HUB_CENTER)) {
                AABB fortressAndKillZone = new AABB(
                        FortressBastionLayout.WEST - 64.0, 56.0, 1320.0,
                        FortressBastionLayout.EAST + 64.0, 108.0, FortressBastionLayout.SOUTH + 16.0);
                int[] counts = countPresenceInBox(level, fortressAndKillZone);
                liveSiege = counts[1] >= 4 ? Math.clamp(35 + counts[1] * 4, 40, 100) : 0;
                ControlState prev = hubData.state(Hub.FORTRESS);
                ControlState next = evaluateControl(counts[0], counts[1], prev);
                if (next != prev) {
                    hubData.setControl(Hub.FORTRESS, next);
                }
            }
            // Also elevate siege intensity when active strategic horde wings march across southern Futian
            var campaign = MilitaryCampaignData.get(level);
            for (var army : campaign.hordes.values()) {
                for (var wing : army.wings()) {
                    if (wing.operation != null && (wing.marching > 50 || !wing.field.isEmpty())) {
                        liveSiege = Math.max(liveSiege, Math.clamp(50 + wing.marching / 200, 50, 95));
                    }
                }
            }
            if (liveSiege != hubData.fortressSiegeIntensity) {
                boolean justStarted = hubData.fortressSiegeIntensity < 40 && liveSiege >= 40;
                hubData.fortressSiegeIntensity = liveSiege;
                hubData.setDirty();
                if (justStarted) {
                    broadcast(level, Component.translatable("message.blacklight.hub_fortress_siege"));
                }
            }
        }
    }

    private static int[] countPresence(ServerLevel level, BlockPos center, double radius) {
        return countPresenceInBox(level, new AABB(center).inflate(radius, 32.0, radius));
    }

    private static int[] countPresenceInBox(ServerLevel level, AABB box) {
        int military = 0;
        int infected = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box, LivingEntity::isAlive)) {
            if (e instanceof MilitarySoldier ms && !ms.isTrafficCrew() && !BlacklightInfectionSystem.isInfected(e)) {
                military++;
            } else if (BlacklightInfectionSystem.isInfected(e) && !(e instanceof net.minecraft.world.entity.player.Player)) {
                infected++;
            }
        }
        return new int[]{military, infected};
    }

    private static void broadcast(ServerLevel level, Component message) {
        for (var player : level.players()) {
            player.sendSystemMessage(message);
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        for (Hub h : Hub.values()) {
            tag.putInt("Hub_" + h.name(), state(h).ordinal());
        }
        tag.putInt("StadiumBreachTicks", stadiumBreachTicks);
        tag.putLong("LastStadiumBreach", lastStadiumBreachTick);
        tag.putInt("FortressSiegeIntensity", fortressSiegeIntensity);
        tag.putBoolean("ForcedFortressSiege", forcedFortressSiege);
        return tag;
    }

    public static StrategicHubSystem load(CompoundTag tag, HolderLookup.Provider registries) {
        var sys = new StrategicHubSystem();
        for (Hub h : Hub.values()) {
            int ord = tag.getInt("Hub_" + h.name());
            if (ord >= 0 && ord < ControlState.values().length) {
                sys.states.put(h, ControlState.values()[ord]);
            }
        }
        sys.stadiumBreachTicks = Math.max(0, tag.getInt("StadiumBreachTicks"));
        sys.lastStadiumBreachTick = tag.contains("LastStadiumBreach") ? tag.getLong("LastStadiumBreach") : Long.MIN_VALUE;
        sys.fortressSiegeIntensity = Math.clamp(tag.getInt("FortressSiegeIntensity"), 0, 100);
        sys.forcedFortressSiege = tag.getBoolean("ForcedFortressSiege");
        return sys;
    }
}
