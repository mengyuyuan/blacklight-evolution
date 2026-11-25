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
        boolean withdraw = wounded * 2 >= squad.size();
        for (var member : squad) {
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
