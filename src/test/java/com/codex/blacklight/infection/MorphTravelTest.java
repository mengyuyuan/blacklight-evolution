package com.codex.blacklight.infection;

import org.junit.jupiter.api.Test;
import java.util.*;
import static com.codex.blacklight.infection.TissueTopology.*;
import static org.junit.jupiter.api.Assertions.*;

class MorphTravelTest {
    private static final TissueAdaptation.Shift IDLE=new TissueAdaptation.Shift(1,1,1,0,0,0);
    private static TissueAdaptation.Shift joint(MorphPosture.Motion movement,Mode mode,Role role,int side,int order){
        return movement.bend(mode,new Joint(0,role,side,order),IDLE,false);
    }
    @Test void phaseFollowsDistanceAndReverses(){
        for(int sign:new int[]{-1,1}){
            float previous=0;
            for(int i=0;i<20;i++){
                float phase=(float)(2*Math.PI*(sign>0?.05+i*.025:.55-i*.025));
                var step=TissueStride.step(phase,1);
                assertEquals(0,step.lift(),1e-6);
                if(i>0)assertEquals(-sign*.125,step.travel()-previous,1e-5);
                previous=step.travel();
            }
        }
        assertTrue(TissueStride.step((float)(1.6*Math.PI),1).lift()>.99F);
    }
    @Test void swimmingTailAndJetAreNotWalkingOrLanding(){
        var p=new MorphPosture();
        for(int n=1;n<=6;n++)p.tick(n,n*20,false,.3F,.3F,TissueCore.CAUDAL_PROPULSOR,n-1);
        var swimming=p.motion(1);
        assertTrue(swimming.rise()>.9 && swimming.surge()>.9 && swimming.pace()>.9);
        assertEquals(0,swimming.landing());
        assertNotEquals(0,joint(swimming,Mode.SWIMMER,Role.TAIL,0,0).yaw());
        assertTrue(joint(swimming,Mode.SWIMMER,Role.FIN,1,0).yaw()>.1);
        assertNotEquals(joint(swimming,Mode.MANTLE,Role.TENTACLE,1,0),joint(swimming,Mode.MANTLE,Role.TENTACLE,1,3));
        p.tick(7,120,false,0,0,null,0);
        assertTrue(p.motion(1).brake()>.9F);
        for(int n=8;n<=14;n++)p.tick(n,120,false,0,0,null,0);
        var idle=p.motion(1);
        assertEquals(IDLE,joint(idle,Mode.SWIMMER,Role.FIN,1,0));
        assertEquals(0,idle.surge());
        assertEquals(0,idle.brake());
    }
    @Test void flightBanksAndSettlesWithoutTwiceAdvancing(){
        var p=new MorphPosture();
        for(int i=0;i<=4;i++)p.tick(i,175+24*i,true,.24F,.25F,TissueCore.PATAGIAL_WING,i);
        var a=p.motion(1);
        assertTrue(a.turn()>.9);
        assertEquals(1,a.wings());
        assertTrue(joint(a,Mode.WINGED,Role.WING,1,0).roll()+joint(a,Mode.WINGED,Role.WING,-1,0).roll()>.3F);
        p.tick(4,0,false,0,0,null,0);
        assertEquals(a,p.motion(1));
        assertEquals(TissueCore.PATAGIAL_WING,p.action());
        for(int i=5;i<=11;i++)p.tick(i,271,false,0,0,null,0);
        assertEquals(IDLE,joint(p.motion(1),Mode.WINGED,Role.WING,1,0));
        assertNull(p.action());
    }
    @Test void neverBendParentsAndUnmappedHosts(){
        var p=new MorphPosture();
        p.tick(1,178,true,.32F,.18F,null,0);
        p.tick(2,-179,true,.32F,.18F,null,0);
        assertTrue(p.motion(1).turn()>0 && p.motion(1).turn()<.2);
        for(var role:Role.values()){
            var j=new Joint(0,role,1,3);
            for(var mode:Mode.values())assertSame(IDLE,p.motion(1).bend(mode,j,IDLE,true));
            assertSame(IDLE,p.motion(1).bend(Mode.PRESERVE,j,IDLE,false));
        }
        p.tick(3,-179,false,8,30,null,0);
        assertEquals(0,p.motion(1).pace());
        assertEquals(0,p.motion(1).landing());
    }
    @Test void pathCanTurnWithoutCameraYaw(){
        var p=new MorphPosture();
        p.travel(1,0,true,-.3,0,0,null,0,false);
        p.travel(2,0,true,-.2,0,.2,null,0,false);
        p.travel(3,0,true,0,0,.3,null,0,false);
        assertTrue(p.motion(1).turn()<-.5);
        p.travel(3,0,true,0,0,-.3,null,0,false);
        assertTrue(p.motion(1).turn()<-.5);
        p.travel(4,0,true,0,0,-.3,null,0,false);
        assertEquals(-.31F,p.motion(1).turn(),.001F);
        p.travel(23,0,true,0,0,.3,null,0,false);
        assertEquals(0,p.motion(1).turn());
    }
    @Test void climbingKeepsFeetExtended(){
        var p=new MorphPosture();
        for(int i=1;i<=5;i++)p.tick(i,0,true,.24F,0,null,0,true);
        assertEquals(1,p.motion(1).wall());
        assertEquals(0,p.motion(1).lift());
        assertNotEquals(0,joint(p.motion(1),Mode.MANY_LEGGED,Role.LEG,1,1).pitch());
        for(int i=6;i<=9;i++)p.tick(i,0,true,.24F,0,TissueCore.HYDRAULIC,i-6);
        assertEquals(1,p.motion(1).lift());
        assertEquals(0,p.motion(1).wall());
    }
    private record Foot(float x,float y,float z){}
    private static List<Foot> feet(Mode mode,int branch,float phase,TissueFootfall.Axis axis,MorphPosture.Motion motion){
        String id=mode==Mode.MANY_LEGGED?"minecraft:spider":"minecraft:silverfish";
        var type=TissueRebody.choose(mode,id);
        var lineage=TissueLineage.expression(type.skull,id,46L,240000L,TissueCore.HYDRAULIC,TissueInheritance.EMPTY);
        List<Foot> feet=new ArrayList<>();
        var rig=new TissueSkeleton.Rig(){
            @Override public TissueFootfall.Axis strideAxis(){return axis;}
            @Override public void head(float x,float y,float z,float p,float a,float r,float size,float open){}
            @Override public void box(float x,float y,float z,float w,float h,float d,float p,float a,float r,int rgb){
                assertTrue(Float.isFinite(x+y+z+w+h+d+p+a+r));
                if((w==.71F && h==.60F && d==.85F)||(w==.85F && h==.68F && d==1.22F)||(w==.94F && h==1.02F && d==1.42F))
                    feet.add(new Foot(x,y-h*.5F,z));
            }
        };
        new TissueRebody(rig,type,mode,id,lineage,83,phase,1,1,0,0).moving(motion).draw(0,0,branch);
        assertEquals(mode==Mode.MANY_LEGGED?8:14,feet.size());
        return feet;
    }
    @Test void actualToeCellsCancelWorldDisplacementAlongBothAxes(){
        for(var mode:List.of(Mode.MANY_LEGGED,Mode.SEGMENTED))for(int b=0;b<=2;b++){
            for(var axis:List.of(new TissueFootfall.Axis(1,0),new TissueFootfall.Axis(0,1),new TissueFootfall.Axis(-.6F,.8F))){
                for(int sample=0;sample<20;sample++){
                    float phase=sample*.315F;
                    var a=feet(mode,b,phase,axis,MorphPosture.Motion.REST);
                    var c=feet(mode,b,phase+.05F,axis,MorphPosture.Motion.REST);
                    int planted=0;
                    for(int i=0;i<a.size();i++){
                        var start=a.get(i);var end=c.get(i);
                        if(start.y>.00001 || end.y>.00001)continue;
                        double travel=.05*5/(2*Math.PI);
                        assertEquals(start.x,end.x+axis.x()*travel,2e-4);
                        assertEquals(start.z,end.z+axis.z()*travel,2e-4);
                        planted++;
                    }
                    assertTrue(planted>=3);
                }
            }
        }
    }
    @Test void airborneFeetTuckOnEveryBranch(){
        var p=new MorphPosture();
        for(int n=0;n<4;n++)p.tick(n,0,true,.42F,0,TissueCore.HYDRAULIC,n);
        for(var mode:List.of(Mode.MANY_LEGGED,Mode.SEGMENTED))for(int b=0;b<=2;b++)
            for(var f:feet(mode,b,2,TissueFootfall.Axis.FORWARD,p.motion(1)))assertTrue(f.y>.85F);
    }
}
