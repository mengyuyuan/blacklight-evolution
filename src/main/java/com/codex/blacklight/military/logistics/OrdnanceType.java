package com.codex.blacklight.military.logistics;

import java.util.Locale;

/**
 * Unified, fuel-free ordnance catalog spanning infantry, armor, artillery, air-defense,
 * naval gunfire, rotary-wing gunships, fixed-wing strike/fighter wings, and UCAVs.
 * Pure Java with zero Minecraft bootstrap dependency for deterministic headless unit tests.
 */
public enum OrdnanceType {
    INFANTRY_AMMO("infantry_ammo_crate", Category.INFANTRY, 1.0F, 600),
    MG_ROUND("machine_gun_round", Category.ARMOR, 0.4F, 1200),
    AUTOCANNON_ROUND("autocannon_round", Category.ARMOR, 1.2F, 600),
    VEHICLE_ROCKET("rocket_round", Category.ARMOR, 4.5F, 64),
    TANK_HE("tank_he_shell", Category.ARMOR, 8.0F, 96),
    TANK_AP("tank_ap_shell", Category.ARMOR, 5.5F, 64),
    ARTILLERY_HE("artillery_he_shell", Category.ARTILLERY_AA, 14.0F, 96),
    AA_FLAK("aa_flak_shell", Category.ARTILLERY_AA, 2.2F, 480),
    NAVAL_127MM("naval_127mm_shell", Category.NAVAL, 16.0F, 180),
    HELI_30MM("helicopter_cannon_round", Category.AIR, 1.4F, 960),
    HELI_70MM("helicopter_70mm_rocket", Category.AIR, 3.8F, 160),
    HELI_HELLFIRE("helicopter_hellfire_missile", Category.AIR, 12.0F, 32),
    GAU8_30MM("gau8_30mm_belt", Category.AIR, 2.8F, 72),
    JDAM_BOMB("jdam_bomb", Category.AIR, 22.0F, 24),
    AGM_MISSILE("agm_missile", Category.AIR, 14.0F, 32),
    AAM_MISSILE("aam_missile", Category.AIR, 10.0F, 24);

    public enum Category {
        INFANTRY,
        ARMOR,
        ARTILLERY_AA,
        NAVAL,
        AIR
    }

    private final String itemId;
    private final Category category;
    private final float cookoffWeight;
    private final int defaultDepotCap;

    OrdnanceType(String itemId, Category category, float cookoffWeight, int defaultDepotCap) {
        this.itemId = itemId;
        this.category = category;
        this.cookoffWeight = cookoffWeight;
        this.defaultDepotCap = defaultDepotCap;
    }

    public String itemId() { return itemId; }
    public Category category() { return category; }
    public float cookoffWeight() { return cookoffWeight; }
    public int defaultDepotCap() { return defaultDepotCap; }

    /** Resolves an OrdnanceType by item registry path or enum name (case-insensitive). */
    public static OrdnanceType byId(String id) {
        if (id == null || id.isBlank()) return null;
        String clean = id.trim().toLowerCase(Locale.ROOT);
        if (clean.startsWith("blacklight:")) {
            clean = clean.substring("blacklight:".length());
        }
        if ("rifle_round".equals(clean)) return INFANTRY_AMMO;
        for (OrdnanceType t : values()) {
            if (t.itemId.equals(clean) || t.name().toLowerCase(Locale.ROOT).equals(clean)) {
                return t;
            }
        }
        return null;
    }
}
