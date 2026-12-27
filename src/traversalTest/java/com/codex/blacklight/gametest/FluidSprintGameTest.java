package com.codex.blacklight.gametest;

import com.codex.blacklight.movement.PrototypeMovementSystem;
import com.codex.blacklight.movement.WaterRunning;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class FluidSprintGameTest {
    private static ServerPlayer runner(GameTestHelper h, int level) {
        var state = Blocks.LAVA.defaultBlockState().setValue(LiquidBlock.LEVEL, level);
        for (int x=3; x<=7; x++) for (int z=1; z<=9; z++) {
            h.setBlock(x, 1, z, Blocks.LAVA);
            h.setBlock(x, 2, z, state);
            for (int y=3; y<=6; y++) h.setBlock(x, y, z, Blocks.AIR);
        }
        var p = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.randomUUID(), "LavaSprint"));
        var power = ModAttachments.getData(p, ModAttachments.PLAYER_STATE);
        power.infect();
        power.setPrototypeMode(true);
        p.setPos(h.absoluteVec(new Vec3(5.5, 3.18, 2.5)));
        p.baseTick();
        p.setSprinting(true);
        PrototypeMovementSystem.acceptInput(p, false, false, 1, 0, true, false);
        return p;
    }

    private static void runAcross(GameTestHelper h, int level) {
        var p=runner(h, level);
        var pos=h.absolutePos(new BlockPos(5,2,2));
        double y=pos.getY()+h.getLevel().getFluidState(pos).getHeight(h.getLevel(),pos);
        double z=p.getZ();
        for(int i=0; i<6; i++) {
            p.move(MoverType.SELF,new Vec3(0, i==0 ? -1 : -.08, .90));
            p.baseTick();
            h.assertTrue(p.onGround() && WaterRunning.onSurface(p) && !p.isInLava(),
                    "sprint lost support on step "+i+" at "+p.getY());
            h.assertTrue(Math.abs(p.getY()-y)<.005 && !p.isOnFire(),"lava should support at its actual surface");
        }
        h.assertTrue(p.getZ()>z+5,"sprint must cross several cells");
        p.setShiftKeyDown(true);
        p.move(MoverType.SELF,new Vec3(0,-.35,0));
        p.baseTick();
        h.assertTrue(p.getY()<y-.20 && p.isInLava() && !WaterRunning.riseToSurface(p),
                "sneaking must release support and restore normal lava contact");
        h.succeed();
    }

    @GameTest(template="wall_test", timeoutTicks=25)
    public static void lavaSourceSprint(GameTestHelper h) { runAcross(h,0); }

    @GameTest(template="wall_test", timeoutTicks=25)
    public static void shallowLavaSprint(GameTestHelper h) { runAcross(h,2); }

    @GameTest(template="wall_test", timeoutTicks=25)
    public static void lavaRiseRequiresInputAndClearance(GameTestHelper h) {
        var p=runner(h,0);
        p.setPos(h.absoluteVec(new Vec3(5.5,1.98,2.5)));
        p.baseTick();
        h.assertTrue(WaterRunning.submerged(p) && !WaterRunning.canRun(p), "no floor inside a lava column");
        PrototypeMovementSystem.acceptInput(p,false,false,1,0,true,false);
        h.setBlock(5,4,2,Blocks.STONE);
        WaterRunning.riseToSurface(p);
        h.assertTrue(p.getDeltaMovement().y<=0,"a ceiling must block ascent");
        h.setBlock(5,4,2,Blocks.AIR);
        h.assertTrue(WaterRunning.riseToSurface(p) && p.getDeltaMovement().y>0,"forward sprint rises in lava");
        PrototypeMovementSystem.acceptInput(p,false,false,0,0,false,false);
        h.assertTrue(!WaterRunning.riseToSurface(p),"idle cannot rise");
        h.succeed();
    }

    @GameTest(template="wall_test", timeoutTicks=25)
    public static void fallingLavaAndOrdinaryPlayersGetNoSupport(GameTestHelper h) {
        var p=runner(h,8);
        var pos=h.absolutePos(new BlockPos(5,2,2));
        h.assertTrue(!WaterRunning.surface(h.getLevel(),pos,h.getLevel().getFluidState(pos)),"lavafall must stay passable");
        h.setBlock(5,2,2,Blocks.LAVA);
        ModAttachments.getData(p, ModAttachments.PLAYER_STATE).setPrototypeMode(false);
        p.move(MoverType.SELF,new Vec3(0,-.85,0));
        h.assertTrue(!WaterRunning.canRun(p) && p.getY()<pos.getY()+.6,"ordinary sprint cannot stand on lava");
        h.succeed();
    }
}
