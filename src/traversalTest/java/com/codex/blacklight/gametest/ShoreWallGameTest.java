package com.codex.blacklight.gametest;

import com.codex.blacklight.movement.*;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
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

/** A connected low wall at a right-angle return. Beyond it a beach steps down 3 then 4 blocks. */
@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class ShoreWallGameTest {
    private static final WallTraversal.Input RUN=new WallTraversal.Input(1,0,true,false,false);
    private static final double CONTACT=6.98750001192093;
    private static final float YAW=-176.4222F;

    private static ServerPlayer shore(GameTestHelper h, double gap, int drop, double speed) {
        for(int x=1;x<=9;x++) for(int z=1;z<=9;z++) {
            int depth=z>=6 ? 0 : z==5 ? Math.max(0,drop-1) : drop;
            // Sand on a solid bed. No accidental void underneath the test template.
            for(int y=1;y<=11;y++) {
                var block=y>7-depth ? Blocks.AIR : y==7-depth ? Blocks.SAND : Blocks.STONE;
                h.setBlock(x,y,z,z==6 && y<=7 ? Blocks.STONE_BRICKS : block);
            }
        }
        h.setBlock(4,8,6,Blocks.ANDESITE_WALL);
        for (int z=7;z<=9;z++) h.setBlock(4,8,z,Blocks.COBBLESTONE_WALL);
        for (int x=5;x<=9;x++) h.setBlock(x,8,6,Blocks.COBBLESTONE_WALL);
        var p=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.randomUUID(),"shore-runner"));
        p.getAttribute(net.minecraftforge.common.ForgeMod.STEP_HEIGHT_ADDITION.get()).setBaseValue(.4625);
        p.setPos(h.absoluteVec(new Vec3(5.5510589788104,8,CONTACT+gap)));
        p.setOnGround(true);
        p.setYRot(YAW);
        p.tickCount=100;
        p.horizontalCollision=gap==0;
        p.setDeltaMovement(Vec3.directionFromRotation(0,YAW).scale(speed).add(0,-.0784,0));
        return p;
    }

    private static WallTraversal.Frame step(ServerPlayer p, WallTraversal wall, WallTraversal.Input input) {
        return wall.tick(input,WallContacts.sample(p,wall,input),p.getY(),
                p.getDeltaMovement().horizontalDistance(),.36,1);
    }

    private static void moveWithForwardHeld(ServerPlayer p, Vec3 motion) {
        // Vanilla travel adds input even when the parkour motor only asks to lift.
        Vec3 held=Vec3.directionFromRotation(0,p.getYRot()).scale(.023);
        p.setOnGround(false);
        p.setDeltaMovement(motion.add(held));
        p.move(MoverType.SELF,p.getDeltaMovement());
        p.tickCount++;
    }

    private static void cross(GameTestHelper h, ServerPlayer p, double gap) {
        var wall=new WallTraversal();
        double start=p.getZ();
        for(int i=0;i<10;i++) {
            var f=step(p,wall,RUN);
            if(!f.handled() && i>3) break;
            h.assertTrue(f.mode()==WallTraversal.Mode.PARKOUR,
                    "Blocked at shore, tick="+i+" mode="+f.mode()+" after horizontal hit="+p.horizontalCollision);
            moveWithForwardHeld(p,new Vec3(f.x(),f.y(),f.z()));
            h.assertTrue(p.level().noCollision(p),"Entered the wall, tick="+i);
        }
        h.assertTrue(!wall.attached() && start-p.getZ()>gap+1.3,"Motion did not release beyond the rail");
    }

    @GameTest(template="wall_test",timeoutTicks=35)
    public static void standingAgainstShoreWallCanStartAgain(GameTestHelper h) {
        cross(h,shore(h,0,4,0),0);
        h.succeed();
    }

    @GameTest(template="wall_test",timeoutTicks=35)
    public static void sprintClearsWallBeforeDescendingToBeach(GameTestHelper h) {
        cross(h,shore(h,1.53,4,.95),1.53);
        h.succeed();
    }

    @GameTest(template="wall_test",timeoutTicks=35)
    public static void contactWhileLiftingOnFlatGroundDoesNotCancel(GameTestHelper h) {
        cross(h,shore(h,0,0,0),0);
        h.succeed();
    }

    @GameTest(template="wall_test",timeoutTicks=35)
    public static void actualServerMovementCarriesHeldSprintOffTheShoreWall(GameTestHelper h) {
        var p=shore(h,0,4,0);
        var state=ModAttachments.getData(p, ModAttachments.PLAYER_STATE);
        state.infect();
        state.setPrototypeMode(true);
        state.activate(PowerForm.CLAWS);
        ModAttachments.setData(p, ModAttachments.PLAYER_STATE,state);
        p.setHealth(p.getMaxHealth());
        PrototypeMovementSystem.acceptInput(p,false,false,1,0,true,false);
        double z0=p.getZ();
        var wall=ModAttachments.getData(p, ModAttachments.MOVEMENT_STATE).wallTraversal();
        for(int i=0;i<10;i++) {
            PrototypeMovementSystem.onPlayerTick(new net.minecraftforge.event.TickEvent.PlayerTickEvent(net.minecraftforge.event.TickEvent.Phase.END,p));
            if(!wall.attached() && i>3) break;
            h.assertTrue(wall.mode()==WallTraversal.Mode.PARKOUR,"Real motor failed at tick="+i+" mode="+wall.mode());
            moveWithForwardHeld(p,p.getDeltaMovement());
            h.assertTrue(p.level().noCollision(p),"Wall penetration at "+i);
        }
        h.assertTrue(z0-p.getZ()>1.3 && !wall.attached(),"Real motor stalled or never released");
        // Normal collision must still resolve down onto the beach. No teleport to the floor.
        double y=p.getY();
        p.move(MoverType.SELF,new Vec3(0,-7,0));
        h.assertTrue(p.onGround() && y-p.getY()>4 && y-p.getY()<6,"Did not fall onto a supported beach");
        h.succeed();
    }

    @GameTest(template="wall_test",timeoutTicks=35)
    public static void blockedLedgeCannotPullPlayerOverADeepOrHazardousDrop(GameTestHelper h) {
        for(int i=0;i<5;i++) {
            var p=shore(h,0,i==0 ? 6 : 4,0);
            if(i==1) for(int x=1;x<=9;x++) for(int z=1;z<=5;z++) h.setBlock(x,6,z,Blocks.LAVA);
            if(i==2) for(int x=1;x<=9;x++) for(int z=1;z<=5;z++) h.setBlock(x,z==5?4:3,z,Blocks.MAGMA_BLOCK);
            if(i==3) for(int x=1;x<=9;x++) for(int z=1;z<=4;z++)
                for(int y=1;y<=4;y++) h.setBlock(x,y,z,Blocks.AIR);
            if(i==4) h.setBlock(5,10,7,Blocks.OAK_LEAVES);
            var frame=step(p,new WallTraversal(),RUN);
            h.assertTrue(!frame.handled(),"Unverified descent took control, case="+i+" mode="+frame.mode());
        }
        h.succeed();
    }

    @GameTest(template="wall_test",timeoutTicks=35)
    public static void releaseOrANewBlockCancelsThePressedLift(GameTestHelper h) {
        for(int i=0;i<5;i++) {
            var p=shore(h,0,4,0);
            var wall=new WallTraversal();
            var f=step(p,wall,RUN);
            h.assertTrue(f.handled(),"Missing first lift at the rail");
            moveWithForwardHeld(p,new Vec3(f.x(),f.y(),f.z()));
            var input=RUN;
            if(i==0) input=new WallTraversal.Input(0,0,false,false,false);
            if(i==1) input=new WallTraversal.Input(1,0,true,true,false);
            if(i==2) input=new WallTraversal.Input(1,0,true,false,true);
            if(i==3) p.setYRot(5);
            if(i==4) h.setBlock(5,10,7,Blocks.STONE);
            var stopped=step(p,wall,input);
            h.assertTrue(!wall.attached() && stopped.mode()==WallTraversal.Mode.NONE,"Lift continued after cancellation, case="+i);
        }
        h.succeed();
    }
}
