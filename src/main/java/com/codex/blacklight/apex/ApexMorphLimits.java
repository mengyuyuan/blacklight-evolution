package com.codex.blacklight.apex;

import com.codex.blacklight.infection.BuildingInfectionConfig;
import net.minecraft.util.Mth;

/**
 * Stage-gated morph replication caps: higher Apex stages unlock stronger creature stats
 * and more simultaneous skill slots (Stage V lifts all caps cleanly).
 */
public final class ApexMorphLimits {
    public record Limits(float maxHealth, float maxAttackDamage, int maxSkillSlots, boolean unrestricted) {}

    private ApexMorphLimits() {}

    public static Limits forStage(int stage, boolean active) {
        if (BuildingInfectionConfig.value(BuildingInfectionConfig.UNRESTRICTED_MORPH_STATS)) {
            return new Limits(Float.MAX_VALUE, Float.MAX_VALUE, 6, true);
        }
        if (stage >= ApexWorldData.MAX_STAGE) {
            return new Limits(Float.MAX_VALUE, Float.MAX_VALUE, 6, true);
        }
        if (!active || stage <= 0) {
            return new Limits(1000.0F, 40.0F, 2, false);
        }
        return switch (Mth.clamp(stage, 1, ApexWorldData.MAX_STAGE)) {
            case 1 -> new Limits(1000.0F, 40.0F, 2, false);
            case 2 -> new Limits(5000.0F, 120.0F, 3, false);
            case 3 -> new Limits(20000.0F, 300.0F, 4, false);
            case 4 -> new Limits(60000.0F, 600.0F, 5, false);
            default -> new Limits(Float.MAX_VALUE, Float.MAX_VALUE, 6, true);
        };
    }

    public static int requiredStageForSlot(int slotIndex) {
        return switch (slotIndex) {
            case 0, 1 -> 1;
            case 2 -> 2;
            case 3 -> 3;
            case 4 -> 4;
            default -> 5;
        };
    }
}
