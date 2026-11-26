package com.codex.blacklight.military;

import com.codex.blacklight.entity.BlackwatchSquadSystem;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/** Short-lived battlefield decisions by the acting commander of a loaded tactical squad. */
public final class MilitaryFieldCommand {
    private record Withdrawal(UUID unit, UUID officer, UUID threat, long until, Vec3 rally) {}
    private static final Map<MilitarySoldier, Withdrawal> WITHDRAWALS = new WeakHashMap<>();
    private static final Map<UUID, com.codex.blacklight.city.TacticalUtilityEvaluator.HumanPosture> POSTURES = new WeakHashMap<>();
    private static final int CONTACT_RANGE = 28;

    private MilitaryFieldCommand() {}

    public static void tick(MilitarySoldier officer) {
        if (officer.commandRole() == MilitaryRole.TROOPER || officer.unitId() == null
                || Math.floorMod(officer.tickCount + officer.getId(), 20) != 0
                || !(officer.level() instanceof ServerLevel level)) return;
        var org = MilitaryOrganizationSystem.organization(level);
        if (org.effectiveOrder(officer.unitId()).isPresent()
                || !MilitaryOrganizationSystem.commander(level, officer.unitId()).filter(officer.getUUID()::equals).isPresent()) return;
        var unit = org.unit(officer.unitId()).orElseThrow();
        var squad = new ArrayList<MilitarySoldier>();
        LivingEntity threat = null;
        int wounded = 0;
        for (var id : unit.members().keySet()) {
            if (!(level.getEntity(id) instanceof MilitarySoldier member) || !member.tacticsAvailable()
                    || member.faction() != officer.faction() || officer.distanceToSqr(member) > CONTACT_RANGE * CONTACT_RANGE) continue;
            squad.add(member);
            if (member.getHealth() < member.getMaxHealth() * .4F) wounded++;
            threat = preferContact(officer, member, member.getTarget(), threat, unit);
            if (member.tickCount - member.getLastHurtByMobTimestamp() < 60)
                threat = preferContact(officer, member, member.getLastHurtByMob(), threat, unit);
        }
        if (squad.size() < 2 || threat == null) return;
        int downed = 0, lowAmmoCount = 0;
        for (var m : squad) {
            if (CasualtyRescueSystem.isDowned(m)) downed++;
            if (m.reserveAmmo() <= 0 && m.magazineAmmo() <= 4) lowAmmoCount++;
        }
        double ammoRatio = 1.0 - (lowAmmoCount / (double) squad.size());
        double casRatio = Math.min(1.0, (wounded + downed) / (double) squad.size());
        boolean highValue = threat instanceof net.minecraft.world.entity.player.Player
                || threat instanceof com.codex.blacklight.entity.BlacklightHunter
                || threat instanceof com.codex.blacklight.entity.BlacklightInfectedHost h && h.isEvolved()
                || threat.getMaxHealth() >= 50.0F;
        boolean blackwatch = officer.faction() == MilitaryFaction.BLACKWATCH;
        var prev = POSTURES.get(unit.id());
        var decision = com.codex.blacklight.city.TacticalUtilityEvaluator.evaluateHuman(
                new com.codex.blacklight.city.TacticalUtilityEvaluator.HumanInput(
                        officer.cover().arrived() ? 0.8 : 0.35,
                        ammoRatio,
                        casRatio,
                        wounded * 2 >= squad.size(),
                        false,
                        squad.size() >= 3,
                        blackwatch,
                        highValue,
                        blackwatch || ReconFireNet.activeCount(level) > 0,
                        officer.distanceToSqr(threat) < 8 * 8,
                        downed > 0,
                        Math.max(0, squad.size() - downed),
                        wounded * 2 >= squad.size() && casRatio >= 0.5,
                        false,
                        prev),
                blackwatch);
        POSTURES.put(unit.id(), decision.posture());

        boolean withdraw = decision.posture() == com.codex.blacklight.city.TacticalUtilityEvaluator.HumanPosture.TACTICAL_FALLBACK
                || wounded * 2 >= squad.size();
        if (decision.posture() == com.codex.blacklight.city.TacticalUtilityEvaluator.HumanPosture.CALL_RECON_FIRE || highValue) {
            ReconFireNet.publish(level, threat, blackwatch, officer.getUUID(), highValue ? 85 : 65);
        }

        boolean suppressAndFlank = !withdraw
                && decision.posture() == com.codex.blacklight.city.TacticalUtilityEvaluator.HumanPosture.SUPPRESS_FLANK
                && squad.size() >= 3;
        Vec3 toThreat = threat.position().subtract(officer.position()).multiply(1, 0, 1);
        Vec3 flankSide = toThreat.lengthSqr() > 0.04 ? new Vec3(-toThreat.z, 0, toThreat.x).normalize() : new Vec3(1, 0, 0);

        for (int idx = 0; idx < squad.size(); idx++) {
            var member = squad.get(idx);
            if (CasualtyRescueSystem.isDowned(member)) continue;
            if (!member.validTarget(threat) || !BlackwatchSquadSystem.withinTerritory(member, threat.position())) continue;
            member.setTarget(threat);
            if (withdraw) {
                Vec3 away = member.position().subtract(threat.position()).multiply(1, 0, 1).normalize();
                Vec3 rally = member.position().add(away.scale(8));
                if (away.lengthSqr() > 0 && BlackwatchSquadSystem.withinTerritory(member, rally)) {
                    WITHDRAWALS.put(member, new Withdrawal(unit.id(), officer.getUUID(), threat.getUUID(),
                            level.getGameTime() + 25, rally));
                    continue;
                }
            } else if (suppressAndFlank && idx >= squad.size() / 2 && member.distanceToSqr(threat) > 10 * 10) {
                // Second half of the squad maneuvers laterally onto a flank while the first half suppresses.
                double sign = (idx & 1) == 0 ? 1.0 : -1.0;
                Vec3 flankGoal = member.position().add(flankSide.scale(sign * 7.0));
                if (BlackwatchSquadSystem.withinTerritory(member, flankGoal)) {
                    MilitaryFormationSystem.navigate(member, flankGoal, 1.12);
                }
            }
            WITHDRAWALS.remove(member);
        }
    }

    private static LivingEntity preferContact(MilitarySoldier officer, MilitarySoldier observer,
                                              LivingEntity candidate, LivingEntity previous, MilitaryOrganization.UnitView unit) {
        if (candidate == previous || !observer.validTarget(candidate) || !officer.validTarget(candidate)
                || !BlacklightInfectionSystem.isInfected(candidate) || observer.distanceToSqr(candidate) > CONTACT_RANGE * CONTACT_RANGE
                || !observer.hasLineOfSight(candidate) || !BlackwatchSquadSystem.withinTerritory(officer, candidate.position())) return previous;
        if (previous == null) return candidate;
        boolean attacking = attacksUnit(candidate, unit), oldAttacking = attacksUnit(previous, unit);
        if (attacking != oldAttacking) return attacking ? candidate : previous;
        int distance = Double.compare(officer.distanceToSqr(candidate), officer.distanceToSqr(previous));
        return distance < 0 || distance == 0 && candidate.getUUID().compareTo(previous.getUUID()) < 0 ? candidate : previous;
    }

    private static boolean attacksUnit(LivingEntity enemy, MilitaryOrganization.UnitView unit) {
        return enemy instanceof Mob mob && mob.getTarget() != null && unit.members().containsKey(mob.getTarget().getUUID());
    }

    static boolean withdraw(MilitarySoldier soldier, LivingEntity target) {
        var order = WITHDRAWALS.get(soldier);
        if (order == null || !(soldier.level() instanceof ServerLevel level)) return false;
        if (order.until() <= level.getGameTime() || !order.threat().equals(target.getUUID())
                || !order.unit().equals(soldier.unitId()) || MilitaryOrganizationSystem.organization(level).effectiveOrder(order.unit()).isPresent()
                || !(level.getEntity(order.officer()) instanceof MilitarySoldier commander) || !commander.tacticsAvailable()
                || !order.unit().equals(commander.unitId())) {
            WITHDRAWALS.remove(soldier);
            soldier.getNavigation().stop();
            return false;
        }
        soldier.cancelRadio();
        BlackwatchSquadSystem.release(soldier);
        if (soldier.distanceToSqr(order.rally()) > 2) MilitaryFormationSystem.navigate(soldier, order.rally(), 1.15);
        else soldier.getNavigation().stop();
        return true;
    }
}
