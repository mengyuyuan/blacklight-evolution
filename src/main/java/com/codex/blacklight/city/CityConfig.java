package com.codex.blacklight.city;
import net.neoforged.neoforge.common.ModConfigSpec;
public final class CityConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue SPAWNS,SPREAD,DESTRUCTION,WARMUP,BLACKWATCH_PURGE_ENABLED,AMMO_COOKOFF_BLOCK_DAMAGE;
    public static final ModConfigSpec.IntValue MOB_LIMIT,MILITARY_GARRISON_LIMIT,SPREAD_SECONDS,TILE_CACHE,PREGEN_INTERVAL,TRAVEL_TIMEOUT;
    public static final ModConfigSpec.IntValue POPULATION_INTERVAL,HIVE_BROOD_INTERVAL,OFFSCREEN_SIM_SECTORS;
    public static final ModConfigSpec.DoubleValue HYDRA_CHANCE,WILD_HYDRA_CHANCE,TRAFFIC_DENSITY_SCALE;
    static {var b=new ModConfigSpec.Builder();
        SPAWNS=b.comment("City residents, infected and military population. Server authoritative.").define("population",true);
        SPREAD=b.comment("Slow spread across generated city blocks only; sanctuary remains intact.").define("infectionSpread",true);
        DESTRUCTION=b.comment("Allow hive wounds to affect its generated facade. Does not replace player blocks.").define("hiveFacadeDamage",true);
        MOB_LIMIT=b.comment("城市非感染体（居民、军方及其他生物）的独立名额；感染体使用outbreak配置的infectedPerDimension，合计为城市调度硬上限。0仍关闭城市全部人口生成，不删除已有生物。").defineInRange("cityMobLimit",48,0,200);
        MILITARY_GARRISON_LIMIT=b.comment("Maximum alive, loaded soldiers referenced by saved military-base slots, per dimension. Applies to natural and administrator-placed bases in every dimension; unrelated mobs and non-base soldiers do not consume it. Zero pauses new issuance without replacing or clearing saved slots.").defineInRange("militaryGarrisonLimit",80,0,200);
        SPREAD_SECONDS=b.defineInRange("spreadIntervalSeconds",180,30,3600);
        TILE_CACHE=b.comment("Decoded map tile cache. About 129 KiB per tile; transient worldgen buffers are additional.").defineInRange("mapCacheTiles",64,8,256);
        WARMUP=b.comment("Prepare 7x7 arrival chunks in the background once per Futian world. Can be paused with /blacklightcity pregen pause.").define("arrivalWarmup",true);
        PREGEN_INTERVAL=b.comment("Minimum ticks between background chunk requests. Only one request is active; busy servers defer new work.").defineInRange("pregenIntervalTicks",10,1,200);
        TRAVEL_TIMEOUT=b.comment("Maximum active waiting time for asynchronous city arrival, in seconds. Large cold municipal scenes need more than 30 seconds on slower storage. Movement or logout still cancels travel.").defineInRange("travelTimeoutSeconds",120,30,600);
        POPULATION_INTERVAL=b.comment("城市居民和环境人口尝试间隔；按20刻向上取整，以匹配人口更新节拍。").defineInRange("populationIntervalTicks",100,20,240000);
        HIVE_BROOD_INTERVAL=b.comment("已有城市母巢的繁殖等待刻数；需实际供能、区域阶段和人口预算。普通建筑菌落使用gameplay配置中的broodIntervalTicks。").defineInRange("hiveBroodIntervalTicks",200,20,240000);
        HYDRA_CHANCE=b.comment("旧选项：母巢改生九头蛇的概率。原版九头蛇是从地下钻出的独立感染体，不由母巢孵化，默认0。").defineInRange("hiveHydraChance",0D,0,1);
        WILD_HYDRA_CHANCE=b.comment("每次感染刷怪批次（默认40刻）的九头蛇出现概率。只在后期（感染阶段≥3）的红区生效，主世界和城市维度都会刷，从玩家20–40格外的地下钻出。附近96格已有九头蛇时不生成。").defineInRange("wildHydraChance",.02D,0,1);
        TRAFFIC_DENSITY_SCALE=b.comment("Urban civilian & emergency vehicle density multiplier (0.25..2.0). Lower for low-spec hosts.").defineInRange("trafficDensityScale",1.0D,0.25D,2.0D);
        OFFSCREEN_SIM_SECTORS=b.comment("Unloaded 128x128 urban sectors advanced per 40-tick offscreen simulation pulse (0 disables offscreen ledger advancement).").defineInRange("offscreenSimSectorsPerPulse",4,0,16);
        BLACKWATCH_PURGE_ENABLED=b.comment("Optional dark-lore Blackwatch Stage-5 extreme purge protocol in heat>=90 red zones (default false).").define("blackwatchPurgeEnabled",false);
        AMMO_COOKOFF_BLOCK_DAMAGE=b.comment("Allow multi-stage ammo depot cook-offs to shatter crates/sandbags/glass and scorch road surfaces without cratering or collapsing skyscrapers (default true).").define("ammoCookoffBlockDamage",true);
        SPEC=b.build();
    }
    public static int populationIntervalTicks(){return ((POPULATION_INTERVAL.get()+19)/20)*20;}
    public static double trafficDensityScale(){return SPEC.isLoaded()?TRAFFIC_DENSITY_SCALE.get():1.0D;}
    public static int offscreenSimBudget(){return SPEC.isLoaded()?OFFSCREEN_SIM_SECTORS.get():4;}
    public static boolean blackwatchPurgeEnabled(){return SPEC.isLoaded()&&BLACKWATCH_PURGE_ENABLED.get();}
    public static boolean ammoCookoffBlockDamage(){return !SPEC.isLoaded()||AMMO_COOKOFF_BLOCK_DAMAGE.get();}
}
