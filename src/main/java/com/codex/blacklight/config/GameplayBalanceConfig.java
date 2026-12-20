package com.codex.blacklight.config;

import net.minecraftforge.common.ForgeConfigSpec;

/** Server-owned simulation tuning. Combat and infection intensity are independently configurable. */
public final class GameplayBalanceConfig {
    public static final ForgeConfigSpec SPEC;
    private static final ForgeConfigSpec.BooleanValue DENSITY_MIGRATED;
    public static final ForgeConfigSpec.BooleanValue CONTACT_ENABLED,LINEAGE_GUARANTEES,ECOLOGICAL_ORGANS;
    public static final ForgeConfigSpec.DoubleValue CONTACT_CHANCE,EXTERNAL_HOSTILE_FLOOR,PARASITE_CONTACT_CHANCE,VIAL_RADIUS,VIAL_CENTER,VIAL_EDGE,VIAL_DIRECT;
    public static final ForgeConfigSpec.IntValue CONTACT_COOLDOWN;
    public static final ForgeConfigSpec.IntValue CONTACT_CAPACITY_RETRY;
    public static final ForgeConfigSpec.DoubleValue GROWTH_SPEED,WORLD_ACCELERATION,WORLD_ACCELERATION_DAYS,INTEGRATION_SPEED,
            UNFED_INTEGRATION,FOOD_COST,FOOD_BASE,FOOD_PER_GENERATION,MEAL_MULTIPLIER,REPAIR_FRACTION,
            HOST_HEALTH_GROWTH,HOST_ATTACK_GROWTH,HOST_ARMOR_GROWTH;
    public static final ForgeConfigSpec.IntValue FED_BONUS_TICKS,REPAIR_DELAY;
    public static final ForgeConfigSpec.IntValue GREEN_CHANCE,YELLOW_CHANCE,RED_CHANCE,GREEN_CAP,YELLOW_CAP,
            SPAWN_MIN,SPAWN_MAX,SPAWN_SAFETY,SPAWN_ATTEMPTS,SPAWN_HEIGHT,EXPOSURE_RADIUS,
            GREEN_BIRTHS,YELLOW_BIRTHS,RED_BIRTHS;
    public static final ForgeConfigSpec.DoubleValue EXPOSURE_BASE,EXPOSURE_PER_STAGE,SEED_CHANCE,EARLY_GROWING,EARLY_PIONEER;
    public static final ForgeConfigSpec.DoubleValue BLACKWATCH_EARLY_DAMAGE, BLACKWATCH_FINAL_DAMAGE, BLACKWATCH_PRESSURE;
    private static final ForgeConfigSpec.BooleanValue STAGE_DAYS_MIGRATED;
    public static final ForgeConfigSpec.IntValue[] STAGE_DAYS=new ForgeConfigSpec.IntValue[4];
    public static final ForgeConfigSpec.IntValue[][] TIER_WEIGHTS=new ForgeConfigSpec.IntValue[5][5];
    public static final ForgeConfigSpec.DoubleValue CORE_CHANCE,BROOD_CHANCE,BROOD_COST;
    public static final ForgeConfigSpec.IntValue BROOD_TICKS,HUNTER_EVERY,OCCUPATION_TICKS,OCCUPATION_BASE,OCCUPATION_PER_STAGE;
    public static final ForgeConfigSpec.BooleanValue KILL_REWARDS;
    public static final ForgeConfigSpec.DoubleValue KILL_BIOMASS,KILL_EP;
    public static final ForgeConfigSpec.BooleanValue INFECTION_STATS,INFECTION_NATIVE_UNITS,INFECTION_NATIVE_THREAT;
    public static final ForgeConfigSpec.DoubleValue INFECTION_HEALTH_THRESHOLD,INFECTION_HEALTH_BONUS,INFECTION_HEALTH_EXCESS,INFECTION_ATTACK_THRESHOLD,INFECTION_ATTACK_BONUS,INFECTION_ATTACK_EXCESS;
    public static final ForgeConfigSpec.BooleanValue CONSUME_LAST_CHANCE;
    public static final ForgeConfigSpec.BooleanValue CONVERSION_ENABLED;
    public static final ForgeConfigSpec.IntValue CONVERSION_PER_TICK,CONVERSION_RETRY_TICKS;
    public static final ForgeConfigSpec.IntValue GREENE_EXPOSED_TICKS;
    public static final ForgeConfigSpec.BooleanValue GREENE_SOURCE_TIMER;
    public static final ForgeConfigSpec.IntValue QUILL_LIGHT;
    public static final ForgeConfigSpec.IntValue QUILL_QUICK;
    public static final ForgeConfigSpec.IntValue QUILL_COMBO;
    public static final ForgeConfigSpec.IntValue QUILL_CHARGED;
    public static final ForgeConfigSpec.IntValue QUILL_LAYERS;
    public static final ForgeConfigSpec.DoubleValue QUILL_DRAIN;
    public static final ForgeConfigSpec.DoubleValue QUILL_GROWTH;
    private static final ForgeConfigSpec.BooleanValue QUILL_GROWTH_UPDATED;
    public static final ForgeConfigSpec.IntValue QUILL_RANGE;
    private static final ForgeConfigSpec.BooleanValue QUILL_RANGE_DEFAULTS_UPDATED;
    public static final ForgeConfigSpec.IntValue QUILL_RANGE_UP;
    public static final ForgeConfigSpec.IntValue QUILL_LIFE;
    public static final ForgeConfigSpec.IntValue QUILL_LIFE_UP;
    public static final ForgeConfigSpec.DoubleValue QUILL_SPLIT;
    public static final ForgeConfigSpec.DoubleValue QUILL_HEAL;
    public static final ForgeConfigSpec.IntValue QUILL_AUTO_COST;
    public static final ForgeConfigSpec.DoubleValue QUILL_ORBIT_RADIUS;
    public static final ForgeConfigSpec.IntValue QUILL_AUTO_RANGE;
    public static final ForgeConfigSpec.IntValue QUILL_AUTO_INTERVAL;
    public static final ForgeConfigSpec.IntValue QUILL_AUTO_PERCENT;
    public static final ForgeConfigSpec.DoubleValue QUILL_AUTO_DAMAGE;
    public static final ForgeConfigSpec.DoubleValue BULLETDIVE_SPREAD;
    public static final ForgeConfigSpec.IntValue BULLETDIVE_DEBRIS_LIMIT;
    static {
        var b=new ForgeConfigSpec.Builder();
        b.comment("子弹俯冲的地形破坏。独立于角色伤害、盾构机和玩家的破块开关。").push("bulletdive");
        BULLETDIVE_SPREAD=b.comment("高空俯冲的横向扩散系数。1 沿用旧版窄坑，12 至 80 格落差逐渐达到设定值。实际范围受地形与保护限制。")
                .defineInRange("craterSpread",3.5D,1D,4D);
        BULLETDIVE_DEBRIS_LIMIT=b.comment("每次俯冲最多让多少个普通土石方块执行掉落。-1 全部掉落，0 不掉普通土石。",
                "仅作用于 blacklight:bulletdive_debris 标签。矿物、方块实体、容器内容和其他掉落仍按原规则处理。")
                .defineInRange("commonBlockDropLimit",64,-1,65536);
        b.pop();
        b.comment("感染传播。概率使用0～1；20 tick约1秒。仅服务端决定结果；不修改强制感染指令。").push("infection");
        CONTACT_ENABLED=b.comment("允许感染生物的近战攻击传播病毒。").define("contactEnabled",true);
        CONTACT_CHANCE=b.comment("每个接触冷却窗口的基础近战感染概率。0 关闭全部接触感染，包括跨模组和穿透攻击。").defineInRange("contactChance",.08,0,1);
        EXTERNAL_HOSTILE_FLOOR=b.comment("其他模组普通敌对生物的接触感染概率下限。设为 0 跟随基础概率。").defineInRange("externalHostileContactFloor",.35,0,1);
        PARASITE_CONTACT_CHANCE=b.comment("寄生类接触感染概率。0 关闭。全局倍率结算后达到 100% 时，未命名且未驯服的寄生生物可被直接转化，仍遵守免疫、领地和世界开关。").defineInRange("parasiteContactChance",1.0,0,1);
        CONTACT_COOLDOWN=b.comment("同一受害者接触感染的普通冷却，概率未命中也计入。").defineInRange("contactCooldownTicks",200,1,240000);
        CONTACT_CAPACITY_RETRY=b.comment("仅因感染数量或当刻预算已满而失败时，最早可再次接触尝试的间隔。上限为普通冷却。").defineInRange("contactCapacityRetryTicks",20,1,240000);
        VIAL_RADIUS=b.comment("摔瓶感染半径，单位方块；仍检查墙壁与真实距离。").defineInRange("vialRadius",16D,1,64);
        VIAL_DIRECT=b.comment("直接命中可感染生物时的概率；默认必定。玩家觉醒仍为自愿。").defineInRange("vialDirectHitChance",1D,0,1);
        VIAL_CENTER=b.comment("溅射中心感染概率。").defineInRange("vialCenterChance",1D,0,1);
        VIAL_EDGE=b.comment("溅射边缘感染概率；中心到边缘线性插值。").defineInRange("vialEdgeChance",.5,0,1);b.pop();
        b.comment("感染宿主成长与器官整合。倍率0允许暂停对应过程；不会追赶离线时间。").push("evolution");
        GROWTH_SPEED=b.comment("总进化速度倍率，同时影响自然生长、食物加速和器官整合；0暂停。").defineInRange("growthSpeedMultiplier",1D,0,100);
        WORLD_ACCELERATION=b.comment("世界天数加速强度；0关闭。速度=总倍率×(1+强度×sqrt(世界天数/基准天数))。").defineInRange("worldAgeAcceleration",1D,0,20);
        WORLD_ACCELERATION_DAYS=b.comment("世界天数加速的基准游戏天数；1天=24000世界日照刻。").defineInRange("worldAgeReferenceDays",7D,1,1000000);
        ECOLOGICAL_ORGANS=b.comment("允许感染宿主因追猎、受伤、水栖、觅食和群落生活分化器官。关闭只停止新分化，保留既有器官。").define("ecologicalOrgans",true);
        INTEGRATION_SPEED=b.comment("吞噬后器官消化、整合的额外速度倍率。").defineInRange("organIntegrationMultiplier",1D,0,100);
        UNFED_INTEGRATION=b.comment("缺乏养分时器官整合速度占正常速度的比例。").defineInRange("unfedIntegrationFraction",.2,0,1);
        FED_BONUS_TICKS=b.comment("每次代谢更新中，有养分时额外推进的基础生长刻；更新周期仍由服务器控制。").defineInRange("fedBonusGrowthTicks",180,0,24000);
        FOOD_BASE=b.comment("最初生长阶段加速所需的基础养分估计值。").defineInRange("initialStageNutrients",4D,0,100000);
        FOOD_PER_GENERATION=b.comment("后续每代增加的加速养分需求；不是直接一次性扣除。").defineInRange("additionalNutrientsPerGeneration",3D,0,100000);
        FOOD_COST=b.comment("成长加速的养分消耗倍率；不产生无活动自然流失。").defineInRange("growthNutrientCostMultiplier",1D,0,100);
        MEAL_MULTIPLIER=b.comment("吞食普通猎物获得养分的倍率；仍遵守容积与真实吞食规则。").defineInRange("preyNutrientMultiplier",1D,0,100);
        REPAIR_FRACTION=b.comment("有养分且停止受伤后，每次代谢恢复的最大生命比例。").defineInRange("repairMaxHealthFraction",.005,0,.5);
        REPAIR_DELAY=b.comment("受伤后暂停养分修复的刻数。").defineInRange("repairDelayTicks",100,0,24000);
        HOST_HEALTH_GROWTH=b.comment("感染宿主成长及继承带来的额外生命倍率；0取消该成长增益，不删除基础生命。").defineInRange("hostHealthGrowthMultiplier",1D,0,100);
        HOST_ATTACK_GROWTH=b.comment("感染宿主成长及继承带来的额外攻击增益倍率。").defineInRange("hostAttackGrowthMultiplier",1D,0,100);
        HOST_ARMOR_GROWTH=b.comment("感染宿主成长及继承带来的额外护甲增益倍率。").defineInRange("hostArmorGrowthMultiplier",1D,0,100);b.pop();
        b.comment("自然环境出生与感染。种群上限、总开关、批次与一天长度见blacklight-outbreak-server.toml。").push("outbreak");
        GREEN_CHANCE=b.comment("绿区每批环境刷怪的概率，0～100。").defineInRange("greenSpawnChancePercent",12,0,100);
        YELLOW_CHANCE=b.comment("黄区环境刷怪百分比。").defineInRange("yellowSpawnChancePercent",55,0,100);
        RED_CHANCE=b.comment("红区环境刷怪百分比。").defineInRange("redSpawnChancePercent",100,0,100);
        GREEN_CAP=b.comment("绿区局部感染体软上限，仍受总局部上限约束。").defineInRange("greenLocalCap",8,0,128);
        YELLOW_CAP=b.comment("黄区局部感染体软上限。").defineInRange("yellowLocalCap",20,0,128);
        GREEN_BIRTHS=b.comment("每名玩家每轮在绿区最多成功补充的感染体数，0关闭该玩家区域的补怪；仍受维度共享预算限制。").defineInRange("greenBirthsPerPlayer",1,0,8);
        YELLOW_BIRTHS=b.comment("黄区每名玩家每轮最多补充的感染体数。").defineInRange("yellowBirthsPerPlayer",2,0,8);
        RED_BIRTHS=b.comment("红区每名玩家每轮最多补充的感染体数。").defineInRange("redBirthsPerPlayer",3,0,8);
        SPAWN_MIN=b.comment("候选刷怪点到玩家的最小水平距离。").defineInRange("minimumSpawnDistance",28,1,128);
        SPAWN_MAX=b.comment("候选刷怪点的最大水平距离；小于最小值时按最小值处理，不加载未加载区块。").defineInRange("maximumSpawnDistance",64,1,128);
        SPAWN_SAFETY=b.comment("刷怪点必须远离所有玩家的安全距离。").defineInRange("playerSpawnSafetyDistance",24,0,128);
        SPAWN_ATTEMPTS=b.comment("每名玩家每批次寻找候选点的最大尝试次数；受共享出生预算约束。").defineInRange("spawnPositionAttempts",12,1,32);
        SPAWN_HEIGHT=b.comment("候选点与玩家最大高度差。").defineInRange("maximumSpawnHeightDifference",96,1,320);
        EXPOSURE_RADIUS=b.comment("环境随机感染查询半径；仅已加载生物。").defineInRange("ambientInfectionRadius",64,1,128);
        EXPOSURE_BASE=b.comment("每批次环境感染尝试的基础概率；还要通过所在区域概率检查。").defineInRange("ambientInfectionBaseChance",.2,0,1);
        EXPOSURE_PER_STAGE=b.comment("每个世界阶段增加的环境感染概率，最终不超过1。").defineInRange("ambientInfectionChancePerStage",.2,0,1);
        SEED_CHANCE=b.comment("非绿区成功自然出生后播种组织的概率。").defineInRange("tissueSeedChance",.25,0,1);
        EARLY_GROWING=b.comment("早期保证谱系后的生长宿主比例。").defineInRange("earlyGrowingChance",.25,0,1);
        EARLY_PIONEER=b.comment("连续清剿后补足当地阶段允许的成长谱系的概率，沿用本次刷怪名额。").defineInRange("earlyLineageChance",.1,0,1);
        LINEAGE_GUARANTEES=b.comment("优先补足普通补给、成长、成熟谱系名额。关闭后仅按权重出生；权重0不再被名额补足覆盖。").define("lineageGuarantees",true);
        BLACKWATCH_EARLY_DAMAGE=b.comment("阶段 0 黑色守望步兵对普通感染者和感染宿主的远程伤害倍率。阶段 1～3 在首尾两档之间线性变化。").defineInRange("blackwatchEarlyDamageMultiplier",0.50D,0,4);
        BLACKWATCH_FINAL_DAMAGE=b.comment("阶段 4 的对应伤害倍率。首尾都设为 1 时使用基础伤害。").defineInRange("blackwatchFinalDamageMultiplier",0.80D,0,4);
        BLACKWATCH_PRESSURE=b.comment("仍有活感染体或菌落时，黑色守望驻军对街区感染压力的压制倍率。1 为原强度，0 仅取消这部分压制。").defineInRange("blackwatchPressureMultiplier",0.50D,0,1);
        DENSITY_MIGRATED=b.comment("仅首次加载时将低密度预设值恢复到 1.1.1，保留其他数值。设置为 true 可跳过此文件的迁移。",
                "One-time restoration of 1.1.1 density. Set true before upgrading to keep the sparse preset.").define("densityDefaultsMigrated",false);
        STAGE_DAYS_MIGRATED=b.comment("首次启动仅将旧默认 1/3/7/14 天整体改为 5/15/35/70 天。若要保留旧默认，请预先设为 true。").define("stageDaysMigrated",false);
        int[] days={5,15,35,70};
        for(int i=0;i<4;i++)STAGE_DAYS[i]=b.comment("病毒释放后累计满多少天进入阶段"+(i+1)+"，也是上位基因激活后自动升至第 "+(i+2)+" 阶段的最早天数，仍需满足进化条件。默认每天 24000 刻，日期至少比上阶段晚 1 天。").defineInRange("stage"+(i+1)+"Day",days[i],1,1000000);
        int[][] weights={{100,0,0,0,0},{75,25,0,0,0},{65,22,9,4,0},{60,22,12,5,1},{60,14,16,8,2}};
        String[] names={"common","growing","mature","hunter","ancient"};
        for(int stage=0;stage<5;stage++){
            b.comment("阶段"+stage+"的相对出生权重；无需总和为100。全为0时回退普通感染者；关闭自然出生请用区域概率或总开关。").push("stage"+stage+"Weights");
            for(int tier=0;tier<5;tier++)TIER_WEIGHTS[stage][tier]=b.defineInRange(names[tier],weights[stage][tier],0,10000);
            b.pop();
        }b.pop();
        b.comment("组织占领建筑与繁殖；空间范围、工作预算、成熟时间和开关见blacklight-building-infection-server.toml。").push("buildings");
        CORE_CHANCE=b.comment("自然组织尝试建立建筑核心的概率。").defineInRange("naturalCoreChance",.0625,0,1);
        BROOD_TICKS=b.comment("成熟建筑两轮繁殖尝试的间隔刻数；有养分且可生长时计时。").defineInRange("broodIntervalTicks",600,20,240000);
        BROOD_CHANCE=b.comment("每轮到期繁殖尝试概率；失败不消耗养分，0关闭繁殖。").defineInRange("broodChance",1D,0,1);
        HUNTER_EVERY=b.comment("每多少次建筑出生优先尝试猎手，仍需世界阶段允许；0关闭此优先项。").defineInRange("hunterEveryBirths",4,0,10000);
        BROOD_COST=b.comment("建筑繁殖养分费用倍率；最终至少1。").defineInRange("broodNutrientCostMultiplier",1D,.01,100);
        OCCUPATION_TICKS=b.comment("稳定附着建筑的自主供能间隔刻数。").defineInRange("occupationIncomeIntervalTicks",40,5,240000);
        OCCUPATION_BASE=b.comment("每轮自主供能基础养分；不是玩家背包或物品复制。").defineInRange("occupationBaseNutrients",2,0,10000);
        OCCUPATION_PER_STAGE=b.comment("每个建筑成熟阶段增加的自主养分。").defineInRange("occupationNutrientsPerStage",2,0,10000);b.pop();
        b.comment("黑光击杀收益。按同一目标吸收的基础资源计算；不触发吸收回血、形态解锁或器官发现。母巢保留自己的专属奖励。").push("combatRewards");
        KILL_REWARDS=b.comment("已感染玩家的击杀自动获得资源；普通模式和虐杀模式均可。死亡被取消或已经吸收的目标不重复结算。").define("enabled",true);
        KILL_BIOMASS=b.comment("击杀获得吸收基础生物质的比例；0.5=50%，整数四舍五入，0关闭此项。").defineInRange("killBiomassFraction",.5,0,1);
        KILL_EP=b.comment("击杀获得吸收基础进化点的比例；不含吸收才能发现的器官研究奖励。").defineInRange("killEvolutionPointFraction",.5,0,1);b.pop();
        b.comment("只控制初次感染继承，不修改后续无限进化、代数或器官成长。旧宿主保存原生数值后按当前配置重算，保持剩余生命比例。").push("infectionStats");
        INFECTION_STATS=b.define("enabled",true);
        INFECTION_HEALTH_THRESHOLD=b.comment("感染前的原生最大生命阈值，按HP计算而非红心；超过部分使用较小百分比，绝非生命上限。").defineInRange("highHealthThreshold",1000D,1,1e24);
        INFECTION_HEALTH_BONUS=b.comment("阈值以内部分的初次感染额外生命比例，0.4=+40%。").defineInRange("ordinaryHealthBonus",.4,0,100);
        INFECTION_HEALTH_EXCESS=b.comment("超出阈值部分的额外生命比例，0.05=+5%。默认10000HP变成10850HP，后续进化照常。").defineInRange("excessHealthBonus",.05,0,100);
        INFECTION_NATIVE_UNITS=b.comment("高血原生生物及其宿主保留原生HP单位，不再额外乘5；低血宿主后续成长超过阈值不触发此项。").define("highHealthUsesNativeUnits",true);
        INFECTION_ATTACK_THRESHOLD=b.comment("原生近战攻击分段阈值；超过部分使用较小感染增益。也用于识别已成长的强攻击感染体。").defineInRange("highAttackThreshold",100D,1,1e24);
        INFECTION_ATTACK_BONUS=b.defineInRange("ordinaryAttackBonus",.3,0,100);
        INFECTION_ATTACK_EXCESS=b.defineInRange("excessAttackBonus",.1,0,100);
        INFECTION_NATIVE_THREAT=b.comment("高血/高攻击感染体使用现有精英接触伤害预算，不再被当作普通10HP小怪；不强行补高低伤害，不影响玩家攻击。").define("recognizeNativeCombatStrength",true);b.pop();
        b.comment("可吸收生物的单次残血保命；只处理已感染玩家造成的伤害，次数保存且感染转换不刷新。满血秒杀和吞噬处决不受影响。").push("consumeLastChance");
        CONSUME_LAST_CHANCE=b.comment("可吸收生物最大生命达到50时，首次致命攻击会留下1点生命。").define("enabled",true);
        b.pop();
        b.comment("现有生物自动转换的服务端保护，与新怪物刷怪预算独立；所有维度共享单 tick 额度，不限制后续无限进化。").push("infectionConversion");
        CONVERSION_ENABLED=b.comment("暂停／恢复原生生物到黑光宿主的自动替换；关闭时保留原生生物、感染和装备。").define("enabled",true);
        CONVERSION_PER_TICK=b.comment("整个服务器每 tick 最多尝试的自动转换数量，包括失败尝试。剩余生物留在原处，下个 tick 继续；不批量清怪。").defineInRange("maxAttemptsPerServerTick",4,1,64);
        CONVERSION_RETRY_TICKS=b.comment("第三方生物准备／保存数据失败后，下次尝试的间隔；同物种完整异常日志也按此间隔限流。20 tick约1秒。").defineInRange("preparationFailureRetryTicks",1200,20,24000);b.pop();
        b.comment("格林倒下与虚弱计时。任务中的失血、下潜和波次条件仍在独立还原。").push("greene");
        GREENE_SOURCE_TIMER=b.comment("使用原版计时：从倒下开始计26.6667秒，带正负1秒随机量；每轮只取样一次，存档保留余时。").define("useSourceExposureTimer",true);
        GREENE_EXPOSED_TICKS=b.comment("仅关闭useSourceExposureTimer时使用：倒地后停留刻数，不含倒下与起身；受击不重置。").defineInRange("exposedHoldTicks",400,75,2400);b.pop();
        b.comment("Scapular quills. Percent per layer is in percent units; ranges in blocks, time in ticks.").push("quillHarvest");
        QUILL_LIGHT = b.defineInRange("lightShotCost", 1, 0, 1000);
        QUILL_QUICK = b.defineInRange("quickHeavyCost", 2, 0, 1000);
        QUILL_COMBO = b.defineInRange("comboHeavyCost", 3, 0, 1000);
        QUILL_CHARGED = b.defineInRange("chargedHeavyCost", 4, 0, 1000);
        QUILL_LAYERS = b.defineInRange("markLayers", 10, 1, 1000);
        QUILL_DRAIN = b.defineInRange("drainPercentPerLayer", 0.01, 0, 100);
        QUILL_GROWTH = b.comment("寄生汲取采用的无限进化攻击加成比例。1.0=全额加成，汲取随攻击成长，无总上限。").defineInRange("attackGrowthFactor", 1.0, 0, 10000);
        QUILL_GROWTH_UPDATED = b.comment("Set true to keep the former 0.25 growth preset.").define("growthDefaultsUpdated",false);
        QUILL_RANGE = b.defineInRange("harvestRadius", 64, 1, 128);
        QUILL_RANGE_DEFAULTS_UPDATED = b.comment("One-time migration of the original 12/16/8 range preset.").define("rangeDefaultsUpdated",false);
        QUILL_RANGE_UP = b.defineInRange("upgradedHarvestRadius", 96, 1, 128);
        QUILL_LIFE = b.defineInRange("orbitTicks", 240, 1, 72000);
        QUILL_LIFE_UP = b.defineInRange("upgradedOrbitTicks", 360, 1, 72000);
        QUILL_SPLIT = b.defineInRange("carriedBiomassFraction", 0.25, 0, 1);
        QUILL_HEAL = b.defineInRange("healMultiplier", 1.0, 0, 1000);
        QUILL_AUTO_COST = b.defineInRange("sortieCost", 2, 0, 1000);
        QUILL_ORBIT_RADIUS = b.comment("Horizontal orbit radius around the player in blocks.").defineInRange("orbitRadius", 2.3, 0.65, 8.0);
        QUILL_AUTO_RANGE = b.defineInRange("enemyRadius", 64, 1, 128);
        QUILL_AUTO_PERCENT = b.defineInRange("autoVolleyPercent", 40, 1, 100);
        QUILL_AUTO_INTERVAL = b.defineInRange("sortieIntervalTicks", 16, 1, 1200);
        QUILL_AUTO_DAMAGE = b.defineInRange("sortieDamage", 3.0, 0, 1000);
        b.pop();
        com.codex.blacklight.infection.EvolutionTuning.define(b);
        SPEC=b.build();
    }
    /** Upgrade the complete old preset only once. Even one customized date keeps all four. */
    public static void migrateOutbreakSchedule() {
        if (STAGE_DAYS_MIGRATED.get()) return;
        if (STAGE_DAYS[0].get()==1 && STAGE_DAYS[1].get()==3
                && STAGE_DAYS[2].get()==7 && STAGE_DAYS[3].get()==14) {
            for (var day : STAGE_DAYS) day.set(day.getDefault());
        }
        STAGE_DAYS_MIGRATED.set(true);
        SPEC.save();
    }
    public static void updateQuillDefaults() {
        if (QUILL_GROWTH_UPDATED.get() && QUILL_RANGE_DEFAULTS_UPDATED.get()) return;
        if (!QUILL_GROWTH_UPDATED.get()) {
            if (QUILL_GROWTH.get()==0.25) QUILL_GROWTH.set(1.0);
            QUILL_GROWTH_UPDATED.set(true);
        }
        if (!QUILL_RANGE_DEFAULTS_UPDATED.get()) {
            if (QUILL_RANGE.get()==12 && QUILL_RANGE_UP.get()==16 && QUILL_AUTO_RANGE.get()==8) {
                QUILL_RANGE.set(64);
                QUILL_RANGE_UP.set(96);
                QUILL_AUTO_RANGE.set(64);
            }
            QUILL_RANGE_DEFAULTS_UPDATED.set(true);
        }
        SPEC.save();
    }
    private GameplayBalanceConfig(){}
    public static <T> T value(ForgeConfigSpec.ConfigValue<T> setting){return SPEC.isLoaded()?setting.get():setting.getDefault();}
    public static int birthsPerPlayer(com.codex.blacklight.city.DistrictThreat.Zone zone){return value(switch(zone){case GREEN->GREEN_BIRTHS;case YELLOW->YELLOW_BIRTHS;case RED->RED_BIRTHS;});}
    public static double exposureChance(int stage){return Math.min(1,value(EXPOSURE_BASE)+com.codex.blacklight.forge.WingMath.clamp(stage,0,4)*value(EXPOSURE_PER_STAGE));}
    public static double blackwatchDamage(int stage) {
        double early=value(BLACKWATCH_EARLY_DAMAGE), late=value(BLACKWATCH_FINAL_DAMAGE);
        return early+(late-early)*(Math.min(4,Math.max(0,stage))/4.0);
    }
    public static int stageDay(int stage){int day=0;for(int i=0;i<=com.codex.blacklight.forge.WingMath.clamp(stage,0,3);i++)day=Math.max(day+1,value(STAGE_DAYS[i]));return day;}
    public static int[] weights(int stage){var result=new int[5];for(int i=0;i<5;i++)result[i]=value(TIER_WEIGHTS[com.codex.blacklight.forge.WingMath.clamp(stage,0,4)][i]);return result;}

    /** Only replace entries that still have the old sparse value. The marker also protects later edits. */
    public static void migrateDensityDefaults() {
        if (DENSITY_MIGRATED.get()) return;
        if (GREEN_CHANCE.get() == 6) GREEN_CHANCE.set(GREEN_CHANCE.getDefault());
        if (YELLOW_CHANCE.get() == 30) YELLOW_CHANCE.set(YELLOW_CHANCE.getDefault());
        if (RED_CHANCE.get() == 65) RED_CHANCE.set(RED_CHANCE.getDefault());
        if (GREEN_CAP.get() == 4) GREEN_CAP.set(GREEN_CAP.getDefault());
        if (YELLOW_CAP.get() == 10) YELLOW_CAP.set(YELLOW_CAP.getDefault());
        if (YELLOW_BIRTHS.get() == 1) YELLOW_BIRTHS.set(YELLOW_BIRTHS.getDefault());
        if (RED_BIRTHS.get() == 2) RED_BIRTHS.set(RED_BIRTHS.getDefault());
        if (EXPOSURE_BASE.get() == .08) EXPOSURE_BASE.set(EXPOSURE_BASE.getDefault());
        if (EXPOSURE_PER_STAGE.get() == .1) EXPOSURE_PER_STAGE.set(EXPOSURE_PER_STAGE.getDefault());
        if (BROOD_TICKS.get() == 1200) BROOD_TICKS.set(BROOD_TICKS.getDefault());
        DENSITY_MIGRATED.set(true);
        SPEC.save();
    }
}
