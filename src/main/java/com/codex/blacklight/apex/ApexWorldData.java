package com.codex.blacklight.apex;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** World-scoped Apex Gene Mode state and progression stage, shared across all dimensions. */
public final class ApexWorldData extends SavedData {
    public static final int MAX_STAGE = 5;
    public static final int MAX_GROWTH_SPEED = 20;
    public static final int MAX_ECOSYSTEM_GENE_MASS = 1_000_000;
    private static final String DATA_NAME = "blacklight_apex_world";
    private static final Factory<ApexWorldData> FACTORY = new Factory<>(ApexWorldData::new, ApexWorldData::load);

    private boolean active;
    private int stage;
    private long activatedAt;
    private long lastStageUpAt;
    private int skyOverride = -1;
    private int growthSpeedOverride = 0;
    private int ecosystemGeneMass = 0;
    private long worldEpoch = 0L;

    public static ApexWorldData get(MinecraftServer server) {
        return server.overworld().getDataStorage()
                .computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static ApexWorldData get(ServerLevel level) {
        return get(level.getServer());
    }

    public boolean active() { return active; }
    public int stage() { return stage; }
    public long activatedAt() { return activatedAt; }
    public long lastStageUpAt() { return lastStageUpAt; }
    public int skyOverride() { return skyOverride; }
    public int growthSpeedOverride() { return growthSpeedOverride; }
    public int ecosystemGeneMass() { return ecosystemGeneMass; }
    public long worldEpoch() { return worldEpoch; }

    public int addEcosystemGeneMass(int delta) {
        if (delta <= 0) return ecosystemGeneMass;
        int next = (int) Math.min(MAX_ECOSYSTEM_GENE_MASS, (long) ecosystemGeneMass + delta);
        if (next != ecosystemGeneMass) {
            ecosystemGeneMass = next;
            setDirty();
        }
        return ecosystemGeneMass;
    }

    /** Biological tissue maturation & Titan size growth multiplier unlocked per Apex stage. */
    public double tissueGrowthMultiplier() {
        if (!active || stage <= 0) return 1.0D;
        if (growthSpeedOverride > 0) return Math.max(1.0D, growthSpeedOverride * 0.75D);
        return switch (stage) {
            case 1 -> 1.5D;
            case 2 -> 2.5D;
            case 3 -> 4.0D;
            case 4 -> 6.0D;
            case 5 -> 8.0D;
            default -> 1.0D;
        };
    }

    public int effectiveGrowthSpeed() {
        if (growthSpeedOverride > 0) return net.minecraft.util.Mth.clamp(growthSpeedOverride, 1, MAX_GROWTH_SPEED);
        if (!active) return 1;
        return switch (stage) {
            case 1 -> 2;
            case 2 -> 3;
            case 3 -> 5;
            case 4 -> 8;
            case 5 -> 12;
            default -> 1;
        };
    }

    public boolean setGrowthSpeedOverride(int speed) {
        int next = speed <= 0 ? 0 : net.minecraft.util.Mth.clamp(speed, 1, MAX_GROWTH_SPEED);
        if (next == growthSpeedOverride) return false;
        growthSpeedOverride = next;
        setDirty();
        return true;
    }

    public int effectiveSkyStage() {
        if (skyOverride >= 0) return Math.clamp(skyOverride, 0, MAX_STAGE);
        return active ? Math.clamp(stage, 1, MAX_STAGE) : 0;
    }

    public boolean activate(long now, int initialStage) {
        long clampedNow = Math.max(0L, now);
        int clampedStage = Math.clamp(initialStage, 1, MAX_STAGE);
        boolean changed = !active || stage < clampedStage;
        if (!active) {
            active = true;
            activatedAt = clampedNow;
        }
        if (clampedStage > stage) {
            stage = clampedStage;
            lastStageUpAt = clampedNow;
        }
        if (changed) setDirty();
        return changed;
    }

    public boolean setStage(int next, long now) {
        int clamped = Math.clamp(next, 0, MAX_STAGE);
        if (clamped == 0) {
            return reset();
        }
        long clampedNow = Math.max(0L, now);
        boolean wasActive = active;
        int prev = stage;
        if (!active) {
            active = true;
            activatedAt = clampedNow;
        }
        stage = clamped;
        if (!wasActive || prev != clamped) {
            lastStageUpAt = clampedNow;
            setDirty();
            return true;
        }
        return false;
    }

    public boolean promoteStage(int candidate, long now) {
        if (!active) return false;
        int clamped = Math.clamp(candidate, 1, MAX_STAGE);
        if (clamped <= stage) return false;
        stage = clamped;
        lastStageUpAt = Math.max(0L, now);
        setDirty();
        return true;
    }

    public boolean setSkyOverride(int override) {
        int next = override < 0 ? -1 : Math.clamp(override, 0, MAX_STAGE);
        if (next == skyOverride) return false;
        skyOverride = next;
        setDirty();
        return true;
    }

    public boolean reset() {
        if (!active && stage == 0 && skyOverride == -1 && growthSpeedOverride == 0
                && ecosystemGeneMass == 0 && activatedAt == 0L && lastStageUpAt == 0L) {
            return false;
        }
        active = false;
        stage = 0;
        activatedAt = 0L;
        lastStageUpAt = 0L;
        skyOverride = -1;
        growthSpeedOverride = 0;
        ecosystemGeneMass = 0;
        worldEpoch++;
        setDirty();
        return true;
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("active", active);
        tag.putInt("stage", stage);
        tag.putLong("activatedAt", activatedAt);
        tag.putLong("lastStageUpAt", lastStageUpAt);
        tag.putInt("skyOverride", skyOverride);
        tag.putInt("growthSpeedOverride", growthSpeedOverride);
        tag.putInt("ecosystemGeneMass", ecosystemGeneMass);
        tag.putLong("worldEpoch", worldEpoch);
        return tag;
    }

    public static ApexWorldData fromTag(CompoundTag tag) {
        ApexWorldData d = new ApexWorldData();
        d.active = tag.getBoolean("active");
        int loadedStage = Math.clamp(tag.getInt("stage"), 0, MAX_STAGE);
        d.stage = d.active ? Math.max(1, loadedStage) : 0;
        d.activatedAt = Math.max(0L, tag.getLong("activatedAt"));
        d.lastStageUpAt = Math.max(0L, tag.getLong("lastStageUpAt"));
        int ov = tag.contains("skyOverride") ? tag.getInt("skyOverride") : -1;
        d.skyOverride = ov < 0 ? -1 : Math.clamp(ov, 0, MAX_STAGE);
        int spd = tag.getInt("growthSpeedOverride");
        d.growthSpeedOverride = spd <= 0 ? 0 : net.minecraft.util.Mth.clamp(spd, 1, MAX_GROWTH_SPEED);
        d.ecosystemGeneMass = Math.clamp(tag.getInt("ecosystemGeneMass"), 0, MAX_ECOSYSTEM_GENE_MASS);
        d.worldEpoch = Math.max(0L, tag.getLong("worldEpoch"));
        return d;
    }

    public static ApexWorldData load(CompoundTag tag, HolderLookup.Provider registry) {
        return fromTag(tag);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registry) {
        tag.merge(toTag());
        return tag;
    }
}
