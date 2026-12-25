package com.codex.blacklight.client.renderer;

import com.codex.blacklight.network.RagdollImpactPayload;
import com.codex.blacklight.network.RagdollImpactPayload.BladeSpan;
import com.codex.blacklight.network.RagdollImpactPayload.CutPlane;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ClawSectionTest {
    static final String DIGIT = "Index long blade / joint_R";
    static final Vec3 X = new Vec3(1,0,0), Y = new Vec3(0,1,0);
    static final BladeSpan A = new BladeSpan(Vec3.ZERO, X), B = new BladeSpan(Y, X.add(Y));

    static RagdollImpactPayload contact(boolean dead, boolean sharp, int mask, CutPlane plane) {
        return new RagdollImpactPayload(3, 1, 60, 0, sharp, false, mask, 0,0,0,
                List.of(),List.of(plane),List.of(),24,dead);
    }
    @Test void requiresMovingAuthorisedLethalDigit() {
        var plane = new CutPlane(2,Vec3.ZERO,X,87,DIGIT,List.of(A,B));
        assertTrue(ClawSection.confirmed(contact(true,true,2,plane),plane));
        assertFalse(ClawSection.confirmed(contact(false,true,2,plane),plane));
        assertFalse(ClawSection.confirmed(contact(true,false,2,plane),plane));
        assertFalse(ClawSection.confirmed(contact(true,true,0,plane),plane));
        assertFalse(ClawSection.confirmed(contact(true,true,32,plane),plane));
        for(var path:List.of(List.of(A),List.of(A,A))) {
            var flat=new CutPlane(0,Vec3.ZERO,X,87,DIGIT,path);
            assertFalse(ClawSection.confirmed(contact(true,true,2,flat),flat));
        }
    }
    @Test void excludesSpinesHooksAndOtherWeapons() {
        assertTrue(ClawSection.blade(DIGIT+" [edge 2]"));
        assertTrue(ClawSection.blade("Thumb short blade / tip_L"));
        for(String name:List.of(DIGIT+" [blunt]", "whip-hook-rake/left","Continuous sculpted blade / x","item-edge",""))
            assertFalse(ClawSection.blade(name));
    }
    @Test void missedPoseNeedsNearbyActualSkinNotBounds() {
        var skin=List.of(Vec3.ZERO,X,Y,Y);
        var site=ClawSection.nearest(new Vec3(.25,.25,.11),skin,.15);
        assertEquals(0,site.distanceTo(new Vec3(.25,.25,0)),1e-8);
        assertNull(ClawSection.nearest(new Vec3(.98,.97,0),skin,.16));
        assertNull(ClawSection.nearest(Vec3.ZERO,List.of(X,X,X,X),.2));
        assertNull(ClawSection.nearest(new Vec3(.1,.1,.35),skin,ClawSection.reach(64,64)));
        assertTrue(ClawSection.reach(.6,1.95)>.18 && ClawSection.reach(.6,1.95)<.25);
    }
    @Test void onlyOneSideCanOwnThePivot() {
        var plane=ClawSection.fit(Vec3.ZERO,Y,Vec3.ZERO,List.of(Y.scale(-.15),Y.scale(.15)));
        assertNotNull(plane);
        double d=plane.point().dot(plane.normal());
        assertTrue((d>=-.001) ^ (-d>=-.001));
        assertTrue(Math.abs(d)<.01);
        assertEquals(Y,plane.normal());
        assertNull(ClawSection.fit(Vec3.ZERO,Y,Vec3.ZERO,List.of(X,Vec3.ZERO)));
    }
    @Test void trackedOriginSeparatesMovementFromLocalSamples() {
        var a=new BladeSpan(List.of(Vec3.ZERO,X),1,Vec3.ZERO,180);
        var b=new BladeSpan(List.of(Vec3.ZERO,X),2,Y,180);
        var plane=new CutPlane(0,Vec3.ZERO,Y,11,DIGIT,List.of(a,b));
        assertTrue(ClawSection.confirmed(contact(true,true,32,plane),plane));
    }
}
