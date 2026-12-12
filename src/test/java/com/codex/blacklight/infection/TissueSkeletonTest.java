package com.codex.blacklight.infection;

import org.junit.jupiter.api.Test;
import static com.codex.blacklight.infection.TissueCranium.*;
import static org.junit.jupiter.api.Assertions.*;

class TissueSkeletonTest {
    private static final float EPS=.00003F;
    private static final int[] KINDS={BIRD,HOG,BULL,HUMAN,HUNTER};

    private static TissueLineage form(int kind,int side,float stage) {
        float brace=kind==BIRD||kind==HUMAN?stage:1F;
        var style=kind==BULL||kind==HOG?TissueLineage.Style.DRIVE:stage>.64F?TissueLineage.Style.ANCHOR
                :kind==HUMAN?TissueLineage.Style.STALK:TissueLineage.Style.BOUND;
        return new TissueLineage(kind,side,stage,stage,stage,stage,stage,stage,stage,
                stage,stage,stage,brace,stage,style);
    }

    private static final class Pose implements TissueSkeleton.Rig {
        final TissueLineage f;
        final int digits;
        final int[] count=new int[2];
        final float[] sole={Float.NaN,Float.NaN,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY};
        int body,heads,skull,eyes;
        float headY,headZ,yaw,open;
        Pose(TissueLineage f){
            this.f=f;
            digits=f.kind()==HOG||f.kind()==BULL?2:3;
        }
        private static void valid(float x,float y,float z,float w,float h,float d,float p,float q,float r) {
            assertTrue(Float.isFinite(x+y+z+w+h+d+p+q+r));
            assertTrue(w>0&&h>0&&d>0);
        }
        @Override public void box(float x,float y,float z,float w,float h,float d,float p,float q,float r,int color) {
            valid(x,y,z,w,h,d,p,q,r);
            body++;
            // The Y row of the YXZ rotation gives the lowest of all eight
            // corners, including the underside of each raised arm and wing.
            double cp=Math.cos(p);
            float low=y-.5F*(float)(w*Math.abs(cp*Math.sin(r))+h*Math.abs(cp*Math.cos(r))+d*Math.abs(Math.sin(p)));
            assertTrue(low>=-EPS,()->"body below floor at "+low+" kind="+f.kind()+" cell="+body);
            if(color!=TissueSkeleton.BONE||Math.abs(p)+Math.abs(q)+Math.abs(r)>EPS)return;
            // The rig emits the hind foot first on each side, then the
            // forefoot. Do not infer the pair from Z while crossing strides.
            int side=x<0?0:1;
            int toe=count[side]++;
            if(toe<digits){
                if(toe==0)sole[side]=low;
                else assertEquals(sole[side],low,EPS,"split hind foot support");
            }else{
                // An unplanted arm can carry a different number of cells,
                // or no horn at all. Only measure its lowest visible tip.
                sole[2+side]=Math.min(sole[2+side],low);
            }
        }
        @Override public void head(float x,float y,float z,float pitch,float turn,float roll,float size,float gape) {
            heads++;
            assertTrue(Float.isFinite(x+y+z+pitch+turn+roll+size+gape));
            assertTrue(size>0&&size<2&&gape>=0&&gape<=1&&y>0&&z>0);
            headY=y;headZ=z;yaw=turn;open=gape;
            float stage=.46F*f.stretch()+.34F*f.load()+.20F*f.old();
            TissueCranium.draw((a,b,c,w,h,d,p,q,r,rgb)->{
                valid(a,b,c,w,h,d,p,q,r);
                skull++;
                if(rgb==0xff3528&&c>2)eyes++;
            },f.kind(),f.side(),stage,gape,TissueSkeleton.DARK,TissueSkeleton.HIDE,
                    TissueSkeleton.PLATE,TissueSkeleton.RED,TissueSkeleton.BONE);
        }
        int grounded(int first){
            return (sole[first]<=EPS?1:0)+(sole[first+1]<=EPS?1:0);
        }
        void complete(){
            assertEquals(1,heads);
            assertEquals(2,eyes);
            assertTrue(skull<42&&body+skull<=192,"body="+body+" head="+skull);
            assertTrue(count[0]>=digits&&count[1]>=digits,"missing hind foot");
            if(f.brace()==1)assertTrue(Float.isFinite(sole[2])&&Float.isFinite(sole[3]),"missing forefoot");
            assertTrue(grounded(0)>=1,"both hind feet left the floor");
        }
    }

    private static Pose draw(TissueLineage f,float cycle,float speed,float attack,float sink,float yaw,float pitch) {
        var pose=new Pose(f);
        new TissueSkeleton(pose,f,cycle*57F,(float)(cycle*2*Math.PI),speed,attack,sink).draw(yaw,pitch);
        pose.complete();
        return pose;
    }

    @Test void fiveFamiliesKeepTheirSkullFeetAndBoundedGeometryWhileRunningAndStaggered() {
        for(int kind:KINDS)for(int side:new int[]{-1,1})for(float stage:new float[]{0,.22F,.5F,.9F,1})
            for(int i=0;i<16;i++)for(float speed:new float[]{0,.48F,1})for(int state=0;state<4;state++){
                var f=form(kind,side,stage);
                var p=draw(f,i/16F,speed,state&1,state>>1,side*.84F,(state&1)==0?-.42F:.47F);
                if(speed==0)assertEquals(2,p.grounded(0));
                if(f.brace()==1)assertTrue(p.grounded(2)>=1);
            }
    }

    @Test void twoFootedHostsAcquireTwoAdditionalGroundContacts() {
        for(int kind:new int[]{BIRD,HUMAN})for(int side:new int[]{-1,1}){
            for(int step=0;step<=40;step++){
                var p=draw(form(kind,side,step/40F),0,0,0,0,0,0);
                assertEquals(2,p.grounded(0));
                if(step==0)assertEquals(0,p.grounded(2));
                if(step==40)assertEquals(2,p.grounded(2));
            }
        }
    }

    @Test void quadrupedsPlantDiagonalPairsAndNeverEnterAFlightPhase() {
        for(int kind:KINDS)for(float cycle:new float[]{.30F,.80F}){
            var p=draw(form(kind,1,1),cycle,1,0,0,0,0);
            assertEquals(1,p.grounded(0));
            assertEquals(1,p.grounded(2));
            int airborne=cycle<.5F?0:1;
            assertTrue(p.sole[airborne]>.8F&&p.sole[3-airborne]>.8F);
            assertEquals(0F,p.sole[1-airborne],EPS);
            assertEquals(0F,p.sole[2+airborne],EPS);
        }
    }

    @Test void biteReachesAheadAndHeadTrackingDoesNotLiftPlantedFeet() {
        for(int kind:KINDS){
            var f=form(kind,-1,1);
            var idle=draw(f,.15F,0,0,0,-.64F,0);
            var attack=draw(f,.15F,0,1,0,.64F,0);
            assertEquals(-.64F,idle.yaw,EPS);
            assertEquals(.64F,attack.yaw,EPS);
            assertTrue(attack.headZ>idle.headZ+1&&attack.open>idle.open+.5F);
            assertTrue(Math.abs(attack.headY-idle.headY)<3,"head detached during bite");
            assertArrayEquals(idle.sole,attack.sole,EPS);
        }
    }
}
