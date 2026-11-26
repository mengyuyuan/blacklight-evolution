package com.codex.blacklight.city;

import com.codex.blacklight.network.CityFrontView;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Dynamic Crisis Escalation Order of Battle (OOB) for Regular Army / Marine Brigades & Blackwatch Divisions.
 * Scales smoothly from the initial Futian Task Force (1 Army Div + 1 Marine Regt = 15,870; Blackwatch 3,050)
 * up to full theater mobilization (10 Army Divs + Marine Brigades = 102,400; 3 Blackwatch Divs = 27,626)
 * as crisis stages deepen, districts fall, or million-scale infected hordes materialize — gated honestly by
 * Futian's real highway gates (#4, #6, #7, #10) and harbor/port chokepoints (#9, #11).
 */
@EventBusSubscriber(modid = "blacklight")
public final class TheaterEscalationSystem {
    public static final int[] REGULAR_TIER_TARGETS = {
            FutianForce.TOTAL, // Tier 0: 15,870 (1 Army Div + 1 Marine Regt)
            37_300,            // Tier 1: +21,430 (2 Army Divs + 2 Marine Brigades)
            68_400,            // Tier 2: 5 Army Divs + 4 Marine Brigades
            102_400            // Tier 3: 10 Army Divs + Marine Brigades (Full Theater Mobilization)
    };
    public static final int[] BLACKWATCH_TIER_TARGETS = {
            FutianForce.WATCH.total, // Tier 0: 3,050 (Blackwatch Task Force)
            11_242,                  // Tier 1: 1st Blackwatch Division
            19_434,                  // Tier 2: 2 Blackwatch Divisions
            27_626                   // Tier 3: 3 Blackwatch Divisions
    };

    private static final int[] HIGHWAY_GATE_DISTRICTS = {4, 6, 7, 10};
    private static final int[] SEA_GATE_DISTRICTS = {9, 11};
    private static final int MAX_BATCH_PER_PULSE_REGULAR = 4096;
    private static final int MAX_BATCH_PER_PULSE_WATCH = 1536;

    public record ChokepointStatus(int openHighway, int totalHighway, int openSea, int totalSea, double inflowRate) {
        public boolean encircled() { return openHighway == 0 && openSea == 0; }
        public int totalOpen() { return openHighway + openSea; }
        public int totalGates() { return totalHighway + totalSea; }
    }

    private TheaterEscalationSystem() {}

    /** Pure deterministic escalation tier resolver (0..3). */
    public static int evaluateTargetTier(int crisisStage, int fallenDistricts, int totalHordeStrength) {
        if (crisisStage >= 4 || fallenDistricts >= 9 || totalHordeStrength >= 500_000) return 3;
        if (crisisStage >= 3 || fallenDistricts >= 6 || totalHordeStrength >= 100_000) return 2;
        if (crisisStage >= 2 || fallenDistricts >= 3 || totalHordeStrength >= 10_000) return 1;
        return 0;
    }

    /** Pure chokepoint inflow multiplier: 1.00 normal, 0.60 single-gate bottleneck, 0.25 encircled airlift/beachhead trickle (-75%). */
    public static double computeInflowRate(int openHighwayGates, int openSeaGates) {
        int totalOpen = Math.max(0, openHighwayGates) + Math.max(0, openSeaGates);
        if (totalOpen <= 0) return 0.25;
        if (totalOpen == 1) return 0.60;
        return 1.00;
    }

    public static int targetAuthorized(boolean watch, int tier) {
        int clamped = Math.clamp(tier, 0, 3);
        return watch ? BLACKWATCH_TIER_TARGETS[clamped] : REGULAR_TIER_TARGETS[clamped];
    }

    public static ChokepointStatus assessChokepoints(MilitaryCampaignData data) {
        int openHighway = 0;
        for (int id : HIGHWAY_GATE_DISTRICTS) {
            var d = FutianDistricts.byId(id);
            if (d != null && !data.occupied(new BlockPos(d.hubX(), 64, d.hubZ()))) openHighway++;
        }
        int openSea = 0;
        for (int id : SEA_GATE_DISTRICTS) {
            var d = FutianDistricts.byId(id);
            if (d != null && !data.occupied(new BlockPos(d.hubX(), 64, d.hubZ()))) openSea++;
        }
        return new ChokepointStatus(openHighway, HIGHWAY_GATE_DISTRICTS.length,
                openSea, SEA_GATE_DISTRICTS.length, computeInflowRate(openHighway, openSea));
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (level.getGameTime() % 200 != 47) return;
        if (!MilitaryCampaignSystem.supported(level) && !CrisisDistrict.lab(level.dimension())) return;
        if (level.players().isEmpty() || !CommandAccess.commandEnabled(level)) return;
        step(level, MilitaryCampaignData.get(level));
    }

    public static int step(ServerLevel level, MilitaryCampaignData data) {
        if (data.theaters.isEmpty()) return 0;
        int crisisStage = 0;
        if (CrisisDistrict.lab(level.dimension())) {
            var cd = CrisisDistrict.get(level);
            for (var ward : cd.allWards()) crisisStage = Math.max(crisisStage, ward.stage);
        }
        int fallenDistricts = 0;
        for (var d : FutianDistricts.all()) {
            if (data.occupied(new BlockPos(d.hubX(), 64, d.hubZ()))) fallenDistricts++;
        }
        int totalHorde = 0;
        for (var h : data.hordes.values()) totalHorde = Math.min(2_000_000, totalHorde + h.living());

        int targetTier = evaluateTargetTier(crisisStage, fallenDistricts, totalHorde);
        if (targetTier <= 0) return 0;

        ChokepointStatus gates = assessChokepoints(data);
        int injectedTotal = 0;
        long now = level.getGameTime();
        for (var entry : data.theaters.entrySet()) {
            boolean watch = entry.getKey();
            TheaterArmy army = entry.getValue();
            if (!army.reference()) continue; // Keep legacy .19-.23 non-Futian save establishments untouched
            int desiredTotal = targetAuthorized(watch, targetTier);
            int remaining = desiredTotal - army.totalAuthorized();
            if (remaining <= 0) continue;

            int baseCap = watch ? MAX_BATCH_PER_PULSE_WATCH : MAX_BATCH_PER_PULSE_REGULAR;
            int scaledBatch = Math.max(128, (int) Math.round(baseCap * gates.inflowRate()));
            int toAdd = Math.min(remaining, scaledBatch);
            int prevTier = army.escalationTier;
            int added = army.applyEscalation(targetTier, toAdd);
            if (added > 0) {
                injectedTotal += added;
                BlockPos gatePos = firstEntryPoint(data, gates);
                data.report(CityFrontView.Event.MOBILIZED, gatePos, gatePos, added, now, watch ? 2 : 1);
                if (army.escalationTier > prevTier) {
                    var msg = Component.translatable(gates.encircled()
                                    ? "crisis.blacklight.escalation_encircled"
                                    : "crisis.blacklight.escalation_arrived",
                            Component.translatable(watch ? "campaign.blacklight.blackwatch" : "campaign.blacklight.military"),
                            army.escalationTier,
                            army.totalAuthorized(),
                            gates.totalOpen(),
                            gates.totalGates());
                    for (var player : level.players()) {
                        player.sendSystemMessage(msg);
                    }
                }
            }
        }
        if (injectedTotal > 0) data.setDirty();
        return injectedTotal;
    }

    private static BlockPos firstEntryPoint(MilitaryCampaignData data, ChokepointStatus gates) {
        for (int id : HIGHWAY_GATE_DISTRICTS) {
            var d = FutianDistricts.byId(id);
            if (d != null) {
                var pos = new BlockPos(d.hubX(), 64, d.hubZ());
                if (!data.occupied(pos)) return pos;
            }
        }
        for (int id : SEA_GATE_DISTRICTS) {
            var d = FutianDistricts.byId(id);
            if (d != null) {
                var pos = new BlockPos(d.hubX(), 64, d.hubZ());
                if (!data.occupied(pos)) return pos;
            }
        }
        return new BlockPos(980, 64, 1520);
    }
}
