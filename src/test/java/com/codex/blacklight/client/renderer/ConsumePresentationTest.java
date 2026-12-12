package com.codex.blacklight.client.renderer;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static com.codex.blacklight.client.renderer.ConsumePresentation.*;
import static org.junit.jupiter.api.Assertions.*;

class ConsumePresentationTest {
    @Test void transferMovesFromReceiverToConsumerAndSettles() {
        double last=1;
        for(double flow:new double[]{.10,.25,.4,.55,.7,.8}) {
            double max=0, crest=0;
            for(int i=0;i<=100;i++) {
                double s=i/100.;
                double width=transfer(s,flow);
                assertTrue(width>=0 && width<1.51);
                if(width>max){max=width;crest=s;}
            }
            assertTrue(crest<last);
            last=crest;
        }
        assertEquals(0,bridgeScale(.75,.5,1),1.e-9);
        assertTrue(transfer(.9,.65)<transfer(.1,.65));
    }

    @Test void existingTracksGrowWithoutASingleFrameThicknessJump() {
        for(int sections:new int[]{5,10})for(int i=0;i<=sections;i++) {
            double t=(double)i/sections;
            assertEquals(0,bridgeScale(0,t,0),1.e-9);
            assertEquals(.5,bridgeScale(.0375,t,0),1.e-9);
            assertEquals(1,bridgeScale(.075,t,0),1.e-9);
        }
    }

    @Test void posedReceiverAnchorsMoveWithThePartialTick() {
        Vec3 last=new Vec3(3,63,10), current=new Vec3(4,64,11);
        Vec3 contact=current.add(.3,1.2,-.14), placement=new Vec3(-.25,.06,.08);
        for(double frame:new double[]{0,.01,.5,.95,1}){
            Vec3 posed=last.lerp(current,frame).add(placement);
            Vec3 anchor=posed.add(localSocket(contact,current));
            assertEquals(0,anchor.distanceTo(posed.add(.3,1.2,-.14)),1.e-9);
        }
    }

    @Test void groundLayerRequiresSurfaceAndFollowsMountBeats() {
        assertNull(floorBeat(null,true,0,true));
        Vec3 floor=new Vec3(10,64.5,5);
        var a=floorBeat(floor,true,0,true);
        var b=floorBeat(floor,true,1,true);
        var c=floorBeat(floor,true,2,true);
        assertEquals(floor,c.position());
        assertTrue(a.gain()<b.gain() && b.gain()<c.gain() && c.gain()<=1);
        assertTrue(a.pitch()>b.pitch() && b.pitch()>c.pitch());
        assertEquals(c,floorBeat(floor,true,99,true));
        assertEquals(1.12F,floorBeat(floor,false,0,false).gain(),1.e-5F);
    }

    @Test void detailsTaperAtDistanceAndForegroundDoesNotFillTheLens() {
        assertEquals(1,detail(12));
        assertEquals(.5,detail(20));
        assertEquals(0,detail(28));
        assertTrue(lens(.15)<.3);
        assertEquals(1,lens(1));
        assertTrue(lens(.2)<lens(.4) && lens(.4)<lens(.7));
    }
}
