package com.codex.blacklight.infection;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TissueStrideTest {
    private static final float EPS=.00002F;
    private static final float TURN=(float)(2*Math.PI);
    private static final int HORN=0xead3a5;

    private record Box(float x,float y,float z,float w,float h,float d,float pitch,float yaw,float roll,int rgb) {
        // For YXZ rotation the row projecting world height ignores yaw.
        float floor() {
            double c=Math.cos(pitch);
            return y-.5F*(float)(Math.abs(c*Math.sin(roll))*w+Math.abs(c*Math.cos(roll))*h+Math.abs(Math.sin(pitch))*d);
        }
        float[] end(float sign) {
            float half=sign*h*.5F;
            float horizontal=half*(float)Math.cos(roll);
            return new float[]{x-half*(float)Math.sin(roll),y+horizontal*(float)Math.cos(pitch),
                    z+horizontal*(float)Math.sin(pitch)};
        }
    }

    private static List<Box> sample(int side,boolean fore,boolean claw,float height,float cycle,float stride,float mass,float bend) {
        var cells=new ArrayList<Box>();
        TissueStride.leg((x,y,z,dx,dy,dz,pitch,yaw,roll,c)->cells.add(new Box(x,y,z,dx,dy,dz,pitch,yaw,roll,c)),
                side,fore,claw,side*2F,height,0,side*2.65F,0,cycle*TURN,stride,mass,bend,
                0x16141b,0x392231,0x423648,0x962334,HORN);
        return cells;
    }
    private static float floor(List<Box> cells) {
        float low=Float.POSITIVE_INFINITY;
        for(var cell:cells)low=Math.min(low,cell.floor());
        return low;
    }

    @Test void restUsesTheSignedKneeAndTrueShoulderAndAnkleSockets() {
        for(float bend:new float[]{-3,-1,1,3}) {
            var cells=sample(1,true,true,7,0,0,1,bend);
            var thigh=cells.get(0);
            var shin=cells.get(3);
            assertArrayEquals(new float[]{2,7,0},thigh.end(1),EPS);
            assertArrayEquals(thigh.end(-1),shin.end(1),EPS);
            assertEquals(bend,thigh.end(-1)[2],EPS);
            assertArrayEquals(new float[]{2.65F,1.04F,0},shin.end(-1),EPS);
            assertEquals(cells,sample(1,true,true,7,.83F,0,1,bend));
        }
    }

    @Test void footMovesBackAtConstantSpeedDuringSupportAndAlternatesWithoutFlight() {
        for(int i=0;i<=100;i++) {
            float t=i*.01F;
            var left=sample(-1,true,true,7,t,1,1,-2);
            var right=sample(1,true,true,7,t+.5F,1,1,-2);
            assertEquals(0F,Math.min(floor(left),floor(right)),EPS);
            if(i<=60){
                assertEquals(0F,floor(left),EPS);
                assertEquals(1.5F-5F*t,left.get(3).end(-1)[2],EPS);
            }
            if(i==80){
                assertTrue(floor(left)>.9F);
                assertEquals(0F,floor(right),EPS);
            }
        }
    }

    @Test void bentLegKeepsItsLengthsAndHasNoSeamAtTheCycleBoundary() {
        var rest=sample(1,false,false,8,0,0,1,2.4F);
        for(int frame=0;frame<=80;frame++) {
            var cells=sample(1,false,false,8,frame/80F,1,1,2.4F);
            assertArrayEquals(cells.get(0).end(-1),cells.get(3).end(1),EPS);
            assertEquals(rest.get(0).h,cells.get(0).h,EPS);
            assertEquals(rest.get(3).h,cells.get(3).h,EPS);
        }
        for(float t:new float[]{0F,.6F,1F}){
            var before=sample(1,false,false,8,t-.0001F,1,1,2.4F);
            var after=sample(1,false,false,8,t+.0001F,1,1,2.4F);
            for(int i=0;i<after.size();i++){
                var a=before.get(i);var b=after.get(i);
                assertArrayEquals(new float[]{a.x,a.y,a.z,a.pitch,a.roll},
                        new float[]{b.x,b.y,b.z,b.pitch,b.roll},.002F);
            }
        }
    }

    @Test void allRotatedCornersClearTheGroundAndEveryDigitCarriesWeight() {
        for(boolean claw:new boolean[]{false,true})for(boolean fore:new boolean[]{false,true})
            for(float height:new float[]{5,7,9})for(float mass:new float[]{.8F,1F,1.5F})
                for(float bend:new float[]{-3,-.25F,0,.25F,3})for(int frame=0;frame<=20;frame++) {
                    var cells=sample(-1,fore,claw,height,frame/20F,1,mass,bend);
                    assertTrue(cells.size()>=12&&cells.size()<=17);
                    int toes=0;
                    for(var b:cells){
                        assertTrue(Float.isFinite(b.x+b.y+b.z+b.w+b.h+b.d+b.pitch+b.yaw+b.roll));
                        assertTrue(b.w>0&&b.h>0&&b.d>0);
                        assertTrue(b.floor()>=-EPS);
                        if(b.rgb==HORN){
                            toes++;
                            assertEquals(floor(cells),b.floor(),EPS);
                        }
                    }
                    assertEquals(claw?3:2,toes);
                }
    }

    @Test void callerControlsPhaseAndSignedFootPlacementWithoutDoubleMirroring() {
        for(float t:new float[]{.04F,.33F,.68F,.82F}){
            var left=sample(-1,true,true,6,t,.8F,1.1F,-1.8F);
            var right=sample(1,true,true,6,t,.8F,1.1F,-1.8F);
            for(int i=0;i<left.size();i++){
                var a=left.get(i);var b=right.get(i);
                assertArrayEquals(new float[]{-a.x,a.y,a.z,a.w,a.h,a.d,a.pitch,-a.yaw,-a.roll},
                        new float[]{b.x,b.y,b.z,b.w,b.h,b.d,b.pitch,b.yaw,b.roll},EPS);
                assertEquals(a.rgb,b.rgb);
            }
        }
    }
}
