package com.codex.blacklight.gametest.vehicle;

import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.vehicle.VehicleDefinition;
import com.codex.blacklight.registry.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Real survival-player movement through the empty space below an articulated barrel. */
@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class VehicleContactGameTest {
    @GameTest(template="blackwatch_arena",batch="vehicle6contact",timeoutTicks=120)
    public static void actualPlayerWalksUnderSidewaysBarrelWithoutAnEnvelopeWall(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,731000);
        VehicleTestReadiness.run(h,f,()->{
            MilitaryVehicle tank=ModEntities.MILITARY_TANK.get().create(f.level);
            f.entities.add(tank);
            tank.setPos(f.x+.5,81,.5);tank.setYRot(0);
            // Keep the complete schema, HP and inventory. Only choose a legal saved articulation.
            var saved=tank.saveWithoutId(new CompoundTag());
            saved.putFloat("VehicleTurretYaw",90);saved.putFloat("VehicleGunPitch",0);
            tank.load(saved);tank.setPos(f.x+.5,81,.5);
            h.assertTrue(tank.health()==tank.maxHealth()&&Math.abs(tank.turretYaw()-90)<.001&&tank.gunPitch()==0,
                    "fixture loads a complete valid tank save with a sideways horizontal barrel");
            h.assertTrue(f.level.addFreshEntity(tank),"fixture adds the real tank to the already ticking level");

            var player=MilitaryVehicleGameTest.mockPlayer(h);f.entities.add(player);
            player.setGameMode(GameType.SURVIVAL);player.setPos(tank.getX()+7,80,tank.getZ());
            h.assertTrue(!player.noPhysics&&!player.isSpectator()&&!player.getAbilities().flying&&!player.isPassenger(),
                    "fixture uses an ordinary unmounted survival player with native collision enabled");
            Vec3 start=player.position(),motion=new Vec3(-3,0,0),expected=start.add(motion);
            var destination=player.getBoundingBox().move(motion);
            var route=player.getBoundingBox().expandTowards(motion);
            lowerWalkway(f,route);
            var breech=tank.definition().mountWorld("breech_primary",
                    new VehicleDefinition.Vec3(tank.getX(),tank.getY(),tank.getZ()),0,90,0);
            h.assertTrue(player.getBoundingBox().minX>tank.getBoundingBox().maxX,
                    "fixture starts the entire player outside the total body-plus-barrel bounding box");
            h.assertTrue(destination.intersects(tank.getBoundingBox())
                            &&destination.minX>tank.getX()+tank.definition().width()/2+.5
                            &&destination.maxY<breech.y()-tank.definition().barrelRadius()-.4,
                    "fixture destination is inside the broad envelope, outside the full-width body and below the real barrel");
            h.assertTrue(!f.level.getBlockCollisions(player,route.deflate(.00001)).iterator().hasNext(),
                    "fixture walking route contains no terrain obstruction");
            h.assertTrue(f.level.getEntity(tank.getUUID())==tank
                            &&f.level.getEntities((Entity)null,route,entity->entity.is(tank)).stream().anyMatch(entity->entity.is(tank)),
                    "fixture requires the tracked parent or native multipart proxy in the real walking-route query");
            int queriedShapes=f.level.getEntityCollisions(player,route).size();
            // Fifteen ordinary walking-sized moves; no collision override, teleport or custom resolver.
            for(int step=0;step<15;step++)player.move(MoverType.SELF,new Vec3(-.2,0,0));
            h.assertTrue(player.position().distanceTo(expected)<.001,
                    "native survival-player move must reach empty ground below the sideways barrel; start="+start
                            +" expected="+expected+" actual="+player.position()+" requestedX=-3 actualX="+(player.getX()-start.x)
                            +" nativeShapes="+queriedShapes+" totalBox="+tank.getBoundingBox()+" playerBox="+player.getBoundingBox());
        });
    }
    @GameTest(template="blackwatch_arena",batch="vehicle6contact",timeoutTicks=120)
    public static void actualPlayerWalksThroughTheEmptyCornerOfADiagonalTank(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,732000);VehicleTestReadiness.run(h,f,()->{
            var tank=tank(h,f,45,0);var player=player(h,f,new Vec3(tank.getX()+6,81,tank.getZ()-3.5));
            Vec3 expected=player.position().add(-3,0,0);
            h.assertTrue(player.getBoundingBox().minX>tank.getBoundingBox().maxX
                            &&player.getBoundingBox().move(-3,0,0).intersects(tank.getBoundingBox()),
                    "diagonal fixture crosses the real broad envelope from outside");
            for(int step=0;step<15;step++)player.move(MoverType.SELF,new Vec3(-.2,0,0));
            h.assertTrue(player.position().distanceTo(expected)<.001,
                    "native player must cross a diagonal hull's empty AABB corner; expected="+expected+" actual="+player.position()+" totalBox="+tank.getBoundingBox());
        });
    }
    @GameTest(template="blackwatch_arena",batch="vehicle6contact",timeoutTicks=120)
    public static void actualFullWidthTankBodyStillStopsNativePlayerMovement(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,733000);VehicleTestReadiness.run(h,f,()->{
            var tank=tank(h,f,0,90);var player=player(h,f,new Vec3(tank.getX()+7,81,tank.getZ()+2));
            for(int step=0;step<30;step++)player.move(MoverType.SELF,new Vec3(-.2,0,0));
            double contact=player.getX()-tank.getX();
            double expected=(MilitaryVehicleGameTest.TANK_WIDTH+player.getBbWidth())/2;
            h.assertTrue(Math.abs(contact-expected)<1e-5&&Math.abs(player.getY()-81)<.001,
                    "native player must stop at the authored tank side; expected contactX="+expected+" actual="+contact+" position="+player.position());
        });
    }
    @GameTest(template="blackwatch_arena",batch="vehicle6contact",timeoutTicks=120)
    public static void actualSidewaysBarrelStopsNativePlayerAtItsRealHeight(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,734000);VehicleTestReadiness.run(h,f,()->{
            var tank=tank(h,f,0,90);
            var muzzle=tank.definition().mountWorld("muzzle_primary",new VehicleDefinition.Vec3(tank.getX(),tank.getY(),tank.getZ()),0,90,0);
            double feetY=muzzle.y()-.1;
            var player=player(h,f,new Vec3(tank.getX()+7,feetY,muzzle.z()));
            var probe=new AABB(muzzle.x()-.05,muzzle.y()-.05,muzzle.z()-.05,muzzle.x()+.01,muzzle.y()+.05,muzzle.z()+.05);
            h.assertTrue(player.getBoundingBox().minX>tank.getBoundingBox().maxX&&probe.minX>tank.getX()+MilitaryVehicleGameTest.TANK_WIDTH/2
                            &&tank.getBoundingBox().intersects(probe)
                            &&f.level.getEntities((Entity)null,probe,entity->entity.is(tank)).stream().anyMatch(entity->entity.is(tank)),
                    "barrel outside the body remains discoverable through the native broad-phase query");
            for(int step=0;step<20;step++)player.move(MoverType.SELF,new Vec3(-.2,0,0));
            double expected=muzzle.x()+player.getBbWidth()/2;
            h.assertTrue(Math.abs(player.getX()-expected)<.08&&Math.abs(player.getY()-feetY)<.001,
                    "real barrel still stops the native airborne body at barrel height; expectedX="+expected+" actual="+player.position());
        });
    }
    @GameTest(template="blackwatch_arena",batch="vehicle6contact",timeoutTicks=120)
    public static void actualPassengerNeverCollidesWithItsOwnParentOrHullPart(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,735000);VehicleTestReadiness.run(h,f,()->{
            var truck=f.truck();var rider=player(h,f,truck.position());
            h.assertTrue(rider.startRiding(truck),"real survival player boards the physical driver seat");truck.positionRider(rider);
            h.assertTrue(rider.getVehicle()==truck&&"driver".equals(truck.seatOf(rider.getUUID())),"actual mounted passenger owns the real seat");
            h.assertTrue(f.level.getEntityCollisions(rider,rider.getBoundingBox().inflate(.05)).stream().allMatch(shape->shape.isEmpty()),
                    "native collision query must exclude the same vehicle's parent and multipart proxy for its actual passenger");
        });
    }
    @GameTest(template="blackwatch_arena",batch="vehicle6contact",timeoutTicks=120)
    public static void actualLongHullStillStopsNativePlayerAcrossTheCenterSection(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,736000);VehicleTestReadiness.run(h,f,()->{
            var truck=f.truck();truck.setPos(f.x+.5,81,15);
            var probe=new net.minecraft.world.phys.AABB(f.x+.4,82,18.5,f.x+.6,82.2,18.6);
            h.assertTrue(((int)Math.floor(truck.getZ())>>4)!=((int)Math.floor(probe.minZ)>>4)
                            &&f.level.getEntities((Entity)null,probe,entity->entity.is(truck)).stream().anyMatch(entity->entity.is(truck))
                            &&f.level.getEntityCollisions(null,probe).stream().anyMatch(shape->!shape.isEmpty()),
                    "native broad and narrow queries must retain the long hull beyond its center's entity section");
            var player=player(h,f,new Vec3(truck.getX(),81,21));
            for(int step=0;step<30;step++)player.move(MoverType.SELF,new Vec3(0,0,-.2));
            double contact=player.getZ()-truck.getZ();
            double expected=(MilitaryVehicleGameTest.TRUCK_LENGTH+player.getBbWidth())/2;
            h.assertTrue(Math.abs(contact-expected)<1e-5,"full truck remains a physical wall across the section boundary; expected contactZ="+expected+" actual="+contact);
        });
    }
    @GameTest(template="blackwatch_arena",batch="vehicle6contactcontract",timeoutTicks=120)
    public static void actualEmptyBarrelSpaceHasNoEntriesAndPassesNativePacketCollisionValidation(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,737000);
        // This fixture's entity-ticking chunks need their real two-ring FULL neighbours.
        // Retain the previous forced-ticket value so the existing close() restores it.
        try{
            for(int cx=((f.x-10)>>4)-2;cx<=((f.x+10)>>4)+2;cx++)for(int cz=-3;cz<=3;cz++){
                long key=net.minecraft.world.level.ChunkPos.asLong(cx,cz);
                f.forced.putIfAbsent(key,f.level.getForcedChunks().contains(key));
                f.level.setChunkForced(cx,cz,true);f.level.getChunk(cx,cz);
            }
        }catch(RuntimeException|Error error){f.close();throw error;}
        VehicleTestReadiness.run(h,f,()->{
            var tank=tank(h,f,0,0);
            var player=player(h,f,new Vec3(tank.getX()-2.5,80,tank.getZ()+6));
            var oldPosition=player.position();var oldBox=player.getBoundingBox();var next=oldPosition.add(.8,0,0);var empty=oldBox.move(.8,0,0);
            lowerWalkway(f,oldBox.expandTowards(.8,0,0));
            h.assertTrue(!oldBox.intersects(tank.getBoundingBox())&&empty.intersects(tank.getBoundingBox())
                            &&empty.minZ>tank.getZ()+tank.definition().length()/2
                            &&empty.maxY<tank.definition().mountWorld("breech_primary",new VehicleDefinition.Vec3(tank.getX(),tank.getY(),tank.getZ()),0,0,0).y()-tank.definition().barrelRadius()-.4,
                    "contract fixture enters only the broad barrel envelope, above real floor and below the physical barrel");
            h.assertTrue(f.level.getEntities((Entity)null,empty,entity->entity.is(tank)).stream().anyMatch(entity->entity.is(tank)),
                    "contract fixture must query the tracked real parent or hull proxy rather than an absent vehicle");
            h.assertTrue(!f.level.getBlockCollisions(player,empty.deflate(.00001)).iterator().hasNext(),
                    "contract fixture has no terrain obstruction at the prospective ordinary player position");
            var contacts=f.level.getEntityCollisions(player,empty);
            h.assertTrue(contacts.isEmpty(),"geometrically empty vehicle space must return zero native collision entries, not an entry containing an empty shape; count="+contacts.size());
            try{
                var validator=net.minecraft.server.network.ServerGamePacketListenerImpl.class.getDeclaredMethod("isPlayerCollidingWithAnythingNew",net.minecraft.world.level.LevelReader.class,net.minecraft.world.phys.AABB.class,double.class,double.class,double.class);
                validator.setAccessible(true);
                boolean rejected=(Boolean)validator.invoke(player.connection,f.level,oldBox,next.x,next.y,next.z);
                h.assertTrue(!rejected,"the actual native movement-packet collision validator must accept the same empty barrel space");
            }catch(ReflectiveOperationException error){throw new net.minecraft.gametest.framework.GameTestAssertException("actual native movement validator must be exercised: "+error);}
            h.assertTrue(player.position().distanceTo(oldPosition)<.000001&&player.getBoundingBox().equals(oldBox),
                    "the actual validator check computes geometry without moving or teleporting the fixture player");
            var body=empty.move(tank.getX()-empty.getCenter().x,tank.getY()-empty.minY,tank.getZ()-empty.getCenter().z);
            var solid=f.level.getEntityCollisions(player,body);
            h.assertTrue(!solid.isEmpty()&&solid.stream().allMatch(shape->!shape.isEmpty()),
                    "the same native query still retains real nonempty full-width body collision");
        });
    }
    // At rest the new horizontal barrel underside is 1.633 blocks above the chassis base.
    // Give the upright player a solid walkway one block lower, only outside the hull footprint.
    private static void lowerWalkway(MilitaryVehicleGameTest.Fixture f,AABB route){
        var first=BlockPos.containing(route.minX,80,route.minZ);
        var last=BlockPos.containing(Math.nextDown(route.maxX),80,Math.nextDown(route.maxZ));
        for(var pos:BlockPos.betweenClosed(first,last)){
            f.level.setBlock(pos.below(),Blocks.STONE.defaultBlockState(),2);
            f.level.setBlock(pos,Blocks.AIR.defaultBlockState(),2);
        }
    }
    private static MilitaryVehicle tank(GameTestHelper h,MilitaryVehicleGameTest.Fixture f,float bodyYaw,float turretYaw){
        var tank=ModEntities.MILITARY_TANK.get().create(f.level);f.entities.add(tank);tank.setPos(f.x+.5,81,.5);tank.setYRot(bodyYaw);
        var saved=tank.saveWithoutId(new CompoundTag());saved.putFloat("VehicleTurretYaw",turretYaw);saved.putFloat("VehicleGunPitch",0);
        tank.load(saved);tank.setPos(f.x+.5,81,.5);
        h.assertTrue(tank.health()==tank.maxHealth()&&Math.abs(tank.turretYaw()-turretYaw)<.001&&f.level.addFreshEntity(tank),"contact fixture loads and tracks a full valid tank pose");
        return tank;
    }
    private static net.minecraft.server.level.ServerPlayer player(GameTestHelper h,MilitaryVehicleGameTest.Fixture f,Vec3 at){
        var player=MilitaryVehicleGameTest.mockPlayer(h);f.entities.add(player);player.setGameMode(GameType.SURVIVAL);player.setPos(at);
        h.assertTrue(!player.noPhysics&&!player.isSpectator()&&!player.getAbilities().flying,"contact fixture retains ordinary player collision");return player;
    }
    private VehicleContactGameTest(){}
}
