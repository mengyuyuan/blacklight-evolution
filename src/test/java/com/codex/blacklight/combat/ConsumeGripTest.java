package com.codex.blacklight.combat;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ConsumeGripTest {
    @Test void beforeGrabFacing(){
        assertEquals(ConsumeGrip.FRONT,ConsumeGrip.direction(.9,.1));
        assertEquals(ConsumeGrip.REAR,ConsumeGrip.direction(-.8,-.2));
        assertEquals(-1,ConsumeGrip.side(ConsumeGrip.direction(.1,.9)));
        assertEquals(1,ConsumeGrip.side(ConsumeGrip.direction(-.1,-.9)));
    }
    @Test void forelimbsYieldFirst(){
        for(boolean quick:new boolean[]{true,false})for(int i=1;i<=5;i++){
            int grip=ConsumeGrip.encode(i,quick);
            assertTrue(ConsumeGrip.fold(grip,.15F,true)>ConsumeGrip.fold(grip,.15F,false));
            assertEquals(0F,ConsumeGrip.fold(grip,1,true));
            assertEquals(0F,ConsumeGrip.fold(grip,0,true));
        }
    }
    @Test void lowTargetsStayBelowHandsAndMirrorTheApproach(){
        var left=ConsumeGrip.anchor(Vec3.ZERO,0,.72F,.95F,ConsumeGrip.LEFT,.25F);
        var right=ConsumeGrip.anchor(Vec3.ZERO,0,.72F,.95F,ConsumeGrip.RIGHT,.25F);
        assertEquals(-left.x,right.x,1e-6);
        assertEquals(left.z,right.z,1e-6);
        assertTrue(left.z>.65 && left.y<.10 && left.y>=0);
        assertEquals(-ConsumeGrip.turn(ConsumeGrip.LEFT),ConsumeGrip.turn(ConsumeGrip.RIGHT));
    }
    @Test void keepGripThroughMobileHandoff(){
        int grip=ConsumeGrip.encode(ConsumeGrip.LEFT,true);
        var v=new ConsumeVisual(3,25,40,0,ConsumeVisual.CONSUME,0,Vec3.ZERO,grip<<8,0);
        assertEquals(0,v.variant());
        assertEquals(grip,v.mobileTail().grip());
        assertEquals(grip,v.landed(5).grip());
    }
}
