package com.codex.blacklight.city;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class EngineerAndWarshipMilestone4Test {
    @Test
    void roadAlignedBarricadeAdaptsToXAndZAxesAndPreservesCenterGate() {
        BlockPos origin = new BlockPos(500, 64, 500);
        var zStreet = DynamicBarricadePlanner.planForRoad(origin, Direction.Axis.Z);
        var xAvenue = DynamicBarricadePlanner.planForRoad(origin, Direction.Axis.X);
        assertEquals(10, zStreet.size());
        assertEquals(10, xAvenue.size());
        // Z-street barricades span X at z-4, leaving (500,64,496) & (501,64,496) open.
        assertTrue(zStreet.stream().noneMatch(s -> s.pos().equals(origin.offset(0, 0, -4))));
        assertTrue(zStreet.stream().anyMatch(s -> s.pos().equals(origin.offset(-2, 0, -4))));
        // X-avenue barricades span Z at x-4, leaving (496,64,500) open.
        assertTrue(xAvenue.stream().noneMatch(s -> s.pos().equals(origin.offset(-4, 0, 0))));
        assertTrue(xAvenue.stream().anyMatch(s -> s.pos().equals(origin.offset(-4, 0, -2))));

        var staked = DynamicBarricadePlanner.planStakeLine(origin, origin.east(10));
        assertTrue(staked.size() >= 8 && staked.size() <= 11);
        assertTrue(staked.stream().noneMatch(s -> s.pos().equals(origin.east(5))), "staked line preserves center lane");
    }

    @Test
    void militaryBaseComprehensiveHealthTracksDegradationWithoutBreakingCoreContract() {
        var health = new MilitaryBaseHealth(false);
        assertFalse(health.observe(0, true, true));
        assertTrue(health.operational());
        health.observeInfrastructure(6, 6, 4, 4, 16, 16);
        assertEquals(100, health.integrityPercent());
        assertFalse(health.combatDegraded());

        health.observeInfrastructure(6, 6, 0, 4, 16, 16);
        assertEquals(75, health.integrityPercent());
        assertTrue(health.combatDegraded(), "lost ammunition stores degrades base readiness");

        assertFalse(health.observe(100, true, false));
        assertTrue(health.observe(300, true, false));
        assertTrue(health.inactive());
        assertEquals(0, health.integrityPercent());
    }

    @Test
    void warshipMultiDeckInteriorsAndFourSouthAirfieldPadsPreserveWalkways() {
        // CVN-78 Deck 2 & Deck 3 compartments exist cleanly inside hull without touching HarborWalkGameTest (z=120..155 on Deck 1)
        assertTrue(HarborInteriors.inLowerDeck(HarborLayout.WEST + 43, 72, HarborLayout.NORTH + 150), "CVN-78 hangar deck interior");
        assertTrue(HarborInteriors.inLowerDeck(HarborLayout.WEST + 43, 65, HarborLayout.NORTH + 160), "CVN-78 engineering deck interior");
        assertFalse(HarborInteriors.inLowerDeck(HarborLayout.WEST + 43, 79, HarborLayout.NORTH + 140), "Deck 1 accommodation walkway untouched");
        assertEquals(ShipDamageControl.Compartment.MAGAZINE, ShipDamageControl.Compartment.forSection(0));
        assertEquals(ShipDamageControl.Compartment.ENGINEERING, ShipDamageControl.Compartment.forSection(3));
        // South Airfield 4th stand pad(false, 3) lands inside airport depth [0..195]
        BlockPos pad3 = HarborLayout.pad(false, 3);
        assertEquals(HarborLayout.AIRPORT.getX() + 12, pad3.getX());
        assertEquals(HarborLayout.AIRPORT.getZ() + 163, pad3.getZ());
    }
}
