package com.codex.blacklight.infection;

import java.util.Arrays;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static com.codex.blacklight.infection.TissueMorphogenesis.*;
import static org.junit.jupiter.api.Assertions.*;

class TissueModuleMotionTest {
    private static final V UP=new V(0,-1,0), FRONT=new V(0,0,-1), RIGHT=new V(1,0,0);
    private static Bone socket(int role) {
        return new Bone("fixture",role,new Box(new V(-4,-6,-3),new V(4,6,3)),UP,FRONT,RIGHT,new V(0,0,0));
    }
    private static float centre(float[] points,int ring,int axis) {
        float sum=0;
        for(int i=ring*24+axis;i<(ring+1)*24;i+=3)sum+=points[i];
        return sum*.125F;
    }
    private static float width(float[] points,int ring) {
        float low=Float.POSITIVE_INFINITY,high=Float.NEGATIVE_INFINITY;
        for(int i=ring*24;i<(ring+1)*24;i+=3) {
            low=Math.min(low,points[i]);high=Math.max(high,points[i]);
        }
        return high-low;
    }
    private static void attached(float[] original,float[] posed) {
        assertArrayEquals(Arrays.copyOf(original,24),Arrays.copyOf(posed,24),0);
        for(float f:posed)assertTrue(Float.isFinite(f));
    }

    @Test void tendonBowsBeforeLaunchAndUnloadsBetweenFixedSockets() {
        var bone=socket(4);var core=TissueCore.TENDON;
        var mesh=functional(core,bone,0,42).get(0);var cycle=TissueOrganCycle.cycle(core);
        float[] source=mesh.stages()[2],original=source.clone();
        int middle=source.length/48;
        for(float time:new float[]{0,cycle.windup(),cycle.contact(),cycle.retract(),cycle.end()}) {
            var v=source.clone();
            TissueFunctionalMotion.apply(v,bone,mesh.name(),core,time,0);
            attached(source,v);
            assertArrayEquals(Arrays.copyOfRange(source,source.length-24,source.length),
                    Arrays.copyOfRange(v,v.length-24,v.length),0);
            float delta=centre(v,middle,2)-centre(source,middle,2);
            if(time==cycle.windup())assertTrue(delta>.1F);
            if(time==cycle.contact())assertTrue(delta<-.05F);
            if(time==cycle.retract())assertTrue(delta>0);
            if(time==0||time==cycle.end())assertArrayEquals(source,v,0);
        }
        assertArrayEquals(original,mesh.stages()[2],0);
    }

    @Test void gillsOpenOutwardInWaterAndMoveBothSidesOfEachJointTogether() {
        var bone=socket(1);var core=TissueCore.GILL_LAMELLA;
        var dry=new CompoundTag();dry.putString("Route","AIR");dry.putBoolean("WetBody",true);
        var wet=new CompoundTag();wet.putString("Route","GILL");
        var pair=functional(core,bone,0,42);assertEquals(2,pair.size());
        for(var mesh:pair) {
            var source=mesh.stages()[2];int last=source.length/24-1;
            var sealed=source.clone();var later=source.clone();var pumping=source.clone();
            TissueVitalMotion.module(sealed,bone,core,dry,0);
            TissueVitalMotion.module(later,bone,core,dry,22);
            TissueVitalMotion.module(pumping,bone,core,wet,22);
            attached(source,sealed);attached(source,pumping);
            assertArrayEquals(sealed,later,0,"wet skin alone cannot open a gill");
            float side=Math.signum(centre(source,0,0));
            assertTrue(side*(centre(pumping,last,0)-centre(sealed,last,0))>.2F);
            for(int i=1;i<last;i+=2)assertEquals(centre(pumping,i,0)-centre(source,i,0),
                    centre(pumping,i+1,0)-centre(source,i+1,0),.00001F);
        }
    }

    @Test void onlyFilteringDrivesTheRakers() {
        var bone=socket(1);var core=TissueCore.GILL_RAKER;
        var state=new CompoundTag();state.putBoolean("Working",true);state.putString("WorkingKind","meat");
        assertFalse(TissueDigestiveMotion.active(core,state));
        state.putString("WorkingKind","filter");assertTrue(TissueDigestiveMotion.active(core,state));
        for(var mesh:functional(core,bone,0,42)) {
            var source=mesh.stages()[2];var a=source.clone();var b=source.clone();
            TissueDigestiveMotion.apply(a,bone,core,2,true,.5F);
            TissueDigestiveMotion.apply(b,bone,core,14,true,.5F);
            attached(source,a);attached(source,b);
            assertFalse(Arrays.equals(a,b));
        }
    }

    @Test void gizzardSqueezesAndFermentationTravelsFromBaseToTip() {
        var bone=socket(0);
        for(var core:new TissueCore[]{TissueCore.GIZZARD,TissueCore.FERMENT}) {
            var source=functional(core,bone,0,42).get(0).stages()[2];
            var a=source.clone();var b=source.clone();int last=a.length/24-1;
            boolean grind=core==TissueCore.GIZZARD;
            float t=(float)(Math.PI*.5+(grind?.6:1.5))/(grind?.34F:.17F);
            TissueDigestiveMotion.apply(a,bone,core,t,true,1);
            TissueDigestiveMotion.apply(b,bone,core,t+(float)Math.PI/(grind?.34F:.17F),true,1);
            attached(source,a);attached(source,b);
            assertTrue(width(a,1)<width(b,1));
            if(grind)assertTrue(width(a,last)<width(b,last)*.9F);
            else assertTrue(width(a,last)>width(b,last));
            var idle=source.clone();var later=source.clone();
            TissueDigestiveMotion.apply(idle,bone,core,0,false,.75F);
            TissueDigestiveMotion.apply(later,bone,core,15,false,.75F);
            assertArrayEquals(idle,later,0);
        }
    }

    @Test void reducingLongClocksNeverIntroducesASeamBetweenTicks() {
        for(var core:new TissueCore[]{TissueCore.GIZZARD,TissueCore.FERMENT,TissueCore.GILL_RAKER,TissueCore.GILL_LAMELLA}) {
            var bone=socket(core==TissueCore.GILL_LAMELLA||core==TissueCore.GILL_RAKER?1:0);
            var original=functional(core,bone,0,42).get(0).stages()[2];
            var a=original.clone();var b=original.clone();
            if(core==TissueCore.GILL_LAMELLA) {
                var state=new CompoundTag();state.putString("Route","WATER");
                TissueVitalMotion.module(a,bone,core,state,TissueVitalMotion.clock(28,.9999F));
                TissueVitalMotion.module(b,bone,core,state,TissueVitalMotion.clock(29,0));
            }else {
                TissueDigestiveMotion.apply(a,bone,core,TissueDigestiveMotion.clock(18,.9999F),true,.9F);
                TissueDigestiveMotion.apply(b,bone,core,TissueDigestiveMotion.clock(19,0),true,.9F);
            }
            assertArrayEquals(a,b,.0001F);
        }
    }
}
