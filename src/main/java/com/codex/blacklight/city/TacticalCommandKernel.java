package com.codex.blacklight.city;

/**
 * Shared 6-primitive server tactical command vocabulary used identically by:
 * 1) Player RTS / Officer radial commands,
 * 2) Human squad/platoon/theater AI, and
 * 3) Smart Infected (Evolved host / Choir Arbiter / wild hive) AI.
 */
public final class TacticalCommandKernel {
    public enum Primitive {
        ATTACK_MOVE,
        SUPPRESS_AND_FLANK,
        RECON_FIRE_NET,
        COVER_AND_RANK_LINE,
        LOGISTICS_TETHER,
        THEATER_ARROW
    }

    public enum FactionSide {
        REGULAR_ARMY,
        BLACKWATCH,
        INFECTED
    }

    public record OrderIntent(Primitive primitive, FactionSide side, int priority, String reason) {}

    private TacticalCommandKernel() {}

    public static OrderIntent fromHumanPosture(TacticalUtilityEvaluator.HumanPosture posture, boolean blackwatch) {
        FactionSide side = blackwatch ? FactionSide.BLACKWATCH : FactionSide.REGULAR_ARMY;
        return switch (posture) {
            case HOLD_COVER -> new OrderIntent(Primitive.COVER_AND_RANK_LINE, side, 60, "hold_cover");
            case SUPPRESS_FLANK -> new OrderIntent(Primitive.SUPPRESS_AND_FLANK, side, 75, "suppress_flank");
            case CALL_RECON_FIRE -> new OrderIntent(Primitive.RECON_FIRE_NET, side, 90, "recon_fire");
            case RESCUE_CONSOLIDATE -> new OrderIntent(Primitive.LOGISTICS_TETHER, side, 85, "casualty_rescue");
            case TACTICAL_FALLBACK -> new OrderIntent(Primitive.COVER_AND_RANK_LINE, side, 95, "tactical_fallback");
        };
    }

    public static OrderIntent fromInfectedPosture(TacticalUtilityEvaluator.InfectedPosture posture) {
        return switch (posture) {
            case VANGUARD_PILE_ASSAULT -> new OrderIntent(Primitive.ATTACK_MOVE, FactionSide.INFECTED, 70, "vanguard_assault");
            case AMBUSH_RESCUE -> new OrderIntent(Primitive.SUPPRESS_AND_FLANK, FactionSide.INFECTED, 88, "ambush_rescue");
            case FLANK_LOGISTICS -> new OrderIntent(Primitive.SUPPRESS_AND_FLANK, FactionSide.INFECTED, 82, "flank_logistics");
            case REGROUP_CONSOLIDATE -> new OrderIntent(Primitive.LOGISTICS_TETHER, FactionSide.INFECTED, 92, "regroup");
        };
    }
}
