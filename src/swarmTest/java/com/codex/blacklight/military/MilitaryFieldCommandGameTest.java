package com.codex.blacklight.military;

import com.codex.blacklight.entity.BlackwatchSquadSystem;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.registry.ModEntities;
import java.util.List;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class MilitaryFieldCommandGameTest {
    @GameTest(template = "blackwatch_arena", timeoutTicks = 60, batch = "swarm_military_command")
    public static void armyOfficerDirectsItsOwnSquad(GameTestHelper helper) {
        drill(helper, ModEntities.MILITARY_OFFICER.get(), ModEntities.MILITARY_SOLDIER.get());
    }

    @GameTest(template = "blackwatch_arena", timeoutTicks = 60, batch = "swarm_military_command")
    public static void blackwatchOfficerDirectsItsOwnSquad(GameTestHelper helper) {
        drill(helper, ModEntities.BLACKWATCH_OFFICER.get(), ModEntities.BLACKWATCH_SOLDIER.get());
    }

    private static void drill(GameTestHelper h, EntityType<? extends MilitarySoldier> officerType,
                              EntityType<? extends MilitarySoldier> trooperType) {
        for (int x = 2; x <= 17; x++) for (int z = 2; z <= 14; z++) for (int y = 1; y <= 5; y++)
            h.setBlock(x, y, z, y == 1 ? Blocks.STONE : Blocks.AIR);
        var officer = h.spawn(officerType, 11, 2, 8);
        var scout = h.spawn(trooperType, 12, 2, 8);
        var wing = h.spawn(trooperType, 13, 2, 8);
        var outsider = h.spawn(trooperType, 10, 2, 8);
        var decoy = h.spawn(ModEntities.COMMON_INFECTED.get(), 11, 2, 10);
        var attacker = h.spawn(ModEntities.COMMON_INFECTED.get(), 12, 2, 13);
        var org = MilitaryOrganizationSystem.organization(h.getLevel());
        var unit = UUID.randomUUID();
        var origin = officer.position();
        try {
            h.assertTrue(org.create(unit, officer.faction(), MilitaryUnitType.SECTION, "drill-" + unit, 8,
                    new MilitaryOrder.Point(origin.x, origin.y, origin.z)), "Squad created");
            for (var soldier : List.of(officer, scout, wing, outsider)) {
                soldier.setNoAi(false);
                soldier.setAutomaticUnitJoin(false);
                if (soldier == outsider) continue;
                org.removeMember(soldier.getUUID());
                h.assertTrue(org.assign(unit, soldier.getUUID(), soldier.rank()), "Member assigned");
                soldier.setUnitId(unit);
            }
            h.assertTrue(org.appoint(unit, officer.getUUID()), "Officer appointed");
            officer.tickCount = Math.floorMod(-officer.getId(), 20);
            officer.setTarget(decoy);
            scout.setTarget(attacker);
            attacker.setTarget(scout);
            BlackwatchSquadSystem.tick(officer);
            h.assertTrue(officer.getTarget() == attacker && wing.getTarget() == attacker && outsider.getTarget() == null,
                    "Officer prioritizes a scout's observed attacker and commands only the roster");
            h.assertTrue(!MilitaryFieldCommand.withdraw(wing, attacker), "A healthy squad keeps fighting");

            officer.setHealth(officer.getMaxHealth() * .3F);
            wing.setHealth(wing.getMaxHealth() * .3F);
            BlackwatchSquadSystem.tick(officer);
            h.assertTrue(MilitaryTactics.tick(wing, attacker), "Wounded formation breaks firing to fall back");
            var plan = MilitaryFormationSystem.lastPlan(wing).orElseThrow();
            h.assertTrue(plan.requested().distanceToSqr(attacker.position()) > wing.distanceToSqr(attacker),
                    "The squad's actual navigation request increases its distance from the attacker");
            org.order(unit, new MilitaryOrder(MilitaryOrder.Mode.GUARD, null));
            h.assertTrue(!MilitaryFieldCommand.withdraw(wing, attacker), "An explicit order supersedes a pending withdrawal");
            wing.setTarget(null);
            MilitaryFieldCommand.tick(officer);
            h.assertTrue(wing.getTarget() == null, "The officer leaves explicitly ordered troops alone");
            h.succeed();
        } finally {
            for (var soldier : List.of(officer, scout, wing, outsider)) {
                org.removeMember(soldier.getUUID());
                soldier.discard();
            }
            org.removeUnit(unit);
            decoy.discard();
            attacker.discard();
        }
    }
}
