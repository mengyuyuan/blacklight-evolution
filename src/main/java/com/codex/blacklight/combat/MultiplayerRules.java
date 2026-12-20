package com.codex.blacklight.combat;

import com.codex.blacklight.config.MultiplayerConfig;
import com.codex.blacklight.disguise.MorphBodyManager;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.world.BlacklightAllyData;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/** Shared co-op friendly-fire, PvP mutual-consume gating, and EP-steal rules. */
public final class MultiplayerRules {
    private static final Map<UUID, Long> REGRAB_IMMUNE_UNTIL = new ConcurrentHashMap<>();

    private MultiplayerRules() {}

    public static boolean areAllies(Player a, Player b) {
        if (a == null || b == null) return false;
        if (a == b || a.getUUID().equals(b.getUUID())) return true;
        if (a.isAlliedTo(b) || b.isAlliedTo(a)) return true;
        if (a.level() instanceof ServerLevel level) {
            return BlacklightAllyData.get(level).areAllied(a.getUUID(), b.getUUID());
        }
        return false;
    }

    public static boolean areAllies(Player attacker, LivingEntity target) {
        if (attacker == null || target == null) return false;
        if (target instanceof Player other) return areAllies(attacker, other);
        if (attacker.isAlliedTo(target)) return true;
        UUID owner = MorphBodyManager.ownerOf(target);
        if (owner != null) {
            if (attacker.getUUID().equals(owner)) return true;
            if (attacker.level() instanceof ServerLevel level) {
                return BlacklightAllyData.get(level).areAllied(attacker.getUUID(), owner);
            }
        }
        return false;
    }

    public static boolean canPvpDamage(Player attacker, Player target) {
        if (attacker == null || target == null || attacker == target) return false;
        if (!target.isAlive() || target.isRemoved() || target.isSpectator()
                || target.isCreative() || target.getAbilities().invulnerable) {
            return false;
        }
        if (areAllies(attacker, target)) return false;
        if (!attacker.canHarmPlayer(target)) return false;
        if (attacker instanceof ServerPlayer sp && sp.server != null && !sp.server.isPvpAllowed()) {
            return false;
        }
        return true;
    }

    // Recheck on each held frame without the "already grabbed" acquisition guard.
    static boolean mayHoldPlayer(ServerPlayer consumer, ServerPlayer victim) {
        return MultiplayerConfig.pvpConsumeEnabled() && canPvpDamage(consumer, victim);
    }

    public static boolean canPvpGrab(ServerPlayer consumer, ServerPlayer victim) {
        if (!mayHoldPlayer(consumer, victim)) return false;
        if (victim.isPassenger() || victim.isVehicle() || victim.isSleeping()) return false;
        if (ModAttachments.peekData(victim, ModAttachments.CONSUME_VISUAL, ConsumeVisual.EMPTY).active()) return false;
        if (ModAttachments.peekData(victim, ModAttachments.CONSUMING, false)) return false;
        if (GoddessEncounter.actorOwner(victim, true) != null) return false;
        return !isRegrabImmune(victim.getUUID(), victim.level().getGameTime());
    }

    public static boolean pvpHealthReady(Player victim) {
        if (victim == null || !victim.isAlive()) return false;
        return pvpHealthReady(victim.getHealth(), victim.getMaxHealth(), MultiplayerConfig.pvpConsumeHealthFraction());
    }

    static boolean pvpHealthReady(float health, float max, double fraction) {
        return Float.isFinite(max) && max > 0.0F && health > 0.0F && health <= max * (float) fraction;
    }

    static String healthPercent(double fraction) {
        return java.math.BigDecimal.valueOf(fraction).movePointRight(2).stripTrailingZeros().toPlainString() + "%";
    }

    public static void recordRegrabImmunity(UUID victimUuid, long now) {
        int ticks = MultiplayerConfig.pvpConsumeImmunityTicks();
        if (victimUuid != null && ticks > 0) {
            REGRAB_IMMUNE_UNTIL.put(victimUuid, now + ticks);
        }
    }

    public static boolean isRegrabImmune(UUID victimUuid, long now) {
        if (victimUuid == null) return false;
        Long until = REGRAB_IMMUNE_UNTIL.get(victimUuid);
        if (until == null) return false;
        if (now >= until) {
            REGRAB_IMMUNE_UNTIL.remove(victimUuid, until);
            return false;
        }
        return true;
    }

    public static void clearRuntimeState() {
        REGRAB_IMMUNE_UNTIL.clear();
    }

    /** Gross reward, net debit and explicit system contribution are distinct. */
    public record EpTransfer(int credit, int debit) {
        public int subsidy() { return credit - debit; }
    }

    public static EpTransfer planTransfer(int reward, int balance, int victimEp, boolean victimPays) {
        int room = Integer.MAX_VALUE - Math.max(0, balance);
        int credit = Math.min(Math.max(0, reward), room);
        return new EpTransfer(credit, victimPays ? Math.min(credit, Math.max(0, victimEp)) : 0);
    }

    public static int computeStolenEp(int victimEp, boolean onCooldown, double fraction,
                                      int minEp, int maxEp, boolean allowDuringCooldown) {
        if (onCooldown && !allowDuringCooldown) return 0;
        return computeStolenEp(victimEp, onCooldown, fraction, minEp, maxEp);
    }

    /** Proportional legacy payout when enabled. Never apply the minimum during cooldown. */
    public static int computeStolenEp(int victimEp, boolean onSameTargetCooldown,
                                      double stealFraction, int minEp, int maxEp) {
        int safeVictimEp = Math.max(0, victimEp);
        int safeMax = Math.max(0, maxEp);
        int safeMin = Math.min(safeMax, Math.max(0, minEp));
        double clampedFraction = Math.max(0.0D, Math.min(1.0D, stealFraction));
        int scaled = (int) Math.round(safeVictimEp * clampedFraction);
        if (onSameTargetCooldown) {
            return Math.min(safeMax, Math.min(safeVictimEp, scaled));
        }
        return Math.min(safeMax, Math.max(safeMin, scaled));
    }

    /** Computes temporary Assimilation Surge tier (1..3) from victim strength and stolen EP. */
    public static int computeSurgeTier(boolean victimInfected, int unlockedPowers, int stolenEp) {
        if (unlockedPowers >= 3 || stolenEp >= 500) return 3;
        if (victimInfected || unlockedPowers >= 1 || stolenEp >= 200) return 2;
        return 1;
    }
}
