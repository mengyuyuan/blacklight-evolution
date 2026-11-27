package com.codex.blacklight.city;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.swarm.SwarmController;
import com.codex.blacklight.swarm.SwarmUnits;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

/** An evolved host directs available wild infected against a military contact it can actually see. */
public final class EvolvedFieldCommand {
    static final int FRONTAGE = CampaignFormation.INFECTED_FRONTAGE;
    public static final String LAST_POSTURE_TAG = "BlacklightUtilityPosture";
    private EvolvedFieldCommand() {}

    public record TargetCandidate(UUID id, boolean downed, boolean activeRescuer, boolean supplyCrew,
                                  boolean antiInterrupt, boolean engagingAllies, double distSq) {}

    public record TruckEscortScope(UUID truckId, double x, double y, double z, UUID driverId, java.util.Set<UUID> escortIds) {}

    /** Pure per-truck logistics attribution: a driver or post escort only counts within 12m of ITS OWN supply truck. */
    public static boolean matchesAssignedSupplyTruck(UUID soldierId, double sx, double sy, double sz,
                                                     java.util.List<TruckEscortScope> trucks) {
        if (soldierId == null || trucks == null || trucks.isEmpty()) return false;
        for (var truck : trucks) {
            double dx = sx - truck.x(), dy = sy - truck.y(), dz = sz - truck.z();
            if (dx * dx + dy * dy + dz * dz > 12.0 * 12.0) continue;
            if (soldierId.equals(truck.driverId()) || (truck.escortIds() != null && truck.escortIds().contains(soldierId))) {
                return true;
            }
        }
        return false;
    }

    /** Pure deterministic target priority selector shared by live command ticks and offline regressions. */
    public static TargetCandidate chooseTarget(TacticalUtilityEvaluator.InfectedPosture posture, java.util.List<TargetCandidate> candidates) {
        if (candidates == null || candidates.isEmpty()) return null;
        return candidates.stream().min(Comparator
                .comparing((TargetCandidate c) -> !(posture == TacticalUtilityEvaluator.InfectedPosture.AMBUSH_RESCUE && c.activeRescuer()))
                .thenComparing((TargetCandidate c) -> posture == TacticalUtilityEvaluator.InfectedPosture.AMBUSH_RESCUE && c.downed())
                .thenComparing((TargetCandidate c) -> !(posture == TacticalUtilityEvaluator.InfectedPosture.FLANK_LOGISTICS && c.supplyCrew()))
                .thenComparing((TargetCandidate c) -> !(posture == TacticalUtilityEvaluator.InfectedPosture.FLANK_LOGISTICS && c.antiInterrupt()))
                .thenComparing((TargetCandidate c) -> !c.engagingAllies())
                .thenComparingDouble(TargetCandidate::distSq)
                .thenComparing(TargetCandidate::id)).orElse(null);
    }

    public static TacticalUtilityEvaluator.InfectedPosture readPreviousPosture(BlacklightInfectedHost leader) {
        if (leader == null) return null;
        String raw = leader.getPersistentData().getString(LAST_POSTURE_TAG);
        if (raw.isEmpty()) return null;
        try {
            return TacticalUtilityEvaluator.InfectedPosture.valueOf(raw);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static boolean isActiveSupplyTruck(java.util.Map<UUID, DistrictCampaign> supplyLines,
                                               com.codex.blacklight.entity.MilitaryVehicle v) {
        if (v == null || v.health() <= 0 || !"truck".equals(v.chassisId())) return false;
        if (supplyLines.containsKey(v.getUUID())) return true;
        var tag = v.getPersistentData();
        return tag.getInt(DistrictOperations.CARGO) > 0 || tag.getInt(DistrictOperations.AMMO_CARGO) > 0;
    }

    private static boolean independent(BlacklightInfectedHost leader) {
        return leader.isEvolved() && !leader.isMetamorphosing() && SwarmUnits.isEligible(leader)
                && !SwarmController.bound(leader) && !leader.isPassenger()
                && !com.codex.blacklight.combat.ImpactControl.stunned(leader)
                && com.codex.blacklight.power.BiomassSystem.claimant(leader) == null
                && !leader.getData(com.codex.blacklight.registry.ModAttachments.CONSUME_VISUAL).active();
    }

    private static boolean availableSpecialist(net.minecraft.world.entity.Mob mob) {
        var data = mob.getPersistentData();
        return mob.isAlive() && !mob.isNoAi() && !mob.isPassenger() && !mob.isVehicle() && !mob.isLeashed()
                && !StrategicHordeSystem.member(mob) && !SwarmController.bound(mob) && !SwarmUnits.isPlayerOwned(mob)
                && !com.codex.blacklight.combat.ImpactControl.stunned(mob)
                && !data.hasUUID("BlacklightHiveGuard") && !data.hasUUID("BlacklightGreeneOwner") && !data.hasUUID("EncounterOwner");
    }

    static boolean available(BlacklightCommonInfected unit) {
        var data = unit.getPersistentData();
        return unit.aggregate == null && unit.wildRelay == null && !unit.chorusActive() && !StrategicHordeSystem.member(unit)
                && !SwarmController.bound(unit) && unit.combatAvailable() && !unit.isPassenger()
                && !unit.isVehicle() && !unit.isLeashed() && !SwarmUnits.isPlayerOwned(unit)
                && !data.hasUUID("BlacklightHiveGuard") && !data.hasUUID("BlacklightGreeneOwner") && !data.hasUUID("EncounterOwner");
    }

    public static boolean availableToCommander(BlacklightCommonInfected unit) {
        if (!available(unit) || !(unit.level() instanceof ServerLevel level) || !SwarmUnits.isEligible(unit)) return false;
        if (unit.goalSelector.getAvailableGoals().stream().anyMatch(w -> w.getGoal() instanceof FieldOrder order && order.live()))
            return false;
        return MilitaryCampaignData.get(level).operations.values().stream()
                .noneMatch(op -> op.formation.defenders.contains(unit.getUUID()));
    }
    static UUID commanderOf(BlacklightCommonInfected unit){
        return unit.goalSelector.getAvailableGoals().stream().map(w->w.getGoal()).filter(FieldOrder.class::isInstance)
                .map(FieldOrder.class::cast).filter(FieldOrder::live).map(o->o.commander).findFirst().orElse(null);
    }

    public static void command(BlacklightInfectedHost leader) {
        if (!(leader.level() instanceof ServerLevel level) || !independent(leader) || !SwarmCampaignSystem.battleEnabled(level)) return;
        var units = level.getEntitiesOfClass(BlacklightCommonInfected.class, leader.getBoundingBox().inflate(32),
                unit -> available(unit) && unit.distanceToSqr(leader) <= 32 * 32);
        var enemy = level.getEntitiesOfClass(MilitarySoldier.class, leader.getBoundingBox().inflate(40),
                soldier -> SwarmUnits.validTarget(leader, soldier) && leader.distanceToSqr(soldier) <= 40 * 40
                        && leader.hasLineOfSight(soldier));
        if (units.isEmpty() || enemy.isEmpty()) return;
        var allies = new HashSet<UUID>();
        allies.add(leader.getUUID());
        for (var unit : units) allies.add(unit.getUUID());
        var campaign = MilitaryCampaignData.get(level);
        boolean downedNearby = com.codex.blacklight.military.CasualtyRescueSystem.hasDownedHumanNear(level, leader.blockPosition(), 36.0);
        boolean radioOrHeavy = enemy.stream().anyMatch(com.codex.blacklight.swarm.SwarmAlphaSynergy::isAntiInterruptThreat);
        var supplyLines = new java.util.HashMap<UUID, DistrictCampaign>();
        for (var line : campaign.lines) {
            if (!line.destroyed && line.truck != null) supplyLines.put(line.truck, line);
        }
        var supplyTrucks = level.getEntitiesOfClass(com.codex.blacklight.entity.MilitaryVehicle.class,
                leader.getBoundingBox().inflate(36.0), v -> isActiveSupplyTruck(supplyLines, v));
        boolean supplyTruckNear = !supplyTrucks.isEmpty();
        var previousPosture = readPreviousPosture(leader);
        boolean nearBarricade = EmbodiedTactics.hasNearbyBarricade(level, enemy.getFirst().blockPosition(), 6);
        var decision = TacticalUtilityEvaluator.evaluateInfected(new TacticalUtilityEvaluator.InfectedInput(
                leader.getHealth() / Math.max(1.0F, leader.getMaxHealth()),
                units.size(),
                enemy.size(),
                downedNearby,
                radioOrHeavy,
                supplyTruckNear,
                nearBarricade,
                !level.getEntitiesOfClass(com.codex.blacklight.entity.BlacklightHunter.class,
                        leader.getBoundingBox().inflate(24.0), h -> h.isAlive()).isEmpty(),
                previousPosture));
        leader.getPersistentData().putString(LAST_POSTURE_TAG, decision.posture().name());

        // Identify real active rescuers (bound RESCUER_UUID or non-downed soldiers crowding a downed comrade)
        // and real logistics crew (actual supply convoy drivers/passengers or guards explicitly assigned to that convoy's target post).
        var activeRescuers = new HashSet<UUID>();
        var downedPositions = new java.util.ArrayList<Vec3>();
        for (var s : enemy) {
            if (com.codex.blacklight.military.CasualtyRescueSystem.isDowned(s)) {
                downedPositions.add(s.position());
                var tag = s.getPersistentData();
                if (tag.hasUUID(com.codex.blacklight.military.CasualtyRescueSystem.RESCUER_UUID)) {
                    activeRescuers.add(tag.getUUID(com.codex.blacklight.military.CasualtyRescueSystem.RESCUER_UUID));
                }
            }
        }
        var supplyCrew = new HashSet<UUID>();
        var truckScopes = new java.util.ArrayList<TruckEscortScope>(supplyTrucks.size());
        for (var truck : supplyTrucks) {
            for (var passenger : truck.getPassengers()) {
                if (passenger instanceof MilitarySoldier ms) supplyCrew.add(ms.getUUID());
            }
            var line = supplyLines.get(truck.getUUID());
            UUID driverId = line == null ? null : line.driver;
            var escorts = new HashSet<UUID>();
            if (line != null && !line.returning && line.target != null) {
                var targetPost = line.post(line.target);
                if (targetPost != null && !campaign.occupied(targetPost.box)) {
                    for (var guardId : targetPost.guards) {
                        if (!targetPost.lost.contains(guardId)) escorts.add(guardId);
                    }
                }
            }
            truckScopes.add(new TruckEscortScope(truck.getUUID(), truck.getX(), truck.getY(), truck.getZ(), driverId, escorts));
        }
        var byId = new java.util.HashMap<UUID, MilitarySoldier>(enemy.size());
        var candidates = new java.util.ArrayList<TargetCandidate>(enemy.size());
        for (var s : enemy) {
            byId.put(s.getUUID(), s);
            boolean downed = com.codex.blacklight.military.CasualtyRescueSystem.isDowned(s);
            boolean rescuer = !downed && (activeRescuers.contains(s.getUUID())
                    || downedPositions.stream().anyMatch(dp -> s.position().distanceToSqr(dp) <= 4.5 * 4.5));
            boolean logistics = supplyCrew.contains(s.getUUID())
                    || matchesAssignedSupplyTruck(s.getUUID(), s.getX(), s.getY(), s.getZ(), truckScopes);
            boolean antiInt = com.codex.blacklight.swarm.SwarmAlphaSynergy.isAntiInterruptThreat(s);
            boolean engaging = s.getTarget() != null && allies.contains(s.getTarget().getUUID());
            candidates.add(new TargetCandidate(s.getUUID(), downed, rescuer, logistics, antiInt, engaging, leader.distanceToSqr(s)));
        }
        var chosen = chooseTarget(decision.posture(), candidates);
        var target = chosen == null ? enemy.getFirst() : byId.getOrDefault(chosen.id(), enemy.getFirst());
        var op = campaign.operations.values().stream().filter(o -> o.phase == MilitaryCampaignData.Phase.ADVANCE
                && o.members.contains(target.getUUID()) && !o.lost.contains(target.getUUID())
                && o.target.distSqr(leader.blockPosition()) <= 96 * 96).findFirst().orElse(null);
        var otherDefenders = new HashSet<UUID>();
        boolean alreadyCommitted = false;
        if (op != null) for (var other : campaign.operations.values()) {
            if (other == op || other.phase != MilitaryCampaignData.Phase.ADVANCE || other.formation.disengaged) continue;
            alreadyCommitted |= leader.getUUID().equals(other.formation.leader);
            otherDefenders.addAll(other.formation.defenders);
        }
        boolean regroup = decision.posture() == TacticalUtilityEvaluator.InfectedPosture.REGROUP_CONSOLIDATE
                || leader.getHealth() < leader.getMaxHealth() * .35F || op != null && op.formation.disengaged;
        Vec3 away = leader.position().subtract(target.position()).multiply(1, 0, 1).normalize();
        var rally = leader.position().add(away.scale(5));
        units.sort(Comparator.comparingDouble((BlacklightCommonInfected u) -> u.distanceToSqr(target))
                .thenComparing(BlacklightCommonInfected::getUUID));
        boolean flankMode = !regroup && (decision.posture() == TacticalUtilityEvaluator.InfectedPosture.FLANK_LOGISTICS
                || decision.posture() == TacticalUtilityEvaluator.InfectedPosture.AMBUSH_RESCUE);
        int issued = 0;
        for (var unit : units) {
            if (!unit.validTarget(target) || otherDefenders.contains(unit.getUUID())) continue;
            var order = unit.goalSelector.getAvailableGoals().stream().map(w -> w.getGoal())
                    .filter(FieldOrder.class::isInstance).map(FieldOrder.class::cast).findFirst().orElse(null);
            if (order != null && order.live() && !leader.getUUID().equals(order.commander)) continue;
            if (op != null && !alreadyCommitted && op.formation.enlist(leader.getUUID(), unit.getUUID())) campaign.setDirty();
            if (issued >= FRONTAGE) continue;
            if (order == null) {
                order = new FieldOrder(unit);
                unit.goalSelector.addGoal(-1, order);
            }
            order.commander = leader.getUUID();
            order.expires = level.getGameTime() + 60;
            order.rally = regroup ? rally : null;
            if (regroup) {
                if (unit.getTarget() instanceof MilitarySoldier) { unit.cancelAttack(); unit.setTarget(null); }
            } else {
                unit.setTarget(target);
                // Persist tactical 5-lane crescent or bilateral flank approach waypoint so CivilianAttackGoal honors it across ticks.
                double distSq = unit.distanceToSqr(target);
                long approachUntil = level.getGameTime() + 45;
                if (flankMode && distSq > EmbodiedTactics.PINCER_SNAP_DIST * EmbodiedTactics.PINCER_SNAP_DIST) {
                    int wingSign = EmbodiedTactics.wingSignFor(unit.getUUID());
                    var wp = EmbodiedTactics.computePincerWaypoint(unit.getX(), unit.getZ(), target.getX(), target.getZ(), wingSign, 9.0);
                    unit.setTacticalApproach(target.getUUID(), new Vec3(wp.x(), target.getY(), wp.z()), approachUntil);
                } else if (distSq > EmbodiedTactics.CRESCENT_SNAP_DIST * EmbodiedTactics.CRESCENT_SNAP_DIST) {
                    int lane = (issued % 5) - 2;
                    var wp = EmbodiedTactics.computeCrescentWaypoint(unit.getX(), unit.getZ(), target.getX(), target.getZ(), lane);
                    unit.setTacticalApproach(target.getUUID(), new Vec3(wp.x(), target.getY(), wp.z()), approachUntil);
                }
            }
            issued++;
        }
        // Also coordinate unowned wild Stalkers/Brutes/Hunters into bilateral wing pincers & center spearhead!
        if (!regroup) {
            int specialists = 0;
            long flankUntil = level.getGameTime() + 45;
            for (var mutant : level.getEntitiesOfClass(com.codex.blacklight.entity.BlacklightMutant.class,
                    leader.getBoundingBox().inflate(32), m -> availableSpecialist(m) && m.validTarget(target))) {
                mutant.setTarget(target);
                if (mutant.kind() == com.codex.blacklight.entity.BlacklightMutant.Kind.STALKER
                        && mutant.distanceToSqr(target) > EmbodiedTactics.PINCER_SNAP_DIST * EmbodiedTactics.PINCER_SNAP_DIST) {
                    int wingSign = EmbodiedTactics.wingSignFor(mutant.getUUID());
                    var wp = EmbodiedTactics.computePincerWaypoint(mutant.getX(), mutant.getZ(), target.getX(), target.getZ(), wingSign, 9.5);
                    if (level.hasChunkAt(net.minecraft.core.BlockPos.containing(wp.x(), target.getY(), wp.z()))) {
                        mutant.getNavigation().moveTo(wp.x(), target.getY(), wp.z(), 1.18);
                    }
                }
                if (++specialists >= 4) break;
            }
            for (var hunter : level.getEntitiesOfClass(com.codex.blacklight.entity.BlacklightHunter.class,
                    leader.getBoundingBox().inflate(32), h -> availableSpecialist(h) && !h.parasiteLocked()
                            && !h.isBeingConsumed() && h.isValidCombatTarget(target))) {
                hunter.setTarget(target);
                if (hunter.distanceToSqr(target) > EmbodiedTactics.PINCER_SNAP_DIST * EmbodiedTactics.PINCER_SNAP_DIST) {
                    int wingSign = EmbodiedTactics.wingSignFor(hunter.getUUID());
                    var wp = EmbodiedTactics.computePincerWaypoint(hunter.getX(), hunter.getZ(), target.getX(), target.getZ(), wingSign, 10.0);
                    hunter.setTacticalFlank(target.getUUID(), new Vec3(wp.x(), target.getY(), wp.z()), flankUntil);
                }
                if (++specialists >= 6) break;
            }
        }
        if (issued > 0) {
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.CRIMSON_SPORE,
                    leader.getX(), leader.getY() + 1.4, leader.getZ(), 8, 0.55, 0.45, 0.55, 0.02);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.PORTAL,
                    leader.getX(), leader.getY() + 1.5, leader.getZ(), 6, 0.45, 0.35, 0.45, 0.05);
        }
        if (op != null && leader.getUUID().equals(op.formation.leader) && regroup != op.formation.regrouping) {
            op.formation.regrouping = regroup;
            op.formation.remoteTicks = 0;
            campaign.setDirty();
        }
    }

    static void reconcile(ServerLevel level, MilitaryCampaignData data, MilitaryCampaignData.Operation op) {
        var formation = op.formation;
        if (formation.leader == null) return;
        var leader = level.getEntity(formation.leader);
        if (leader != null && (!(leader instanceof BlacklightInfectedHost host) || !independent(host)
                || op.target.distSqr(host.blockPosition()) > 96 * 96)) {
            formation.leader = null;
            formation.defenders.clear();
            formation.remoteTicks = 0;
            data.setDirty();
            return;
        }
        if (formation.defenders.removeIf(id -> level.getEntity(id) instanceof BlacklightCommonInfected member
                && (SwarmController.bound(member) || !member.isAlive() || op.target.distSqr(member.blockPosition()) > 96 * 96))) data.setDirty();
    }

    static boolean unobservedContact(ServerLevel level, MilitaryCampaignData.Operation op) {
        var formation = op.formation;
        if (formation.leader == null || formation.disengaged || level.getEntity(formation.leader) != null
                || formation.defenders.isEmpty() || !SwarmCampaignSystem.battleEnabled(level)
                || !SwarmCampaignSystem.offscreen(level, op)) return false;
        return formation.defenders.stream().noneMatch(id -> level.getEntity(id) != null);
    }

    private static final class FieldOrder extends Goal {
        private final BlacklightCommonInfected unit;
        private UUID commander;
        private long expires;
        private Vec3 rally;

        FieldOrder(BlacklightCommonInfected unit) {
            this.unit = unit;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }
        boolean live() {
            return commander != null && unit.level().getGameTime() < expires;
        }
        @Override public boolean canUse() {
            return rally != null && live() && available(unit) && unit.level() instanceof ServerLevel level
                    && level.getEntity(commander) instanceof BlacklightInfectedHost leader && independent(leader);
        }
        @Override public void tick() {
            if (unit.getTarget() instanceof MilitarySoldier) unit.setTarget(null);
            if (unit.distanceToSqr(rally) > 3 * 3 && unit.tickCount % 10 == 0
                    && unit.level().hasChunkAt(net.minecraft.core.BlockPos.containing(rally))) {
                unit.getNavigation().moveTo(rally.x, rally.y, rally.z, 1.15);
            }
        }
        @Override public void stop() { if (!SwarmController.bound(unit)) unit.getNavigation().stop(); }
    }
}
