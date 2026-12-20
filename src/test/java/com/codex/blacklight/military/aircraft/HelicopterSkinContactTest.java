package com.codex.blacklight.military.aircraft;

import com.codex.blacklight.combat.HydraContact;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HelicopterSkinContactTest {
    private static HydraContact.Box panel(double x) {
        return HydraContact.oriented(new Vec3(x,0,0), new Vec3(.5,1,1),
                new Vec3(1,0,0), new Vec3(0,1,0), new Vec3(0,0,1));
    }

    @Test void gapsStayOpenAndFirstContactIsOnSkin() {
        var panels = List.of(panel(2), panel(-2));
        var half = new Vec3(.125,.125,.125);
        assertNull(HelicopterSkinContact.firstContact(panels, new Vec3(0,0,-6), new Vec3(0,0,6), half));
        var hit = HelicopterSkinContact.firstContact(panels, new Vec3(-6,0,0), new Vec3(6,0,0), half);
        assertNotNull(hit);
        assertEquals(-2.625,hit.center().x,1e-6);
        assertEquals(-2.5,hit.point().x,1e-6);
        assertEquals((6-2.625)/12,hit.fraction(),1e-6);
        assertTrue(hit.normal().x < 0);
    }

    @Test void highSpeedDiagonalClipsThinRotatedPanelAndDoesNotReachThroughWall() {
        var forward = new Vec3(1,0,1).normalize();
        var right = new Vec3(1,0,-1).normalize();
        var panel = HydraContact.oriented(Vec3.ZERO, new Vec3(1,1,.025), right, new Vec3(0,1,0), forward);
        var half = new Vec3(.08,.08,.08);
        var from = forward.scale(-18);
        var hit = HelicopterSkinContact.firstContact(List.of(panel),from,forward.scale(18),half);
        assertNotNull(hit);
        assertEquals(-.025, hit.point().dot(forward), 1e-5);
        assertTrue(hit.fraction() > .45 && hit.fraction() < .5);
        assertNull(HelicopterSkinContact.firstContact(List.of(panel),from,forward.scale(-1),half));
    }
}
