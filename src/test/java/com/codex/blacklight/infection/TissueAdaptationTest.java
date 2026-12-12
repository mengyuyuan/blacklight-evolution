package com.codex.blacklight.infection;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static com.codex.blacklight.infection.TissueTopology.*;
import static com.codex.blacklight.infection.TissueTopology.Mode.*;
import static com.codex.blacklight.infection.TissueTopology.Role.*;
import static org.junit.jupiter.api.Assertions.*;

class TissueAdaptationTest {
    private static final long OLD = 800_000;
    private static final TissueAdaptation.Shift IDENTITY = new TissueAdaptation.Shift(1,1,1,0,0,0);
    private static final Joint BODY = new Joint(0,TRUNK,0,0);
    private static final Joint FACE = new Joint(1,HEAD,0,0);

    private record Box(float x,float y,float z,float w,float h,float d,
                       float pitch,float yaw,float roll,int rgb) {
        // Lower corner of the oriented box. Yaw is last and preserves height.
        double bottom() {
            return y-.5*(Math.abs(Math.cos(pitch)*Math.sin(roll))*w
                    +Math.abs(Math.cos(pitch)*Math.cos(roll))*h+Math.abs(Math.sin(pitch))*d);
        }
    }

    private static List<Box> cells(TissueAdaptation growth,Joint j,float w,float h,float d) {
        List<Box> out = new ArrayList<>();
        float size = Math.max(.5F,Math.max(w,Math.max(h,d)));
        growth.draw((x,y,z,a,b,c,p,q,r,color)->{
            var box = new Box(x,y,z,a,b,c,p,q,r,color);
            assertTrue(Float.isFinite(x+y+z+a+b+c+p+q+r) && Math.min(a,Math.min(b,c))>0,
                    ()->"degenerate "+j+" "+box);
            assertTrue(Math.max(Math.abs(x),Math.max(Math.abs(y),Math.abs(z))) < 2*size
                    && Math.max(a,Math.max(b,c)) < 2*size, ()->"oversized "+j+" "+box);
            out.add(box);
        },j,w,h,d);
        assertTrue(out.size()<=24, ()->"excess cells "+j);
        assertEquals(out.size(),new HashSet<>(out).size(),()->"duplicate layer "+j);
        return out;
    }

    private static TissueLineage lineage(long age,TissueInheritance genes) {
        return TissueLineage.expression(TissueCranium.HUNTER,"fixture:unlisted",72,age,TissueCore.JAW,genes);
    }

    private static TissueAdaptation grown(Mode mode,float wet,float clock,float strike) {
        return new TissueAdaptation(mode,lineage(OLD,TissueInheritance.EMPTY),OLD,wet,clock,strike,.7F);
    }

    private static TissueInheritance source(double work) {
        var donor = new TissueInheritance.BodySource(2,81,work,12);
        return new TissueInheritance(Map.of(),0,0,false,null,1,0,Map.of(),Map.of("fixture:radial",donor));
    }

    @Test void earlyExpressionWorksWithoutACompleteDonorAndKeepsTheLegacyGate() {
        long[] ages = {12_000,24_000,47_999,48_000,150_000,OLD};
        float previous = -1;
        for (long age:ages) {
            var f = lineage(age,TissueInheritance.EMPTY);
            assertNotNull(f,()->"missing expression at "+age);
            var growth = new TissueAdaptation(UPRIGHT,f,age,0,5,0,.1F);
            assertTrue(growth.stage()>=previous && growth.stage()<=1);
            previous = growth.stage();
            if (age==12_000) {
                assertEquals(0,growth.stage(),1e-6);
                assertTrue(cells(growth,BODY,8,12,4).isEmpty());
                assertEquals(1,growth.pose(BODY,8,12,4,false).sx(),1e-6);
            } else assertFalse(cells(growth,BODY,8,12,4).isEmpty());
        }
        assertEquals(1,previous,1e-5);
        assertNull(TissueLineage.derive("minecraft:cow",72,24_000,TissueCore.JAW,TissueInheritance.EMPTY));
        assertNull(TissueLineage.derive("minecraft:cow",72,24_000,TissueCore.JAW,source(3600)));
        assertNotNull(TissueLineage.derive("minecraft:cow",72,24_000,TissueCore.JAW,source(0)));
    }

    @Test void repeatedSamplesAgreeButACompleteDonorChangesTheSameReceiver() {
        long age=30_000;
        var hungry = lineage(age,TissueInheritance.EMPTY);
        assertEquals(hungry,lineage(age,source(3600)));
        var loaded = lineage(age,source(0));
        assertTrue(loaded.radial()>hungry.radial() && loaded.load()>hungry.load());
        var a = new TissueAdaptation(MANTLE,hungry,age,.8F,11,.5F,.25F);
        var b = new TissueAdaptation(MANTLE,loaded,age,.8F,11,.5F,.25F);
        var repeat = new TissueAdaptation(MANTLE,lineage(age,source(0)),age,.8F,11,.5F,.25F);
        assertTrue(b.stage()>a.stage());
        assertNotEquals(cells(a,BODY,8,10,8),cells(b,BODY,8,10,8));
        assertEquals(cells(b,BODY,8,10,8),cells(repeat,BODY,8,10,8));
        assertEquals(b.pose(BODY,8,10,8,false),repeat.pose(BODY,8,10,8,false));
    }

    @Test void supportsKeepNativeHeightAndLinkedFeetAreNotRebound() {
        var plan = analyze(List.of(new Node("body",-1,0,0,0,8,8,9),
                new Node("leftThigh",0,2,5,0,3,9,3),new Node("leftLeg",1,2,9,0,2,4,2),
                new Node("rightThigh",0,-2,5,0,3,9,3),new Node("rightLeg",3,-2,9,0,2,4,2)),"ground");
        assertEquals(2,plan.legs());
        var legs = plan.joints().stream().filter(j->j.role()==LEG).toList();
        assertEquals(List.of(1,3),legs.stream().map(Joint::index).toList());
        for (var mode:List.of(UPRIGHT,QUADRUPED,MANY_LEGGED,WINGED)) for (var leg:legs) {
            var growth=grown(mode,0,7,1);
            var pose=growth.pose(leg,3,9,3,false);
            assertEquals(1,pose.sy(),1e-6,mode.name());
            assertEquals(0,pose.pitch(),1e-6);
            assertEquals(0,pose.roll(),1e-6);
            var parts=cells(growth,leg,3,9,3);
            if(mode==WINGED) assertTrue(parts.isEmpty());
            else assertFalse(parts.isEmpty());
            for(var part:parts) assertTrue(part.bottom()>-4.5,()->"second sole "+part);
        }
        assertTrue(grown(WINGED,0,7,1).pose(legs.get(0),8,2,3,false).sy()>1);
    }

    @Test void wingArmTentacleAndFinUseDistinctMotion() {
        int side = lineage(OLD,TissueInheritance.EMPTY).side();
        var wing = new Joint(2,WING,side,0);
        var arm = new Joint(3,ARM,side,0);
        var tip = new Joint(4,TENTACLE,side,0);
        var fin = new Joint(5,FIN,side,0);
        var flap = grown(WINGED,0,0,0);
        assertNotEquals(flap.pose(wing,9,0,4,false).roll(),grown(WINGED,0,8,0).pose(wing,9,0,4,false).roll());
        assertFalse(cells(flap,wing,9,0,4).isEmpty());
        var reach = grown(UPRIGHT,0,3,1);
        assertTrue(reach.pose(arm,3,10,3,false).pitch()<grown(UPRIGHT,0,3,0).pose(arm,3,10,3,false).pitch());
        assertTrue(reach.pose(arm,3,10,3,false).sy()>reach.pose(new Joint(6,ARM,-side,1),3,10,3,false).sy());
        var pulse = grown(MANTLE,1,0,1);
        assertTrue(pulse.pose(tip,2,9,2,false).sy()>grown(MANTLE,1,0,0).pose(tip,2,9,2,false).sy());
        assertNotEquals(pulse.pose(tip,2,9,2,false).roll(),pulse.pose(new Joint(7,TENTACLE,side,1),2,9,2,false).roll());
        assertFalse(cells(pulse,tip,2,9,2).isEmpty());
        var swim = grown(SWIMMER,1,0,0);
        assertTrue(swim.pose(fin,5,0,2,false).sx()>grown(SWIMMER,0,0,0).pose(fin,5,0,2,false).sx());
        assertNotEquals(swim.pose(fin,5,0,2,false).roll(),grown(SWIMMER,1,8,0).pose(fin,5,0,2,false).roll());
        for(var joint:List.of(fin,new Joint(6,TAIL,0,0))) {
            assertFalse(cells(swim,joint,0,4,5).isEmpty());
            assertFalse(cells(swim,joint,4,0,5).isEmpty());
        }
    }

    @Test void equipmentAndClosedShellLeaveFaceAndBodyRegistrationIntact() {
        var standing=grown(UPRIGHT,0,4,1);
        assertEquals(IDENTITY,standing.pose(BODY,8,12,4,true));
        assertEquals(IDENTITY,standing.pose(FACE,8,8,8,true));
        assertNotEquals(IDENTITY,standing.pose(BODY,8,12,4,false));
        var shell=grown(SHELLED,0,4,1);
        assertEquals(IDENTITY,shell.pose(FACE,6,6,6,false));
        assertTrue(cells(shell,FACE,6,6,6).isEmpty());
        assertTrue(cells(standing,new Joint(3,SKIP,0,0),8,8,8).isEmpty());
    }

    @Test void flatPlanesProduceOnlySolidMembranesAndNeverDegenerateLimbs() {
        var flap=grown(WINGED,0,2,0);
        var swim=grown(SWIMMER,1,2,0);
        var stand=grown(UPRIGHT,0,2,0);
        for(var axes:new float[][]{{0,4,6},{5,0,3},{5,4,0}}) {
            for(var role:List.of(WING,FIN,TAIL)) {
                var rig=role==WING?flap:swim;
                assertFalse(cells(rig,new Joint(1,role,1,0),axes[0],axes[1],axes[2]).isEmpty());
            }
            for(var role:List.of(LEG,ARM,TENTACLE,SEGMENT)) {
                assertTrue(cells(stand,new Joint(1,role,1,0),axes[0],axes[1],axes[2]).isEmpty());
            }
        }
    }

    @Test void bodyPlansAndExtremeAcceptedProportionsProduceFiniteLocalBoxes() {
        float[][] shapes={{2,14,2},{12,2,3},{1,1,16},{.5F,.5F,.5F},{48,30,28}};
        for(var mode:Mode.values()) if(mode!=PRESERVE) for(var role:Role.values()) {
            for(int side:new int[]{-1,1}) for(var shape:shapes) {
                var joint=new Joint(2,role,side,0);
                var growth=grown(mode,1,12,1);
                var p=growth.pose(joint,shape[0],shape[1],shape[2],false);
                for(float scale:new float[]{p.sx(),p.sy(),p.sz()}) assertTrue(scale>=.7F && scale<=1.75F);
                for(float angle:new float[]{p.pitch(),p.yaw(),p.roll()}) assertTrue(Math.abs(angle)<.6F);
                cells(growth,joint,shape[0],shape[1],shape[2]);
            }
        }
    }
}
