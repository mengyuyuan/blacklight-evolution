package com.codex.blacklight.combat;

import com.codex.blacklight.network.ClawActionPayload;
import com.codex.blacklight.power.PowerForm;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GrabContinuityTest {
    @org.junit.jupiter.api.BeforeAll
    static void bootstrapMinecraft() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test void earlyConfirmBindsToOnlyOneExplicitGrab() {
        var input=new GrabFollowUp<Object>();
        Object a=new Object(), b=new Object();
        input.confirm(0);
        assertNull(input.take(1));
        input.offer(a,8);
        assertFalse(input.take(9).confirm());
        input.offer(a,11);
        input.confirm(12);
        input.confirm(13);
        var next=input.take(24);
        assertSame(a,next.target());
        assertTrue(next.confirm());
        assertNull(input.take(25));
        input.offer(a,29);
        input.confirm(30);
        input.offer(b,32);
        assertFalse(input.take(35).confirm());
        input.offer(a,37);input.confirm(38);
        assertNull(input.take(90));
    }

    @Test void wholeFinishAndMobileTailBothHaveAWindow() {
        assertTrue(GrabFollowUp.inWindow(4,26,45));
        assertFalse(GrabFollowUp.inWindow(4,Integer.MAX_VALUE,45));
        assertTrue(GrabFollowUp.inWindow(9,26,45));
        assertTrue(GrabFollowUp.inWindow(37,Integer.MAX_VALUE,53));
        assertTrue(GrabFollowUp.inWindow(12,46,28));
        assertTrue(GrabFollowUp.inWindow(24,24,24));
    }

    @Test void gripNeedsContactAndAReadyReceiver() {
        assertFalse(GrabInputTiming.gripClosed(PowerForm.NONE,9,0));
        assertTrue(GrabInputTiming.gripClosed(PowerForm.NONE,10,.06));
        assertFalse(GrabInputTiming.gripClosed(PowerForm.BLADE,11,.02));
        assertTrue(GrabInputTiming.gripClosed(PowerForm.BLADE,13,.01));
        assertFalse(GrabInputTiming.gripClosed(PowerForm.WHIPFIST,19,.01));
        assertFalse(GrabInputTiming.gripClosed(PowerForm.WHIPFIST,24,.2));
        assertTrue(GrabInputTiming.gripClosed(PowerForm.WHIPFIST,24,.01));
    }

    @Test void appendedCommandsLeaveOldWireIdsIntact() {
        assertEquals(9,ClawActionPayload.Action.GRAB.id());
        assertEquals(7,ClawActionPayload.Action.CONSUME.id());
        assertEquals(23,ClawActionPayload.Action.GAZE_RELEASE.id());
        for(var a:ClawActionPayload.Action.values())assertSame(a,ClawActionPayload.Action.byId(a.id()));
    }

    @Test void flatThrowRangeIsUsefulAndIncreasesWithCharge() {
        double tap=flat(false,0), full=flat(false,1), heavy=flat(true,1);
        assertTrue(tap>=26 && tap<35,"tap "+tap);
        assertTrue(full>=56 && full<75,"full "+full);
        assertTrue(heavy>full && heavy>67,"muscle "+heavy);
        for(boolean form:new boolean[]{true,false}){
            double last=0;
            for(int i=0;i<=30;i++){
                double reach=flat(form,i/30f);
                assertTrue(last<=reach);
                last=reach;
            }
        }
    }
    private double flat(boolean muscle,float charge) {
        var v=BodyThrowMotion.free(new Vec3(0,0,1),Vec3.ZERO,BodyThrowMotion.speed(muscle,charge),charge,true);
        Vec3 pos=new Vec3(0,.45,0);
        for(int i=0;i<BodyThrowMotion.LIFE;i++){
            Vec3 next=pos.add(v);
            if(next.y<=0)return pos.z+v.z*pos.y/(pos.y-next.y);
            pos=next;v=BodyThrowMotion.next(v);
        }
        throw new AssertionError("no landing");
    }

    @Test void movingTargetInterceptMatchesDiscreteSweep() {
        var start=new Vec3(.7,1.25,.3);
        var target=new Vec3(0,1.2,57);
        var step=new Vec3(.23,0,0);
        var v=BodyThrowMotion.lead(start,target,step,BodyThrowMotion.speed(false,1),Vec3.ZERO);
        assertTrue(v.x>0);
        double best=100;
        for(int i=0;i<BodyThrowMotion.LIFE && start.y>.4;i++){
            Vec3 rel=target.subtract(start), dv=v.subtract(step);
            double u=Math.max(0,Math.min(1,rel.dot(dv)/dv.lengthSqr()));
            best=Math.min(best,rel.distanceTo(dv.scale(u)));
            target=target.add(step);
            start=start.add(v);v=BodyThrowMotion.next(v);
        }
        assertTrue(best<.03,"miss "+best);
        assertSame(Vec3.ZERO,BodyThrowMotion.lead(start,new Vec3(0,900,0),step,2,Vec3.ZERO));
    }
}
