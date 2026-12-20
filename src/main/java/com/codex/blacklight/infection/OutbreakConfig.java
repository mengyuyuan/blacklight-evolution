package com.codex.blacklight.infection;

import net.minecraftforge.common.ForgeConfigSpec;

public final class OutbreakConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue ENABLED;
    public static final ForgeConfigSpec.IntValue DAY_TICKS,INTERVAL,LOCAL_CAP,DIMENSION_CAP,BATCH,COMMON_RESERVE;
    public static final ForgeConfigSpec.DoubleValue COMMON_HEAL,LAIR_CHANCE_PER_DAY,LAIR_MAX_CHANCE;
    public static final ForgeConfigSpec.IntValue LAIR_SPACING;
    public static final ForgeConfigSpec.DoubleValue SURFACE_HIVE_CHANCE, COLOSSAL_HIVE_CHANCE;
    public static final ForgeConfigSpec.IntValue SURFACE_HIVE_MIN_DISTANCE;
    public static final ForgeConfigSpec.IntValue PLAYER_CROWD_CAP,CHUNK_CAP,TRIM_DISTANCE;
    static{
        var b=new ForgeConfigSpec.Builder();
        ENABLED=b.comment("World infection starts when a player releases a virus vial. Saved world clock; loaded chunks only.").define("enabled",true);
        DAY_TICKS=b.defineInRange("progressionDayTicks",24000,200,24000000);
        INTERVAL=b.defineInRange("spawnIntervalTicks",120,20,24000);
        LOCAL_CAP=b.defineInRange("infectedWithin96Blocks",18,0,128);
        DIMENSION_CAP=b.defineInRange("infectedPerDimension",64,0,1024);
        BATCH=b.comment("Maximum successful births per dimension per interval, regardless of city count.").defineInRange("birthsPerBatch",3,1,16);
        COMMON_RESERVE=b.comment("Reserve these local population slots for ordinary consumable infected.").defineInRange("commonReserve",4,0,64);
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
        PLAYER_CROWD_CAP=b.comment("Performance: no natural infected birth while this many infected are within 48 blocks of a nearby player. 0 disables.").defineInRange("infectedNearPlayer",12,0,256);
        CHUNK_CAP=b.comment("Performance: no natural infected birth into a chunk already holding this many infected. 0 disables.").defineInRange("infectedPerChunk",4,0,128);
        TRIM_DISTANCE=b.comment("Performance: idle, unnamed natural infected farther than this from every player are removed slowly (16 per 10 s). Hosts, bosses, named and converted mobs are kept. 0 disables.").defineInRange("trimAmbientBeyondBlocks",72,0,512);
        SPEC=b.build();
    }
    // Registry bootstrap and data generation can run before a world has loaded its server TOML.
    private static <T> T value(ForgeConfigSpec.ConfigValue<T> setting){
        return SPEC.isLoaded()?setting.get():setting.getDefault();
    }
    public static double surfaceHiveChance(){return value(SURFACE_HIVE_CHANCE);}
    public static int surfaceHiveMinDistance(){return value(SURFACE_HIVE_MIN_DISTANCE);}
    public static double colossalHiveChance(){return value(COLOSSAL_HIVE_CHANCE);}
    private OutbreakConfig(){}
}
