package com.codex.blacklight.swarm;

import com.codex.blacklight.city.BattlefieldBudget;
import com.codex.blacklight.city.StrategicHordeSystem;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.entity.ChoirMind;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.infection.BuildingInfectionData;
import com.codex.blacklight.infection.BuildingOccupation;
import com.codex.blacklight.infection.ColonyNutrients;
import com.codex.blacklight.infection.ColonySupply;
import com.codex.blacklight.infection.OutbreakRules;
import com.codex.blacklight.infection.WorldOutbreakSystem;
import com.codex.blacklight.registry.ModEntities;
import java.util.Comparator;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.phys.AABB;

/**
 * Persistent autonomous garrison delegation for player-owned intelligent hosts (Evolved hosts & Choir Arbiters).
 * Features:
 * 1) Junction-approach guard slot layout + strict anti-overchase leash recall.
 * 2) Honest auto-reinforcement strictly above BuildingOccupation.growthReserve from a loaded linked natural core,
 *    or from the owner's own StrategicHorde reserve, respecting BattlefieldBudget & sanctuary rules.
 * 3) Throttled high-priority breach alerts when the host is badly injured or its guard detail collapses under attack.
 */
public final class SwarmDelegation {
    public static final int DEFAULT_LEASH = 18;
    public static final int MAX_CHASE_MARGIN = 4;
    public static final int DEFAULT_MIN_GUARDS = 6;
    public static final int REINFORCE_COOLDOWN = 200;
    public static final int BREACH_ALERT_COOLDOWN = 400;
    private static final int CORE_LINK_RADIUS = 48;

    private SwarmDelegation() {}

    public static boolean eligibleCommander(Mob mob) {
        return (mob instanceof BlacklightInfectedHost host && host.isEvolved())
                || (mob instanceof ChoirMind mind && mind.arbiter());
    }

    public static boolean isDelegated(Mob mob) {
        return mob != null && SwarmController.bound(mob) && isDelegated(SwarmController.order(mob));
    }

    public static boolean isDelegated(CompoundTag tag) {
        return tag != null && tag.getBoolean("Delegated") && tag.contains("DelegationAnchor", 4);
    }

    public static BlockPos anchor(CompoundTag tag) {
        return isDelegated(tag) ? BlockPos.of(tag.getLong("DelegationAnchor")) : null;
    }

    public static BlockPos linkedCore(CompoundTag tag) {
        return tag != null && tag.contains("DelegationCore", 4) ? BlockPos.of(tag.getLong("DelegationCore")) : null;
    }

    public static int leash(CompoundTag tag) {
        int v = tag == null ? 0 : tag.getInt("DelegationLeash");
        return v > 0 ? Math.clamp(v, 8, 32) : DEFAULT_LEASH;
    }

    public static int minGuards(CompoundTag tag) {
        int v = tag == null ? 0 : tag.getInt("DelegationMinGuards");
        return v > 0 ? Math.clamp(v, 2, 16) : DEFAULT_MIN_GUARDS;
    }

    /** Four cardinal street/junction approach posts plus inner flank slots around anchor. */
    public static BlockPos junctionGuardSlot(BlockPos anchor, int slotIndex, int leash) {
        if (anchor == null) return BlockPos.ZERO;
        int outer = Math.clamp(leash / 2 - 1, 5, 9);
        int inner = Math.max(3, outer / 2);
        int idx = Math.floorMod(slotIndex, 8);
        return switch (idx) {
            case 0 -> anchor.offset(0, 0, -outer);
            case 1 -> anchor.offset(outer, 0, 0);
            case 2 -> anchor.offset(0, 0, outer);
            case 3 -> anchor.offset(-outer, 0, 0);
            case 4 -> anchor.offset(inner, 0, -inner);
            case 5 -> anchor.offset(inner, 0, inner);
            case 6 -> anchor.offset(-inner, 0, inner);
            default -> anchor.offset(-inner, 0, -inner);
        };
    }

    /** Returns true if unit or its target has strayed outside the garrison chase perimeter. */
    public static boolean exceedsLeash(BlockPos anchor, BlockPos unitPos, BlockPos targetPos, int leash) {
        if (anchor == null) return false;
        long maxDist = (long) (Math.max(8, leash) + MAX_CHASE_MARGIN);
        long maxSqr = maxDist * maxDist;
        if (unitPos != null && anchor.distSqr(unitPos) > maxSqr) return true;
        return targetPos != null && anchor.distSqr(targetPos) > maxSqr;
    }

    /** High-priority breach alert predicate (avoids alert spam while firing reliably on real collapses). */
    public static boolean shouldAlertBreach(
            float hpRatio,
            int livingGuards,
            int minGuards,
            boolean underAttack,
            long now,
            long lastAlert) {
        if (!underAttack) return false;
        if (lastAlert >= 0 && now >= lastAlert && now - lastAlert < BREACH_ALERT_COOLDOWN) return false;
        int criticalGuards = Math.min(2, Math.max(1, minGuards / 3));
        return hpRatio < 0.45F || livingGuards <= criticalGuards;
    }

    /** Surplus brood units safely withdrawable from a natural colony without violating its growth reserve. */
    public static int availableCoreSurplus(int colonyReserve, int growthReserve, int broodCost) {
        int safeCost = Math.max(1, broodCost);
        int surplus = colonyReserve - Math.max(0, growthReserve);
        return surplus <= 0 ? 0 : surplus / safeCost;
    }

    public static boolean configure(Mob unit, ServerPlayer owner, BlockPos requestedAnchor, boolean enable) {
        if (!SwarmController.bound(unit) || !eligibleCommander(unit) || SwarmController.tier(owner) < 2) return false;
        var tag = SwarmController.order(unit);
        if (!enable) {
            if (!isDelegated(tag)) return false;
            clear(tag);
            SwarmController.setOrder(unit, "hold", unit.blockPosition(), null);
            return true;
        }
        var targetAnchor = (requestedAnchor == null || requestedAnchor.equals(BlockPos.ZERO))
                ? unit.blockPosition().immutable() : requestedAnchor.immutable();
        var level = owner.serverLevel();
        if (!level.isInWorldBounds(targetAnchor) || !level.getWorldBorder().isWithinBounds(targetAnchor) || !level.hasChunkAt(targetAnchor)) {
            return false;
        }
        tag.putBoolean("Delegated", true);
        tag.putLong("DelegationAnchor", targetAnchor.asLong());
        tag.putString("DelegationDim", level.dimension().location().toString());
        tag.putInt("DelegationLeash", DEFAULT_LEASH);
        tag.putInt("DelegationMinGuards", DEFAULT_MIN_GUARDS);
        tag.putLong("DelegationNextReinforce", level.getGameTime() + 40L);
        tag.putLong("DelegationLastAlert", -1L);
        tag.putString("Stance", "delegate");
        tag.putString("StanceDimension", level.dimension().location().toString());
        tag.putLong("StanceAnchor", targetAnchor.asLong());
        tag.remove("StancePaused");
        linkNearestCore(level, targetAnchor, tag);
        SwarmController.setOrder(unit, "hold", targetAnchor, null);
        return true;
    }

    public static void clear(CompoundTag tag) {
        if (tag == null) return;
        tag.remove("Delegated");
        tag.remove("DelegationAnchor");
        tag.remove("DelegationDim");
        tag.remove("DelegationCore");
        tag.remove("DelegationLeash");
        tag.remove("DelegationMinGuards");
        tag.remove("DelegationNextReinforce");
        tag.remove("DelegationLastAlert");
        if ("delegate".equals(tag.getString("Stance"))) {
            tag.remove("Stance");
            tag.remove("StanceAnchor");
            tag.remove("StancePaused");
        }
    }

    private static void linkNearestCore(ServerLevel level, BlockPos anchor, CompoundTag tag) {
        var nearest = ColonyNutrients.nearby(level, anchor.getCenter(), CORE_LINK_RADIUS).stream()
                .min(Comparator.comparingDouble(m -> m.pos().distSqr(anchor)))
                .orElse(null);
        if (nearest != null) tag.putLong("DelegationCore", nearest.pos().asLong());
        else tag.remove("DelegationCore");
    }

    static boolean sameDimension(Mob unit, CompoundTag tag) {
        return unit.level().dimension().location().toString().equals(tag.getString("DelegationDim"));
    }

    /** Server-side autonomous garrison tick for delegated smart hosts and Arbiters. */
    public static boolean tickCommander(Mob host, ServerLevel level) {
        var tag = SwarmController.order(host);
        if (!isDelegated(tag) || !eligibleCommander(host)) return false;
        if (tag.getBoolean("StancePaused")) return false;
        if (Math.floorMod(host.tickCount + host.getId(), 20) != 0) return true;
        if (!sameDimension(host, tag)) return true;

        var anchorPos = anchor(tag);
        if (anchorPos == null || !level.hasChunkAt(anchorPos) || !level.isPositionEntityTicking(anchorPos)) return true;

        UUID ownerId = tag.getUUID("Owner");
        var owner = level.getPlayerByUUID(ownerId) instanceof ServerPlayer sp && SwarmController.active(sp) && SwarmController.tier(sp) >= 2 ? sp : null;
        int leashRadius = leash(tag);

        // Enforce anti-overchase leash on commander itself.
        var currentTarget = host.getTarget();
        if (currentTarget != null && (!currentTarget.isAlive()
                || exceedsLeash(anchorPos, host.blockPosition(), currentTarget.blockPosition(), leashRadius))) {
            SwarmController.setOrder(host, "hold", anchorPos, null);
            currentTarget = null;
        }

        // Scan threats inside garrison leash perimeter.
        var area = new AABB(anchorPos).inflate(leashRadius);
        var threat = level.getEntitiesOfClass(Mob.class, area, candidate ->
                candidate.isAlive() && candidate != host && validGarrisonThreat(host, owner, candidate, anchorPos, leashRadius))
                .stream().min(Comparator.comparingDouble(host::distanceToSqr)).orElse(null);

        if (threat != null) {
            if (currentTarget != threat) {
                SwarmController.setOrder(host, "attack", anchorPos, threat);
            }
        } else if (host.blockPosition().distSqr(anchorPos) > 6 * 6) {
            if (!"move".equals(tag.getString("Order")) || tag.getLong("Pos") != anchorPos.asLong() || host.getTarget() != null) {
                SwarmController.setOrder(host, "move", anchorPos, null);
            }
        } else if (!"hold".equals(tag.getString("Order")) || tag.getLong("Pos") != anchorPos.asLong()) {
            SwarmController.setOrder(host, "hold", anchorPos, null);
        }

        // Periodic linked core check, honest auto-reinforcement, and high-priority breach alert.
        long now = level.getGameTime();
        var roster = SwarmRoster.get(level);
        int livingSubs = countLivingSubordinates(level, roster, host.getUUID());
        int targetMin = minGuards(tag);

        if (now >= tag.getLong("DelegationNextReinforce")) {
            tag.putLong("DelegationNextReinforce", now + REINFORCE_COOLDOWN);
            if (linkedCore(tag) == null || ColonyNutrients.resolve(level, linkedCore(tag)) == null) {
                linkNearestCore(level, anchorPos, tag);
            }
            if (livingSubs < targetMin && owner != null) {
                tryReinforce(level, host, owner, tag, anchorPos, roster);
                livingSubs = countLivingSubordinates(level, roster, host.getUUID());
            }
        }

        boolean underAttack = threat != null || (host.getLastHurtByMob() != null && host.tickCount - host.getLastHurtByMobTimestamp() < 120);
        float hpRatio = host.getMaxHealth() <= 0 ? 1F : host.getHealth() / host.getMaxHealth();
        long lastAlert = tag.contains("DelegationLastAlert", 4) ? tag.getLong("DelegationLastAlert") : -1L;
        if (owner != null && shouldAlertBreach(hpRatio, livingSubs, targetMin, underAttack, now, lastAlert)) {
            tag.putLong("DelegationLastAlert", now);
            owner.sendSystemMessage(Component.translatable(
                    "message.blacklight.swarm.delegation_breach",
                    host.getDisplayName(),
                    anchorPos.getX(),
                    anchorPos.getZ(),
                    Math.round(hpRatio * 100F),
                    livingSubs));
        }
        return true;
    }

    /** Junction-defense & anti-overchase leash sync for subordinates of a delegated commander. */
    static boolean syncSubordinate(Mob host, Mob member, ServerLevel level, SwarmRoster roster) {
        var hostTag = SwarmController.order(host);
        if (!isDelegated(hostTag) || hostTag.getBoolean("StancePaused") || !sameDimension(host, hostTag)) return false;
        var anchorPos = anchor(hostTag);
        if (anchorPos == null || !level.hasChunkAt(anchorPos)) return false;

        int leashRadius = leash(hostTag);
        int slot = Math.max(0, roster.formationSlot(member.getUUID()));
        var desiredSlot = junctionGuardSlot(anchorPos, slot, leashRadius);
        var footing = SwarmHierarchy.findFooting(level, desiredSlot);
        if (footing == null) footing = anchorPos;

        var tag = SwarmController.order(member);
        tag.putInt("Group", SwarmController.groupOf(host));

        var currentTarget = member.getTarget();
        if (currentTarget != null && (!currentTarget.isAlive()
                || exceedsLeash(anchorPos, member.blockPosition(), currentTarget.blockPosition(), leashRadius))) {
            SwarmController.setOrder(member, "move", footing, null);
            return true;
        }

        LivingEntity chosenTarget = null;
        if (host.getTarget() != null && host.getTarget().isAlive()
                && !exceedsLeash(anchorPos, member.blockPosition(), host.getTarget().blockPosition(), leashRadius)
                && SwarmUnits.validTarget(member, host.getTarget())) {
            chosenTarget = host.getTarget();
        } else {
            var owner = level.getPlayerByUUID(tag.getUUID("Owner")) instanceof ServerPlayer sp ? sp : null;
            chosenTarget = level.getEntitiesOfClass(Mob.class, new AABB(anchorPos).inflate(leashRadius), candidate ->
                    candidate.isAlive() && candidate != host && candidate != member
                            && validGarrisonThreat(host, owner, candidate, anchorPos, leashRadius)
                            && SwarmUnits.validTarget(member, candidate))
                    .stream().min(Comparator.comparingDouble(member::distanceToSqr)).orElse(null);
        }

        if (chosenTarget != null) {
            if (!"attack".equals(tag.getString("Order")) || member.getTarget() != chosenTarget) {
                SwarmController.setOrder(member, "attack", footing, chosenTarget);
            }
        } else {
            String order = member.blockPosition().distSqr(footing) > 4 ? "move" : "hold";
            if (!tag.getString("Order").equals(order) || tag.getLong("Pos") != footing.asLong() || member.getTarget() != null) {
                SwarmController.setOrder(member, order, footing, null);
            }
        }
        return true;
    }

    static boolean permitsCommander(Mob host, LivingEntity target) {
        var hostTag = SwarmController.order(host);
        if (!isDelegated(hostTag) || hostTag.getBoolean("StancePaused") || !sameDimension(host, hostTag)) return false;
        var anchorPos = anchor(hostTag);
        int leashRadius = leash(hostTag);
        if (anchorPos == null || exceedsLeash(anchorPos, host.blockPosition(), target.blockPosition(), leashRadius)) return false;
        if (!(host.level() instanceof ServerLevel level)) return false;
        var owner = hostTag.hasUUID("Owner") && level.getPlayerByUUID(hostTag.getUUID("Owner")) instanceof ServerPlayer sp ? sp : null;
        return target instanceof Mob mob && validGarrisonThreat(host, owner, mob, anchorPos, leashRadius);
    }

    static boolean permitsSubordinate(Mob host, Mob member, LivingEntity target) {
        var hostTag = SwarmController.order(host);
        if (!isDelegated(hostTag) || hostTag.getBoolean("StancePaused") || !sameDimension(host, hostTag) || !sameDimension(member, hostTag)) return false;
        var anchorPos = anchor(hostTag);
        int leashRadius = leash(hostTag);
        if (anchorPos == null || exceedsLeash(anchorPos, member.blockPosition(), target.blockPosition(), leashRadius)) return false;
        if (!(member.level() instanceof ServerLevel level)) return false;
        var owner = level.getPlayerByUUID(hostTag.getUUID("Owner")) instanceof ServerPlayer sp ? sp : null;
        return target instanceof Mob mob
                && validGarrisonThreat(host, owner, mob, anchorPos, leashRadius)
                && SwarmUnits.validTarget(member, target);
    }

    private static boolean validGarrisonThreat(Mob host, ServerPlayer owner, Mob candidate, BlockPos anchor, int leash) {
        if (exceedsLeash(anchor, candidate.blockPosition(), candidate.blockPosition(), leash)) return false;
        if (SwarmController.bound(candidate)) return false;
        if (owner != null && (owner.isAlliedTo(candidate) || candidate.isAlliedTo(owner))) return false;
        if (!SwarmUnits.validTarget(host, candidate)) return false;
        if (candidate instanceof MilitarySoldier) return true;
        var victim = candidate.getTarget();
        if (victim == host || (owner != null && victim == owner)) return true;
        if (victim instanceof Mob ally && SwarmController.bound(ally)) {
            var allyTag = SwarmController.order(ally);
            if (allyTag.hasUUID("Commander") && host.getUUID().equals(allyTag.getUUID("Commander"))) return true;
        }
        return candidate instanceof Enemy && !(candidate instanceof NeutralMob);
    }

    private static int countLivingSubordinates(ServerLevel level, SwarmRoster roster, UUID leaderId) {
        int living = 0;
        for (var id : roster.members(leaderId)) {
            if (level.getEntity(id) instanceof Mob m && m.isAlive()) living++;
        }
        return living;
    }

    /**
     * Honestly draws 1 fresh reinforcement from a linked natural core (strictly above growthReserve)
     * or from the owner's StrategicHorde reserve. Never creates free mobs and never alters wild ecology rates.
     */
    private static boolean tryReinforce(
            ServerLevel level,
            Mob host,
            ServerPlayer owner,
            CompoundTag tag,
            BlockPos anchor,
            SwarmRoster roster) {
        if (!level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) return false;
        if (WorldOutbreakSystem.sanctuary(level, anchor)) return false;
        int capacity = host instanceof ChoirMind mind ? (mind.arbiter() ? 24 : 8) : SwarmHierarchy.CAPACITY;
        if (roster.usedPoints(host.getUUID()) >= capacity) return false;
        if (BattlefieldBudget.remaining(level.getServer()) <= 0) return false;

        var spawnSpot = SwarmHierarchy.findFooting(level, junctionGuardSlot(anchor, roster.count(host.getUUID()), leash(tag)));
        if (spawnSpot == null) spawnSpot = SwarmHierarchy.findFooting(level, anchor);
        if (spawnSpot == null) return false;

        // Source A: Linked loaded natural core or city hive mouth (strictly preserving autonomous growthReserve).
        var corePos = linkedCore(tag);
        if (corePos != null) {
            var mouth = ColonyNutrients.resolve(level, corePos);
            if (mouth != null) {
                int growthReserve = colonyGrowthReserve(level, corePos);
                int cost = ColonySupply.broodCost(OutbreakRules.Tier.FRESH);
                if (availableCoreSurplus(mouth.stock().reserve(), growthReserve, cost) > 0
                        && mouth.stock().pay(cost)) {
                    boolean ok = false;
                    try {
                        ok = spawnAndEnlistGuard(level, host, spawnSpot, roster, capacity);
                        if (ok) mouth.changed().run();
                    } finally {
                        if (!ok) mouth.stock().refund(cost);
                    }
                    if (ok) return true;
                }
            }
        }

        // Source B: Owner's StrategicHorde reserve in this dimension.
        if (StrategicHordeSystem.drawDelegatedGuard(level, owner.getUUID())) {
            boolean ok = false;
            try {
                ok = spawnAndEnlistGuard(level, host, spawnSpot, roster, capacity);
            } finally {
                if (!ok) StrategicHordeSystem.refundDelegatedGuard(level, owner.getUUID());
            }
            return ok;
        }
        return false;
    }

    private static int colonyGrowthReserve(ServerLevel level, BlockPos corePos) {
        var data = BuildingInfectionData.get(level);
        for (var colony : data.colonies) {
            if (!colony.dead && colony.origin.equals(corePos)) {
                return BuildingOccupation.growthReserve(level, colony);
            }
        }
        return 0;
    }

    private static boolean spawnAndEnlistGuard(ServerLevel level, Mob host, BlockPos spot, SwarmRoster roster, int capacity) {
        if (!BattlefieldBudget.take(level.getServer())) return false;
        var guard = ModEntities.COMMON_INFECTED.get().create(level);
        if (guard == null) return false;
        guard.setPos(spot.getBottomCenter());
        if (!level.noCollision(guard)) return false;
        guard.setPersistenceRequired();
        if (!level.addFreshEntity(guard)) return false;
        if (!SwarmHierarchy.enlist(host, guard, roster, capacity)) {
            guard.discard();
            return false;
        }
        SwarmHierarchy.sync(guard);
        return true;
    }
}
