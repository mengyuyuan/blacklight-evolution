package com.codex.blacklight.swarm;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.BlacklightHunter;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.military.MilitaryRank;
import com.codex.blacklight.military.MilitaryRole;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import org.joml.Vector3f;

/**
 * Zero-key combat synergy between Alex Mercer action play and escorted swarm units:
 * 1) Alpha Mark (4s implicit focus target on player melee/heavy hit),
 * 2) Anti-interrupt escort threat scoring (prioritize RPG/sniper/radio callers),
 * 3) High-value execution/consume pulse (brief squad rally heal/speed + honest slot assimilation).
 */
@EventBusSubscriber(modid = "blacklight")
public final class SwarmAlphaSynergy {
    public static final int ALPHA_MARK_TICKS = 80;
    private static final int PULSE_RADIUS = 24;
    private static final int ASSIMILATE_RADIUS = 12;
    private static final DustParticleOptions PULSE_DUST = new DustParticleOptions(new Vector3f(0.86F, 0.16F, 0.22F), 1.15F);

    private record AlphaMark(UUID targetId, long expiresAt) {}

    private static final Map<UUID, AlphaMark> MARKS = new WeakHashMap<>();
    private static final Map<UUID, Long> LAST_PULSE = new WeakHashMap<>();
    private static final Map<UUID, Long> SETTLED_TARGETS = new LinkedHashMap<>();

    private SwarmAlphaSynergy() {}

    /** Reset per-target and per-player pulse dedup caches (for isolated tests / server restarts). */
    public static void clearRuntimeStateForTest() {
        MARKS.clear();
        LAST_PULSE.clear();
        SETTLED_TARGETS.clear();
    }

    /** Pure deterministic threat scorer for escort and attack-move target selection. */
    public static double computeThreatScore(
            boolean alphaMarked,
            boolean attackingOwner,
            boolean antiInterruptThreat,
            boolean closeToOwner,
            double distanceToUnit) {
        double score = 0.0;
        if (alphaMarked) score += 45.0;
        if (antiInterruptThreat) score += 50.0;
        if (attackingOwner) score += 30.0;
        if (closeToOwner) score += 15.0;
        score -= Math.min(40.0, Math.max(0.0, distanceToUnit));
        return score;
    }

    public static UUID activeAlphaMark(UUID ownerId, long gameTime) {
        if (ownerId == null) return null;
        var mark = MARKS.get(ownerId);
        if (mark == null || mark.expiresAt() < gameTime) {
            if (mark != null) MARKS.remove(ownerId);
            return null;
        }
        return mark.targetId();
    }

    public static void recordAlphaMark(UUID ownerId, UUID targetId, long gameTime) {
        if (ownerId == null || targetId == null) return;
        MARKS.put(ownerId, new AlphaMark(targetId, gameTime + ALPHA_MARK_TICKS));
    }

    public static boolean isAntiInterruptThreat(LivingEntity candidate) {
        if (!(candidate instanceof MilitarySoldier soldier)) return false;
        if (soldier.radioStarted() >= 0) return true;
        String weapon = soldier.getMainHandItem().getDescriptionId().toLowerCase(java.util.Locale.ROOT);
        return weapon.contains("rocket") || weapon.contains("launcher") || weapon.contains("rpg")
                || weapon.contains("sniper") || weapon.contains("marksman") || weapon.contains("anti_materiel")
                || weapon.contains("grenade") || weapon.contains("laser");
    }

    public static double scoreCandidate(Mob unit, ServerPlayer owner, Mob candidate) {
        long now = owner.serverLevel().getGameTime();
        UUID marked = activeAlphaMark(owner.getUUID(), now);
        boolean alphaMarked = marked != null && marked.equals(candidate.getUUID());
        boolean attackedOwner = owner.getLastHurtByMob() == candidate
                && owner.tickCount - owner.getLastHurtByMobTimestamp() < 100;
        boolean attackingOwner = candidate.getTarget() == owner || attackedOwner;
        boolean antiInterrupt = isAntiInterruptThreat(candidate);
        boolean closeToOwner = candidate.distanceToSqr(owner) <= 12.0 * 12.0;
        double dist = Math.sqrt(Math.max(0.0, unit.distanceToSqr(candidate)));
        return computeThreatScore(alphaMarked, attackingOwner, antiInterrupt, closeToOwner, dist);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlayerDamageEntity(LivingDamageEvent.Post event) {
        if (event.getNewDamage() <= 0.5F) return;
        if (!(event.getSource().getEntity() instanceof ServerPlayer player)) return;
        if (!SwarmController.active(player)) return;
        LivingEntity victim = event.getEntity();
        if (victim == player || !victim.isAlive() || SwarmUnits.ownEscort(player, victim)) return;
        if (player.isAlliedTo(victim) || victim.isAlliedTo(player)) return;
        recordAlphaMark(player.getUUID(), victim.getUUID(), player.serverLevel().getGameTime());
    }

    /** Invoked by MilitaryCampaignSystem.consumed after a formal assimilation settles (including discarded non-boss targets). */
    public static boolean onTargetConsumed(ServerPlayer player, LivingEntity victim) {
        return triggerEscortPulse(player, victim);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onHighValueKill(LivingDeathEvent event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer player)) return;
        triggerEscortPulse(player, event.getEntity());
    }

    static boolean triggerEscortPulse(ServerPlayer player, LivingEntity victim) {
        if (player == null || victim == null || !SwarmController.active(player)) return false;
        if (!isHighValueTarget(victim)) return false;
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        SETTLED_TARGETS.entrySet().removeIf(e -> now - e.getValue() > 200L || e.getValue() > now);
        if (SETTLED_TARGETS.containsKey(victim.getUUID())) return false;
        Long last = LAST_PULSE.get(player.getUUID());
        if (last != null && now >= last && now - last < 40L) return false;
        if (SETTLED_TARGETS.size() >= 256) {
            var it = SETTLED_TARGETS.entrySet().iterator();
            if (it.hasNext()) { it.next(); it.remove(); }
        }
        SETTLED_TARGETS.put(victim.getUUID(), now);
        LAST_PULSE.put(player.getUUID(), now);

        var roster = SwarmRoster.get(level);
        int tier = SwarmController.tier(player);
        int cap = tier == 2 ? SwarmRoster.MAX_COMMAND_POINTS : tier == 1 ? 10 : 3;
        int pulsed = 0;
        for (var id : roster.members(player.getUUID())) {
            if (!(level.getEntity(id) instanceof Mob unit) || !unit.isAlive() || !SwarmController.bound(unit)) continue;
            if (unit.distanceToSqr(player) > PULSE_RADIUS * PULSE_RADIUS) continue;
            float heal = Math.max(2.0F, unit.getMaxHealth() * 0.15F);
            unit.heal(heal);
            unit.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 120, 0, false, false));
            level.sendParticles(PULSE_DUST, unit.getX(), unit.getY() + unit.getBbHeight() * 0.6, unit.getZ(),
                    4, 0.3, 0.25, 0.3, 0.02);
            pulsed++;
        }

        // Honest auto-assimilation: only claims an already-living unbound common infected if command points remain.
        if (pulsed > 0 && roster.usedPoints(player.getUUID()) < cap) {
            int remaining = cap - roster.usedPoints(player.getUUID());
            var nearbyWild = level.getEntitiesOfClass(BlacklightCommonInfected.class,
                    player.getBoundingBox().inflate(ASSIMILATE_RADIUS),
                    mob -> SwarmUnits.isEligible(mob) && !SwarmController.bound(mob)
                            && roster.owner(mob.getUUID()) == null && SwarmUnits.commandCost(mob) <= remaining);
            nearbyWild.stream().min(Comparator.comparingDouble(player::distanceToSqr)).ifPresent(mob -> {
                int cost = SwarmUnits.commandCost(mob);
                if (roster.claim(mob.getUUID(), player.getUUID(), cap, cost)) {
                    var tag = new CompoundTag();
                    tag.putUUID("Owner", player.getUUID());
                    tag.putInt("Group", 1);
                    mob.getPersistentData().put(SwarmController.KEY, tag);
                    if (mob.aggregate != null) mob.aggregate.shed(mob);
                    SwarmUnits.attach(mob);
                    SwarmController.setOrder(mob, "follow", mob.blockPosition(), null);
                    level.sendParticles(PULSE_DUST, mob.getX(), mob.getY() + 1.0, mob.getZ(), 8, 0.35, 0.4, 0.35, 0.04);
                }
            });
        }
        return true;
    }

    public static boolean isHighValueTarget(LivingEntity victim) {
        if (victim == null || victim instanceof Player) return false;
        if (victim instanceof MilitarySoldier soldier) {
            return soldier.rank().ordinal() >= MilitaryRank.LIEUTENANT.ordinal()
                    || soldier.commandRole() == MilitaryRole.OFFICER
                    || soldier.commandRole() == MilitaryRole.COMMANDER
                    || isAntiInterruptThreat(soldier);
        }
        if (victim instanceof BlacklightInfectedHost host && host.isEvolved()) return true;
        if (victim instanceof BlacklightHunter) return true;
        return victim.getMaxHealth() >= 40.0F;
    }
}
