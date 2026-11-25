package com.codex.blacklight.city;

import net.minecraft.nbt.CompoundTag;

/** Lightweight 4-axis urban infrastructure & civic-stress ledger feeding the district crisis index. */
public final class CivicInfrastructure {
    private int medicalLoad;
    private int utilityStrain;
    private int trafficCongestion;
    private int socialPanic;
    private long lastTurnedBack;

    public int medicalLoad() { return medicalLoad; }
    public int utilityStrain() { return utilityStrain; }
    public int trafficCongestion() { return trafficCongestion; }
    public int socialPanic() { return socialPanic; }

    public boolean anyActive() {
        return medicalLoad > 0 || utilityStrain > 0 || trafficCongestion > 0 || socialPanic > 0;
    }

    /**
     * Evaluate 4 lightweight urban indicators in [0..100].
     * Guarantees 0 across all axes during calm, uninfected, unblocked operation so calm streets stay stable.
     */
    public void assess(int stage, int injured, int losses, int residents, int alarmedResidents,
                       int housed, int shelterStock, boolean shelterOpen, boolean cordonOpen,
                       long turnedBack, int blockedLoads) {
        long turnedDelta = Math.max(0L, turnedBack - lastTurnedBack);
        lastTurnedBack = Math.max(lastTurnedBack, turnedBack);

        int med = injured * 14 + (shelterOpen && shelterStock == 0 ? 28 : shelterOpen && shelterStock < 6 ? 12 : 0)
                + (shelterOpen ? Math.max(0, housed - 3) * 12 : 0);
        int util = stage >= 3 ? (stage - 2) * 18 + Math.min(40, losses * 7) : (losses >= 3 ? losses * 5 : 0);
        int traffic = (cordonOpen ? 18 + (int) Math.min(42L, turnedDelta * 12L) : 0) + Math.min(40, blockedLoads * 20);
        int panic = residents <= 0 ? 0 : (alarmedResidents * 100 / residents) + Math.min(30, losses * 6);
        if (stage == 0 && injured == 0 && alarmedResidents == 0 && losses == 0 && !cordonOpen && blockedLoads == 0) {
            med = util = traffic = panic = 0;
        }
        medicalLoad = Math.clamp(med, 0, 100);
        utilityStrain = Math.clamp(util, 0, 100);
        trafficCongestion = Math.clamp(traffic, 0, 100);
        socialPanic = Math.clamp(panic, 0, 100);
    }

    /** Bounded [0..10] additive crisis pressure bonus; strictly 0 when calm with zero active threats/losses. */
    public int crisisBonus(int stage, int knownThreats, int losses) {
        if (knownThreats <= 0 && losses <= 0) return 0;
        if (stage == 0 && knownThreats <= 0) return 0;
        int avg = (medicalLoad + utilityStrain + trafficCongestion + socialPanic) / 4;
        return Math.clamp(avg / 10, 0, 10);
    }

    public CompoundTag save() {
        var n = new CompoundTag();
        n.putIntArray("metrics", new int[]{medicalLoad, utilityStrain, trafficCongestion, socialPanic});
        n.putLong("lastTurned", lastTurnedBack);
        return n;
    }

    public void load(CompoundTag n) {
        int[] m = n.getIntArray("metrics");
        if (m.length == 4) {
            medicalLoad = Math.clamp(m[0], 0, 100);
            utilityStrain = Math.clamp(m[1], 0, 100);
            trafficCongestion = Math.clamp(m[2], 0, 100);
            socialPanic = Math.clamp(m[3], 0, 100);
        }
        lastTurnedBack = Math.max(0L, n.getLong("lastTurned"));
    }
}
