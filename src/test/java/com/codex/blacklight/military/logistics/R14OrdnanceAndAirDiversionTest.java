package com.codex.blacklight.military.logistics;

import static org.junit.jupiter.api.Assertions.*;

import com.codex.blacklight.city.EngineerBlueprintCatalog;
import com.codex.blacklight.city.MilitaryConstructionSystem;
import com.codex.blacklight.military.aircraft.AirDiversionPolicy;
import com.codex.blacklight.military.aircraft.AirDiversionPolicy.Action;
import com.codex.blacklight.military.aircraft.AirDiversionPolicy.AirbaseCandidate;
import com.codex.blacklight.military.aircraft.AirDiversionPolicy.AirframeClass;
import com.codex.blacklight.military.aircraft.AirDiversionPolicy.BaseType;
import com.codex.blacklight.military.aircraft.WingOrdnanceLoadout;
import java.util.List;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

class R14OrdnanceAndAirDiversionTest {

    @Test
    void ordnanceCatalogCoversAllBranchesAndResolvesAliases() {
        assertEquals(16, OrdnanceType.values().length);
        assertEquals(OrdnanceType.INFANTRY_AMMO, OrdnanceType.byId("rifle_round"));
        assertEquals(OrdnanceType.INFANTRY_AMMO, OrdnanceType.byId("blacklight:infantry_ammo_crate"));
        assertEquals(OrdnanceType.JDAM_BOMB, OrdnanceType.byId("jdam_bomb"));
        assertEquals(OrdnanceType.ARTILLERY_HE, OrdnanceType.byId("artillery_he_shell"));
        assertEquals(OrdnanceType.NAVAL_127MM, OrdnanceType.byId("naval_127mm_shell"));
        assertNull(OrdnanceType.byId("military_fuel_can"));
        for (OrdnanceType t : OrdnanceType.values()) {
            assertTrue(t.cookoffWeight() > 0.0F, t + " must have positive cook-off energy weight");
            assertTrue(t.defaultDepotCap() > 0, t + " must have positive depot capacity");
            assertEquals(t, OrdnanceType.byId(t.itemId()));
        }
    }

    @Test
    void primaryStockRatioBottlenecksInfantryAmmoAndIgnoresUnspendableBallast() {
        var depot = new TheaterOrdnanceLedger.LogisticsNode(
                TheaterOrdnanceLedger.NODE_STADIUM_HQ,
                TheaterOrdnanceLedger.NodeKind.ARMY_DEPOT,
                com.codex.blacklight.military.MilitaryFaction.MILITARY,
                new BlockPos(680, 64, 560));
        // Unspendable naval/air ordnance on an ARMY_DEPOT must NOT inflate readiness!
        depot.add(OrdnanceType.NAVAL_127MM, 120);
        depot.add(OrdnanceType.JDAM_BOMB, 30);
        assertEquals(0.0, depot.primaryStockRatio(), 1e-6);
        assertTrue(depot.isConservingAmmo());

        // Heavy tank/artillery stock without infantry ammo is still bottlenecked by infantry deficit!
        depot.add(OrdnanceType.ARTILLERY_HE, 120);
        depot.add(OrdnanceType.TANK_HE, 120);
        assertEquals(0.0, depot.primaryStockRatio(), 1e-6);
        assertTrue(depot.isConservingAmmo());

        // Adding sufficient infantry ammo lifts readiness out of CONSERVE_AMMO
        depot.add(OrdnanceType.INFANTRY_AMMO, 600);
        assertTrue(depot.primaryStockRatio() >= 0.90);
        assertFalse(depot.isConservingAmmo());

        // Naval escort tracks only NAVAL_127MM
        var ddg = new TheaterOrdnanceLedger.LogisticsNode(
                TheaterOrdnanceLedger.NODE_DDG79_DESTROYER,
                TheaterOrdnanceLedger.NodeKind.NAVAL_ESCORT,
                com.codex.blacklight.military.MilitaryFaction.MILITARY,
                new BlockPos(540, 64, 1560));
        ddg.add(OrdnanceType.INFANTRY_AMMO, 1200);
        assertEquals(0.0, ddg.primaryStockRatio(), 1e-6);
        ddg.add(OrdnanceType.NAVAL_127MM, 10);
        assertTrue(ddg.isConservingAmmo());
        ddg.add(OrdnanceType.NAVAL_127MM, 50);
        assertFalse(ddg.isConservingAmmo());
    }

    @Test
    void fixedWingLoadoutTracksRealPylonsWinchesterAndRearmDeficits() {
        WingOrdnanceLoadout f35 = WingOrdnanceLoadout.standardFull(true);
        assertTrue(f35.readyForSortie());
        assertFalse(f35.isWinchester());
        assertTrue(f35.consumeJdam());
        assertTrue(f35.consumeJdam());
        assertFalse(f35.consumeJdam());
        assertTrue(f35.consumeAam());
        assertTrue(f35.consumeAam());
        assertFalse(f35.consumeAam());
        for (int i = 0; i < 6; i++) assertTrue(f35.consumeFighterCannonBurst());
        assertFalse(f35.consumeFighterCannonBurst());
        assertTrue(f35.isWinchester());
        assertFalse(f35.readyForSortie());

        var defs = f35.deficits();
        assertEquals(WingOrdnanceLoadout.F35_MAX_JDAM, defs.get(OrdnanceType.JDAM_BOMB));
        assertEquals(WingOrdnanceLoadout.F35_MAX_AAM, defs.get(OrdnanceType.AAM_MISSILE));
        assertEquals(WingOrdnanceLoadout.F35_MAX_CANNON, defs.get(OrdnanceType.HELI_30MM));

        // Partial real rearm honors capacity limits
        assertEquals(2, f35.addOrdnance(OrdnanceType.JDAM_BOMB, 10));
        assertTrue(f35.readyForSortie());
        assertEquals(0, f35.addOrdnance(OrdnanceType.GAU8_30MM, 5)); // fighter rejects A-10 GAU-8 belts

        WingOrdnanceLoadout a10 = WingOrdnanceLoadout.standardFull(false);
        assertEquals(WingOrdnanceLoadout.A10_MAX_GAU8_BURSTS, a10.gau8Bursts());
        assertEquals(WingOrdnanceLoadout.A10_MAX_AGM, a10.agmMissiles());
        assertEquals(4, a10.consumeRocketSalvo(4));
        assertEquals(WingOrdnanceLoadout.A10_MAX_ROCKETS - 4, a10.rockets70mm());
        int[] packed = a10.toIntArray();
        WingOrdnanceLoadout restored = new WingOrdnanceLoadout(false);
        restored.fromIntArray(packed);
        assertEquals(a10.summary(), restored.summary());
    }

    @Test
    void airDiversionPolicyNeverLoopsWhenCarrierSinksOrAllAirfieldsFall() {
        // 1) Home operational -> return home
        var dHome = AirDiversionPolicy.evaluate(AirframeClass.FIXED_WING_CARRIER, true, true, true, List.of());
        assertEquals(Action.RETURN_HOME, dHome.action());

        // 2) Carrier sunk -> carrier fighter diverts to operational main airport with ordnance stock
        AirbaseCandidate sunkCarrier = new AirbaseCandidate("cvn78", BaseType.CARRIER_DECK, false, true, true, 100, 400, 84, 1500);
        AirbaseCandidate emptyRelief = new AirbaseCandidate("relief1", BaseType.RELIEF_AIRFIELD, true, true, false, 200, 650, 64, 1465);
        AirbaseCandidate stockedAirport = new AirbaseCandidate("airport", BaseType.MAIN_AIRPORT, true, true, true, 900, 900, 64, 900);
        AirbaseCandidate forwardHelipad = new AirbaseCandidate("helipad", BaseType.FORWARD_HELIPAD, true, true, true, 50, 500, 64, 500);
        var dCarrierDivert = AirDiversionPolicy.evaluate(AirframeClass.FIXED_WING_CARRIER, false, false, false,
                List.of(sunkCarrier, emptyRelief, stockedAirport, forwardHelipad));
        assertEquals(Action.DIVERT_AIRBASE, dCarrierDivert.action());
        assertEquals("airport", dCarrierDivert.targetBase().baseId()); // Fixed wing must NOT try to land on small helipad!

        // 3) Land fixed-wing must NEVER divert to carrier deck
        AirbaseCandidate opCarrier = new AirbaseCandidate("cvn78", BaseType.CARRIER_DECK, true, true, true, 50, 400, 84, 1500);
        var dLandNoCarrier = AirDiversionPolicy.evaluate(AirframeClass.FIXED_WING_LAND, false, false, false,
                List.of(opCarrier));
        assertEquals(Action.EXFIL_OFFMAP, dLandNoCarrier.action());

        // 4) Helicopter prefers close stocked forward helipad
        var dHeli = AirDiversionPolicy.evaluate(AirframeClass.HELICOPTER, false, true, true,
                List.of(stockedAirport, forwardHelipad));
        assertEquals(Action.DIVERT_AIRBASE, dHeli.action());
        assertEquals("helipad", dHeli.targetBase().baseId());

        // 5) Only emergency strip remains -> EMERGENCY_LAND
        AirbaseCandidate emerg = new AirbaseCandidate("stadium", BaseType.EMERGENCY_STRIP, true, true, false, 400, 1000, 64, 1000);
        var dEmerg = AirDiversionPolicy.evaluate(AirframeClass.HELICOPTER, false, true, true, List.of(sunkCarrier, emerg));
        assertEquals(Action.EMERGENCY_LAND, dEmerg.action());
        assertEquals("stadium", dEmerg.targetBase().baseId());

        // 6) ALL bases lost + still armed + high-value target present -> LAST_STAND_STRIKE
        var dLastStand = AirDiversionPolicy.evaluate(AirframeClass.FIXED_WING_CARRIER, false, true, true, List.of(sunkCarrier));
        assertEquals(Action.LAST_STAND_STRIKE, dLastStand.action());

        // 7) ALL bases lost + Winchester (no ammo) -> EXFIL_OFFMAP cleanly
        var dExfil = AirDiversionPolicy.evaluate(AirframeClass.FIXED_WING_CARRIER, false, false, true, List.of(sunkCarrier));
        assertEquals(Action.EXFIL_OFFMAP, dExfil.action());
    }

    @Test
    void helipadEngineerBlueprintSatisfiesStructuralAndGuardInvariants() {
        var kind = EngineerBlueprintCatalog.BlueprintKind.HELIPAD;
        assertEquals(kind, EngineerBlueprintCatalog.BlueprintKind.fromCommand("helipad"));
        var steps = EngineerBlueprintCatalog.steps(kind);
        assertTrue(steps.size() >= 150);
        var guards = MilitaryConstructionSystem.guardSpawnOffsets(kind);
        assertEquals(2, guards.size());
        for (BlockPos g : guards) {
            assertTrue(steps.stream().anyMatch(s -> s.offset().equals(g.below())),
                    "Helipad guard spawn " + g + " must stand on solid layer-0 pad");
            assertFalse(steps.stream().anyMatch(s -> s.offset().equals(g) || s.offset().equals(g.above())),
                    "Helipad guard spawn " + g + " must have 2-block headroom");
        }
    }
}
