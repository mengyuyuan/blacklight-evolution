package com.codex.blacklight.combat;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class SpikeLaunchGameTest {
    private static Cow cow(GameTestHelper h,BlockPos base,boolean passive) {
        var level=h.getLevel();
        var at=Vec3.atBottomCenterOf(base.above());
        for(int x=-2;x<=2;x++)for(int z=-2;z<=4;z++)
            level.setBlock(base.offset(x,0,z),Blocks.STONE.defaultBlockState(),2);
        var cow=EntityType.COW.create(level);
        cow.setNoAi(passive);
        cow.setPos(at);
        cow.setOnGround(true);
        level.addFreshEntity(cow);
        h.assertTrue(GroundSpikePin.catchMob(cow,at,18,0,null,0,at.add(0,0,-1),1F),"failed to pin");
        GroundSpikePin.watchLanding(cow);
        return cow;
    }

    @GameTest(template="wall_test",timeoutTicks=85,batch="spike_release")
    public static void heldThenThrownAndSettles(GameTestHelper h) {
        var base=h.absolutePos(new BlockPos(2,10,4));
        var normal=cow(h,base,false);
        var passive=cow(h,base.offset(5,0,0),true);
        var at=normal.position();
        h.runAfterDelay(5,()->h.assertTrue(GroundSpikePin.held(normal)&&normal.getY()>at.y+.2,"no pin rise"));
        h.runAfterDelay(16,()->{
            for(var mob:java.util.List.of(normal,passive)){
                h.assertTrue(!GroundSpikePin.held(mob)&&mob.getY()>at.y+.7&&mob.getZ()>at.z+.25,
                        "missing vertical or radial impulse: "+mob.position()+" at "+at+" tick "+mob.tickCount);
            }
        });
        h.runAfterDelay(34,()->{
            h.assertTrue(!ImpactControl.stunned(normal)&&!normal.isNoAi(),"extended stun");
            h.assertTrue(passive.isNoAi()&&passive.onGround()&&Math.abs(passive.getY()-at.y)<.01,"passive body did not settle");
            normal.discard();passive.discard();h.succeed();
        });
    }

    @GameTest(template="wall_test",timeoutTicks=60,batch="spike_interrupt")
    public static void interruptionAndCeiling(GameTestHelper h) {
        var base=h.absolutePos(new BlockPos(2,10,4));
        var cancelled=cow(h,base,true);
        var low=cow(h,base.offset(5,0,0),true);
        var at=cancelled.position();
        for(int z=-1;z<=3;z++)h.getLevel().setBlock(base.offset(5,3,z),Blocks.STONE.defaultBlockState(),2);
        h.runAfterDelay(5,()->ImpactControl.cancel(cancelled));
        h.runAfterDelay(15,()->{
            h.assertTrue(!GroundSpikePin.held(cancelled)&&cancelled.position().distanceToSqr(at)<.01,"cancelled launch fired");
            h.assertTrue(low.getBoundingBox().maxY<=at.y+2.001&&low.getY()>=at.y-.01,"passed through ceiling or floor");
            cancelled.discard();low.discard();h.succeed();
        });
    }
}
