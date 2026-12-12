package com.codex.blacklight.infection;

import com.codex.blacklight.infection.TissueAdaptation.Shift;
import java.util.List;
import org.junit.jupiter.api.Test;
import static com.codex.blacklight.infection.TissueTopology.*;
import static com.codex.blacklight.infection.TissueTopology.Mode.*;
import static com.codex.blacklight.infection.TissueTopology.Role.*;
import static org.junit.jupiter.api.Assertions.*;

class TissueSecondaryMotionTest {
    private static final Shift REST = new Shift(1,1,1,0,0,0);
    private static final Joint BODY = new Joint(0,TRUNK,0,0), HEAD_LINK = new Joint(1,HEAD,0,0);
    private static final Joint ARM_LINK = new Joint(2,ARM,1,0), LEG_LINK = new Joint(3,LEG,-1,0);
    private static TissueLineage shape(int side) {
        return new TissueLineage(TissueCranium.HUNTER,side,1,1,1,1,1,1,1,1,1,1,1,1,TissueLineage.Style.BOUND);
    }
    private static TissueSecondaryMotion frame(Mode mode,float clock,float walk,float pace,float phase) {
        return new TissueSecondaryMotion(mode,shape(1),1,clock,walk,pace,phase,1);
    }

    @Test void realActionClockSeparatesPreparationContactAndReturn() {
        for(var core:TissueCore.values()) {
            var cycle=TissueOrganCycle.cycle(core);
            float prev=0;
            for(int i=0;i<cycle.end();i++) {
                float phase=TissueSecondaryMotion.phase(i,cycle.windup(),cycle.contact(),cycle.retract(),cycle.end());
                assertTrue(phase>=prev && phase<1);
                if(i==cycle.contact()) assertEquals(.5F,phase,1e-6);
                prev=phase;
            }
        }
        assertEquals(0,TissueSecondaryMotion.phase(-1,8,12,23,28));
        assertEquals(0,TissueSecondaryMotion.phase(28,8,12,23,28));
        var load=frame(UPRIGHT,0,0,0,.30F);
        var hit=frame(UPRIGHT,0,0,0,.50F);
        var settle=frame(UPRIGHT,0,0,0,.76F);
        assertTrue(load.apply(BODY,REST,false,false).yaw()<0);
        assertTrue(hit.apply(BODY,REST,false,false).yaw()>.1F);
        assertTrue(hit.apply(HEAD_LINK,REST,false,false).pitch()>load.apply(HEAD_LINK,REST,false,false).pitch()+.20F);
        assertTrue(hit.apply(ARM_LINK,REST,false,false).pitch()+.3F<settle.apply(ARM_LINK,REST,false,false).pitch());
        assertEquals(frame(UPRIGHT,0,0,0,0).apply(BODY,REST,false,false),
                frame(UPRIGHT,0,0,0,1).apply(BODY,REST,false,false));
    }

    @Test void idleBreathMirrorsShouldersAndWalkFollowsActualSteps() {
        var a=frame(QUADRUPED,3,0,0,0).apply(BODY,REST,false,false);
        var b=new TissueSecondaryMotion(QUADRUPED,shape(-1),1,3,0,0,0,0).apply(BODY,REST,false,false);
        assertTrue(a.roll()<0 && b.roll()>0);
        assertNotEquals(a.pitch(),frame(QUADRUPED,14,0,0,0).apply(BODY,REST,false,false).pitch());
        var left=frame(QUADRUPED,14,1,1,0).apply(BODY,REST,false,false);
        var right=frame(QUADRUPED,14,(float)Math.PI+1,1,0).apply(BODY,REST,false,false);
        assertTrue(left.yaw()>right.yaw()+.03F);
        assertEquals(a,frame(QUADRUPED,3,203,0,0).apply(BODY,REST,false,false));
    }

    @Test void supportAncestorsAndEquipmentAreLockedWithoutFreezingSiblings() {
        var rig=List.of(new Node("body",-1,0,0,0,9,9,9),new Node("head",0,0,-5,0,4,4,4),
                new Node("pivot",0,0,0,0,0,0,0),new Node("rightLeg",2,-2,5,0,2,8,2),
                new Node("leftLeg",2,2,5,0,2,8,2));
        var plan=analyze(rig,"ground");
        assertEquals(UPRIGHT,plan.mode());
        var planted=TissueSecondaryMotion.supports(rig,plan);
        assertArrayEquals(new boolean[]{true,false,true,false,false},planted);
        var overlay=frame(UPRIGHT,8,3,1,.5F);
        var base=new Shift(1.2F,1.1F,1.1F,.15F,.12F,-.2F);
        assertEquals(REST,overlay.apply(BODY,base,false,planted[0]));
        assertNotEquals(REST,overlay.apply(HEAD_LINK,base,false,planted[1]));
        assertEquals(REST,overlay.apply(ARM_LINK,base,true,false));
        for(var mode:Mode.values()) {
            var leg=frame(mode,12,3,1,.5F).apply(LEG_LINK,base,false,false);
            assertEquals(1,leg.sy());
            assertEquals(0,leg.pitch());
            assertEquals(0,leg.yaw());
            assertEquals(0,leg.roll());
        }
    }

    @Test void swimmersTrailTheSpineAndWingJointsMoveInOpposition() {
        var water=frame(SWIMMER,0,0,1,0);
        var tail=new Joint(1,TAIL,0,0);
        assertEquals(0,water.apply(BODY,REST,false,false).yaw(),1e-6);
        assertTrue(water.apply(tail,REST,false,false).yaw()<-.15F);
        var air=frame(WINGED,4,0,1,.3F);
        var left=air.apply(new Joint(2,WING,1,0),REST,false,false);
        var right=air.apply(new Joint(3,WING,-1,1),REST,false,false);
        assertEquals(-right.roll(),left.roll(),1e-6);
        assertNotEquals(water.apply(BODY,REST,false,false),air.apply(BODY,REST,false,false));
    }

    @Test void changingSpeedDoesNotResampleAnEntireLifetimeOfCycles() {
        var link=new Joint(2,TAIL,1,3);
        float clock=1_700_000;
        var slow=new TissueAdaptation(SWIMMER,shape(1),900_000,1,clock,0,.500F);
        var fast=new TissueAdaptation(SWIMMER,shape(1),900_000,1,clock,0,.501F);
        var a=frame(SWIMMER,clock,3,.500F,0).apply(link,slow.pose(link,4,1,6,false),false,false);
        var b=frame(SWIMMER,clock,3,.501F,0).apply(link,fast.pose(link,4,1,6,false),false,false);
        assertEquals(a.yaw(),b.yaw(),.0002F);
    }

    @Test void allRolesStayBoundedUnderSimultaneousMotionAndAttack() {
        for(var mode:Mode.values()) for(int tick=0;tick<=60;tick++) {
            float phase=tick/60F;
            var raw=new TissueAdaptation(mode,shape(1),1_000_000,1,tick,1,1);
            var overlay=frame(mode,tick,tick*.57F,1,phase);
            for(var role:Role.values()) for(int side:new int[]{-1,1}) {
                var j=new Joint(1,role,side,3);
                var base=raw.pose(j,3,8,3,false);
                var result=overlay.apply(j,base,false,false);
                for(float v:new float[]{result.pitch(),result.roll(),result.yaw()}) assertTrue(Math.abs(v)<1);
                for(float v:new float[]{result.sx(),result.sy(),result.sz()}) assertTrue(v>.7F&&v<1.75F);
                assertEquals(result,overlay.apply(j,base,false,false));
            }
        }
    }
}
