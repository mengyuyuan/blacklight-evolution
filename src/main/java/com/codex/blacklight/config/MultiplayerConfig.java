package com.codex.blacklight.config;

import net.minecraftforge.common.ForgeConfigSpec;

/** Server-owned co-op and PvP mutual-consume multiplayer settings. */
public final class MultiplayerConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.IntValue SLOW_TICK_MS;
    public static final ForgeConfigSpec.DoubleValue PVP_SHIELD_PRESSURE;
    public static final ForgeConfigSpec.DoubleValue PVP_COUNTER_FRACTION;
    public static final ForgeConfigSpec.BooleanValue PVP_CONSUME_ENABLED;
    public static final ForgeConfigSpec.DoubleValue PVP_CONSUME_HEALTH_FRACTION;
    public static final ForgeConfigSpec.BooleanValue PVP_CONSUME_LETHAL;
    public static final ForgeConfigSpec.IntValue PVP_CONSUME_STRUGGLE_TAPS;
    public static final ForgeConfigSpec.IntValue PVP_CONSUME_IMMUNITY_TICKS;
    public static final ForgeConfigSpec.DoubleValue PVP_CONSUME_EP_STEAL_FRACTION;
    public static final ForgeConfigSpec.IntValue PVP_CONSUME_EP_MIN;
    public static final ForgeConfigSpec.IntValue PVP_CONSUME_EP_MAX;
    public static final ForgeConfigSpec.BooleanValue PVP_CONSUME_VICTIM_LOSES_EP;
    public static final ForgeConfigSpec.BooleanValue PVP_CONSUME_EP_DURING_COOLDOWN;
    public static final ForgeConfigSpec.IntValue PVP_CONSUME_SAME_TARGET_COOLDOWN_TICKS;
    public static final ForgeConfigSpec.IntValue PVP_CONSUME_SURGE_DURATION_TICKS;
    public static final ForgeConfigSpec.BooleanValue PVP_PLAYER_DISGUISE_ENABLED;
    public static final ForgeConfigSpec.BooleanValue PVP_CONSUME_AUTO_DISGUISE;
    public static final ForgeConfigSpec.BooleanValue PVP_DISGUISE_REPLACE_NAMETAG;
    public static final ForgeConfigSpec.BooleanValue BOSS_EXECUTION_PROTECT_ACTOR;

    static {
        var b = new ForgeConfigSpec.Builder();
        b.comment("多人联机 PvP 互吸、EP 窃取、时效增强与合作 Boss 保护设置。仅由服务端生效。").push("multiplayer");
        PVP_SHIELD_PRESSURE = b.comment("额外消耗的盾值倍率，仅限玩家近战重击。设为 1 恢复原消耗。")
                .defineInRange("pvpHeavyShieldCost", 1.65D, 1.0D, 4.0D);
        PVP_COUNTER_FRACTION = b.comment("弹反与反射命中玩家时的单次伤害上限，占基础换算后最大生命的比例。设为 0 取消上限。")
                .defineInRange("pvpCounterMaxFraction", 0.22D, 0.0D, 1.0D);
        PVP_CONSUME_ENABLED = b.comment("允许对非队友玩家发起残血抓取与吞噬（仍受服务端 pvp 开关限制）。")
                .define("pvpConsumeEnabled", true);
        PVP_CONSUME_HEALTH_FRACTION = b.comment("敌对玩家可被抓取的最大生命比例阈值，默认 0.30（<=30% 血）。")
                .defineInRange("pvpConsumeHealthFraction", 0.30D, 0.05D, 1.0D);
        PVP_CONSUME_LETHAL = b.comment("玩家吞噬完成是否直接击杀对方；关闭则留少量生命释放。")
                .define("pvpConsumeLethal", true);
        PVP_CONSUME_STRUGGLE_TAPS = b.comment("被其他玩家抓持时，连按跳跃键挣脱所需次数。")
                .defineInRange("pvpConsumeStruggleTaps", 6, 1, 30);
        PVP_CONSUME_IMMUNITY_TICKS = b.comment("挣脱或被放开后的防连抓保护时长（20 tick = 1 秒）。")
                .defineInRange("pvpConsumeImmunityTicks", 200, 0, 2400);
        PVP_CONSUME_EP_STEAL_FRACTION = b.comment("吞噬其他玩家时窃取其当前进化点（EP）的比例。")
                .defineInRange("pvpConsumeEpStealFraction", 0.25D, 0.0D, 1.0D);
        PVP_CONSUME_EP_MIN = b.comment("首次或冷却外吞噬敌对玩家至少获得的 EP 保底值。")
                .defineInRange("pvpConsumeEpMin", 50, 0, 10000);
        PVP_CONSUME_EP_MAX = b.comment("单次吞噬其他玩家最多可获得的 EP 上限。")
                .defineInRange("pvpConsumeEpMax", 5000, 0, 1000000);
        PVP_CONSUME_VICTIM_LOSES_EP = b.comment("是否从被吞噬的玩家身上扣除被窃取的 EP。")
                .define("pvpConsumeVictimLosesEp", true);
        PVP_CONSUME_EP_DURING_COOLDOWN = b.comment("冷却期间仍按比例转移 EP。默认关闭，开启可恢复旧版规则。冷却期间始终无保底、生物质、治疗或过载奖励。")
                .define("pvpConsumeEpDuringCooldown", false);
        PVP_CONSUME_SAME_TARGET_COOLDOWN_TICKS = b.comment("同一玩家对的吞噬奖励冷却。默认 6000 刻，设为 0 关闭。服务端重启会清空。")
                .defineInRange("pvpConsumeSameTargetCooldownTicks", 6000, 0, 72000);
        PVP_CONSUME_SURGE_DURATION_TICKS = b.comment("吞噬玩家后获得的时效性基因过载增强时长（默认 2400 = 120 秒）。")
                .defineInRange("pvpConsumeSurgeDurationTicks", 2400, 200, 24000);
        PVP_PLAYER_DISGUISE_ENABLED = b.comment("允许吞噬玩家后收录并使用被吞噬玩家的皮肤与伪装外观。")
                .define("pvpPlayerDisguiseEnabled", true);
        PVP_CONSUME_AUTO_DISGUISE = b.comment("吞噬玩家完成后是否自动变身为刚吸收的玩家外观。")
                .define("pvpConsumeAutoDisguise", true);
        PVP_DISGUISE_REPLACE_NAMETAG = b.comment("伪装成其他玩家且未暴露时，是否同步替换头顶玩家名牌。")
                .define("pvpDisguiseReplaceNameTag", true);
        BOSS_EXECUTION_PROTECT_ACTOR = b.comment("女神格林处于三阶段拔出处决时保护过程不被队友提前击杀或击退卡死。")
                .define("bossExecutionProtectActor", true);
        b.pop();
        SLOW_TICK_MS = b.comment("Local slow event summaries in latest.log, milliseconds. Set 0 to disable.",
                "服务端慢刻诊断阈值（毫秒），仅记录到本机日志。设为 0 关闭。")
                .defineInRange("slowTickThresholdMs",50,0,5000);
        SPEC = b.build();
    }

    private MultiplayerConfig() {}

    public static double heavyShieldCost() { return SPEC.isLoaded() ? PVP_SHIELD_PRESSURE.get() : 1.65D; }
    public static double counterMaxFraction() { return SPEC.isLoaded() ? PVP_COUNTER_FRACTION.get() : 0.22D; }
    public static boolean pvpConsumeEnabled() { return !SPEC.isLoaded() || PVP_CONSUME_ENABLED.get(); }
    public static double pvpConsumeHealthFraction() { return SPEC.isLoaded() ? PVP_CONSUME_HEALTH_FRACTION.get() : 0.30D; }
    public static boolean pvpConsumeLethal() { return !SPEC.isLoaded() || PVP_CONSUME_LETHAL.get(); }
    public static int pvpConsumeStruggleTaps() { return SPEC.isLoaded() ? PVP_CONSUME_STRUGGLE_TAPS.get() : 6; }
    public static int pvpConsumeImmunityTicks() { return SPEC.isLoaded() ? PVP_CONSUME_IMMUNITY_TICKS.get() : 200; }
    public static double pvpConsumeEpStealFraction() { return SPEC.isLoaded() ? PVP_CONSUME_EP_STEAL_FRACTION.get() : 0.25D; }
    public static int pvpConsumeEpMin() { return SPEC.isLoaded() ? PVP_CONSUME_EP_MIN.get() : 50; }
    public static int pvpConsumeEpMax() { return SPEC.isLoaded() ? PVP_CONSUME_EP_MAX.get() : 5000; }
    public static boolean pvpConsumeVictimLosesEp() { return !SPEC.isLoaded() || PVP_CONSUME_VICTIM_LOSES_EP.get(); }
    public static boolean pvpConsumeEpDuringCooldown() { return SPEC.isLoaded() && PVP_CONSUME_EP_DURING_COOLDOWN.get(); }
    public static int pvpConsumeSameTargetCooldownTicks() { return SPEC.isLoaded() ? PVP_CONSUME_SAME_TARGET_COOLDOWN_TICKS.get() : 6000; }
    public static int pvpConsumeSurgeDurationTicks() { return SPEC.isLoaded() ? PVP_CONSUME_SURGE_DURATION_TICKS.get() : 2400; }
    public static boolean pvpPlayerDisguiseEnabled() { return !SPEC.isLoaded() || PVP_PLAYER_DISGUISE_ENABLED.get(); }
    public static boolean pvpConsumeAutoDisguise() { return !SPEC.isLoaded() || PVP_CONSUME_AUTO_DISGUISE.get(); }
    public static boolean pvpDisguiseReplaceNameTag() { return !SPEC.isLoaded() || PVP_DISGUISE_REPLACE_NAMETAG.get(); }
    public static boolean bossExecutionProtectActor() { return !SPEC.isLoaded() || BOSS_EXECUTION_PROTECT_ACTOR.get(); }
}
