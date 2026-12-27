package com.codex.blacklight.world;

import com.codex.blacklight.registry.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class RootedHiveGrowthGameTest {
    @GameTest(template="wall_test", timeoutTicks=40, batch="rooted_resize")
    public static void resizeAtRootAndStillFall(GameTestHelper h) {
        var level=h.getLevel();
        var base=h.absolutePos(new BlockPos(5,9,5));
        for(int x=-3;x<=3;x++)for(int z=-3;z<=3;z++)
            level.setBlock(base.offset(x,0,z),Blocks.STONE.defaultBlockState(),2);
        // The tip will grow into a nearby block, but its stem must not shift.
        level.setBlock(base.offset(2,2,0),Blocks.STONE.defaultBlockState(),2);
        var root=Vec3.atBottomCenterOf(base.above());
        var hive=ModEntities.BLACKLIGHT_HIVE.get().create(level);
        hive.setPos(root);
        hive.baseTick();
        hive.setOnGround(true);
        hive.setDeltaMovement(0,-.078,0);
        hive.setGrowth(.5F);
        var width=hive.getBbWidth();
        hive.setGrowth(1F);
        h.assertTrue(hive.position().distanceToSqr(root)<1e-8,"hive wandered while growing");
        h.assertTrue(hive.getBbWidth()>width && Math.abs(hive.getBbWidth()-4)<.01
                && Math.abs(hive.getBoundingBox().getYsize()-3.5)<.01,"growth did not resize the body");
        hive.setGrowth(.3F);
        h.assertTrue(hive.getBbWidth()<width && !hive.noPhysics && !hive.isNoGravity(),"invalid shrink or collision flags");
        hive.move(MoverType.SELF,new Vec3(0,-.25,0));
        h.assertTrue(Math.abs(hive.getY()-root.y)<.001,"passed through its support");
        for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)
            level.setBlock(base.offset(x,0,z),Blocks.AIR.defaultBlockState(),2);
        hive.move(MoverType.SELF,new Vec3(0,-.25,0));
        h.assertTrue(hive.getY()<root.y-.2,"ordinary movement remained pinned after resize");
        hive.discard();
        h.succeed();
    }
}
