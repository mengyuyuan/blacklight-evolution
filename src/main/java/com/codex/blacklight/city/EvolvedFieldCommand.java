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
    private EvolvedFieldCommand() {}

    private static boolean independent(BlacklightInfectedHost leader) {
        return leader.isEvolved() && !leader.isMetamorphosing() && SwarmUnits.isEligible(leader)
                && !SwarmController.bound(leader) && !leader.isPassenger()
                && !com.codex.blacklight.combat.ImpactControl.stunned(leader)
                && com.codex.blacklight.power.BiomassSystem.claimant(leader) == null
                && !leader.getData(com.codex.blacklight.registry.ModAttachments.CONSUME_VISUAL).active();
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
        boolean downedNearby = com.codex.blacklight.military.CasualtyRescueSystem.hasDownedHumanNear(level, leader.blockPosition(), 36.0);
        boolean radioOrHeavy = enemy.stream().anyMatch(com.codex.blacklight.swarm.SwarmAlphaSynergy::isAntiInterruptThreat);
        boolean supplyTruckNear = !level.getEntitiesOfClass(com.codex.blacklight.entity.MilitaryVehicle.class,
                leader.getBoundingBox().inflate(36.0), v -> "truck".equals(v.chassisId()) && v.health() > 0).isEmpty();
        var decision = TacticalUtilityEvaluator.evaluateInfected(new TacticalUtilityEvaluator.InfectedInput(
                leader.getHealth() / Math.max(1.0F, leader.getMaxHealth()),
                units.size(),
                enemy.size(),
                downedNearby,
                radioOrHeavy,
                supplyTruckNear,
                false,
                !level.getEntitiesOfClass(com.codex.blacklight.entity.BlacklightHunter.class,
                        leader.getBoundingBox().inflate(24.0), h -> h.isAlive()).isEmpty(),
                null));

        // Priority targeting guided by Utility AI posture: ambush downed rescuers or cut radio/heavy troopers first!
        enemy.sort(Comparator
                .comparing((MilitarySoldier s) -> !(decision.posture() == TacticalUtilityEvaluator.InfectedPosture.AMBUSH_RESCUE
                        && com.codex.blacklight.military.CasualtyRescueSystem.isDowned(s)))
                .thenComparing((MilitarySoldier s) -> !(decision.posture() == TacticalUtilityEvaluator.InfectedPosture.FLANK_LOGISTICS
                        && com.codex.blacklight.swarm.SwarmAlphaSynergy.isAntiInterruptThreat(s)))
                .thenComparing((MilitarySoldier s) -> s.getTarget() == null || !allies.contains(s.getTarget().getUUID()))
                .thenComparingDouble(leader::distanceToSqr).thenComparing(MilitarySoldier::getUUID));
        var target = enemy.getFirst();
        var campaign = MilitaryCampaignData.get(level);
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
            } else unit.setTarget(target);
            issued++;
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
