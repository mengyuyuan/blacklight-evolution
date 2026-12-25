package com.codex.blacklight.client.renderer;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RagdollWallContactTest {
    @Test void downwardProbeStartingInsideWallDoesNotClimbIt(){
        var p=new Vec3(.4,.7,.5);
        assertFalse(RagdollTerrainSupport.topSurface(new BlockHitResult(p,Direction.UP,BlockPos.ZERO,true)));
        assertFalse(RagdollTerrainSupport.topSurface(new BlockHitResult(p,Direction.NORTH,BlockPos.ZERO,false)));
        assertFalse(RagdollTerrainSupport.topSurface(BlockHitResult.miss(p,Direction.UP,BlockPos.ZERO)));
    }

    @Test void preservesOrdinaryFloorAndSlabResponses(){
        for(double y:new double[]{.5,1}){
            var p=new Vec3(.5,y,.5);
            assertTrue(RagdollTerrainSupport.topSurface(new BlockHitResult(p,Direction.UP,BlockPos.ZERO,false)));
        }
    }
}
