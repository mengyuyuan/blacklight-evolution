package com.codex.blacklight.city;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Shared rules, independently stored operations in each actual dimension. */
public final class MilitaryCampaignConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.IntValue STRATEGIC_BATTLEFIELD_LIMIT;
    public static final ModConfigSpec.BooleanValue ENABLED, NATURAL_BASES, REINFORCEMENTS, VEHICLE_PATROLS;
    public static final ModConfigSpec.IntValue INTERVAL, RANGE, SQUAD, ACTIVE, TIMEOUT, COOLDOWN,
            SABOTAGE, RECOVERY, REDUCTION, SECURED_PRESSURE, SURVIVORS, DESTROY_REWARD, INFILTRATE_REWARD,
            REINFORCEMENT_INTERVAL, FIELD_LIMIT, FIELD_LIFETIME, VEHICLE_PATROL_LIMIT, VEHICLE_PATROL_INTERVAL;
    static {
        var b=new ModConfigSpec.Builder();
        STRATEGIC_BATTLEFIELD_LIMIT=b.comment("战略尸潮在战区96格内可占用的现场总兵力，已在场的感染者、军人和军车共用。0暂停上场，最高1000。").defineInRange("strategicBattlefieldLimit",96,0,1000);
        ENABLED=b.comment("启用主世界和黑光维度的军事清剿与基地争夺。关闭不删除已有实体或据点。").define("enabled",true);
        NATURAL_BASES=b.comment("默认关闭：旧版世界随机生成的静态军事基地已由分阶段差异化预建与军队/黑色守望工兵主动建设取代；仅在确需兼容旧随机大基地时手动改回 true（不影响已有存档）。").define("naturalBases",false);
        VEHICLE_PATROLS=b.comment("疫情开始后在红区随机派入带真实乘员的巡逻车辆，不需要基地或车库。已有基地车辆仍可巡逻和返库补给；不接管玩家命令。").define("vehiclePatrols",true);
        VEHICLE_PATROL_LIMIT=b.comment("每维度自动巡逻车辆总上限。未加载的红区巡逻车保留名额，防止跑图和重进刷出无限车队。").defineInRange("vehiclePatrolLimit",2,0,8);
        VEHICLE_PATROL_INTERVAL=b.comment("红区随机尝试派入一辆巡逻车的间隔刻数，一秒20刻；每次最多检查12个已加载落点。遵守刷怪规则、红区和驻军人数上限。").defineInRange("vehiclePatrolIntervalTicks",400,100,240000);
        REINFORCEMENTS=b.comment("红区持续派入地面增援，使用新编队和有限弹药，不重置原驻军。遵守刷怪规则和人数预算。").define("redZoneReinforcements",true);
        REINFORCEMENT_INTERVAL=b.comment("红区尝试补充一队增援的间隔；一秒20刻。无有效加载地面时等待。").defineInRange("reinforcementIntervalTicks",400,100,240000);
        FIELD_LIMIT=b.comment("每维度同时加载的增援人数上限，且受总驻军上限约束，不随玩家数倍增。").defineInRange("fieldPersonnelLimit",24,0,64);
        FIELD_LIFETIME=b.comment("增援最大实际活动寿命；超时撤离，远离玩家后退场。停服不累计。").defineInRange("fieldLifetimeTicks",12000,1200,240000);
        INTERVAL=b.comment("基地尝试组织清剿的间隔刻数；一秒20刻，按20刻节拍向上取整。").defineInRange("dispatchIntervalTicks",600,20,240000);
        RANGE=b.comment("基地搜索实际已加载感染源的最大距离，不据此加载区块。").defineInRange("objectiveRange",192,32,512);
        SQUAD=b.comment("每队从已有闲置驻军中选择的人数，留守军官不参加。").defineInRange("squadSize",4,2,8);
        ACTIVE=b.comment("每维度同时存在的清剿队预算，不按玩家人数倍增。").defineInRange("activeOperations",2,0,8);
        TIMEOUT=b.comment("实际活动的行动最长刻数；未加载期间暂停。").defineInRange("operationTimeoutTicks",6000,200,240000);
        COOLDOWN=b.comment("一次行动后的基地实际活动休整时间。").defineInRange("baseCooldownTicks",2400,20,240000);
        SABOTAGE=b.comment("潜入吞噬军官成功后的基地瘫痪活动刻数。").defineInRange("sabotageTicks",24000,200,2400000);
        RECOVERY=b.comment("清理感染源后的地区恢复期，按实际活动时间计。").defineInRange("districtRecoveryTicks",72000,200,2400000);
        REDUCTION=b.comment("摧毁真实感染源造成的当地压力下降；范围0到10000。").defineInRange("sourcePressureReduction",4500,0,10000);
        SECURED_PRESSURE=b.comment("无活动感染源、残留感染体很少时，清剿后的压力上限。").defineInRange("securedPressure",1200,0,1599);
        SURVIVORS=b.comment("允许完成地区恢复的最多残留普通感染体数量，仍需无活动巢穴。").defineInRange("securedSurvivors",4,0,16);
        DESTROY_REWARD=b.comment("同一基地首次摧毁可获得的进化点，无法确认玩家归因时不发放。").defineInRange("baseDestructionReward",200,0,100000);
        INFILTRATE_REWARD=b.comment("同一基地首次潜入完成奖励，重复交互与读档不重发。").defineInRange("infiltrationReward",100,0,100000);
        SPEC=b.build();
    }
    public static int interval(){return ((INTERVAL.get()+19)/20)*20;}
    public static int reinforcementInterval(){return ((REINFORCEMENT_INTERVAL.get()+19)/20)*20;}
    public static boolean naturalBases(){try{return NATURAL_BASES.get();}catch(IllegalStateException notLoaded){return false;}}
    private MilitaryCampaignConfig() {}
}
