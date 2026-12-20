package com.codex.blacklight.combat;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GripSceneTest {
    @Test void packedGripIsStableAcrossArrivalAndMobileReturn(){
        for(int approach=1;approach<=4;approach++)for(boolean hurt:new boolean[]{false,true})
            for(boolean close:new boolean[]{false,true})for(int original:new int[]{
                ConsumeGrip.upright(approach,hurt,close),ConsumeGrip.animal(approach,false,true,hurt,close),
                ConsumeGrip.animal(approach,true,false,hurt,close),ConsumeGrip.animal(approach,false,false,hurt,close)}){
                int grip=ConsumeGrip.vary(original,original);
                var scene=new ConsumeVisual(12,400,91,0,ConsumeVisual.CONSUME,36,Vec3.ZERO,grip<<8,0);
                assertEquals(grip,scene.grip());
                assertEquals(ConsumeGrip.clock(grip,9.5F),scene.elapsed(409,.5F));
                assertEquals(scene.elapsed(409,.5F),scene.mobileTail().elapsed(409,.5F));
                assertEquals(scene.progress(409,.5F),scene.landed(5).progress(414,.5F));
                assertEquals(1,scene.mobileTail().progress(530,.5F));
            }
        for(int bad:new int[]{-1,6,7,8,49,65,256,512})assertEquals(0,ConsumeGrip.validated(bad));
    }
    @Test void smallAndWoundedAreFasterThanBracedCattle(){
        int big=ConsumeGrip.animal(1,false,true,false,false);
        int hurt=ConsumeGrip.animal(1,false,true,true,false);
        int tiny=ConsumeGrip.animal(1,true,false,false,false);
        assertTrue(ConsumeGrip.clock(tiny,10)>ConsumeGrip.clock(hurt,10));
        assertTrue(ConsumeGrip.clock(hurt,10)>ConsumeGrip.clock(big,10));
        assertEquals(10,ConsumeGrip.clock(0,10));
        assertEquals(0,ConsumeGrip.fold(big,.12F,true));
        assertTrue(ConsumeGrip.fold(big,.3F,true)>ConsumeGrip.fold(big,.3F,false));
    }
    @Test void compactTracksStayNearContact(){
        for(int i=1;i<=4;i++){
            int close=ConsumeGrip.animal(i,false,true,false,true);
            int wide=ConsumeGrip.animal(i,false,true,false,false);
            for(int j=0;j<=20;j++){
                float t=j*.05F;
                var tight=ConsumeGrip.anchor(Vec3.ZERO,0,.93F,1.4F,close,t);
                var full=ConsumeGrip.anchor(Vec3.ZERO,0,.93F,1.4F,wide,t);
                assertTrue(tight.z<full.z && tight.y<.06F && tight.y>=0);
                assertTrue(Math.abs(ConsumeGrip.turn(close,t)-ConsumeGrip.turn(close))<7);
            }
        }
    }
    @Test void rearBraceIsShorterAndSpareHandSwaps(){
        int front=ConsumeGrip.upright(1,false,false);
        int rear=ConsumeGrip.upright(4,false,false);
        assertTrue(ConsumeGrip.brace(front,.13F)>ConsumeGrip.brace(rear,.13F));
        assertEquals(0,ConsumeGrip.brace(front,.55F));
        int tiny=ConsumeGrip.animal(1,true,false,true,false);
        assertEquals(-ConsumeGrip.lead(tiny),ConsumeGrip.lead(ConsumeGrip.vary(tiny,tiny)));
        assertTrue(ConsumeGrip.wing(.12F)>.95F);
        assertEquals(0,ConsumeGrip.wing(.53F));
    }
}
