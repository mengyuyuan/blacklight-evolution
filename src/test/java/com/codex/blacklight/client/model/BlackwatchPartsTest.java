package com.codex.blacklight.client.model;

import java.util.List;
import java.util.Map;
import net.minecraft.client.model.geom.ModelPart;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BlackwatchPartsTest {
    @Test void shadowPreservesNarrowBarrelsAndBroadMagazines(){
        var sides=java.util.EnumSet.allOf(net.minecraft.core.Direction.class);
        assertFalse(BlackwatchParts.fitting(new ModelPart.Cube(0,0,0,0,0,.5F,.5F,5,0,0,0,false,64,64,sides)));
        assertFalse(BlackwatchParts.fitting(new ModelPart.Cube(0,0,0,0,0,2,2,1,0,0,0,false,64,64,sides)));
        assertTrue(BlackwatchParts.fitting(new ModelPart.Cube(0,0,0,0,0,.5F,1,2,0,0,0,false,64,64,sides)));
    }

    @Test void aShadowSampleBelongsToOnePassOfOneActor(){
        var a=new BlackwatchModel.ShadowSample();
        var b=new BlackwatchModel.ShadowSample();
        var pose=BlackwatchRigPose.solve(.2,.1,false,.3,1);
        a.store(33,3,.2F,.5F,12,4,pose);
        assertNull(b.take(33,3,.2F,.5F,12,4));
        assertSame(pose,a.take(33,3,.2F,.5F,12,4));
        assertNull(a.take(33,3,.2F,.5F,12,4));
    }
    @Test void aNewFrameOrReposedSoldierCannotConsumeAStaleShadow(){
        var sample=new BlackwatchModel.ShadowSample();
        var pose=BlackwatchRigPose.solve(-.2,.1,true,0,1);
        for(int field=0;field<6;field++){
            sample.store(3,1,2,3,4,5,pose);
            assertNull(sample.take(field==0?4:3,field==1?2:1,field==2?3:2,field==3?4:3,field==4?5:4,field==5?6:5));
            assertNull(sample.take(3,1,2,3,4,5));
        }
        sample.store(0,1,2,3,4,5,pose);
        assertNull(sample.take(0,1,2,3,4,5));
    }

    @Test void scaledPosesKeepTheNativeNormalisationFlag(){
        var part=new ModelPart(List.of(),Map.of());
        var stack=new com.mojang.blaze3d.vertex.PoseStack();
        part.xRot=.3F;
        assertTrue(BlackwatchParts.reusablePose(stack,part));
        part.zScale=.2F;
        assertFalse(BlackwatchParts.reusablePose(stack,part));
        part.zScale=1F;
        stack.scale(1F,2F,-.5F);
        assertFalse(BlackwatchParts.reusablePose(stack,part));
    }

    @Test void onlyUntransformedPartsMayUseTheirParentMatrix(){
        var part=new ModelPart(List.of(),Map.of());
        assertTrue(BlackwatchParts.identity(part));
        part.xScale=-1;
        assertFalse(BlackwatchParts.identity(part));
        part.xScale=1;
        part.zRot=.0001F;
        assertFalse(BlackwatchParts.identity(part));
        part.zRot=0;part.y=-3F;
        assertFalse(BlackwatchParts.identity(part));
        part.y=0;part.zScale=.99F;
        assertFalse(BlackwatchParts.identity(part));
    }
}
