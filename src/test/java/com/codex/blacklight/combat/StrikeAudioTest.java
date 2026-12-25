package com.codex.blacklight.combat;

import com.codex.blacklight.power.PowerForm;
import net.minecraft.world.phys.Vec3;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StrikeAudioTest {
    private WeaponCutContact.Report report(WeaponCutContact.Kind kind, double step) {
        return new WeaponCutContact.Report(kind,List.of(new WeaponCutContact.Contact(1,"edge",
                Vec3.ZERO,new Vec3(step,0,0),new Vec3(0,1,0))));
    }
    @Test void flatSideAndStationaryContactCannotTear() {
        for(var form:new PowerForm[]{PowerForm.CLAWS,PowerForm.BLADE}){
            for(var hit:List.of(WeaponCutContact.Report.NONE,report(WeaponCutContact.Kind.NONE,1),
                    report(WeaponCutContact.Kind.BLUNT,1),report(WeaponCutContact.Kind.SLICE,.001))){
                assertEquals(PowerForm.NONE,StrikeAudio.bank(form,hit));
                assertNull(StrikeAudio.finishingAccent(form,hit));
            }
            var entered=report(WeaponCutContact.Kind.SLICE,.25);
            assertEquals(form,StrikeAudio.bank(form,entered));
            assertNotNull(StrikeAudio.finishingAccent(form,entered));
        }
        assertNull(StrikeAudio.finishingAccent(PowerForm.TENDRILS,report(WeaponCutContact.Kind.SLICE,1)));
        assertEquals("consume.lash_bite",StrikeAudio.finishingAccent(PowerForm.WHIPFIST,report(WeaponCutContact.Kind.PUNCTURE,1)));
    }
    @Test void crowdedBodiesGetOneOnsetAndAtMostOneSeparatedEcho() {
        var gate=new StrikeAudio.Echo();
        assertTrue(gate.admit(42,Vec3.ZERO,true));
        assertFalse(gate.admit(42,new Vec3(0,0,.3),false));
        assertTrue(gate.admit(42,new Vec3(-2,0,0),false));
        assertFalse(gate.admit(43,new Vec3(3,0,0),false));
        assertTrue(gate.admit(44,Vec3.ZERO,true));
        assertTrue(gate.admit(45,new Vec3(3,0,0),false));
    }
    @Test void webTensionAndSnapHaveOppositeAxesEvenAtTheHub() {
        Vec3 center=new Vec3(2,8,-1);
        for(Vec3 point:List.of(center,Vec3.ZERO,new Vec3(2,6,-1),new Vec3(-2,8,-1))){
            var pull=SkillImpact.strandAxis(center,point,false);
            assertEquals(1,pull.length(),1e-6);
            assertEquals(-1,pull.dot(SkillImpact.strandAxis(center,point,true)),1e-6);
            assertTrue(pull.dot(center.subtract(point))>=0);
        }
    }
}
