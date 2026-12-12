package com.codex.blacklight.entity;

/**
 * Pure combat, scaling, and cocoon-evolution rules for Blacklight bio-horror creatures.
 */
public final class BioHorrorRules {
    public static final int ACTION_NONE = 0;
    public static final int ACTION_PRIMARY = 1;
    public static final int ACTION_SPECIAL = 2;
    public static final int ACTION_ROAR = 3;

    public static final float REAVER_BERSERK_RATIO = 0.50F;
    public static final int REAVER_MAX_STACKS = 3;
    public static final float BROODMOTHER_SAC_RUPTURE_DMG = 12.0F;
    public static final int BROODMOTHER_MAX_SWARMERS = 4;
    public static final int AMALGAM_MAX_STACKS = 4;
    public static final float AMALGAM_SCALE_PER_STACK = 0.08F;
    public static final float AMALGAM_DMG_PER_STACK = 0.12F;
    public static final int SWARMER_EVOLVE_FEEDS = 6;
    public static final int COCOON_INCUBATION_TICKS = 300;

    private BioHorrorRules() {
    }

    public static boolean shouldBerserk(BioHorrorKind kind, float hp, float maxHp) {
        return kind == BioHorrorKind.REAVER && maxHp > 0.0F && hp > 0.0F && (hp / maxHp) <= REAVER_BERSERK_RATIO;
    }

    public static float amalgamScale(int stacks) {
        int clamped = Math.max(0, Math.min(AMALGAM_MAX_STACKS, stacks));
        return 1.0F + AMALGAM_SCALE_PER_STACK * clamped;
    }

    public static float amalgamDamageMult(int stacks) {
        int clamped = Math.max(0, Math.min(AMALGAM_MAX_STACKS, stacks));
        return 1.0F + AMALGAM_DMG_PER_STACK * clamped;
    }

    public static float reaverSpeedMult(boolean enraged, int stacks) {
        int clamped = Math.max(0, Math.min(REAVER_MAX_STACKS, stacks));
        return (enraged ? 1.25F : 1.0F) + 0.05F * clamped;
    }

    public static boolean sacRuptured(float damageTaken) {
        return Float.isFinite(damageTaken) && damageTaken >= BROODMOTHER_SAC_RUPTURE_DMG;
    }

    public static boolean swarmerReadyToCocoon(int feeds) {
        return feeds >= SWARMER_EVOLVE_FEEDS;
    }

    public static float cocoonProgress(int ageTicks) {
        if (ageTicks <= 0) return 0.0F;
        if (ageTicks >= COCOON_INCUBATION_TICKS) return 1.0F;
        return ageTicks / (float) COCOON_INCUBATION_TICKS;
    }

    public static float cocoonScale(float progress) {
        float clamped = Float.isFinite(progress) ? Math.max(0.0F, Math.min(1.0F, progress)) : 0.0F;
        return 0.72F + 0.46F * clamped;
    }

    public static BioHorrorKind rollCocoonStrain(int roll0To99) {
        int r = Math.floorMod(roll0To99, 100);
        if (r < 50) return BioHorrorKind.REAVER;
        if (r < 80) return BioHorrorKind.BROODMOTHER;
        return BioHorrorKind.AMALGAM;
    }

    public static int actionDuration(BioHorrorKind kind, int action) {
        if (action == ACTION_ROAR) {
            return switch (kind) {
                case REAVER -> 20;
                case BROODMOTHER -> 20;
                case AMALGAM -> 22;
                case SWARMER -> 12;
            };
        }
        if (action == ACTION_SPECIAL) {
            return switch (kind) {
                case REAVER -> 24;
                case BROODMOTHER -> 28;
                case AMALGAM -> 24;
                case SWARMER -> 14;
            };
        }
        return switch (kind) {
            case REAVER -> 18;
            case BROODMOTHER -> 26;
            case AMALGAM -> 28;
            case SWARMER -> 14;
        };
    }

    public static String actionClip(int action) {
        return switch (action) {
            case ACTION_SPECIAL -> "attack_2";
            case ACTION_ROAR -> "roar";
            default -> "attack_1";
        };
    }

    public static int chooseAction(BioHorrorKind kind, double dist, boolean specialReady, int sequence) {
        return switch (kind) {
            case REAVER -> {
                if (specialReady && dist >= 4.2D && dist <= 11.5D) yield ACTION_SPECIAL;
                if (dist <= 4.0D) yield ACTION_PRIMARY;
                yield (specialReady && dist <= 12.0D) ? ACTION_SPECIAL : ACTION_NONE;
            }
            case BROODMOTHER -> {
                if (dist <= 5.2D && (specialReady || (sequence & 1) == 1)) yield ACTION_SPECIAL;
                if (dist >= 4.5D && dist <= 22.0D) yield ACTION_PRIMARY;
                if (dist <= 5.5D) yield ACTION_SPECIAL;
                yield ACTION_NONE;
            }
            case AMALGAM -> {
                if (specialReady && dist >= 5.0D && dist <= 13.0D) yield ACTION_SPECIAL;
                if (dist <= 5.2D) yield ACTION_PRIMARY;
                yield ACTION_NONE;
            }
            case SWARMER -> {
                if (dist <= 4.8D) {
                    yield (specialReady && (sequence % 3 == 2)) ? ACTION_SPECIAL : ACTION_PRIMARY;
                }
                yield ACTION_NONE;
            }
        };
    }
}
