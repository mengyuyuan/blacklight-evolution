package com.codex.blacklight.city;

import net.minecraft.util.Mth;

/**
 * Pure, zero-Entity-bootstrap offscreen city simulation & Prototype-grade infection ecology rules.
 * Designed for deterministic headless testing and sub-stepped time consistency (stepping 1x10min vs 10x1min
 * produces tightly bounded drift without loading chunks).
 */
public final class WardSimRules {
    private WardSimRules() {}

    public static final long SUBSTEP_TICKS = 200L;
    public static final int MAX_CATCHUP_STEPS = 36;
    public static final int ZONE_GREEN = 0;
    public static final int ZONE_YELLOW = 1;
    public static final int ZONE_RED = 2;

    /** Immutable snapshot of one 128x128 urban sector's simulated state. */
    public record WardState(
            int infection,   // 0..1000
            int hiveLevel,   // 0..4 (0=None, 1=Seedling, 2=Hive, 3=BroodNest, 4=MegaHive)
            int biomass,     // 0..1000
            int civilians,   // abstract/observed uninfected local population
            int sheltered,   // civilians currently inside camps/shelters
            int garrison,    // defending soldiers in sector
            int ammo,        // 0..1000 logistics munitions reserve
            int food,        // 0..1000 civic rations reserve
            int morale,      // 0..100 military garrison morale (<30 withdraw, <15 rout)
            int order,       // 0..100 civic order / calm (<35 unrest/hoarding, <15 riots)
            int heat,        // 0..100 military alert / escalation heat
            int power,       // 0..100 urban electrical/utility grid integrity
            long lastSimTick
    ) {
        public static WardState calmDefault(long now) {
            return new WardState(0, 0, 0, 24, 0, 2, 240, 220, 88, 92, 0, 100, now);
        }
    }

    /** Military escalation response tier driven by sector heat (0..100). */
    public enum EscalationTier {
        PATROL,          // heat < 25
        STRIKE_TEAM,     // 25..49
        ARMORED_QRF,     // 50..74 (Humvee/APC)
        GUNSHIP_SUPPORT, // 75..89 (Blackwatch Helicopter)
        HEAVY_ASSAULT    // >= 90 (Tank + Airstrike / Purge eligibility)
    }

    /** Civic martial-law crowd state driven by civic order & rations. */
    public enum CivicOrderState {
        CALM,
        ANXIOUS,
        HOARDING_PROTEST, // order < 40 -> protest/hoarding at checkpoints
        RIOT_LOCKDOWN     // order < 20 -> active unrest requiring lockdown
    }

    /** AI Theater Commander strategic posture recommendation for a sector. */
    public enum TheaterDirective {
        STABLE,
        REINFORCE_HOLD,
        COUNTERATTACK_CLEAR,
        RELIEF_EVACUATE,
        TACTICAL_WITHDRAW
    }

    /** Advances a sector's abstract ledger by {@code elapsedTicks} in fixed 200-tick substeps. */
    public static WardState advance(
            WardState state,
            int neighborMaxInfection,
            long elapsedTicks,
            boolean night,
            boolean raining) {
        if (elapsedTicks <= 0L) return state;
        int steps = (int) Math.min(MAX_CATCHUP_STEPS, elapsedTicks / SUBSTEP_TICKS);
        if (steps <= 0) return state;

        int inf = Mth.clamp(state.infection(), 0, 1000);
        int bio = Mth.clamp(state.biomass(), 0, 1000);
        int hive = Mth.clamp(state.hiveLevel(), 0, 4);
        int civ = Math.max(0, state.civilians());
        int shelt = Math.clamp(state.sheltered(), 0, Math.max(0, civ));
        int gar = Math.max(0, state.garrison());
        int ammo = Mth.clamp(state.ammo(), 0, 1000);
        int food = Mth.clamp(state.food(), 0, 1000);
        int morale = Mth.clamp(state.morale(), 0, 100);
        int order = Mth.clamp(state.order(), 0, 100);
        int heat = Mth.clamp(state.heat(), 0, 100);
        int power = Mth.clamp(state.power(), 0, 100);

        for (int i = 0; i < steps; i++) {
            // 1. Hive lifecycle driven by accumulated biomass (Prototype 4-tier growth)
            int targetHive = hiveLevelForBiomass(bio);
            if (targetHive > hive && inf >= 180) {
                hive = Math.min(4, hive + 1);
            }
            if (hive > 0) {
                inf += hive * (night ? 16 : 11);
                bio += hive * 5;
            }

            // 2. Cross-ward infection spillover from hotter neighboring sectors
            if (neighborMaxInfection > inf + 100) {
                int bleed = Math.max(3, (neighborMaxInfection - inf) / 30);
                inf += night ? (bleed * 3) / 2 : bleed;
            }

            // 3. Military garrison suppression, ammo consumption & morale dynamics
            float sightMult = militarySightMultiplier(raining, night);
            float ammoMult = ammo > 0 ? 1.0F : 0.25F;
            float moraleMult = morale < 15 ? 0.15F : (morale < 30 ? 0.50F : 1.0F);
            int suppress = Math.round(gar * 6.5F * sightMult * ammoMult * moraleMult);
            if (inf > 0 && gar > 0) {
                inf = Math.max(0, inf - suppress);
                int ammoUsed = Math.min(ammo, Math.max(1, gar * 2));
                ammo -= ammoUsed;
                if (inf > gar * 35) {
                    // Outnumbered garrison suffers morale shock & abstract attrition
                    morale = Math.max(0, morale - (ammo <= 0 ? 9 : 5));
                    long globalStep = (state.lastSimTick() / SUBSTEP_TICKS) + i;
                    if (inf >= 650 && gar > 0 && (globalStep % 2L == 0L)) {
                        gar = Math.max(0, gar - 1);
                        bio = Math.min(1000, bio + 14);
                    }
                    heat = Math.min(100, heat + 7);
                } else {
                    morale = Math.min(100, morale + (ammo > 20 ? 3 : 0));
                }
            } else {
                morale = Math.min(100, morale + 2);
                heat = Math.max(0, heat - 3);
            }

            // 4. Civilian losses & shelter evacuation flow
            int exposedCiv = Math.max(0, civ - shelt);
            if (inf >= 260 && exposedCiv > 0) {
                int lost = Math.min(exposedCiv, Math.max(1, (inf - 200) / 180));
                civ = Math.max(0, civ - lost);
                bio = Math.min(1000, bio + lost * 16);
                inf = Math.min(1000, inf + lost * 10);
                order = Math.max(0, order - lost * 4);
                heat = Math.min(100, heat + lost * 3);
            }

            // 5. Civic food -> order / morale chain
            if (civ > 0) {
                int eaten = Math.max(1, civ / 10);
                if (food >= eaten) {
                    food -= eaten;
                    if (inf < 150) order = Math.min(100, order + 2);
                } else {
                    food = 0;
                    order = Math.max(0, order - 7); // Starvation/ration shortage drives civic unrest!
                }
            }
            if (inf >= 350) {
                order = Math.max(0, order - 4);
            }

            // 6. Urban electrical/utility grid strain
            if (inf >= 600 || order < 20) {
                power = Math.max(0, power - 5);
            } else if (inf < 150 && order >= 60) {
                power = Math.min(100, power + 3);
            }

            inf = Mth.clamp(inf, 0, 1000);
            bio = Mth.clamp(bio, 0, 1000);
            shelt = Math.min(shelt, civ);
        }

        return new WardState(
                inf, hive, bio, civ, shelt, gar, ammo, food, morale, order, heat, power,
                state.lastSimTick() + (long) steps * SUBSTEP_TICKS
        );
    }

    /** Applying a destroyed Building Hive reduces sector infection by 45% and resets hive level cleanly. */
    public static WardState onHiveDestroyed(WardState state) {
        return onHiveDestroyed(state, state.lastSimTick());
    }

    public static WardState onHiveDestroyed(WardState state, long now) {
        int nextInf = Math.max(0, (state.infection() * 55) / 100);
        // Cap remaining biomass strictly below hiveLevelForBiomass(1) threshold (40) so hive cannot immediately resurrect!
        int nextBio = Math.min(30, Math.max(0, state.biomass() / 4));
        int nextMorale = Math.min(100, state.morale() + 18);
        int nextOrder = Math.min(100, state.order() + 14);
        return new WardState(
                nextInf, 0, nextBio, state.civilians(), state.sheltered(),
                state.garrison(), state.ammo(), state.food(), nextMorale, nextOrder,
                Math.max(0, state.heat() - 12), Math.min(100, state.power() + 10),
                Math.max(state.lastSimTick(), now)
        );
    }

    /** 4-tier Hive growth level from accumulated biomass (0=None, 1=Seedling, 2=Hive, 3=BroodNest, 4=MegaHive). */
    public static int hiveLevelForBiomass(int biomass) {
        if (biomass >= 480) return 4;
        if (biomass >= 260) return 3;
        if (biomass >= 120) return 2;
        if (biomass >= 40) return 1;
        return 0;
    }

    /** Maps sector infection (0..1000) cleanly to GREEN / YELLOW / RED zone tier. */
    public static int zoneColorForInfection(int infection) {
        if (infection >= 650) return ZONE_RED;
        if (infection >= 250) return ZONE_YELLOW;
        return ZONE_GREEN;
    }

    /** Whether a sector's accumulated biomass can evolve/spawn a Leader Hunter raiding squad. */
    public static boolean shouldEvolveLeaderHunter(int sectorBiomass, int activeLeadersInDim, boolean night) {
        if (activeLeadersInDim >= 4) return false;
        int threshold = night ? 110 : 160;
        return sectorBiomass >= threshold;
    }

    /** Prototype-style nocturnal pressure multiplier (night=1.5x, day=1.0x). */
    public static float nightSpawnMultiplier(long dayTime) {
        long h = Math.floorMod(dayTime, 24000L);
        return (h >= 13000L && h < 23000L) ? 1.5F : 1.0F;
    }

    /** Weather & darkness impact on military line-of-sight & suppression efficiency. */
    public static float militarySightMultiplier(boolean raining, boolean night) {
        float m = 1.0F;
        if (raining) m *= 0.75F;
        if (night) m *= 0.85F;
        return m;
    }

    /** Maps sector heat (0..100) to Prototype-style military response escalation tier. */
    public static EscalationTier escalationForHeat(int heat) {
        if (heat >= 90) return EscalationTier.HEAVY_ASSAULT;
        if (heat >= 75) return EscalationTier.GUNSHIP_SUPPORT;
        if (heat >= 50) return EscalationTier.ARMORED_QRF;
        if (heat >= 25) return EscalationTier.STRIKE_TEAM;
        return EscalationTier.PATROL;
    }

    /** Maps civic order (0..100) and ration reserve to martial-law crowd state. */
    public static CivicOrderState civicOrderState(int order, int food) {
        if (order < 20) return CivicOrderState.RIOT_LOCKDOWN;
        if (order < 40 || (food <= 0 && order < 55)) return CivicOrderState.HOARDING_PROTEST;
        if (order < 68) return CivicOrderState.ANXIOUS;
        return CivicOrderState.CALM;
    }

    /** Pure deterministic AI Theater Commander decision given a sector's state and available reserve troops. */
    public static TheaterDirective evaluateTheaterDirective(WardState s, int reserveAvailable) {
        if (s.garrison() > 0 && (s.morale() < 25 || (s.ammo() <= 0 && s.infection() >= 600))) {
            return TheaterDirective.TACTICAL_WITHDRAW;
        }
        if (s.infection() >= 650 && s.hiveLevel() >= 2 && reserveAvailable >= 8) {
            return TheaterDirective.COUNTERATTACK_CLEAR;
        }
        if (s.civilians() >= 8 && (s.infection() >= 350 || s.food() < 30 || s.order() < 40)) {
            return TheaterDirective.RELIEF_EVACUATE;
        }
        if (s.infection() >= 220 && reserveAvailable >= 4) {
            return TheaterDirective.REINFORCE_HOLD;
        }
        return TheaterDirective.STABLE;
    }

    /** Persistent Outbreak Day counter starting from Day 1. */
    public static int outbreakDayNumber(long elapsedTicks) {
        return 1 + (int) Math.floorDiv(Math.max(0L, elapsedTicks), 24000L);
    }

    /** Military garrison morale withdrawal/rout helper (pure headless-testable). */
    public static boolean shouldGarrisonWithdraw(int morale, int ammo, int nearbyInfected) {
        if (morale < 15) return true;
        if (morale < 30 && nearbyInfected >= 4) return true;
        return ammo <= 0 && morale < 40 && nearbyInfected >= 6;
    }
}
