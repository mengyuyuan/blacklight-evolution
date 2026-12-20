package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.combat.HullImpact;
import com.codex.blacklight.combat.WeaponMove;
import com.codex.blacklight.military.vehicle.VehicleDeformation.Dent;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class PlateImpactTest {
    static final Dent PANEL = new Dent("body",Vec3.ZERO,new Vec3(0,0,1),.6,.11);
    private static Dent press(HullImpact tool,long token) {
        return new PlateImpact(tool,token,1).press(PANEL);
    }

    @Test void oldSavesReadAsRoundDentsAndBadToolsCannotPoisonTheMesh() {
        var data = VehicleDeformation.write(List.of(PANEL));
        assertFalse(data.getCompound(0).contains("Tool"));
        assertEquals(List.of(PANEL),VehicleDeformation.read("tank",data));
        data.getCompound(0).putString("Tool","NEW_TOOL");
        assertEquals(List.of(PANEL),VehicleDeformation.read("tank",data));
        data.getCompound(0).putString("Tool","HAMMER");
        data.getCompound(0).putFloat("Impulse",Float.NaN);
        assertEquals(List.of(PANEL),VehicleDeformation.read("tank",data));
        var field=new PlateImpact.Field(PANEL,.9);
        for (int i=-10;i<11;i++) {
            Vec3 at=new Vec3(i*.053,0,.23);
            assertEquals(PANEL.depth()*VehicleDeformation.weight(PANEL,at),field.displacement(at.x,at.y,at.z),1e-9);
        }
    }

    @Test void saveRepairAndFurtherPressesPreserveOnlyCompatibleImprints() {
        var first=press(HullImpact.BLADE,33);
        var repeat=press(HullImpact.BLADE,39);
        var pair=VehicleDeformation.add(List.of(first),repeat);
        assertEquals(1,pair.size());
        assertTrue(pair.get(0).depth()>first.depth());
        assertEquals(repeat.imprint(),pair.get(0).imprint());
        var cross=VehicleDeformation.add(pair,press(HullImpact.BLADE,40));
        var stack=VehicleDeformation.add(cross,press(HullImpact.HAMMER,43));
        assertEquals(3,stack.size());
        assertEquals(stack,VehicleDeformation.read("tank",VehicleDeformation.write(stack)));
        var repair=VehicleDeformation.repair(stack,.5);
        for (int i=0;i<3;i++) {
            assertEquals(stack.get(i).imprint(),repair.get(i).imprint());
            assertEquals(stack.get(i).depth()*.5,repair.get(i).depth(),1e-9);
        }
        assertTrue(VehicleDeformation.repair(repair,1).isEmpty());
        for(int n=0;n<120;n++)stack=VehicleDeformation.add(stack,press(HullImpact.HAMMER,80+n));
        assertTrue(stack.get(2).depth()<=.6);
        assertTrue(VehicleDeformation.offset(stack,Vec3.ZERO).length()<=.600001);
    }

    @Test void plateRingsAndSettlesWithoutFollowingTheOppositeSide() {
        var hammer=press(HullImpact.HAMMER,3);
        var peak=new PlateImpact.Field(hammer,.9);
        var rest=new PlateImpact.Field(hammer,20);
        assertTrue(peak.surface(0,0)>rest.surface(0,0)*1.4);
        assertTrue(peak.surface(.76,0)<0);
        assertTrue(new PlateImpact.Field(hammer,3).surface(0,0)<rest.surface(0,0));
        assertEquals(hammer.depth(),rest.surface(0,0),1e-7);
        assertEquals(0,peak.displacement(0,0,2));
        assertEquals(0,peak.displacement(1,0,0));
        assertEquals(peak.displacement(0,0,0),peak.displacement(0,0,.09));
        var muscle=new PlateImpact.Field(press(HullImpact.MUSCLE,3),20);
        assertTrue(muscle.surface(.47,0)>muscle.surface(0,.47));
        var tendrils=new PlateImpact.Field(press(HullImpact.TENDRILS,3),20);
        assertTrue(tendrils.surface(0,0)<0);
        assertTrue(tendrils.surface(.3,0)>0 && tendrils.surface(-.3,0)>0);
    }

    @Test void parallelClawsHaveThreeDistinctChannelsAndLongWhipSkimsTheSurface() {
        for (HullImpact tool : List.of(HullImpact.CLAWS,HullImpact.BLADE,HullImpact.WHIP)) {
            var d=press(tool,11);
            var f=new PlateImpact.Field(d,7);
            int bands=0;
            boolean inside=false;
            for (int i=-100;i<=100;i++) {
                double u=d.radius()*i*.01;
                boolean cut=f.surface(-f.sine*u,f.cosine*u)>.03;
                if (!inside && cut) bands++;
                inside=cut;
            }
            assertEquals(tool==HullImpact.CLAWS?3:1,bands);
            assertTrue(f.surface(f.cosine*d.radius()*.63,f.sine*d.radius()*.63)>.02);
            assertEquals(-f.sine,new PlateImpact.Field(press(tool,12),7).sine,1e-9);
        }
        assertTrue(press(HullImpact.WHIP,1).radius()>press(HullImpact.BLADE,1).radius());
    }

    @Test void measuredTangentFollowsTheAttackAcrossVerticalAndHorizontalPanels() {
        for (Vec3 n : List.of(new Vec3(0,0,-1),new Vec3(0,1,0),new Vec3(1,0,0))) {
            var surface=new Dent("body",Vec3.ZERO,n.scale(-1),.6,.1);
            for (int sign : new int[]{-1,1}) {
                var travel=new Vec3(1,2,3).scale(sign);
                long id=PlateImpact.token(12345,919,travel,n);
                var f=new PlateImpact.Field(new PlateImpact(HullImpact.BLADE,id,1).press(surface),1);
                var direction=f.side.scale(f.cosine).add(f.up.scale(f.sine));
                assertEquals(12345,(int)(id>>>32));
                assertTrue(direction.dot(travel.subtract(n.scale(travel.dot(n))).normalize())>.9998);
            }
            assertEquals(0,PlateImpact.token(15,0,n,n)>>>24&255);
        }
    }

    @Test void impulseIsFiniteBoundedAndMonotone() {
        for (var tool:HullImpact.values()) {
            var low=new PlateImpact(tool,1,.3F).press(PANEL);
            var high=new PlateImpact(tool,1,2.5F).press(PANEL);
            assertTrue(high.depth()>low.depth() && high.radius()>low.radius());
            assertTrue(high.depth()<=.6 && high.radius()<=1.5);
            assertNull(new PlateImpact(tool,2,1).press(null));
            assertThrows(IllegalArgumentException.class,()->new PlateImpact(tool,1,Float.NaN));
        }
    }

    @Test void onlyDirectHammerComboReceivesThePlateCatch() {
        assertFalse(HullImpact.brace(null));
        assertTrue(HullImpact.brace(WeaponMove.HAMMER_JAB));
        assertTrue(HullImpact.brace(WeaponMove.HAMMER_HOOK_CHARGED));
        assertTrue(HullImpact.brace(WeaponMove.HAMMER_COMBO_C_CHARGED));
        assertTrue(HullImpact.brace(WeaponMove.HAMMER_COMBO_D));
        for (var move:List.of(WeaponMove.HAMMER_QUAKE,WeaponMove.HAMMER_RAM,WeaponMove.HAMMER_DROP,
                WeaponMove.HAMMER_COMBO_SPECIAL,WeaponMove.HAMMER_QUAKE_CHARGED,WeaponMove.BLADE_DIVE)) {
            assertFalse(HullImpact.brace(move));
        }
    }
}
