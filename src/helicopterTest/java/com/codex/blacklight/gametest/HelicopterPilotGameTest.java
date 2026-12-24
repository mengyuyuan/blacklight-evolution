package com.codex.blacklight.gametest;

import com.codex.blacklight.entity.*;
import com.codex.blacklight.military.vehicle.VehicleBoarding;
import com.codex.blacklight.military.vehicle.VehicleControlAuthority;
import com.codex.blacklight.network.VehicleBoardingPayload;
import com.codex.blacklight.registry.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class HelicopterPilotGameTest {
    static ServerPlayer player(GameTestHelper h,Fixture f,boolean prototype){
        var profile=new com.mojang.authlib.GameProfile(UUID.randomUUID(),"air-qa");
        var cookie=net.minecraft.server.network.CommonListenerCookie.createInitial(profile,false);
        var player=new ServerPlayer(h.getLevel().getServer(),h.getLevel(),profile,cookie.clientInformation());
        var connection=new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(connection);
        net.neoforged.neoforge.network.registration.NetworkRegistry.configureMockConnection(connection);
        h.getLevel().getServer().getPlayerList().placeNewPlayer(connection,player,cookie);
        f.entities.add(player);player.setPos(f.x-4,81,2.1);
        if(prototype)player.getInventory().selected=1; // The starter manual can occupy slot zero.
        if(prototype){var state=player.getData(ModAttachments.PLAYER_STATE);state.infect();state.setPrototypeMode(true);player.setData(ModAttachments.PLAYER_STATE,state);}
        return player;
    }
    static final class Fixture implements AutoCloseable {
        final ServerLevel level;final int x;final List<Entity> entities=new ArrayList<>();final Map<Long,Boolean> forced=new HashMap<>();
        Fixture(GameTestHelper h,int x){this.level=h.getLevel();this.x=x;
            for(int cx=(x-32)>>4;cx<=(x+32)>>4;cx++)for(int cz=-2;cz<=2;cz++){long key=net.minecraft.world.level.ChunkPos.asLong(cx,cz);forced.put(key,level.getForcedChunks().contains(key));level.setChunkForced(cx,cz,true);}
            // This headless runner can advance many game ticks during a single I/O wait.
            // Wait only during setup, before spawning actors or starting any timed behavior.
            long start=System.nanoTime();
            for(long key:forced.keySet()){
                var chunk=new net.minecraft.world.level.ChunkPos(key);
                var pos=new BlockPos(chunk.getMiddleBlockX(),81,chunk.getMiddleBlockZ());
                while(!level.isPositionEntityTicking(pos)){
                    if(System.nanoTime()-start>5_000_000_000L){
                        close();
                        h.fail("Test arena did not become entity-ticking at "+chunk+" (fixture x="+x+")");
                        return;
                    }
                    if(!level.getChunkSource().pollTask())java.util.concurrent.locks.LockSupport.parkNanos(250_000L);
                }
            }
            for(var old:level.getEntitiesOfClass(Entity.class,new net.minecraft.world.phys.AABB(x-24,75,-24,x+24,115,28),e->!(e instanceof net.minecraft.world.entity.player.Player)))old.discard();
            h.runAfterDelay(20,()->{for(var old:level.getEntitiesOfClass(Entity.class,new net.minecraft.world.phys.AABB(x-24,75,-24,x+24,115,28),e->!(e instanceof net.minecraft.world.entity.player.Player)&& !entities.contains(e) && !(e instanceof net.neoforged.neoforge.entity.PartEntity<?> part && entities.contains(part.getParent()))))old.discard();});
            for(int dx=-20;dx<=20;dx++)for(int z=-20;z<=24;z++){
                level.setBlock(new BlockPos(x+dx,80,z),Blocks.SMOOTH_STONE.defaultBlockState(),2);
                for(int y=81;y<=110;y++){var pos=new BlockPos(x+dx,y,z);if(!level.getBlockState(pos).isAir())level.setBlock(pos,Blocks.AIR.defaultBlockState(),2);}
            }
        }
        BlackwatchHelicopter craft(double height){var c=ModEntities.BLACKWATCH_HELICOPTER.get().create(level);c.setPos(x,81+height,0);level.addFreshEntity(c);entities.add(c);return c;}
        List<BlackwatchSoldier> crew(BlackwatchHelicopter craft){
            var members=new ArrayList<BlackwatchSoldier>();for(int i=0;i<6;i++){
                var soldier=ModEntities.BLACKWATCH_SOLDIER.get().create(level);soldier.setPos(craft.position());soldier.setNoAi(true);soldier.setAutomaticUnitJoin(false);soldier.setPersistenceRequired();
                soldier.initializeNativeLoadout("pilot-test:"+i);soldier.getPersistentData().putBoolean("HelicopterTroop",i>=2);level.addFreshEntity(soldier);entities.add(soldier);
                if(!soldier.startRiding(craft,true))throw new IllegalStateException("crew boarding");members.add(soldier);
            }return members;
        }
        public void close(){for(var entity:entities)if(entity instanceof ServerPlayer p)level.getServer().getPlayerList().remove(p);else entity.discard();forced.forEach((key,value)->{var c=new net.minecraft.world.level.ChunkPos(key);level.setChunkForced(c.x,c.z,value);});}
    }
    @GameTest(template="helicopter_arena",batch="airPilot",timeoutTicks=300)
    public static void realPilotAscendsTurnsStopsOnStaleInputAndLands(GameTestHelper h){
        var f=new Fixture(h,251000);var craft=f.craft(0);var p=player(h,f,false);h.assertTrue(p.startRiding(craft,true),"actual player boards");
        int[] time={0};long[] seq={0};double[] high={81};
        h.onEachTick(()->{int t=++time[0];high[0]=Math.max(high[0],craft.getY());
            if(t>=90&&t<120&&t%2==0)h.assertTrue(craft.pilot().accept(p,craft.pilot().lease(p.getUUID()),seq[0]++,0,0,0,0,VehicleControlAuthority.ASCEND),"lift accepted");
            if(t>=120&&t<132&&t%2==0)craft.pilot().accept(p,craft.pilot().lease(p.getUUID()),seq[0]++,1,.3,0,0,0);
            if(t==155){h.assertTrue(craft.getDeltaMovement().length()<.01,"expired input brakes all axes");h.assertTrue(Math.abs(craft.getYRot())>2,"server steering rotates the same aircraft");}
            if(t>=165&&t<245&&t%2==0)craft.pilot().accept(p,craft.pilot().lease(p.getUUID()),seq[0]++,0,0,0,0,VehicleControlAuthority.DESCEND);
        });
        h.runAfterDelay(250,()->{try(f){
            h.assertTrue(high[0]>86,"actual bounded input lifts the aircraft");h.assertTrue(Math.abs(craft.getY()-81)<.01&&craft.safeLanding(craft.position()),"descending reaches supported ground, without hovering or penetrating: "+craft.getY());
            h.assertTrue(craft.getControllingPassenger()==null,"vanilla position authority remains disabled");p.stopRiding();h.assertTrue(craft.pilot().lease(p.getUUID())==null,"dismount revokes control");
        }h.succeed();});
    }
    @GameTest(template="helicopter_arena",batch="airPilot",timeoutTicks=190)
    public static void wholeHullStopsAtWallWhileManualInputContinues(GameTestHelper h){
        var f=new Fixture(h,252000);var craft=f.craft(0);var p=player(h,f,false);p.startRiding(craft,true);
        for(int x=-12;x<=12;x++)for(int y=81;y<=92;y++)f.level.setBlock(new BlockPos(f.x+x,y,10),Blocks.STONE.defaultBlockState(),2);
        int[] t={0};long[] sequence={0};h.onEachTick(()->{if(++t[0]>90&&t[0]%2==0)craft.pilot().accept(p,craft.pilot().lease(p.getUUID()),sequence[0]++,1,0,0,0,0);});
        h.runAfterDelay(160,()->{try(f){h.assertTrue(craft.getZ()>2.8&&craft.getZ()<3.002,"rotor envelope reaches wall without tunneling: "+craft.getZ());h.assertTrue(craft.clearAt(craft.position(),craft.getYRot()),"full hull and rotor remain clear");}h.succeed();});
    }
    @GameTest(template="helicopter_arena",batch="airPilot",timeoutTicks=100)
    public static void connectionSeatReplayAndNonfiniteInputsAreRejected(GameTestHelper h){
        try(var f=new Fixture(h,253000)){
            var craft=f.craft(0);var p=player(h,f,false);var other=player(h,f,false);p.startRiding(craft,true);UUID lease=craft.pilot().lease(p.getUUID());
            h.assertTrue(!craft.pilot().accept(other,lease,0,1,0,0,0,32),"another actual connection cannot reuse token");
            h.assertTrue(!craft.pilot().accept(p,lease,0,Double.NaN,0,0,0,0),"nonfinite movement rejected");
            h.assertTrue(craft.pilot().accept(p,lease,0,0,0,0,0,32),"actual driver lift accepted");h.assertTrue(!craft.pilot().accept(p,lease,0,0,0,0,0,32),"replayed sequence rejected");
            h.assertTrue(craft.pilot().switchSeat(p)&&craft.pilot().slot(p.getUUID())==1,"actual switch selects copilot");
            h.assertTrue(!craft.pilot().accept(p,lease,1,0,0,0,0,0),"old seat token revoked");UUID gunner=craft.pilot().lease(p.getUUID());
            h.assertTrue(!craft.pilot().accept(p,gunner,0,0,0,0,0,32),"copilot cannot alter lift");h.assertTrue(craft.pilot().accept(p,gunner,0,0,0,0,0,1),"copilot may fire");
        }h.succeed();
    }
    @GameTest(template="helicopter_arena",batch="airPilot",timeoutTicks=200)
    public static void actualManualShotsUseFiniteStoresAndPersistWithoutLeases(GameTestHelper h){
        var f=new Fixture(h,254000);var craft=f.craft(0);var p=player(h,f,false);p.startRiding(craft,true);craft.hurt(f.level.damageSources().generic(),23);
        var target=net.minecraft.world.entity.EntityType.COW.create(f.level);target.setPos(f.x,81,15);target.setNoAi(true);f.level.addFreshEntity(target);f.entities.add(target);
        int[] t={0};long[] sequence={0};h.onEachTick(()->{int now=++t[0];if(now>=100&&now<110&&now%2==0)craft.pilot().accept(p,craft.pilot().lease(p.getUUID()),sequence[0]++,0,0,0,0,3);});
        h.runAfterDelay(122,()->{try(f){
            h.assertTrue(craft.combat().rounds()<240&&craft.combat().rockets()==7,"native manual gun and rocket debit finite stores");
            h.assertTrue(target.getHealth()<target.getMaxHealth()||!target.isAlive(),"actual bounded muzzle shot hits a real target");
            var tag=new CompoundTag();craft.saveWithoutId(tag);var restored=ModEntities.BLACKWATCH_HELICOPTER.get().create(f.level);restored.load(tag);
            h.assertTrue(restored.health()==craft.health()&&restored.combat().rounds()==craft.combat().rounds()&&restored.combat().rockets()==craft.combat().rockets(),"save retains actual hull and expended ammo");
            h.assertTrue(restored.pilot().owner().equals(p.getUUID())&&restored.pilot().lease(p.getUUID())==null,"ownership persists but live network authority does not");
        }h.succeed();});
    }
    @GameTest(template="helicopter_arena",batch="airPilotEmpty",timeoutTicks=210)
    public static void depletedPlayerStoresNeverInheritAiInfiniteAmmunition(GameTestHelper h){
        var f=new Fixture(h,256800);var craft=f.craft(0);var p=player(h,f,false);p.startRiding(craft,true);
        var tag=new CompoundTag();craft.saveWithoutId(tag);tag.getCompound("AirCombat").putInt("Rounds",0);tag.getCompound("AirCombat").putInt("Rockets",0);craft.load(tag);
        int[] t={0};long[] sequence={0};boolean[] accepted={false};
        h.onEachTick(()->{if(++t[0]>=100&&t[0]<160&&t[0]%2==0)accepted[0]|=craft.pilot().accept(p,craft.pilot().lease(p.getUUID()),sequence[0]++,0,0,0,0,3);});
        h.runAfterDelay(175,()->{try(f){
            h.assertTrue(accepted[0]&&craft.phase()==BlackwatchHelicopter.Phase.MANUAL&&craft.rotor()>=.9F,"actual operational player weapon input accepted");
            h.assertTrue(craft.combat().shots()==0&&craft.combat().rounds()==0&&craft.combat().rockets()==0,"empty manual weapons cannot fire or replenish from AI policy");
        }h.succeed();});
    }
    private static void confirmAtContact(GameTestHelper h,BlackwatchHelicopter craft,ServerPlayer p){
        var session=craft.pilot().hijack();
        var grip=session.boarding();
        h.assertTrue(grip!=null&&grip.awaitingTakeover()&&grip.actor(p.getUUID())&&p.getVehicle()==craft,
                "an occupied aircraft starts in an exterior grip");
        var use=VehicleBoardingPayload.takeover(craft.getUUID(),grip.began());
        h.assertTrue(!use.handle(p),"use before contact cannot be buffered");
        h.runAfterDelay(grip.catchAt(),()->{
            long now=craft.level().getGameTime();
            var current=session.boarding();
            h.assertTrue(current!=null&&current.canTakeover(now)&&current.tick(now)==grip.catchAt()
                    &&craft.pilot().lease(p.getUUID())==null&&craft.pilot().owner()==null,
                    "no flight control when the passenger reaches the handhold");
            h.assertTrue(!VehicleBoardingPayload.takeover(craft.getUUID(),grip.began()-1).handle(p)
                    &&use.handle(p)&&!use.handle(p)&&!session.boarding().awaitingTakeover()
                    &&session.ticks()==grip.catchAt(),"only fresh use on the current grip starts the cockpit action");
        });
    }
    @GameTest(template="helicopter_arena",batch="airExteriorGrip",timeoutTicks=110)
    public static void grabAtAnEmptyHelicopterDoorBoardsThePilotDirectly(GameTestHelper h){
        var f=new Fixture(h,718000);var craft=f.craft(0);var p=player(h,f,true);
        h.runAfterDelay(40,()->{try(f){
            var grab=VehicleBoardingPayload.mount(craft.getUUID());
            p.setPos(f.x-11,81,2.1);
            h.assertTrue(!grab.handle(p)&&!p.isPassenger(),"the pilot seat cannot be claimed remotely");
            p.setPos(f.x-4,81,2.1);
            h.assertTrue(grab.handle(p)&&p.getVehicle()==craft&&!craft.pilot().hijack().active()
                    &&craft.pilot().occupant(0)==p&&craft.pilot().lease(p.getUUID())!=null
                    &&p.getUUID().equals(craft.pilot().owner()),"an empty cockpit needs one grab and no takeover");
        }h.succeed();});
    }
    @GameTest(template="helicopter_arena",batch="airPilot",timeoutTicks=180)
    public static void timedHijackKeepsSameCraftCrewAndIssuesFirstPlayerLoadout(GameTestHelper h){
        var f=new Fixture(h,255000);var craft=f.craft(0);var crew=f.crew(craft);var p=player(h,f,true);craft.hurt(f.level.damageSources().generic(),31);craft.combat().emptyPlayerStores();
        var ids=crew.stream().map(Entity::getUUID).toList();var reserve=crew.stream().map(MilitarySoldier::reserveAmmo).toList();
        h.runAfterDelay(40,()->{
            h.assertTrue(VehicleBoardingPayload.mount(craft.getUUID()).handle(p),"real prototype cockpit contact begins");
            confirmAtContact(h,craft,p);
            h.assertTrue(craft.pilot().lease(p.getUUID())==null&&craft.getPassengers().size()==7,"exterior latch grants no driving authority");
            var plan=craft.pilot().hijack().boarding();
            var target=crew.stream().filter(s->plan.driver(s.getUUID())).findFirst().orElseThrow();
            int ep=p.getData(ModAttachments.PLAYER_STATE).getEvolutionPoints();
            int gain=com.codex.blacklight.power.AssimilationSystem.fullReward(target);
            h.runAfterDelay(plan.extract()+3,()->h.assertTrue(target.isRemoved()&&craft.pilot().owner()==null
                    &&craft.pilot().lease(p.getUUID())==null&&p.getData(ModAttachments.PLAYER_STATE).getEvolutionPoints()==ep+gain,
                    "paired cockpit consume completes before the player enters the seat"));
            h.runAfterDelay(plan.release()+1,()->h.assertTrue(crew.stream().allMatch(e->e.getVehicle()==craft)&&craft.pilot().owner()==null,"paired pull precedes real extraction and ownership"));
            h.runAfterDelay(80,()->{try(f){
                h.assertTrue(p.getVehicle()==craft&&craft.pilot().slot(p.getUUID())==0&&!craft.pilot().hijack().active(),"same actual aircraft enters player control");
                h.assertTrue(craft.health()==329&&craft.combat().rounds()==240&&craft.combat().rockets()==8&&craft.combat().rapid().left()==75&&craft.combat().rapid().right()==75,"first completed capture issues the requested finite loadout without repairing hull damage");
                h.assertTrue(target.isRemoved()&&f.level.getEntity(target.getUUID())==null&&gain>0
                        &&p.getData(ModAttachments.PLAYER_STATE).getEvolutionPoints()==ep+gain,"exactly one real operator absorbed");
                for(int i=0;i<crew.size();i++){
                    var soldier=crew.get(i);
                    if(soldier==target)continue;
                    h.assertTrue(f.level.getEntity(ids.get(i))==soldier&&soldier.isAlive()&&!soldier.isPassenger()
                            &&soldier.reserveAmmo()==reserve.get(i),"every other soldier and inventory survive egress");
                    for(int j=i+1;j<crew.size();j++)if(crew.get(j)!=target)
                        h.assertTrue(!soldier.getBoundingBox().intersects(crew.get(j).getBoundingBox()),"extracted bodies do not overlap");
                }
                h.assertTrue(craft.pilot().lease(p.getUUID())!=null,"only committed driver receives fresh authority");
            }h.succeed();});
        });
    }
    @GameTest(template="helicopter_arena",batch="airPilot",timeoutTicks=180)
    public static void airborneExtractionUsesActualFallingBodies(GameTestHelper h){
        var f=new Fixture(h,256000);var craft=f.craft(12);var crew=f.crew(craft);var p=player(h,f,true);p.setNoGravity(true);p.setPos(f.x-3,93,2.1);
        h.runAfterDelay(40,()->{
            crew.forEach(s->s.setNoAi(false));h.assertTrue(VehicleBoardingPayload.mount(craft.getUUID()).handle(p),"actual aerial contact latches");
            confirmAtContact(h,craft,p);
            int extracted=craft.pilot().hijack().boarding().extract();
            h.runAfterDelay(extracted+3,()->h.assertTrue(crew.stream().filter(s->s.isRemoved()).count()==1 && crew.stream().filter(s->!s.isRemoved()).allMatch(com.codex.blacklight.combat.ImpactControl::knockedDown),
                    "falling troops cannot stand up or shoot in midair"));
            h.runAfterDelay(extracted+4,()->h.assertTrue(crew.stream().filter(s->!s.isRemoved()).allMatch(s->!s.isPassenger()&&s.getY()>90&&s.getDeltaMovement().y<0),"crew exit near aircraft and start real gravity, without teleporting to ground: "+crew.stream().map(s->s.getY()+"/"+s.getDeltaMovement().y+"/riding="+s.isPassenger()).toList()));
            h.runAfterDelay(80,()->{try(f){h.assertTrue(craft.pilot().owner().equals(p.getUUID())&&craft.getY()>92,"aerial capture retains aircraft height");}h.succeed();});
        });
    }
    @GameTest(template="helicopter_arena",batch="airPilot",timeoutTicks=140)
    public static void detachedAttackerCancelsWithoutTransferringOrRemovingCrew(GameTestHelper h){
        var f=new Fixture(h,257000);var craft=f.craft(0);var crew=f.crew(craft);var p=player(h,f,true);
        h.runAfterDelay(40,()->{h.assertTrue(VehicleBoardingPayload.mount(craft.getUUID()).handle(p),"claim begins");
            confirmAtContact(h,craft,p);
            h.runAfterDelay(12,p::stopRiding);
            h.runAfterDelay(24,()->{try(f){h.assertTrue(!craft.pilot().hijack().active()&&craft.pilot().owner()==null&&craft.pilot().lease(p.getUUID())==null,"detachment revokes claim");h.assertTrue(crew.stream().allMatch(s->s.getVehicle()==craft),"interrupted pull leaves all actual crew aboard");}h.succeed();});
        });
    }
    @GameTest(template="helicopter_arena",batch="airPilot",timeoutTicks=90)
    public static void playerOccupiedAircraftCannotBeForceCaptured(GameTestHelper h){
        try(var f=new Fixture(h,258000)){var craft=f.craft(0);var driver=player(h,f,false);driver.startRiding(craft,true);var attacker=player(h,f,true);
            h.assertTrue(!craft.pilot().hijack().request(attacker)&&!VehicleBoardingPayload.mount(craft.getUUID()).handle(attacker)&&driver.getVehicle()==craft,"real player occupant cannot be extracted by NPC hijack");
            var event=new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract(attacker,net.minecraft.world.InteractionHand.MAIN_HAND,craft);
            com.codex.blacklight.mode.PrototypeSurvivalLock.onEntityInteract(event);h.assertTrue(!event.isCanceled(),"prototype mode exposes actual helicopter interaction");
        }h.succeed();
    }

    @GameTest(template="helicopter_arena",batch="airExteriorGrip",timeoutTicks=185)
    public static void realTailHoldAndLaunchLeaveSixCrewAndNoAuthority(GameTestHelper h){
        var f=new Fixture(h,513000);var craft=f.craft(12);var crew=f.crew(craft);var p=player(h,f,true);
        p.setNoGravity(true);p.setPos(f.x-.91,94.4,-5.72);
        h.runAfterDelay(40,()->{
            var session=craft.pilot().hijack();
            h.assertTrue(VehicleBoardingPayload.mount(craft.getUUID()).handle(p),"tail grip");var b=session.boarding();
            var keep=new VehicleBoardingPayload(craft.getUUID(),b.began(),VehicleBoardingPayload.Command.HOLD);
            var leap=new VehicleBoardingPayload(craft.getUUID(),b.began(),VehicleBoardingPayload.Command.LEAP);
            h.assertTrue(!keep.handle(p)&&b.awaitingTakeover(),"an old hold packet cannot replace the grip prompt");
            h.assertTrue(!new VehicleBoardingPayload(craft.getUUID(),b.began()-1,VehicleBoardingPayload.Command.LEAP).handle(p),"stale launch");
            h.runAfterDelay(24,()->{
                h.assertTrue(session.active()&&session.ticks()==b.catchAt()&&session.boarding().canTakeover(f.level.getGameTime())&&p.getZ()<-3.3
                        &&craft.pilot().lease(p.getUUID())==null,"hanging on the boom without control");
                h.assertTrue(leap.handle(p)&&!leap.handle(p)&&!VehicleBoardingPayload.takeover(craft.getUUID(),b.began()).handle(p),
                        "a jump invalidates pending confirmation");
            });
            h.runAfterDelay(34,()->h.assertTrue(session.active()&&session.boarding().departing()&&p.getZ()<-6.25
                    &&craft.getPassengers().size()==7&&!session.press(p,b.began()),"leaving along the boom without touching the pilot"));
            h.runAfterDelay(46,()->{try(f){
                h.assertTrue(!session.active()&&!p.isPassenger()&&p.getZ()<-7.25&&p.getY()>90,
                        "release at the tail instead of a cabin-side warp: "+p.position());
                h.assertTrue(craft.pilot().owner()==null&&craft.pilot().lease(p.getUUID())==null
                        &&crew.stream().allMatch(s->s.getVehicle()==craft)&&!leap.handle(p),"no eject and no stale launch");
            }h.succeed();});
        });
    }
    @GameTest(template="helicopter_arena",batch="airExteriorGrip",timeoutTicks=210)
    public static void blockedJumpDoesNotLoseGripAndUseResumesTheSameDoor(GameTestHelper h){
        var f=new Fixture(h,514000);var craft=f.craft(12);var crew=f.crew(craft);var p=player(h,f,true);
        p.setNoGravity(true);p.setPos(f.x-4,93.1,2.1);
        h.runAfterDelay(40,()->{
            var session=craft.pilot().hijack();
            h.assertTrue(VehicleBoardingPayload.mount(craft.getUUID()).handle(p),"cockpit grip");var b=session.boarding();
            h.assertTrue(b.awaitingTakeover()&&!session.hold(p,b.began(),true),"automatic exterior grip cannot be rearmed");
            h.runAfterDelay(24,()->{
                var leap=session.boarding().leap(f.level.getGameTime());
                var at=com.codex.blacklight.military.vehicle.BoardingPath.actor(leap,leap.leapAt()+leap.leapLength()/2);
                var block=BlockPos.containing(com.codex.blacklight.military.vehicle.BoardingContact.world(craft,at).add(0,.8,0));
                f.level.setBlock(block,Blocks.STONE.defaultBlockState(),2);
                h.assertTrue(!session.leap(p,b.began())&&session.active()&&session.ticks()==b.holdAt()
                        &&crew.stream().allMatch(s->s.getVehicle()==craft),"never launch a player through a real obstruction");
                f.level.setBlock(block,Blocks.AIR.defaultBlockState(),2);
                var release=new VehicleBoardingPayload(craft.getUUID(),b.began(),VehicleBoardingPayload.Command.RELEASE);
                h.assertTrue(!release.handle(p)&&session.boarding().canTakeover(f.level.getGameTime()),
                        "releasing the old hold input cannot force a takeover");
                var use=VehicleBoardingPayload.takeover(craft.getUUID(),b.began());
                h.assertTrue(use.handle(p)&&!use.handle(p)&&session.ticks()==b.catchAt(),
                        "a single use resumes at the original door after the blocked jump");
            });
            h.runAfterDelay(110,()->{try(f){
                h.assertTrue(!session.active()&&craft.pilot().slot(p.getUUID())==0&&p.getUUID().equals(craft.pilot().owner()),
                        "the original pilot seat still transfers after the obstruction clears");
            }h.succeed();});
        });
    }
    @GameTest(template="helicopter_arena",batch="airExteriorGrip",timeoutTicks=225)
    public static void unconfirmedCockpitGripTimesOutAndReturnsEveryCrewMember(GameTestHelper h){
        var f=new Fixture(h,515000);var craft=f.craft(0);var crew=f.crew(craft);var p=player(h,f,true);
        h.runAfterDelay(40,()->{
            var action=craft.pilot().hijack();var phase=craft.phase();
            craft.interact(p,net.minecraft.world.InteractionHand.MAIN_HAND);
            h.assertTrue(!action.active()&&!p.isPassenger(),"ordinary use from outside is not a hostile grip");
            h.assertTrue(VehicleBoardingPayload.mount(craft.getUUID()).handle(p),"grab the cockpit rail");
            var b=action.boarding();
            int expiry=b.catchAt()+VehicleBoarding.GRIP_TIMEOUT;
            h.runAfterDelay(b.complete()+2,()->h.assertTrue(action.active()&&action.ticks()==b.catchAt()
                    &&action.boarding().canTakeover(f.level.getGameTime())&&!craft.pilot().switchSeat(p)
                    &&!new VehicleBoardingPayload(craft.getUUID(),b.began()).handle(p)
                    &&craft.pilot().lease(p.getUUID())==null&&crew.stream().allMatch(s->s.getVehicle()==craft),
                    "a grip cannot extract anyone even after the old pilot transition time"));
            h.runAfterDelay(expiry-1,()->h.assertTrue(action.active()&&action.boarding().canTakeover(f.level.getGameTime()),
                    "the rail remains usable until expiry"));
            h.runAfterDelay(expiry+2,()->{try(f){
                h.assertTrue(!action.active()&&!p.isPassenger()&&craft.phase()==phase&&craft.pilot().owner()==null
                        &&craft.pilot().lease(p.getUUID())==null&&crew.stream().allMatch(s->s.isAlive()&&s.getVehicle()==craft)
                        &&!VehicleBoardingPayload.takeover(craft.getUUID(),b.began()).handle(p),
                        "an unanswered prompt restores the crew and expires the action");
            }h.succeed();});
        });
    }
    private static void airborneBraking(GameTestHelper h,boolean obstruction){
        var f=new Fixture(h,obstruction?511000:510000);var craft=f.craft(12);
        var crew=f.crew(craft);var p=player(h,f,true);
        p.setNoGravity(true);p.setPos(f.x-4,93,2.1);
        h.runAfterDelay(40,()->{
            var ceiling=new net.minecraft.core.BlockPos(f.x,97,8);
            if(obstruction)f.level.setBlock(ceiling,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),2);
            craft.setDeltaMovement(0,0,.42);
            h.assertTrue(VehicleBoardingPayload.mount(craft.getUUID()).handle(p),"grab a moving transport");
            confirmAtContact(h,craft,p);
            h.runAfterDelay(4,()->{
                h.assertTrue(craft.getZ()>.3&&craft.getZ()<1.75&&craft.getDeltaMovement().length()<.42
                        &&p.getVehicle()==craft&&craft.pilot().lease(p.getUUID())==null,"no pose snap or early pilot controls");
            });
            h.runAfterDelay(18,()->{
                h.assertTrue(craft.getDeltaMovement().lengthSqr()<1e-8&&craft.getY()>92
                        &&(obstruction?craft.getZ()<=1.0001:craft.getZ()>2&&craft.getZ()<2.5),
                        "swept braking also protects the rotor: "+craft.position());
                h.assertTrue(crew.stream().allMatch(s->s.getVehicle()==craft),"crew aboard while braking");
                if(obstruction)f.level.setBlock(ceiling,net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),2);
            });
            h.runAfterDelay(92,()->{try(f){
                h.assertTrue(p.getUUID().equals(craft.pilot().owner())&&craft.pilot().slot(p.getUUID())==0
                        &&craft.getPassengers().size()==1,"same craft reaches a clean handoff");
            }h.succeed();});
        });
    }
    @GameTest(template="helicopter_arena",batch="airBoardingMotion",timeoutTicks=165)
    public static void movingHelicopterSlowsBeforePilotTransfer(GameTestHelper h){airborneBraking(h,false);}
    @GameTest(template="helicopter_arena",batch="airBoardingMotion",timeoutTicks=165)
    public static void incomingRotorStopsAtObstacleWithPassengerOutside(GameTestHelper h){airborneBraking(h,true);}
    @GameTest(template="helicopter_arena",batch="airBoarding",timeoutTicks=230)
    public static void movingFromTailUsesRealExteriorPassengerButNoLease(GameTestHelper h){
        var f=new Fixture(h,495000);var craft=f.craft(12);var crew=f.crew(craft);var p=player(h,f,true);
        p.setNoGravity(true);p.setPos(f.x-.87,94.4,-5.72);
        h.runAfterDelay(40,()->{
            h.assertTrue(VehicleBoardingPayload.mount(craft.getUUID()).handle(p),"tail grip starts with an exterior grab");
            confirmAtContact(h,craft,p);
            var action=craft.pilot().hijack().boarding();
            h.assertTrue(action!=null&&action.route()==VehicleBoarding.Route.TAIL&&craft.getPassengers().size()==7,"the distant cockpit does not reject the tail");
            h.runAfterDelay(action.holdAt()+2,()->h.assertTrue(p.getZ()<-2.3&&craft.pilot().slot(p.getUUID())<0
                    &&craft.pilot().lease(p.getUUID())==null&&!craft.pilot().switchSeat(p),"still outside on the boom"));
            h.runAfterDelay(action.approach()+1,()->h.assertTrue(p.getZ()>1.85&&craft.pilot().owner()==null&&crew.stream().allMatch(s->s.getVehicle()==craft),"crossed along rail to door before extraction"));
            h.runAfterDelay(116,()->{try(f){
                h.assertTrue(craft.pilot().slot(p.getUUID())==0&&craft.pilot().lease(p.getUUID())!=null&&p.getUUID().equals(craft.pilot().owner()),"flight control after pilot seat only");
                h.assertTrue(craft.getY()>92&&craft.getPassengers().size()==1&&crew.stream().noneMatch(s->s.isPassenger()),"same airframe stays airborne");
            }h.succeed();});
        });
    }
    @GameTest(template="helicopter_arena",batch="airBoarding",timeoutTicks=180)
    public static void oppositeSideTargetsActualCopilotAndAcceptsTwoTimedStrokes(GameTestHelper h){
        var f=new Fixture(h,496000);var craft=f.craft(0);var crew=f.crew(craft);var p=player(h,f,true);
        p.setPos(f.x+4,81,2.1);
        h.runAfterDelay(40,()->{
            h.assertTrue(VehicleBoardingPayload.mount(craft.getUUID()).handle(p),"right side");
            confirmAtContact(h,craft,p);
            var b=craft.pilot().hijack().boarding();
            h.assertTrue(b.side()==1&&b.driver(craft.pilot().occupant(1).getUUID()),"grab the actual nearest operator");
            h.assertTrue(b.seat().x>0&&b.controlSeat().x<0,"strike the right operator, enter the left pilot seat");
            var button=new VehicleBoardingPayload(craft.getUUID(),b.began());
            h.runAfterDelay(b.approach(),()->h.assertTrue(button.handle(p)&&!button.handle(p),"one stroke per window"));
            h.runAfterDelay(b.stop()+1,()->{
                h.assertTrue(button.handle(p)&&!button.handle(p),"second stroke");
                h.assertTrue(craft.pilot().hijack().openness(0)>.7f&&crew.stream().allMatch(s->s.getVehicle()==craft),"opening has moved with both crew still present");
            });
            h.runAfterDelay(b.extract()-2,()->{
                var action=craft.pilot().hijack().boarding();
                h.assertTrue(action!=null&&action.early()>=0&&action.late()>=0
                        &&action.tick(f.level.getGameTime())==b.extract()-2
                        &&crew.stream().allMatch(s->s.getVehicle()==craft)
                        &&craft.pilot().lease(p.getUUID())==null,"both strokes preserve the paired absorption timing");
            });
            h.runAfterDelay(b.extract()+3,()->{
                h.assertTrue(craft.getPassengers().size()==1&&craft.pilot().lease(p.getUUID())==null,"all original seats empty during entry");
                h.assertTrue(crew.stream().filter(s->b.driver(s.getUUID())).anyMatch(Entity::isRemoved)
                        &&crew.stream().filter(s->!b.driver(s.getUUID())).allMatch(Entity::isAlive),
                        "the near copilot is consumed, all others are spared");
            });
            h.runAfterDelay(b.complete()+2,()->{try(f){
                h.assertTrue(craft.pilot().slot(p.getUUID())==0&&craft.pilot().lease(p.getUUID())!=null&&!button.handle(p),"right hand entry ends in pilot slot and invalidates old strokes");
            }h.succeed();});
        });
    }
    @GameTest(template="helicopter_arena",batch="airBoarding",timeoutTicks=160)
    public static void dismountFromWingBeforeImpactReturnsFullCrew(GameTestHelper h){
        var f=new Fixture(h,497000);var craft=f.craft(0);var crew=f.crew(craft);var p=player(h,f,true);
        p.setPos(f.x-4.2,81,0);var phase=craft.phase();
        h.runAfterDelay(40,()->{
            h.assertTrue(VehicleBoardingPayload.mount(craft.getUUID()).handle(p),"wing latch");
            confirmAtContact(h,craft,p);
            var b=craft.pilot().hijack().boarding();
            h.assertTrue(b.route()==VehicleBoarding.Route.WING&&b.side()==-1,"outside port wing rail");
            h.runAfterDelay(16,p::stopRiding);
            h.runAfterDelay(23,()->{try(f){
                h.assertTrue(!craft.pilot().hijack().active()&&craft.phase()==phase&&craft.pilot().owner()==null,"restored previous mode");
                h.assertTrue(crew.stream().allMatch(s->s.getVehicle()==craft)&&craft.pilot().lease(p.getUUID())==null,"no crew lost");
            }h.succeed();});
        });
    }
    private static void abandonAfterRelease(GameTestHelper h, boolean flying) {
        var f = new Fixture(h, flying ? 501000 : 502000);
        var craft = f.craft(flying ? 12 : 0);
        var crew = f.crew(craft);
        var p = player(h, f, true);
        p.getInventory().selected = 8;
        p.setNoGravity(true);
        p.setPos(f.x - 3.3, craft.getY(), 2.1);
        var health = craft.health();
        h.runAfterDelay(40, () -> {
            h.assertTrue(VehicleBoardingPayload.mount(craft.getUUID()).handle(p), "start without control");
            confirmAtContact(h,craft,p);
            int at = craft.pilot().hijack().boarding().extract() + 2;
            h.runAfterDelay(at, () -> {
                h.assertTrue(craft.getPassengers().size() == 1 && craft.hasPassenger(p)
                        && craft.pilot().lease(p.getUUID()) == null, "between extraction and pilot seat");
                p.stopRiding();
            });
            h.runAfterDelay(at + 7, () -> {
                try (f) {
                    h.assertTrue(!craft.isRemoved() && craft.health() == health && !craft.pilot().hijack().active()
                            && craft.pilot().owner() == null && craft.pilot().lease(p.getUUID()) == null
                            && craft.getPassengers().isEmpty() && crew.stream().noneMatch(s -> s.isPassenger()),
                            "aborting never restores ejected bodies or grants ownership");
                    if (flying) {
                        h.assertTrue(craft.phase() == BlackwatchHelicopter.Phase.CRASH && craft.getY() < 93,
                                "an unpiloted airborne helicopter must fall");
                    } else {
                        h.assertTrue(craft.phase() == BlackwatchHelicopter.Phase.IDLE && craft.getY() == 81,
                                "a parked aircraft must stay available, not explode");
                    }
                }
                h.succeed();
            });
        });
    }
    @GameTest(template="helicopter_arena",batch="airBoarding",timeoutTicks=170)
    public static void abandoningParkedAircraftDoesNotTriggerCrash(GameTestHelper h) {
        abandonAfterRelease(h, false);
    }
    @GameTest(template="helicopter_arena",batch="airBoarding",timeoutTicks=170)
    public static void abandoningUnpilotedAircraftInFlightStartsDescent(GameTestHelper h) {
        abandonAfterRelease(h, true);
    }
    @GameTest(template="helicopter_arena",batch="airBoarding",timeoutTicks=160)
    public static void newBarrierOverRoofCancelsBeforePilotIsTouched(GameTestHelper h){
        var f=new Fixture(h,498000);var craft=f.craft(0);var crew=f.crew(craft);var p=player(h,f,true);
        p.setNoGravity(true);p.setPos(f.x+1.04,84.4,.1);
        h.runAfterDelay(40,()->{
            h.assertTrue(VehicleBoardingPayload.mount(craft.getUUID()).handle(p),"roof latch");
            confirmAtContact(h,craft,p);
            var b=craft.pilot().hijack().boarding();
            h.assertTrue(b.route()==VehicleBoarding.Route.ROOF,"body rolls over roof");
            h.runAfterDelay(4,()->{
                var at=com.codex.blacklight.military.vehicle.BoardingContact.world(craft,com.codex.blacklight.military.vehicle.BoardingPath.actor(b,16));
                f.level.setBlock(net.minecraft.core.BlockPos.containing(at.add(0,1.1,0)),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
            });
            h.runAfterDelay(31,()->{try(f){
                h.assertTrue(!p.isPassenger()&&craft.pilot().owner()==null&&crew.stream().allMatch(s->s.getVehicle()==craft),"blocked path cannot pull pilot through wall");
            }h.succeed();});
        });
    }
}
