package com.codex.blacklight.entity;

import com.codex.blacklight.registry.ModEntities;
import net.minecraft.world.entity.EntityType;

import java.util.Locale;

/**
 * Species metadata for the Blacklight Bio-Horror pack (Spore / Parasite inspired).
 */
public enum BioHorrorKind {
    REAVER("blacklight_reaver", 1.05F, 2.55F, 72.0D, 10.0D, 4.0D, 0.36D, 0.35D, 20, 0.4F),
    BROODMOTHER("blacklight_broodmother", 2.1F, 2.2F, 140.0D, 9.0D, 8.0D, 0.22D, 0.85D, 32, 0.4F),
    AMALGAM("blacklight_amalgam", 1.55F, 3.3F, 180.0D, 14.0D, 10.0D, 0.25D, 0.92D, 42, 0.6F),
    SWARMER("blacklight_swarmer", 0.8F, 0.65F, 22.0D, 5.0D, 1.0D, 0.40D, 0.05D, 6, 0.4F);

    public final String id;
    public final float width;
    public final float height;
    public final double maxHealth;
    public final double attackDamage;
    public final double armor;
    public final double moveSpeed;
    public final double kbResist;
    public final int xpReward;
    public final float stepHeight;

    BioHorrorKind(
            String id,
            float width,
            float height,
            double maxHealth,
            double attackDamage,
            double armor,
            double moveSpeed,
            double kbResist,
            int xpReward,
            float stepHeight
    ) {
        this.id = id;
        this.width = width;
        this.height = height;
        this.maxHealth = maxHealth;
        this.attackDamage = attackDamage;
        this.armor = armor;
        this.moveSpeed = moveSpeed;
        this.kbResist = kbResist;
        this.xpReward = xpReward;
        this.stepHeight = stepHeight;
    }

    public String asset() {
        return id;
    }

    public EntityType<BlacklightBioHorror> entityType() {
        return switch (this) {
            case REAVER -> ModEntities.BLACKLIGHT_REAVER.get();
            case BROODMOTHER -> ModEntities.BLACKLIGHT_BROODMOTHER.get();
            case AMALGAM -> ModEntities.BLACKLIGHT_AMALGAM.get();
            case SWARMER -> ModEntities.BLACKLIGHT_SWARMER.get();
        };
    }

    public static BioHorrorKind byId(String raw) {
        if (raw == null) return SWARMER;
        String norm = raw.toLowerCase(Locale.ROOT);
        for (BioHorrorKind k : values()) {
            if (k.id.equals(norm) || k.name().toLowerCase(Locale.ROOT).equals(norm)) {
                return k;
            }
        }
        return SWARMER;
    }
}
