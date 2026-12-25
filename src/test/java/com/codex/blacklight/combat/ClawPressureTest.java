package com.codex.blacklight.combat;

import net.minecraft.world.phys.Vec3;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClawPressureTest {
    @Test void onlyTheLethalContactedDigitAndRegionCanUsePressure() {
        String digit="Index long blade / tip_R";
        var spine=new WeaponCutContact.Contact(2,digit+" [blunt]",Vec3.ZERO,new Vec3(1,0,0),new Vec3(0,1,0));
        var back=new WeaponCutContact.Report(WeaponCutContact.Kind.NONE,List.of(spine));
        assertEquals(0,back.severMask());
        assertTrue(WeaponCutContact.pressedBy(back,digit+" [edge 1]",2,new Vec3(.05,0,0)));
        assertFalse(WeaponCutContact.pressedBy(back,digit,4,Vec3.ZERO));
        assertFalse(WeaponCutContact.pressedBy(back,digit,2,new Vec3(0,.22,0)));
        assertFalse(WeaponCutContact.pressedBy(back,digit.replace("_R","_L"),2,Vec3.ZERO));
        assertFalse(WeaponCutContact.pressedBy(back,spine.edge(),2,Vec3.ZERO));
        assertFalse(WeaponCutContact.pressedBy(back,"item-edge",2,Vec3.ZERO));
        assertFalse(WeaponCutContact.pressedBy(WeaponCutContact.Report.NONE,digit,2,Vec3.ZERO));
        assertFalse(WeaponCutContact.pressedBy(new WeaponCutContact.Report(WeaponCutContact.Kind.BLUNT,List.of(spine)),digit,2,Vec3.ZERO));
    }
}
