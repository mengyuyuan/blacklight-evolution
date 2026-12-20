package com.codex.blacklight.infection;

import net.minecraftforge.common.ForgeConfigSpec;

public final class OutbreakConfig {
    public static final ForgeConfigSpec SPEC;
    private static final ForgeConfigSpec.BooleanValue DENSITY_MIGRATED;
    public static final ForgeConfigSpec.BooleanValue ENABLED;
    public static final ForgeConfigSpec.IntValue DAY_TICKS,INTERVAL,LOCAL_CAP,DIMENSION_CAP,BATCH,COMMON_RESERVE;
    public static final ForgeConfigSpec.DoubleValue COMMON_HEAL,LAIR_CHANCE_PER_DAY,LAIR_MAX_CHANCE;
    public static final ForgeConfigSpec.IntValue LAIR_SPACING;
    public static final ForgeConfigSpec.DoubleValue SURFACE_HIVE_CHANCE, COLOSSAL_HIVE_CHANCE;
    public static final ForgeConfigSpec.IntValue SURFACE_HIVE_MIN_DISTANCE;
    public static final ForgeConfigSpec.IntValue PLAYER_CROWD_CAP,CHUNK_CAP,TRIM_DISTANCE;
    static{
        var b=new ForgeConfigSpec.Builder();
        DENSITY_MIGRATED=b.comment("仅首次加载时将低密度预设值恢复到 1.1.1，保留其他数值。设置为 true 可跳过此文件的迁移。",
                "One-time restoration of 1.1.1 density. Set true before upgrading to keep the sparse preset.").define("densityDefaultsMigrated",false);
        ENABLED=b.comment("World infection starts when a player releases a virus vial. Saved world clock; loaded chunks only.").define("enabled",true);
        DAY_TICKS=b.defineInRange("progressionDayTicks",24000,200,24000000);
        INTERVAL=b.defineInRange("spawnIntervalTicks",40,20,24000);
        LOCAL_CAP=b.defineInRange("infectedWithin96Blocks",32,0,128);
        DIMENSION_CAP=b.defineInRange("infectedPerDimension",128,0,1024);
        BATCH=b.comment("Maximum successful births per dimension per interval, regardless of city count.").defineInRange("birthsPerBatch",8,1,16);
        COMMON_RESERVE=b.comment("Reserve these local population slots for ordinary consumable infected.").defineInRange("commonReserve",6,0,64);
        COMMON_HEAL=b.comment("Minimum fraction of current maximum health restored by consuming a common infected, before assimilation upgrades.").defineInRange("commonConsumeHealFraction",.10,0,.5);
        SURFACE_HIVE_CHANCE=b.comment(
                "地表三层黑光巢楼。每个新区块的候选概率，0 关闭，0.005 为 0.5%。间距和地形仍会筛选。",
                "Surface hive chance per new chunk before spacing and terrain checks. 0 disables. Legacy: 0.015625 with distance 0.")
                .defineInRange("surfaceHiveChance",.005D,0D,1D);
        SURFACE_HIVE_MIN_DISTANCE=b.comment(
                "新地表巢楼中心的最小水平间距（格）。0 不限。旧区块不回溯，手动建造和地下巢穴不受影响。",
                "Minimum separation in blocks between new surface hives under the same settings. 0 disables spacing.")
                .defineInRange("surfaceHiveMinDistance",128,0,1024);
        COLOSSAL_HIVE_CHANCE=b.comment(
                "巨型母巢独立保留概率，1 沿用原有选址，0 关闭自然生成。关闭可能影响任务推进。",
                "Fraction of colossal hive candidates retained. 1 keeps normal generation. 0 may block progression.")
                .defineInRange("colossalHiveChance",1D,0D,1D);
        LAIR_CHANCE_PER_DAY=b.comment("Lairs: chance per newly seen chunk after release, multiplied by (1 + outbreak days).").defineInRange("lairChancePerDay",.003,0,1);
        LAIR_MAX_CHANCE=b.comment("Lairs: maximum chance per newly seen chunk.").defineInRange("lairMaxChance",.015,0,1);
        LAIR_SPACING=b.comment("Lairs: minimum horizontal distance between two Lairs in one dimension.").defineInRange("lairSpacing",160,32,4096);
        PLAYER_CROWD_CAP=b.comment("Performance: no natural infected birth while this many infected are within 48 blocks of a nearby player. 0 disables.").defineInRange("infectedNearPlayer",24,0,256);
        CHUNK_CAP=b.comment("Performance: no natural infected birth into a chunk already holding this many infected. 0 disables.").defineInRange("infectedPerChunk",6,0,128);
        TRIM_DISTANCE=b.comment("Performance: idle, unnamed natural infected farther than this from every player are removed slowly (16 per 10 s). Hosts, bosses, named and converted mobs are kept. 0 disables.").defineInRange("trimAmbientBeyondBlocks",96,0,512);
        SPEC=b.build();
    }
    // Registry bootstrap and data generation can run before a world has loaded its server TOML.
    private static <T> T value(ForgeConfigSpec.ConfigValue<T> setting){
        return SPEC.isLoaded()?setting.get():setting.getDefault();
    }
    public static int progressionDayTicks(){return value(DAY_TICKS);}
    public static double surfaceHiveChance(){return value(SURFACE_HIVE_CHANCE);}
    public static int surfaceHiveMinDistance(){return value(SURFACE_HIVE_MIN_DISTANCE);}
    public static double colossalHiveChance(){return value(COLOSSAL_HIVE_CHANCE);}
    private OutbreakConfig(){}

    /** Only replace entries that still have the old sparse value. The marker also protects later edits. */
    public static void migrateDensityDefaults() {
        if (DENSITY_MIGRATED.get()) return;
        if (INTERVAL.get() == 120) INTERVAL.set(INTERVAL.getDefault());
        if (LOCAL_CAP.get() == 18) LOCAL_CAP.set(LOCAL_CAP.getDefault());
        if (DIMENSION_CAP.get() == 64) DIMENSION_CAP.set(DIMENSION_CAP.getDefault());
        if (BATCH.get() == 3) BATCH.set(BATCH.getDefault());
        if (COMMON_RESERVE.get() == 4) COMMON_RESERVE.set(COMMON_RESERVE.getDefault());
        if (PLAYER_CROWD_CAP.get() == 12) PLAYER_CROWD_CAP.set(PLAYER_CROWD_CAP.getDefault());
        if (CHUNK_CAP.get() == 4) CHUNK_CAP.set(CHUNK_CAP.getDefault());
        if (TRIM_DISTANCE.get() == 72) TRIM_DISTANCE.set(TRIM_DISTANCE.getDefault());
        DENSITY_MIGRATED.set(true);
        SPEC.save();
    }
}
