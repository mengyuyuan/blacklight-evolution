package com.codex.blacklight.military.aircraft;

import com.codex.blacklight.military.logistics.OrdnanceType;
import java.util.EnumMap;
import java.util.Map;

/**
 * Real pylon/magazine ordnance loadout for fixed-wing aircraft (F-35A/C fighters and A-10C attackers).
 * Replaces the single legacy firework-rocket boolean while remaining save-compatible with legacy NBT.
 * Pure Java with zero Minecraft bootstrap dependency.
 */
public final class WingOrdnanceLoadout {
    public static final int F35_MAX_JDAM = 2;
    public static final int F35_MAX_AAM = 2;
    public static final int F35_MAX_CANNON = 180;

    public static final int A10_MAX_GAU8_BURSTS = 6;
    public static final int A10_MAX_ROCKETS = 14;
    public static final int A10_MAX_AGM = 4;

    private final boolean fighter;
    private int jdam;
    private int aam;
    private int cannonRounds;
    private int gau8Bursts;
    private int rockets70mm;
    private int agmMissiles;

    public WingOrdnanceLoadout(boolean fighter) {
        this.fighter = fighter;
    }

    public static WingOrdnanceLoadout standardFull(boolean fighter) {
        WingOrdnanceLoadout l = new WingOrdnanceLoadout(fighter);
        l.fillStandard();
        return l;
    }

    public boolean fighter() { return fighter; }
    public int jdam() { return jdam; }
    public int aam() { return aam; }
    public int cannonRounds() { return cannonRounds; }
    public int gau8Bursts() { return gau8Bursts; }
    public int rockets70mm() { return rockets70mm; }
    public int agmMissiles() { return agmMissiles; }

    public void fillStandard() {
        if (fighter) {
            jdam = F35_MAX_JDAM;
            aam = F35_MAX_AAM;
            cannonRounds = F35_MAX_CANNON;
            gau8Bursts = 0;
            rockets70mm = 0;
            agmMissiles = 0;
        } else {
            jdam = 0;
            aam = 0;
            cannonRounds = 0;
            gau8Bursts = A10_MAX_GAU8_BURSTS;
            rockets70mm = A10_MAX_ROCKETS;
            agmMissiles = A10_MAX_AGM;
        }
    }

    public void clear() {
        jdam = 0;
        aam = 0;
        cannonRounds = 0;
        gau8Bursts = 0;
        rockets70mm = 0;
        agmMissiles = 0;
    }

    public void setCounts(int jdam, int aam, int cannonRounds, int gau8Bursts, int rockets70mm, int agmMissiles) {
        if (fighter) {
            this.jdam = clamp(jdam, 0, F35_MAX_JDAM);
            this.aam = clamp(aam, 0, F35_MAX_AAM);
            this.cannonRounds = clamp(cannonRounds, 0, F35_MAX_CANNON);
            this.gau8Bursts = 0;
            this.rockets70mm = 0;
            this.agmMissiles = 0;
        } else {
            this.jdam = 0;
            this.aam = 0;
            this.cannonRounds = 0;
            this.gau8Bursts = clamp(gau8Bursts, 0, A10_MAX_GAU8_BURSTS);
            this.rockets70mm = clamp(rockets70mm, 0, A10_MAX_ROCKETS);
            this.agmMissiles = clamp(agmMissiles, 0, A10_MAX_AGM);
        }
    }

    /** True if the airframe carries ground-attack munitions (JDAM / GAU-8 / AGM / 70mm rockets). */
    public boolean hasGroundStrikeOrdnance() {
        return fighter ? (jdam > 0 || cannonRounds >= 30) : (gau8Bursts > 0 || agmMissiles > 0 || rockets70mm >= 2);
    }

    /** True if the airframe can still intercept hostile flyers or conduct strike passes. */
    public boolean hasAnyCombatOrdnance() {
        return fighter ? (jdam > 0 || aam > 0 || cannonRounds >= 30) : (gau8Bursts > 0 || agmMissiles > 0 || rockets70mm >= 2);
    }

    /** True when all combat pylons and gun magazines are exhausted (Winchester). */
    public boolean isWinchester() {
        return !hasAnyCombatOrdnance();
    }

    /** True when the aircraft carries at least half a combat load and is ready to launch a sortie. */
    public boolean readyForSortie() {
        if (fighter) {
            return jdam > 0 || aam > 0;
        }
        return gau8Bursts >= 2 || agmMissiles > 0 || rockets70mm >= 4;
    }

    public boolean isFull() {
        if (fighter) {
            return jdam >= F35_MAX_JDAM && aam >= F35_MAX_AAM && cannonRounds >= F35_MAX_CANNON;
        }
        return gau8Bursts >= A10_MAX_GAU8_BURSTS && rockets70mm >= A10_MAX_ROCKETS && agmMissiles >= A10_MAX_AGM;
    }

    public boolean consumeJdam() {
        if (!fighter || jdam <= 0) return false;
        jdam--;
        return true;
    }

    public boolean consumeAam() {
        if (!fighter || aam <= 0) return false;
        aam--;
        return true;
    }

    public boolean consumeFighterCannonBurst() {
        if (!fighter || cannonRounds < 30) return false;
        cannonRounds -= 30;
        return true;
    }

    public boolean consumeGau8Burst() {
        if (fighter || gau8Bursts <= 0) return false;
        gau8Bursts--;
        return true;
    }

    public boolean consumeAgm() {
        if (fighter || agmMissiles <= 0) return false;
        agmMissiles--;
        return true;
    }

    public int consumeRocketSalvo(int requested) {
        if (fighter || rockets70mm <= 0 || requested <= 0) return 0;
        int fired = Math.min(rockets70mm, requested);
        rockets70mm -= fired;
        return fired;
    }

    /** Computes exact missing ordnance counts needed to reach full combat pylons. */
    public Map<OrdnanceType, Integer> deficits() {
        Map<OrdnanceType, Integer> map = new EnumMap<>(OrdnanceType.class);
        if (fighter) {
            if (jdam < F35_MAX_JDAM) map.put(OrdnanceType.JDAM_BOMB, F35_MAX_JDAM - jdam);
            if (aam < F35_MAX_AAM) map.put(OrdnanceType.AAM_MISSILE, F35_MAX_AAM - aam);
            if (cannonRounds < F35_MAX_CANNON) {
                int belts = (F35_MAX_CANNON - cannonRounds + 59) / 60;
                map.put(OrdnanceType.HELI_30MM, belts * 60);
            }
        } else {
            if (gau8Bursts < A10_MAX_GAU8_BURSTS) map.put(OrdnanceType.GAU8_30MM, A10_MAX_GAU8_BURSTS - gau8Bursts);
            if (agmMissiles < A10_MAX_AGM) map.put(OrdnanceType.AGM_MISSILE, A10_MAX_AGM - agmMissiles);
            if (rockets70mm < A10_MAX_ROCKETS) map.put(OrdnanceType.HELI_70MM, A10_MAX_ROCKETS - rockets70mm);
        }
        return map;
    }

    /** Loads a specific ordnance type up to pylon capacity and returns actual units accepted. */
    public int addOrdnance(OrdnanceType type, int offered) {
        if (type == null || offered <= 0) return 0;
        if (fighter) {
            return switch (type) {
                case JDAM_BOMB -> {
                    int n = Math.min(offered, F35_MAX_JDAM - jdam);
                    jdam += n;
                    yield n;
                }
                case AAM_MISSILE -> {
                    int n = Math.min(offered, F35_MAX_AAM - aam);
                    aam += n;
                    yield n;
                }
                case HELI_30MM, AUTOCANNON_ROUND -> {
                    int n = Math.min(offered, F35_MAX_CANNON - cannonRounds);
                    cannonRounds += n;
                    yield n;
                }
                default -> 0;
            };
        } else {
            return switch (type) {
                case GAU8_30MM -> {
                    int n = Math.min(offered, A10_MAX_GAU8_BURSTS - gau8Bursts);
                    gau8Bursts += n;
                    yield n;
                }
                case AGM_MISSILE, HELI_HELLFIRE -> {
                    int n = Math.min(offered, A10_MAX_AGM - agmMissiles);
                    agmMissiles += n;
                    yield n;
                }
                case HELI_70MM, VEHICLE_ROCKET -> {
                    int n = Math.min(offered, A10_MAX_ROCKETS - rockets70mm);
                    rockets70mm += n;
                    yield n;
                }
                default -> 0;
            };
        }
    }

    /** Packs all counters into a compact 6-element int array for SynchedEntityData / NBT. */
    public int[] toIntArray() {
        return new int[]{jdam, aam, cannonRounds, gau8Bursts, rockets70mm, agmMissiles};
    }

    public void fromIntArray(int[] arr) {
        if (arr == null || arr.length < 6) return;
        setCounts(arr[0], arr[1], arr[2], arr[3], arr[4], arr[5]);
    }

    public String summary() {
        if (fighter) {
            return "JDAM:" + jdam + "/" + F35_MAX_JDAM
                    + " AAM:" + aam + "/" + F35_MAX_AAM
                    + " 25mm:" + cannonRounds + "/" + F35_MAX_CANNON;
        }
        return "GAU8:" + gau8Bursts + "/" + A10_MAX_GAU8_BURSTS
                + " AGM:" + agmMissiles + "/" + A10_MAX_AGM
                + " 70mm:" + rockets70mm + "/" + A10_MAX_ROCKETS;
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
