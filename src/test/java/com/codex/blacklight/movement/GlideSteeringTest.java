package com.codex.blacklight.movement;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GlideSteeringTest {
    private static final Vec3 FRONT=new Vec3(0,0,1);
    private Vec3 drive(Vec3 v,int throttle,int right) {
        return GlideSteering.horizontal(v,FRONT,v.horizontalDistance(),1,throttle,right,false);
    }
    @Test void strafeIsRelativeToViewAndSymmetric() {
        Vec3 l=FRONT,r=FRONT;
        for(int i=0;i<8;i++){
            l=drive(l,0,-1);r=drive(r,0,1);
            assertEquals(l.x,-r.x,1e-6);assertEquals(l.z,r.z,1e-6);
            assertEquals(1,l.length(),1e-6);
        }
        assertTrue(l.x>.79 && r.x<-.79 && r.z>0);
        for(int i=0;i<7;i++)l=drive(l,1,0);
        assertEquals(0,l.x,.01);
        var angled=GlideSteering.horizontal(new Vec3(-1,0,0),new Vec3(-1,0,0),1,1,1,1,false);
        assertTrue(angled.z<0);
    }
    @Test void brakeDoesNotReverseAndBoostRecovers() {
        var v=FRONT;
        for(int i=0;i<5;i++)v=drive(v,-1,0);
        assertEquals(.32,v.z,.01);
        for(int i=0;i<7;i++)v=drive(v,1,0);
        assertEquals(1,v.z,.01);
        Vec3 inherited=GlideSteering.horizontal(FRONT.scale(2.3),FRONT,0,1,0,1,true);
        assertTrue(inherited.length()>2.1 && inherited.length()<2.3);
    }
    @Test void instantViewReversalDoesNotCancelMomentum() {
        var v=FRONT.scale(-1);
        for(int i=0;i<16;i++){
            var next=drive(v,0,0);
            assertTrue(next.dot(v)>.96);
            assertEquals(1,next.length(),1e-6);
            v=next;
        }
        assertTrue(v.dot(FRONT)>.999);
    }
}
