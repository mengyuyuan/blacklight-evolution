package com.codex.blacklight.military;

import static org.junit.jupiter.api.Assertions.*;

import com.codex.blacklight.entity.BlacklightHive;
import com.codex.blacklight.military.vehicle.FieldEquipment;
import com.codex.blacklight.military.vehicle.VehicleThreatBridge;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class R12MilitaryRebalanceTest {

    @Test
    void armyMarinesBlackwatchAndOfficerProfilesScaleRealisticallyWithoutBreakingFireControl() {
        var army = MilitaryCombatProfile.of(MilitaryFaction.MILITARY, false);
        var armyHeavy = MilitaryCombatProfile.of(MilitaryFaction.MILITARY, true);
        var marine = MilitaryCombatProfile.effective(MilitaryFaction.MILITARY, false, true, MilitaryRank.PRIVATE);
        var bw = MilitaryCombatProfile.of(MilitaryFaction.BLACKWATCH, false);
        var bwHeavy = MilitaryCombatProfile.of(MilitaryFaction.BLACKWATCH, true);
        var captain = MilitaryCombatProfile.effective(MilitaryFaction.MILITARY, false, false, MilitaryRank.CAPTAIN);

        assertTrue(army.damage() >= 3.5F, "Regular Army rifle damage must no longer be a 1.4F pea-shooter");
        assertEquals(24.0, army.health(), 1e-6);
        assertEquals(56.0, armyHeavy.health(), 1e-6);
        assertTrue(marine.health() > army.health() && marine.damage() > army.damage() && marine.aimTicks() < army.aimTicks(),
                "Marines should outperform regular Army infantry");
        assertTrue(bw.health() > marine.health() && bw.armour() > marine.armour() && bw.damage() > marine.damage(),
                "Blackwatch elite troopers should exceed Marines");
        assertEquals(76.0, bwHeavy.health(), 1e-6);
        assertTrue(captain.health() > army.health() && captain.armour() > army.armour(),
                "Officer ranks should scale survivability cleanly");
        // MilitaryFireControlTest timing invariants remain strictly preserved
        assertEquals(12, bw.aimTicks());
        assertEquals(64, bw.cycleTicks());
        assertEquals(16, army.aimTicks());
        assertEquals(72, army.cycleTicks());
    }

    @Test
    void curvedArcArtilleryTrajectoryAndSplashAreMathematicallySound() {
        Vec3 start = new Vec3(0.0, 65.0, 0.0);
        Vec3 end = new Vec3(120.0, 65.0, 0.0);
        double apexY = 105.0;

        Vec3 p0 = ArtilleryFireSupport.parabolicPoint(start, end, apexY, 0.0);
        Vec3 pMid = ArtilleryFireSupport.parabolicPoint(start, end, apexY, 0.5);
        Vec3 p1 = ArtilleryFireSupport.parabolicPoint(start, end, apexY, 1.0);
        assertEquals(start.x, p0.x, 1e-6);
        assertEquals(start.y, p0.y, 1e-6);
        assertEquals(60.0, pMid.x, 1e-6);
        assertEquals(apexY, pMid.y, 1e-6);
        assertEquals(end.x, p1.x, 1e-6);
        assertEquals(end.y, p1.y, 1e-6);

        assertTrue(ArtilleryFireSupport.flightTicks(40.0) >= 22);
        assertTrue(ArtilleryFireSupport.flightTicks(145.0) <= 46);
        assertEquals(44.0F, ArtilleryFireSupport.splashDamage(44.0F, 0.0, 6.5), 1e-4F);
        assertTrue(ArtilleryFireSupport.splashDamage(44.0F, 6.4, 6.5) >= 15.0F);
        assertEquals(0.0F, ArtilleryFireSupport.splashDamage(44.0F, 7.0, 6.5), 1e-4F);
    }

    @Test
    void vehicleEngagementRangesAndHiveHeavyOrdnancePenetrationHold() {
        assertEquals(64.0, VehicleThreatBridge.engagementRange(FieldEquipment.NONE), 1e-6);
        assertEquals(80.0, VehicleThreatBridge.engagementRange(FieldEquipment.AIR_DEFENCE), 1e-6);
        assertEquals(145.0, VehicleThreatBridge.engagementRange(FieldEquipment.HOWITZER), 1e-6);
        assertFalse(ArtilleryFireSupport.isHeavyMilitaryOrdnance(null, 40.0F));
        assertFalse(ArtilleryFireSupport.isHeavyMilitaryOrdnance(null, Float.NaN));
        assertEquals(0.0F, ArtilleryFireSupport.heavyOrdnanceDamage(Float.NaN), 1e-5F);
        assertEquals(0.0F, ArtilleryFireSupport.splashDamage(Float.NaN, 1.0, 6.0), 1e-5F);
        assertEquals(22.0F, ArtilleryFireSupport.heavyOrdnanceDamage(44.0F), 1e-4F);
        assertEquals(8.0F, ArtilleryFireSupport.heavyOrdnanceDamage(14.0F), 1e-4F);
    }
}
