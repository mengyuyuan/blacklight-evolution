package com.codex.blacklight.infection;

import java.util.List;
import java.util.Arrays;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static com.codex.blacklight.infection.TissueMorphogenesis.*;
import static org.junit.jupiter.api.Assertions.*;

class TissueContourTest {
    private static final V UP=new V(0,0,1), FRONT=new V(0,-1,0), RIGHT=new V(1,0,0);
    private static final Bone BODY=new Bone("body",0,new Box(new V(-6,-9,-5),new V(6,9,5)),
            UP,FRONT,RIGHT,new V(0,0,0));
    private static void connected(float[] posed){
        assertEquals(0,posed.length%48);
        for(int i=24;i+24<posed.length;i+=48)
            for(int j=0;j<24;j++)assertEquals(posed[i+j],posed[i+j+24],.00001F);
    }

    @Test void exposedContoursStayJoinedThroughoutAHeartbeatOrVascularPulse(){
        CompoundTag state=new CompoundTag();state.putLong("Started",1);
        for(var core:List.of(TissueCore.HEART,TissueCore.VASCULAR)){
            for(var mesh:functional(core,BODY,1,42)){
                var original=mesh.stages()[2]; boolean moved=false;
                for(float time=0;time<40;time+=.5F){
                    var posed=original.clone();
                    if(core==TissueCore.HEART)TissueVitalMotion.module(posed,BODY,core,state,time);
                    else TissueVascular.pulse(posed,state,time);
                    connected(posed);
                    moved|=!Arrays.equals(original,posed);
                    assertArrayEquals(Arrays.copyOf(original,24),Arrays.copyOf(posed,24),0);
                }
                assertTrue(moved);
            }
        }
    }

    @Test void rotatedTrunkHasAVisibleProfileAndBuriedRoots(){
        for(var core:List.of(TissueCore.GIZZARD,TissueCore.FERMENT,TissueCore.HEART,
                TissueCore.VASCULAR,TissueCore.OSTEODERM,TissueCore.NACRE)){
            var modules=functional(core,BODY,1,42);assertFalse(modules.isEmpty());
            for(var mesh:modules){
                var v=mesh.stages()[2];connected(v);float furthest=0;
                for(int j=0;j<3;j++){
                    float base=0;
                    for(int k=j;k<24;k+=3)base+=v[k]*.125F;
                    float limit=BODY.box().span(j)*.5F;
                    assertTrue(Math.abs(base)<limit,mesh.name());
                    for(int k=j;k<v.length;k+=3)furthest=Math.max(furthest,Math.abs(v[k])/limit);
                }
                assertTrue(furthest>1.12F&&furthest<2.25F,mesh.name());
            }
        }
    }

    @Test void newOrgansKeepSixFlatFacesPerStepEvenWhenPulsing(){
        int checked=0;
        for(var core:TissueCore.values()){
            if(!blockContour(core))continue;
            int role=core==TissueCore.TENDON?4:core==TissueCore.GILL_LAMELLA||core==TissueCore.GILL_RAKER?1:0;
            var socket=new Bone("fixture",role,BODY.box(),UP,FRONT,RIGHT,new V(0,0,0));
            var shapes=functional(core,socket,1,42);
            assertFalse(shapes.isEmpty());
            for(var shape:shapes){
                var state=new CompoundTag();state.putLong("Started",1);state.putString("Route","GILL");
                for(float time:new float[]{0,7,18}){
                    float[] data=shape.stages()[2].clone();
                    if(core.vital())TissueVitalMotion.module(data,socket,core,state,time);
                    if(core.colonial())TissueVascular.pulse(data,state,time);
                    if(core.digestive())TissueDigestiveMotion.apply(data,socket,core,time,true,.6F);
                    if(core==TissueCore.TENDON)TissueFunctionalMotion.apply(data,socket,shape.name(),core,time,0);
                    blockSteps(data);
                    assertEquals(data.length/48*6,shape.faces().length);
                    for(float[] face:shape.faces()){
                        int fixed=0;
                        for(int a=0;a<3;a++){
                            float low=Float.POSITIVE_INFINITY,high=Float.NEGATIVE_INFINITY;
                            for(int i=0;i<4;i++){
                                float point=data[3*(int)face[i]+a];
                                assertTrue(Float.isFinite(point));
                                low=Math.min(low,point);high=Math.max(high,point);
                            }
                            if(high==low)fixed++;
                        }
                        assertEquals(1,fixed,shape.name());
                    }
                }
            }
            checked++;
        }
        assertEquals(9,checked);
    }
}
