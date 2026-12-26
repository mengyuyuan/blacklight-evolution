package com.codex.blacklight.gametest;

import com.codex.blacklight.movement.*;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.power.PowerForm;
import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Feed actual directional inputs into the shared contact solver, then move the full player box. */
@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class ParkourApproachGameTest {
    private static final WallTraversal.Input RUN = new WallTraversal.Input(1, 0, true, false, false);

    private static ServerPlayer track(GameTestHelper h, double x, double z) {
        for (int i=1; i<=9; i++) for (int j=1; j<=9; j++) {
            h.setBlock(i, 1, j, Blocks.STONE);
            for (int y=2; y<=7; y++) h.setBlock(i, y, j, Blocks.AIR);
        }
        var p=FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.randomUUID(), "terrain-run"));
        p.getAttribute(net.minecraftforge.common.ForgeMod.STEP_HEIGHT_ADDITION.get()).setBaseValue(.4);
        p.setPos(h.absoluteVec(new Vec3(x,2,z)));
        p.setOnGround(true);
        p.setYRot(0);
        p.tickCount=100;
        p.setDeltaMovement(0,-.08,1.04);
        return p;
    }

    private static WallTraversal.Frame step(ServerPlayer p, WallTraversal wall, WallTraversal.Input input) {
        return wall.tick(input,WallContacts.sample(p,wall,input),p.getY(),
                p.getDeltaMovement().horizontalDistance(),.36,1);
    }

    @GameTest(template="wall_test",timeoutTicks=30)
    public static void isolatedBlockUsesGroundStepEvenWithSprintInput(GameTestHelper h) {
        var p=track(h,5.5,4.64);
        h.setBlock(5,2,5,Blocks.STONE);
        double feet=p.getY();
        var f=step(p,new WallTraversal(),RUN);
        h.assertTrue(!f.handled(),"Single block captured sprint as "+f.mode());
        p.move(MoverType.SELF,p.getDeltaMovement());
        h.assertTrue(!p.horizontalCollision && Math.abs(p.getY()-feet-1)<1e-5,"Ordinary step must clear a lone cube");
        h.succeed();
    }

    @GameTest(template="wall_test",timeoutTicks=30)
    public static void platformProbeUsesSameHeightAsActualMovement(GameTestHelper h) {
        var p=track(h,5.5,4.64);
        h.setBlock(5,2,5,Blocks.STONE);
        h.setBlock(5,2,6,Blocks.STONE);
        h.assertTrue(TerrainTraversal.canStepPast(p,new Vec3(0,0,1),.72),"Probe omitted active step height");
        var f=step(p,new WallTraversal(),RUN);
        h.assertTrue(!f.handled(),"Platform treated as "+f.mode());
        h.succeed();
    }

    @GameTest(template="wall_test",timeoutTicks=30)
    public static void diagonalInputSkimsBothSidesOfAWall(GameTestHelper h) {
        var p=track(h,5.5,3);
        for (int z=2;z<=8;z++) for (int y=2;y<=6;y++) {
            h.setBlock(4,y,z,Blocks.STONE);
            h.setBlock(6,y,z,Blocks.STONE);
        }
        for (int side : new int[]{-1,1}) {
            p.setPos(h.absoluteVec(new Vec3(5.5+side*.18,2,3.5)));
            p.setOnGround(true);
            p.setYRot(-45*side);
            var input=new WallTraversal.Input(1,side,true,false,false);
            var f=step(p,new WallTraversal(),input);
            h.assertTrue(!f.handled(),"Camera latched side wall despite clear lane, side="+side+" mode="+f.mode());
            double start=p.getZ();
            p.move(MoverType.SELF,new Vec3(0,-.08,1.04));
            h.assertTrue(p.getZ()>start+1 && !p.horizontalCollision,"Shoulder did not clear");
        }
        h.succeed();
    }

    @GameTest(template="wall_test",timeoutTicks=30)
    public static void fenceApproachLiftsBeforeTheFirstCollision(GameTestHelper h) {
        var p=track(h,5.5,3.12);
        h.setBlock(5,2,5,Blocks.OAK_FENCE);
        var wall=new WallTraversal();
        double start=p.getZ();
        for (int i=0;i<8;i++) {
            var f=step(p,wall,RUN);
            if (!f.handled() && i>=4) break;
            h.assertTrue(f.mode()==WallTraversal.Mode.PARKOUR,"Missed early fence crossing at tick "+i+" mode="+f.mode());
            h.assertTrue(f.z()>.40 && f.z()<=1.04+1e-6,"Stalled or accelerated at tick "+i+" speed="+f.z());
            p.setDeltaMovement(f.x(),f.y(),f.z());
            p.setOnGround(false);
            p.move(MoverType.SELF,p.getDeltaMovement());
            h.assertTrue(!p.horizontalCollision,"Ran into fence at tick "+i);
            p.tickCount++;
        }
        h.assertTrue(p.getZ()>start+2.9,"Player did not clear the fence");
        h.succeed();
    }

    @GameTest(template="wall_test",timeoutTicks=30)
    public static void shoulderFindsThinFenceAndStoneWallWithoutATorsoHit(GameTestHelper h) {
        var p=track(h,5.16,3.12);
        for (var block : new net.minecraft.world.level.block.Block[]{Blocks.OAK_FENCE,Blocks.COBBLESTONE_WALL}) {
            h.setBlock(5,2,5,block);
            var frame=step(p,new WallTraversal(),RUN);
            h.assertTrue(frame.mode()==WallTraversal.Mode.PARKOUR && frame.z()>.40,
                    "Shoulder missed "+block+" mode="+frame.mode());
        }
        h.succeed();
    }

    @GameTest(template="wall_test",timeoutTicks=30)
    public static void unsafeLandingsAndLowLeavesNeverAuthorizeAutomaticCrossings(GameTestHelper h) {
        var p=track(h,5.5,3.12);
        h.setBlock(5,2,5,Blocks.OAK_FENCE);
        for(int z=6;z<=9;z++) h.setBlock(5,1,z,Blocks.AIR);
        h.assertTrue(!step(p,new WallTraversal(),RUN).handled(),"Auto-vaulted over a pit");
        for(int z=6;z<=9;z++) h.setBlock(5,1,z,Blocks.STONE);
        h.setBlock(5,4,4,Blocks.OAK_LEAVES);
        h.assertTrue(!step(p,new WallTraversal(),RUN).handled(),"Auto-vaulted through a low branch");
        h.setBlock(5,2,5,Blocks.STONE);
        p.setPos(h.absoluteVec(new Vec3(5.5,2,4.64)));
        p.setOnGround(true);
        h.assertTrue(!step(p,new WallTraversal(),RUN).handled(),"Tried to attach to a single cube under a canopy");
        h.succeed();
    }

    @GameTest(template="wall_test",timeoutTicks=30)
    public static void trueFacadesStartAtContactOnly(GameTestHelper h) {
        var p=track(h,5.5,3.12);
        for(int y=2;y<=7;y++) h.setBlock(5,y,5,Blocks.STONE);
        var wall=new WallTraversal();
        h.assertTrue(!step(p,wall,RUN).handled(),"Distant facade pulled the player");
        p.setPos(h.absoluteVec(new Vec3(5.5,2,4.64)));
        p.setOnGround(true);
        h.assertTrue(step(p,wall,RUN).mode()==WallTraversal.Mode.RUN,"Actual tall wall lost wall run");
        h.succeed();
    }

    @GameTest(template="wall_test",timeoutTicks=30)
    public static void inputOrWorldChangesReleasePendingVault(GameTestHelper h) {
        var p=track(h,5.5,3.12);
        h.setBlock(5,2,5,Blocks.OAK_FENCE);
        for(int i=0;i<4;i++) {
            var wall=new WallTraversal();
            p.setYRot(0);
            p.setPos(h.absoluteVec(new Vec3(5.5,2,3.12)));
            p.setOnGround(true);
            p.setDeltaMovement(0,-.08,1.04);
            var f=step(p,wall,RUN);
            h.assertTrue(f.mode()==WallTraversal.Mode.PARKOUR,"No initial crossing");
            p.move(MoverType.SELF,new Vec3(f.x(),f.y(),f.z()));
            var input=RUN;
            if (i==0) input=new WallTraversal.Input(0,0,false,false,false);
            if (i==1) p.setYRot(110);
            if (i==2) input=new WallTraversal.Input(1,0,true,true,false);
            if (i==3) for(int z=6;z<=9;z++) h.setBlock(5,1,z,Blocks.AIR);
            h.assertTrue(!step(p,wall,input).handled() && !wall.attached(),"Stale crossing continued, case="+i);
        }
        h.succeed();
    }

    @GameTest(template="wall_test",timeoutTicks=30)
    public static void diagonalVaultKeepsItsHeadingAndHonorsLandingWidth(GameTestHelper h) {
        var p=track(h,6.9,3.72);
        for(int x=2;x<=8;x++) h.setBlock(x,2,5,Blocks.OAK_FENCE);
        var input=new WallTraversal.Input(1,1,true,false,false);
        p.setDeltaMovement(-.735,-.08,.735);
        var wall=new WallTraversal();
        double x0=p.getX(),z0=p.getZ();
        for (int i=0;i<9;i++) {
            var f=step(p,wall,input);
            if (!f.handled() && i>3) break;
            h.assertTrue(f.mode()==WallTraversal.Mode.PARKOUR && f.x()<0 && f.z()>0,
                    "Diagonal vault rejected or snapped straight, tick="+i+" mode="+f.mode());
            h.assertTrue(Math.abs(f.x()+f.z())<.001,"Diagonal velocity changed direction");
            p.setDeltaMovement(f.x(),f.y(),f.z());
            p.setOnGround(false);
            p.move(MoverType.SELF,p.getDeltaMovement());
            h.assertTrue(!p.horizontalCollision,"Clipped fence on diagonal at "+i);
            p.tickCount++;
        }
        h.assertTrue(p.getZ()>z0+2.2 && p.getX()<x0-2.2,"Did not clear fence diagonally");
        h.succeed();
    }

    private static void enablePrototype(ServerPlayer p) {
        var state=ModAttachments.getData(p, ModAttachments.PLAYER_STATE);
        state.infect();
        state.setPrototypeMode(true);
        state.activate(PowerForm.CLAWS);
        ModAttachments.setData(p, ModAttachments.PLAYER_STATE,state);
        p.setHealth(p.getMaxHealth());
        PrototypeMovementSystem.acceptInput(p,false,false,1,0,true,false);
    }

    private static void tickMotor(ServerPlayer p) {
        PrototypeMovementSystem.onPlayerTick(new net.minecraftforge.event.TickEvent.PlayerTickEvent(net.minecraftforge.event.TickEvent.Phase.END,p));
    }

    @GameTest(template="wall_test",timeoutTicks=30)
    public static void villagePathDoesNotAddAClimbToOneBlock(GameTestHelper h) {
        var p=track(h,5.5,4.64);
        h.setBlock(5,1,4,Blocks.DIRT_PATH);
        h.setBlock(5,2,5,Blocks.STONE);
        p.setPos(h.absoluteVec(new Vec3(5.5,1.9375,4.64)));
        p.setOnGround(true);
        p.setDeltaMovement(0,-.08,.68);
        enablePrototype(p);
        tickMotor(p);
        var wall=ModAttachments.getData(p, ModAttachments.MOVEMENT_STATE).wallTraversal();
        h.assertTrue(!wall.attached(),"Village path triggered "+wall.mode());
        double feet=p.getY();
        p.move(MoverType.SELF,p.getDeltaMovement());
        h.assertTrue(!p.horizontalCollision && Math.abs(p.getY()-feet-1.0625)<1e-5,
                "Path rise not resolved by step, climbed "+(p.getY()-feet));
        h.succeed();
    }

    @GameTest(template="wall_test",timeoutTicks=30)
    public static void shallowDescentDoesNotLatchTheNextCurb(GameTestHelper h) {
        var p=track(h,5.5,4.64);
        h.setBlock(5,2,5,Blocks.STONE);
        p.setPos(h.absoluteVec(new Vec3(5.5,2.10,4.64)));
        p.setOnGround(false);
        p.setDeltaMovement(0,-.08,.60);
        ModAttachments.getData(p, ModAttachments.MOVEMENT_STATE).rememberSprintDrive(99,new Vec3(0,0,.90));
        h.assertTrue(TerrainTraversal.sprintSupported(p),"Should be riding the previous stride");
        h.assertTrue(!step(p,new WallTraversal(),RUN).handled(),"Descent latched the next curb");
        h.succeed();
    }

    @GameTest(template="wall_test",timeoutTicks=30)
    public static void fullStrideTransitionsToWallRunWithoutFirstCrashing(GameTestHelper h) {
        var p=track(h,5.5,4.06);
        for(int y=2;y<=7;y++) h.setBlock(5,y,5,Blocks.STONE);
        enablePrototype(p);
        double z=p.getZ();
        tickMotor(p);
        var wall=ModAttachments.getData(p, ModAttachments.MOVEMENT_STATE).wallTraversal();
        h.assertTrue(!wall.attached(),"Started wall run in open space");
        p.move(MoverType.SELF,p.getDeltaMovement());
        h.assertTrue(!p.horizontalCollision && p.getZ()>z+.43,"Hit the wall or stalled, stride="+(p.getZ()-z));
        p.setOnGround(true);
        p.tickCount++;
        tickMotor(p);
        h.assertTrue(wall.mode()==WallTraversal.Mode.RUN && p.getDeltaMovement().y>0,
                "Did not flow into wall run, mode="+wall.mode()+" stride="+(p.getZ()-z));
        h.succeed();
    }

    @GameTest(template="wall_test",timeoutTicks=30)
    public static void staggeredStairsAndFloatingLeavesDoNotBrakeGroundSprint(GameTestHelper h) {
        var p=track(h,5.5,4.06);
        var velocity=p.getDeltaMovement();
        for(int i=0;i<2;i++) {
            h.setBlock(5,2,5,i==0?Blocks.STONE:Blocks.AIR);
            h.setBlock(5,3,5,i==0?Blocks.AIR:Blocks.OAK_LEAVES);
            h.setBlock(5,2,6,Blocks.STONE);
            h.setBlock(5,3,6,Blocks.STONE);
            var stride=TraversalSteering.sprint(p,velocity,1.04,.055,1,0);
            h.assertTrue(Math.abs(stride.z-1.04)<1e-5,"False wall brake at "+i+" speed="+stride.z);
        }
        h.succeed();
    }
}
