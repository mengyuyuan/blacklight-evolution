package com.codex.blacklight.client.renderer;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GroundPulseTest {
    @Test void openedPitRetiresOnlyUnsupportedCracksAndStopsCheckingThem(){
        var a=new net.minecraft.world.phys.Vec3(-2.5,72.018,-.25);
        var b=a.add(6,0,0);
        var inner=new GroundPulse.Footing(a,b);
        var outer=new GroundPulse.Footing(b,b.add(3,0,0));
        var samples=new java.util.ArrayList<net.minecraft.core.BlockPos>();
        assertTrue(inner.supported(samples::add));
        assertEquals(7,samples.size());
        assertTrue(samples.stream().allMatch(p->p.getY()==71&&p.getZ()==-1));
        assertFalse(inner.supported(p->p.getX()!=0));
        assertTrue(outer.supported(p->p.getX()!=0));
        assertFalse(inner.supported(p->{throw new AssertionError("rechecked an expired segment");}));
    }
    @Test void blockUpdatesBetweenRendersCanRemoveTheSupportImmediately(){
        var a=new net.minecraft.world.phys.Vec3(.5,66.018,.5);
        var foot=new GroundPulse.Footing(a,a.add(1,0,0));
        var removed=new java.util.HashSet<net.minecraft.core.BlockPos>();
        java.util.function.Predicate<net.minecraft.core.BlockPos> solid=p->!removed.contains(p);
        assertTrue(foot.supported(solid));
        removed.add(new net.minecraft.core.BlockPos(1,65,0));
        assertFalse(foot.supported(solid));
        removed.clear();
        assertFalse(foot.supported(solid),"a new block must not bring an expired mark back");
    }
    @Test void slabContactChecksTheSupportingBlockAndBothEnds(){
        var low=new net.minecraft.world.phys.Vec3(.3,-18.482,.5);
        var segment=new GroundPulse.Footing(low,low.add(3,0,0));
        assertTrue(segment.supported(p->p.getY()==-19));
        assertFalse(segment.supported(p->p.getX()!=3));
        assertFalse(new GroundPulse.Footing(low,low.add(3,0,0)).supported(p->p.getX()!=0));
    }

    @Test void diveWaveTravelsBeyondTheOldVisualLimitWithinItsLifetime(){
        float previous=0;
        for(int h:new int[]{32,80,160,320,512,640,1024,2048}){
            var plan=com.codex.blacklight.combat.BulletdiveTerrain.plan(h);
            var hit=com.codex.blacklight.network.CombatImpactPayload.dive(0,70,0,plan.radius(),h);
            assertTrue(hit.radius()>previous&&hit.radius()>=plan.radius());
            assertTrue(GroundPulse.speed(hit.dx(),hit.radius())*15>hit.radius()*1.15);
            previous=hit.radius();
        }
        assertEquals(12,new com.codex.blacklight.network.CombatImpactPayload(0,0,0,100,true).radius());
        assertEquals(64,com.codex.blacklight.network.CombatImpactPayload.dive(0,0,0,1000,99999).radius());
    }
    @Test void crackIsContinuousBetweenSamplesAndHeatFollowsTheWave() {
        for(double strength : new double[]{0, .35, 1}) {
            double speed = GroundPulse.speed(strength);
            for(int frame=0;frame<90;frame++){
                double time=frame/6.0, front=time*speed;
                double length=0;
                for(int i=0;i<4;i++){
                    length+=GroundPulse.reveal(front, i*2, i*2+2)*2;
                    if(i*2>front) assertEquals(0, GroundPulse.heat(time-i*2/speed));
                }
                assertEquals(Math.min(8,front),length,1e-9);
            }
        }
        assertEquals(1, GroundPulse.heat(0));
        assertEquals(0, GroundPulse.heat(5));
        assertEquals(1.15, GroundPulse.speed(8),1e-9);
    }
    @Test void anImpactLeavesTheContactVisibleAndPushesTheOuterRing() {
        assertEquals(.10,GroundPulse.liftScale(0,5),1e-9);
        assertTrue(GroundPulse.liftScale(.2,5)<.15);
        assertEquals(.95,GroundPulse.liftScale(1.6,5),1e-9);
        assertEquals(.95,GroundPulse.liftScale(.6,1),1e-9);
    }

    @Test void sparseRipplesKeepBothContactAndOuterEdge() {
        int last=0;
        for(int budget:new int[]{40,100,220}){
            int count=0,rim=0;
            for(int x=-12;x<=12;x++)for(int z=-12;z<=12;z++){
                double d=Math.hypot(x,z);
                if(d>12)continue;
                boolean selected=GroundPulse.sample(x,z,d,12,budget);
                if(d<=1.5)assertTrue(selected);
                if(selected){count++;if(d>10)rim++;}
            }
            assertTrue(count>last && count<budget*1.3);
            assertTrue(rim>=2);
            last=count;
        }
    }
}
