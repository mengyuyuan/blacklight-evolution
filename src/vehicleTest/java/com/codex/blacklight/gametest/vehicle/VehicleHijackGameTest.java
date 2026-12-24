package com.codex.blacklight.gametest.vehicle;

import com.codex.blacklight.combat.WeaponCombatSystem;
import com.codex.blacklight.combat.WeaponMove;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.military.MilitaryRank;
import com.codex.blacklight.military.vehicle.*;
import com.codex.blacklight.network.VehicleBoardingPayload;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class VehicleHijackGameTest {
    private static ServerPlayer prototype(GameTestHelper h,MilitaryVehicleGameTest.Fixture f){
        var p=MilitaryVehicleGameTest.mockPlayer(h);f.entities.add(p);p.setPos(f.x-2,81,0);
        // Slot zero may contain the field manual issued at login. Hijacking requires an empty hand.
        p.getInventory().selected=1;
        var state=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE);state.infect();state.setPrototypeMode(true);com.codex.blacklight.registry.ModAttachments.setData(p, ModAttachments.PLAYER_STATE,state);return p;
    }
    private static MilitarySoldier crew(MilitaryVehicleGameTest.Fixture f,MilitaryVehicle v){
        var soldier=ModEntities.MILITARY_SOLDIER.get().create(f.level);soldier.setPos(f.x+.5,81,0);soldier.setNoAi(true);soldier.initializeWeapon();soldier.setRank(MilitaryRank.values()[3]);soldier.setEquipped(false);
        f.level.addFreshEntity(soldier);f.entities.add(soldier);if(!soldier.startRiding(v))throw new IllegalStateException("actual AI crew failed to board");return soldier;
    }
    @GameTest(template="blackwatch_arena",batch="vehicle6",timeoutTicks=160)
    public static void prototypeHijacksSameDamagedVehicleAndExtractsSameFiniteCrew(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,203000);var v=ModEntities.MILITARY_APC.get().create(f.level);v.setPos(f.x+.5,81,.5);f.level.addFreshEntity(v);f.entities.add(v);var driver=crew(f,v);var gunner=crew(f,v);var p=prototype(h,f);
        v.inventory().addAmmunition("autocannon_round",7);v.inventory().addFuel(2400);v.inventory().tryFire("autocannon",0);v.hurt(f.level.damageSources().generic(),7);
        h.runAfterDelay(40,()->{
            var resources=v.inventory().snapshot();float hp=v.health();int reserve=driver.reserveAmmo(),magazine=driver.magazineAmmo();var driverId=driver.getUUID();var vehicleId=v.getUUID();
            h.assertTrue(VehicleBoardingPayload.mount(v.getUUID()).handle(p),"real on-foot prototype grips the occupied APC");
            confirmAtContact(h,v,p);
            atGripTick(h,v,a->a.complete()-2,()->{
                h.assertTrue(v.boarding()!=null&&v.controlLocked()&&VehicleHijackSystem.active(p)
                        &&v.controlLease(p.getUUID())==null&&v.playerOwner()==null,
                        "APC controls stay locked while the rider clears the hatch");
            });
            atGripTick(h,v,a->a.complete()+2,()->{try(f){
                h.assertTrue(p.getVehicle()==v&&v.getUUID().equals(vehicleId)&&!VehicleHijackSystem.active(p)
                        &&v.occupant(VehicleDefinition.Job.DRIVER)==p&&p.getUUID().equals(v.playerOwner())
                        &&v.controlLease(p.getUUID())!=null&&!v.controlLocked()&&v.boarding()==null,
                        "the same actual vehicle transfers its real driving seat exactly once");
                h.assertTrue(v.health()==hp&&v.inventory().snapshot().equals(resources),"hijack does not repair, refuel, rearm or reset weapon cooldowns");
                h.assertTrue(driver.getVehicle()==null&&gunner.getVehicle()==null&&f.level.getEntity(driverId)==driver&&driver.isAlive(),"original AI crew are actually out, alive and not replaced");
                h.assertTrue(driver.reserveAmmo()==reserve&&driver.magazineAmmo()==magazine&&!driver.equipped()&&driver.rank()==MilitaryRank.values()[3],"actual extracted soldier retains rank, uniform and both finite ammunition counts");
            }h.succeed();});
        });
    }
    @GameTest(template="blackwatch_arena",batch="vehicle6",timeoutTicks=160)
    public static void steppingAwayCancelsWithoutRemoteCaptureOrDuplicatedCrew(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,204000);var v=f.truck();var driver=crew(f,v);var p=prototype(h,f);
        h.runAfterDelay(40,()->{
            h.assertTrue(VehicleBoardingPayload.mount(v.getUUID()).handle(p),"actual grip starts while in contact");p.setPos(f.x-30,81,0);
            h.runAfterDelay(35,()->{try(f){h.assertTrue(p.getVehicle()==null&&driver.getVehicle()==v&&!VehicleHijackSystem.active(p)&&f.level.getEntity(driver.getUUID())==driver,"loss of ongoing real contact cancels instead of completing remotely");}h.succeed();});
        });
    }
    @GameTest(template="blackwatch_arena",batch="vehicle6",timeoutTicks=160)
    public static void twoPrototypePlayersCannotClaimSameAiVehicle(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,205000);var v=f.truck();crew(f,v);var first=prototype(h,f);var second=prototype(h,f);
        h.runAfterDelay(40,()->{
            h.assertTrue(VehicleBoardingPayload.mount(v.getUUID()).handle(first)&&!VehicleBoardingPayload.mount(v.getUUID()).handle(second),"actual vehicle/driver claim is exclusive for two real server players");
            confirmAtContact(h,v,first);
            atGripTick(h,v,a->a.complete()+2,()->{try(f){
                h.assertTrue(first.getVehicle()==v&&second.getVehicle()==null&&v.occupant(VehicleDefinition.Job.DRIVER)==first
                        &&first.getUUID().equals(v.playerOwner())&&v.controlLease(first.getUUID())!=null
                        &&v.controlLease(second.getUUID())==null,"exactly one actual player becomes the driver");
            }h.succeed();});
        });
    }
    @GameTest(template="blackwatch_arena",batch="vehicle6",timeoutTicks=120)
    public static void normalHumansAndVehiclesWithHumanOccupantsCannotBeForceCaptured(GameTestHelper h){
        try(var f=new MilitaryVehicleGameTest.Fixture(h,206000)){
            var v=f.truck();var human=MilitaryVehicleGameTest.mockPlayer(h);f.entities.add(human);human.setPos(f.x-2,81,0);var p=prototype(h,f);
            h.assertTrue(!VehicleHijackSystem.request(human,v),"ordinary human cannot invoke prototype extraction");h.assertTrue(human.startRiding(v),"actual human driver boards normally");
            h.assertTrue(!VehicleBoardingPayload.mount(v.getUUID()).handle(p)&&human.getVehicle()==v,"forcing actual human occupants out is not silently added as PvP");
        }h.succeed();
    }
    @GameTest(template="blackwatch_arena",batch="vehicle6",timeoutTicks=160)
    public static void blockedContactAndMidwayCrewLossCannotCommit(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,207000);var v=f.truck();var driver=crew(f,v);var p=prototype(h,f);
        h.runAfterDelay(40,()->{
            h.assertTrue(VehicleBoardingPayload.mount(v.getUUID()).handle(p),"actual contact starts before the crew changes");driver.stopRiding();
            h.runAfterDelay(35,()->{try(f){h.assertTrue(p.getVehicle()==null&&!VehicleHijackSystem.active(p)&&driver.isAlive(),"losing actual driver cancels without moving or duplicating it");}h.succeed();});
        });
    }
    @GameTest(template="blackwatch_arena",batch="vehicle6",timeoutTicks=160)
    public static void wallInsertedDuringActualExtractionCancelsTheSession(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,208000);var v=f.truck();crew(f,v);var p=prototype(h,f);
        h.runAfterDelay(40,()->{
            h.assertTrue(VehicleBoardingPayload.mount(v.getUUID()).handle(p),"actual contact begins with clear sight");
            for(int y=81;y<=85;y++)for(int z=-4;z<=5;z++)f.level.setBlock(new net.minecraft.core.BlockPos(f.x-1,y,z),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
            h.runAfterDelay(35,()->{try(f){h.assertTrue(p.getVehicle()==null&&!VehicleHijackSystem.active(p),"new real wall invalidates continued sight before commit");}h.succeed();});
        });
    }
    @GameTest(template="blackwatch_arena",batch="vehicle6",timeoutTicks=100)
    public static void prototypeVehicleInteractionPassesTheRealModeBoundaryOnlyForVehicles(GameTestHelper h){
        try(var f=new MilitaryVehicleGameTest.Fixture(h,209000)){
            var v=f.truck();var p=prototype(h,f);
            var event=new net.minecraftforge.event.entity.player.PlayerInteractEvent.EntityInteract(p,net.minecraft.world.InteractionHand.MAIN_HAND,v);
            com.codex.blacklight.mode.PrototypeSurvivalLock.onEntityInteract(event);
            h.assertTrue(!event.isCanceled(),"real prototype survival guard permits the dedicated mechanical interaction");
            var animal=net.minecraft.world.entity.EntityType.COW.create(f.level);
            var ordinary=new net.minecraftforge.event.entity.player.PlayerInteractEvent.EntityInteract(p,net.minecraft.world.InteractionHand.MAIN_HAND,animal);
            com.codex.blacklight.mode.PrototypeSurvivalLock.onEntityInteract(ordinary);
            h.assertTrue(ordinary.isCanceled(),"the same mode retains its unrelated vanilla survival restriction");
        }h.succeed();
    }

    @GameTest(template="blackwatch_arena",batch="vehicleBoarding",timeoutTicks=100)
    public static void outsideSpecialStartsTheUnarmedHeavyWithoutClaimingTheTruck(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,719000);
        var v=f.truck();var driver=crew(f,v);var p=prototype(h,f);
        h.runAfterDelay(40,()->{try(f){
            ModAttachments.getData(p,ModAttachments.PLAYER_STATE).activate(com.codex.blacklight.power.PowerForm.NONE);
            p.setOnGround(true);p.setYRot(-90);p.setXRot(0);
            v.interact(p,net.minecraft.world.InteractionHand.MAIN_HAND);
            h.assertTrue(!VehicleHijackSystem.active(p)&&!p.isPassenger(),"ordinary use on an occupied cab leaves combat available");
            try{
                WeaponCombatSystem.acceptInput(p,false,true);
                h.assertTrue(ModAttachments.getData(p,ModAttachments.WEAPON_VISUAL).spec()==WeaponMove.COMBO_KNEE
                        &&!VehicleBoardingPayload.mount(v.getUUID()).handle(p)
                        &&!VehicleHijackSystem.claimed(v)&&v.boarding()==null&&driver.getVehicle()==v,
                        "the exterior special starts a heavy strike and cannot become a grab during the attack");
            }finally{
                WeaponCombatSystem.cancelHeldInput(p);
                WeaponCombatSystem.cancel(p);
            }
        }h.succeed();});
    }
    @GameTest(template="blackwatch_arena",batch="vehicleBoarding",timeoutTicks=160)
    public static void emptyTruckRequiresContactAndGrantsTheDriverSeatImmediately(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,715000);
        var v=f.truck();var p=prototype(h,f);
        h.runAfterDelay(40,()->{try(f){
            var grab=VehicleBoardingPayload.mount(v.getUUID());
            p.setPos(f.x-10,81,0);
            h.assertTrue(!grab.handle(p)&&!p.isPassenger(),"no remote entry");
            p.setPos(f.x-2,81,0);
            h.assertTrue(grab.handle(p)&&p.getVehicle()==v&&v.occupant(VehicleDefinition.Job.DRIVER)==p
                    &&v.controlLease(p.getUUID())!=null&&!v.controlLocked()&&v.boarding()==null
                    &&!VehicleHijackSystem.active(p),"one grab on an empty truck grants driving without a hostile sequence");
        }h.succeed();});
    }
    @GameTest(template="blackwatch_arena",batch="vehicleBoarding",timeoutTicks=225)
    public static void delayedUseKeepsDriverAboardAndResumesFromContact(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,716000);
        var v=f.truck();var driver=crew(f,v);var p=prototype(h,f);
        h.runAfterDelay(40,()->{
            h.assertTrue(VehicleBoardingPayload.mount(v.getUUID()).handle(p),"grab the cab");
            atGripTick(h,v,a->a.complete()+3,()->{
                var b=v.boarding();long now=f.level.getGameTime();
                h.assertTrue(b!=null&&b.canTakeover(now)&&b.tick(now)==b.catchAt()&&now-b.began()>b.complete()
                        &&p.getVehicle()==v&&v.playerOwner()==null&&v.controlLease(p.getUUID())==null
                        &&v.occupant(VehicleDefinition.Job.DRIVER)==driver&&driver.isAlive(),
                        "waiting beyond the old handoff deadline keeps the real driver aboard");
                h.assertTrue(!VehicleBoardingPayload.mount(v.getUUID()).handle(p)
                        &&!new VehicleBoardingPayload(v.getUUID(),b.began()).handle(p)
                        &&!VehicleBoardingPayload.takeover(v.getUUID(),b.began()-1).handle(p)
                        &&!VehicleBoardingPayload.takeover(java.util.UUID.randomUUID(),b.began()).handle(p),
                        "neither repeated grab, stroke, stale epoch nor another hull can commit");
                var use=VehicleBoardingPayload.takeover(v.getUUID(),b.began());
                h.assertTrue(use.handle(p)&&!use.handle(p)&&v.boarding().tick(now)==b.catchAt(),
                        "late confirmation resumes at the handhold without any catch-up");
                h.runAfterDelay(b.extract()-b.catchAt()-1,()->h.assertTrue(driver.getVehicle()==v
                        &&v.controlLease(p.getUUID())==null,"paused time cannot skip the actual extraction"));
                h.runAfterDelay(b.complete()-b.catchAt()+2,()->{try(f){
                    h.assertTrue(p.getVehicle()==v&&v.occupant(VehicleDefinition.Job.DRIVER)==p
                            &&v.controlLease(p.getUUID())!=null&&p.getUUID().equals(v.playerOwner())
                            &&driver.isAlive()&&!driver.isPassenger()&&!use.handle(p),"one delayed takeover of the same truck");
                }h.succeed();});
            });
        });
    }
    @GameTest(template="blackwatch_arena",batch="vehicleBoarding",timeoutTicks=190)
    public static void unconfirmedGripExpiresWithoutConsumptionOrCredit(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,717000);
        var v=fullTank(f);var riders=java.util.List.copyOf(v.getPassengers());var p=prototype(h,f);
        h.runAfterDelay(40,()->{
            int ep=ModAttachments.getData(p,ModAttachments.PLAYER_STATE).getEvolutionPoints();
            h.assertTrue(VehicleBoardingPayload.mount(v.getUUID()).handle(p),"grab a full tank");
            h.runAfterDelay(1,()->{
                var b=v.boarding();long now=f.level.getGameTime();
                h.assertTrue(b!=null&&b.awaitingTakeover()&&!b.canTakeover(now)
                        &&!VehicleBoardingPayload.takeover(v.getUUID(),b.began()).handle(p),
                        "use before contact is rejected instead of being buffered");
                h.assertTrue(VehicleBoarding.GRIP_TIMEOUT==100,"the hatch allows five seconds without input");
                long untilExpiry=b.began()+b.catchAt()+VehicleBoarding.GRIP_TIMEOUT-now;
                h.runAfterDelay(untilExpiry-1,()->h.assertTrue(v.boarding()!=null
                        &&v.boarding().canTakeover(f.level.getGameTime())&&v.onGrip(p.getUUID())
                        &&riders.stream().allMatch(r->r.getVehicle()==v),"last tick still waits for use"));
                h.runAfterDelay(untilExpiry,()->h.assertTrue(!VehicleBoardingPayload.takeover(v.getUUID(),b.began()).handle(p),
                        "a first press exactly at expiry cannot rescue an unanswered grip"));
                h.runAfterDelay(untilExpiry+2,()->{try(f){
                    h.assertTrue(!p.isPassenger()&&v.boarding()==null&&!v.controlLocked()&&!VehicleHijackSystem.active(p)
                            &&v.controlLease(p.getUUID())==null&&v.playerOwner()==null&&riders.stream().allMatch(r->r.isAlive()&&r.getVehicle()==v)
                            &&ep==ModAttachments.getData(p,ModAttachments.PLAYER_STATE).getEvolutionPoints()
                            &&!VehicleBoardingPayload.takeover(v.getUUID(),b.began()).handle(p),
                            "timeout releases the claim without consuming a soldier or awarding evolution points");
                }h.succeed();});
            });
        });
    }

    @GameTest(template="blackwatch_arena",batch="vehicleBoarding",timeoutTicks=210)
    public static void stoppingOnePullShortKeepsTheTankCrewAndExpiresFromLastUse(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,720000);
        var v=fullTank(f);var p=prototype(h,f);var riders=java.util.List.copyOf(v.getPassengers());
        h.runAfterDelay(40,()->{
            int ep=ModAttachments.getData(p,ModAttachments.PLAYER_STATE).getEvolutionPoints();
            h.assertTrue(VehicleBoardingPayload.mount(v.getUUID()).handle(p),"grab a crewed tank");
            atGripTick(h,v,VehicleBoarding::catchAt,()->{
                var grip=v.boarding();
                int presses=HATCH_PULLS-1;
                pullHatch(h,v,p,grip,presses);
                h.runAfterDelay(grip.complete()-grip.catchAt()+2,()->{
                    var b=v.boarding();long now=f.level.getGameTime();
                    h.assertTrue(b!=null&&b.pulls()==presses&&b.awaitingTakeover()&&b.canTakeover(now)
                            &&b.tick(now)<=b.secondPull()+5&&b.tick(now)<b.impact()
                            &&riders.stream().allMatch(r->r.isAlive()&&r.getVehicle()==v)
                            &&v.playerOwner()==null&&v.controlLease(p.getUUID())==null,
                            "stopping one pull short cannot open the hatch or displace the driver");
                    h.assertTrue(!new VehicleBoardingPayload(v.getUUID(),grip.began()).handle(p)
                            &&!VehicleBoardingPayload.pull(v.getUUID(),grip.began()-1,6).handle(p),
                            "a stroke or stale use cannot complete the action or reset its timeout");
                });
                int expiry=(presses-1)*PULL_INTERVAL+VehicleBoarding.GRIP_TIMEOUT;
                h.runAfterDelay(expiry-1,()->h.assertTrue(v.boarding()!=null&&v.onGrip(p.getUUID())
                        &&v.boarding().canTakeover(f.level.getGameTime())&&v.boarding().pulls()==presses,
                        "each accepted pull extends the grip until the last eligible tick"));
                h.runAfterDelay(expiry,()->h.assertTrue(!VehicleBoardingPayload.pull(v.getUUID(),grip.began(),6).handle(p),
                        "the first expired tick already rejects further pulls"));
                h.runAfterDelay(expiry+2,()->{try(f){
                    h.assertTrue(!p.isPassenger()&&!VehicleHijackSystem.active(p)&&v.boarding()==null
                            &&!v.controlLocked()&&v.playerOwner()==null&&v.controlLease(p.getUUID())==null
                            &&riders.stream().allMatch(r->r.isAlive()&&r.getVehicle()==v)
                            &&ep==ModAttachments.getData(p,ModAttachments.PLAYER_STATE).getEvolutionPoints()
                            &&!VehicleBoardingPayload.pull(v.getUUID(),grip.began(),6).handle(p),
                            "idle expiry returns every seat and invalidates the unfinished grip without credit");
                }h.succeed();});
            });
        });
    }

    private static void coastWithRealDriver(GameTestHelper h,boolean reversing){
        var f=new MilitaryVehicleGameTest.Fixture(h,reversing?508000:507000);
        var v=reversing?f.truck():fullTank(f);
        if(reversing)crew(f,v);
        var p=prototype(h,f);
        p.setPos(f.x-9,81,0);
        h.runAfterDelay(40,()->{
            double limit=v.definition().maxSpeed(),sign=reversing?-1:1;
            var moving=v.moveVehicle(sign*limit,0);
            double origin=v.getZ();
            p.setPos(v.getX()-2.55,81,origin+(reversing?1.96:0));
            h.assertTrue(moving.distance()*sign>limit*.95&&VehicleBoardingPayload.mount(v.getUUID()).handle(p),"grip the moving vehicle from the side");
            confirmAtContact(h,v,p);
            h.runAfterDelay(4,()->{
                double moved=(v.getZ()-origin)*sign;
                h.assertTrue(p.getVehicle()==v&&v.controlLocked()&&v.controlLease(p.getUUID())==null
                        &&moved>0&&moved<limit*4,"inertia in the direction of travel with no steering lease: "+moved);
                h.assertTrue(v.moveVehicle(limit,2).distance()==0&&v.getYRot()==0,"exterior rider and AI cannot accelerate");
            });
            h.runAfterDelay(16,()->{
                double moved=(v.getZ()-origin)*sign;
                h.assertTrue(moved>limit*1.5&&moved<=limit*(reversing?2.51:4.51)
                        &&v.getDeltaMovement().lengthSqr()<1e-7&&v.playerOwner()==null,
                        "bounded braking before the crew are extracted: "+moved);
            });
            h.runAfterDelay(82,()->{try(f){
                h.assertTrue(p.getVehicle()==v&&p.getUUID().equals(v.playerOwner())&&!v.controlLocked(),
                        "same vehicle drives after boarding from motion");
            }h.succeed();});
        });
    }
    @GameTest(template="blackwatch_arena",batch="vehicleBoardingMotion",timeoutTicks=155)
    public static void movingTankRetainsMomentumWithoutControl(GameTestHelper h){coastWithRealDriver(h,false);}
    @GameTest(template="blackwatch_arena",batch="vehicleBoardingMotion",timeoutTicks=155)
    public static void reversingTruckBrakesInReverseDuringGrip(GameTestHelper h){coastWithRealDriver(h,true);}
    @GameTest(template="blackwatch_arena",batch="vehicleBoardingMotion",timeoutTicks=645)
    public static void exteriorRiderRequiresOwnClearanceOnMovingHull(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,509000);
        var v=fullTank(f);var p=prototype(h,f);
        h.runAfterDelay(40,()->onTrackedHull(h,f,v,p,560,()->{
            h.assertTrue(VehicleBoardingPayload.mount(v.getUUID()).handle(p),"side grip");
            h.runAfterDelay(4,()->{try(f){
                var b=v.boarding();
                h.assertTrue(b!=null&&p.getVehicle()==v,
                        "expected an exterior grip after 4 ticks, boarding="+b+" rider="+p.getVehicle()
                                +" request="+VehicleHijackSystem.claimed(v)+" alive="+p.isAlive()
                                +" seats="+v.getPassengers().size()+" player="+p.position()+" tank="+v.position()
                                +" available="+VehicleHijackSystem.hijackEligible(p,true)+" hand="+p.getMainHandItem());
                var tick=b.tick(f.level.getGameTime());
                var here=BoardingContact.world(v,BoardingPath.actor(b,tick));
                var step=new net.minecraft.world.phys.Vec3(-.65,0,0);
                h.assertTrue(BoardingContact.clearCarry(p,v,b,tick,step),"clear exterior path");
                var obstacle=net.minecraft.core.BlockPos.containing(here.add(step).add(-.24,1,0));
                f.level.setBlock(obstacle,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),2);
                h.assertTrue(!BoardingContact.clearCarry(p,v,b,tick,step),"rider must not sweep into a wall outside the tank");
                f.level.setBlock(obstacle,net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),2);
                p.stopRiding();
            }h.succeed();});
        }));
    }
    // Forced chunks can contain blocks before remote entities start ticking.
    // Wait only for the fixture. An actual grip attempt is never retried.
    private static void onTrackedHull(GameTestHelper h,MilitaryVehicleGameTest.Fixture f,
                                      MilitaryVehicle v,ServerPlayer p,int remaining,Runnable test){
        if(v.tickCount>0&&f.level.getEntity(v.getUUID())==v&&f.level.getEntity(p.getUUID())==p){
            test.run();
        }else if(remaining>0){
            h.runAfterDelay(1,()->onTrackedHull(h,f,v,p,remaining-1,test));
        }else{
            f.close();
            h.fail("remote fixture did not reach entity ticking before requesting a grip");
        }
    }
    private static MilitaryVehicle fullTank(MilitaryVehicleGameTest.Fixture f) {
        var v=ModEntities.BLACKWATCH_TANK.get().create(f.level);
        v.setPos(f.x+.5,81,.5);f.level.addFreshEntity(v);f.entities.add(v);
        crew(f,v);crew(f,v);crew(f,v);
        return v;
    }
    private static final int HATCH_PULLS=6, PULL_INTERVAL=3;

    /** Use the real input packets. A replay within this tick must not count as another pull. */
    private static void pullHatch(GameTestHelper h,MilitaryVehicle v,ServerPlayer p,VehicleBoarding grip,int count){
        h.assertTrue(grip.tank()&&grip.catchAt()==grip.approach()&&grip.pulls()==0,
                "a tank accepts the first pull only at its hatch");
        var unnumbered=VehicleBoardingPayload.takeover(v.getUUID(),grip.began());
        var left=new VehicleBoardingPayload(v.getUUID(),grip.began());
        for(int i=0;i<count;i++){
            int step=i+1, elapsed=i*PULL_INTERVAL;
            Runnable pull=()->{
                long now=v.level().getGameTime();
                var before=v.boarding();
                h.assertTrue(before!=null&&before.began()==grip.began()&&before.canTakeover(now)
                        &&before.pulls()==step-1&&now==grip.began()+grip.catchAt()+elapsed,
                        "the same grip accepts a fresh press at the expected time, step "+step);
                var use=VehicleBoardingPayload.pull(v.getUUID(),grip.began(),step);
                h.assertTrue(!left.handle(p)&&!unnumbered.handle(p)&&use.handle(p)&&!use.handle(p),
                        "one use press counts per tick and left click never moves the hatch, step "+step);
                var after=v.boarding();
                var driver=v.occupant(VehicleDefinition.Job.DRIVER);
                h.assertTrue(after!=null&&after.pulls()==step&&after.awaitingTakeover()==(step<HATCH_PULLS)
                        &&after.tick(now)==grip.catchAt()+elapsed&&driver!=null&&grip.driver(driver.getUUID())
                        &&p.getVehicle()==v&&v.controlLease(p.getUUID())==null&&v.playerOwner()==null,
                        "continuous pulls preserve the animation frame, driver and control lock, step "+step);
            };
            if(elapsed==0)pull.run();
            else h.runAfterDelay(elapsed,pull);
        }
    }

    private static void confirmAtContact(GameTestHelper h,MilitaryVehicle v,ServerPlayer p){
        atGripTick(h,v,VehicleBoarding::catchAt,()->{
            var grip=v.boarding();
            long now=v.level().getGameTime();
            h.assertTrue(grip!=null&&grip.actor(p.getUUID())&&grip.canTakeover(now)
                    &&grip.tick(now)==grip.catchAt()&&v.controlLease(p.getUUID())==null,
                    "the grab only reaches an exterior handhold");
            if(grip.tank()){
                pullHatch(h,v,p,grip,HATCH_PULLS);
                return;
            }
            var use=VehicleBoardingPayload.takeover(v.getUUID(),grip.began());
            h.assertTrue(use.handle(p)&&!use.handle(p)&&!v.boarding().awaitingTakeover()
                    &&v.boarding().tick(now)==grip.catchAt(),"one fresh use starts at the catch frame");
        });
    }

    /** A request attaches at the end of the level tick. Schedule from the real attachment clock. */
    private static void atGripTick(GameTestHelper h, MilitaryVehicle v,
            java.util.function.ToIntFunction<VehicleBoarding> moment, Runnable check) {
        h.runAfterDelay(2,()->{
            var action=v.boarding();
            h.assertTrue(action!=null,"a real action was established before checking its contact events");
            int now=action.tick(v.level().getGameTime());
            int target=moment.applyAsInt(action);
            h.assertTrue(target>=now,"the requested contact event has not passed");
            if(target==now)check.run();
            else h.runAfterDelay(target-now,check);
        });
    }

    @GameTest(template="blackwatch_arena",batch="vehicleBoarding",timeoutTicks=165)
    public static void abortInsideBeforeTheMuffledCuePreservesAllOriginalCrewAndCredit(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,504000);
        var v=fullTank(f);var p=prototype(h,f);var riders=java.util.List.copyOf(v.getPassengers());
        h.runAfterDelay(40,()->{
            int ep=ModAttachments.getData(p,ModAttachments.PLAYER_STATE).getEvolutionPoints();
            h.assertTrue(VehicleBoardingPayload.mount(v.getUUID()).handle(p),"begin occupied tank action");
            confirmAtContact(h,v,p);
            atGripTick(h,v,a->a.release(),()->{
                var b=v.boarding();
                h.assertTrue(b!=null&&b.tick(f.level.getGameTime())<b.extract()
                        &&p.getY()+1.7<v.getY()+b.port().y&&riders.stream().allMatch(r->r.getVehicle()==v),
                        "player has passed beneath the rim but has not consumed anyone");
                p.stopRiding();
            });
            h.runAfterDelay(81,()->{try(f){
                h.assertTrue(!VehicleHijackSystem.active(p)&&v.boarding()==null&&v.playerOwner()==null
                        &&v.controlLease(p.getUUID())==null&&riders.stream().allMatch(r->r.isAlive()&&r.getVehicle()==v)
                        &&ep==ModAttachments.getData(p,ModAttachments.PLAYER_STATE).getEvolutionPoints(),"no phantom death, currency, lease or capture");
            }h.succeed();});
        });
    }
    @GameTest(template="blackwatch_arena",batch="vehicleBoarding",timeoutTicks=180)
    public static void sixUsePressesLoadTheHatchWithoutMovingTheHandoff(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,491000);
        var v=fullTank(f);var p=prototype(h,f);var riders=java.util.List.copyOf(v.getPassengers());
        var previous=v.inventory().snapshot();
        h.runAfterDelay(40,()->{
            h.assertTrue(VehicleBoardingPayload.mount(v.getUUID()).handle(p),"empty hand grips the occupied tank");
            confirmAtContact(h,v,p);
            h.runAfterDelay(7,()->{
                var b=v.boarding();
                h.assertTrue(b!=null&&v.hasPassenger(p)&&v.getPassengers().size()==4&&b.route()==VehicleBoarding.Route.FLANK,"real exterior body even on full tank");
                h.assertTrue(v.seatOf(p.getUUID())==null&&v.controlLease(p.getUUID())==null&&v.playerOwner()==null,"grip is not a fourth crew seat");
                h.assertTrue(!new com.codex.blacklight.network.VehicleSeatPayload(v.getUUID()).handle(p),"seat change cannot bypass grip");
                h.assertTrue(!new VehicleBoardingPayload(v.getUUID(),b.began()).handle(p)
                        &&!VehicleBoardingPayload.pull(v.getUUID(),b.began(),1).handle(p)&&v.boarding().pulls()==0,
                        "neither left click nor an early use while climbing can preload a pull");
            });
            atGripTick(h,v,a->a.catchAt()+1,()->{
                var b=v.boarding();
                h.assertTrue(b!=null&&p.getY()>83&&p.getVehicle()==v&&b.pulls()==1&&b.awaitingTakeover(),
                        "the first press braces the rider above the hull");
                h.assertTrue(!VehicleBoardingPayload.pull(v.getUUID(),b.began()-1,2).handle(p),"stale grip");
                h.assertTrue(!VehicleBoardingPayload.pull(java.util.UUID.randomUUID(),b.began(),2).handle(p),"wrong host");
            });
            atGripTick(h,v,a->a.catchAt()+(HATCH_PULLS-1)*PULL_INTERVAL+1,()->{
                var b=v.boarding();
                h.assertTrue(b!=null&&!b.awaitingTakeover()&&b.pulls()==HATCH_PULLS
                        &&!new VehicleBoardingPayload(v.getUUID(),b.began()).handle(p)
                        &&!VehicleBoardingPayload.pull(v.getUUID(),b.began(),7).handle(p)
                        &&riders.stream().allMatch(r->r.getVehicle()==v),
                        "neither extra use nor a late left click can skip the final pry");
            });
            atGripTick(h,v,VehicleBoarding::impact,()->{
                var b=v.boarding();
                h.assertTrue(b!=null&&b.pulls()==HATCH_PULLS&&b.early()>=0&&b.late()>=0
                        &&b.tick(f.level.getGameTime())==b.impact()
                        &&b.open(b.impact())<.10f&&v.controlLease(p.getUUID())==null,
                        "six use presses do not skip the loaded hinge");
            });
            var driver=(MilitarySoldier)v.occupant(VehicleDefinition.Job.DRIVER);
            int ep=ModAttachments.getData(p,ModAttachments.PLAYER_STATE).getEvolutionPoints();
            int gain=com.codex.blacklight.power.AssimilationSystem.fullReward(driver);
            atGripTick(h,v,a->a.entryStart()+2,()->{
                var b=v.boarding();
                h.assertTrue(b!=null&&b.driver(driver.getUUID())&&driver.getVehicle()==v&&v.playerOwner()==null
                        &&b.stage(b.tick(f.level.getGameTime()))==VehicleBoarding.Stage.ENTER
                        &&b.tissue(b.tick(f.level.getGameTime()))==0&&b.draw(b.tick(f.level.getGameTime()))==0
                        &&driver.getY()<v.getY()+b.port().y&&ModAttachments.getData(p,ModAttachments.PLAYER_STATE).getEvolutionPoints()==ep,
                        "player enters before any absorption or credit");
            });
            atGripTick(h,v,a->a.release()-1,()->{
                var b=v.boarding();
                h.assertTrue(b!=null&&p.getY()+1.7<v.getY()+b.port().y&&v.occupant(VehicleDefinition.Job.DRIVER)==driver
                        &&driver.getVehicle()==v&&driver.isAlive()&&v.controlLease(p.getUUID())==null,
                        "operator remains in the driver's seat until the player is fully inside");
            });
            atGripTick(h,v,a->a.extract()+1,()->{
                var b=v.boarding();
                h.assertTrue(b!=null&&b.open(b.tick(f.level.getGameTime()))==0&&b.enter(b.tick(f.level.getGameTime()))==1,
                        "muffled consumption can only finish with the lid shut");
                h.assertTrue(riders.stream().noneMatch(r->r.isPassenger())&&v.controlLease(p.getUUID())==null,
                        "real release precedes ownership");
                h.assertTrue(driver.isRemoved()&&f.level.getEntity(driver.getUUID())==null&&gain>0
                        &&ModAttachments.getData(p,ModAttachments.PLAYER_STATE).getEvolutionPoints()==ep+gain,
                        "the driver was consumed with exactly one normal reward before takeover");
                h.assertTrue(riders.stream().filter(e->e!=driver).noneMatch(e->com.codex.blacklight.combat.ImpactControl.knockedDown((MilitarySoldier)e)),
                        "passengers that stepped onto the ground are not thrown like the driver");
            });
            atGripTick(h,v,a->a.complete()+2,()->{try(f){
                h.assertTrue(!v.controlLocked()&&v.boarding()==null&&p.getVehicle()==v&&v.occupant(VehicleDefinition.Job.DRIVER)==p
                        &&v.controlLease(p.getUUID())!=null&&p.getUUID().equals(v.playerOwner()),"six presses preserve the full sequence and grant one lease");
                h.assertTrue(previous.equals(v.inventory().snapshot())&&riders.stream().filter(r->r!=driver).allMatch(r->r.isAlive()&&f.level.getEntity(r.getUUID())==r)
                    &&ModAttachments.getData(p,ModAttachments.PLAYER_STATE).getEvolutionPoints()==ep+gain,"no extra supplies, double reward or replacement crew");
            }h.succeed();});
        });
    }
    @GameTest(template="blackwatch_arena",batch="vehicleBoarding",timeoutTicks=150)
    public static void holsterManualThenGrabWithoutSneaking(GameTestHelper h) {
        var f = new MilitaryVehicleGameTest.Fixture(h, 506500);
        var v = fullTank(f);
        var p = prototype(h, f);
        h.runAfterDelay(40, () -> {
            var inv = p.getInventory();
            inv.selected = 8;
            inv.setItem(8, new net.minecraft.world.item.ItemStack(com.codex.blacklight.registry.ModItems.SURVIVAL_MANUAL.get()));
            var grab = VehicleBoardingPayload.mount(v.getUUID());
            v.interact(p, net.minecraft.world.InteractionHand.MAIN_HAND);
            h.assertTrue(!grab.handle(p) && !VehicleHijackSystem.active(p) && !p.isPassenger() && v.getPassengers().size() == 3,
                    "reading the starter book cannot start a takeover");
            inv.selected = 7;
            v.interact(p, net.minecraft.world.InteractionHand.MAIN_HAND);
            h.assertTrue(!VehicleHijackSystem.active(p) && !p.isPassenger(),
                    "using an occupied tank from outside cannot claim it");
            p.setShiftKeyDown(true);
            h.assertTrue(!grab.handle(p) && !VehicleHijackSystem.active(p), "sneaking does not queue an unwanted grab");
            p.setShiftKeyDown(false);
            h.assertTrue(grab.handle(p), "a fresh grab starts climbing");
            atGripTick(h,v,a->a.catchAt()+1, () -> {
                h.assertTrue(v.onGrip(p.getUUID()) && p.getVehicle() == v && v.boarding().canTakeover(f.level.getGameTime()),
                        "waits on the hull until the player uses the takeover action");
                inv.selected = 8;
            });
            atGripTick(h,v,a->a.catchAt()+6, () -> {
                try (f) {
                    h.assertTrue(!p.isPassenger() && v.boarding() == null && v.playerOwner() == null
                            && v.getPassengers().size() == 3 && !VehicleHijackSystem.active(p)
                            && p.getMainHandItem().is(com.codex.blacklight.registry.ModItems.SURVIVAL_MANUAL.get()),
                            "switching back to the book releases the grip and preserves the original crew");
                }
                h.succeed();
            });
        });
    }
    @GameTest(template="blackwatch_arena",batch="vehicleBoarding",timeoutTicks=150)
    public static void rearGripDismountKeepsDriverAndAmmunition(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,492000);
        var v=fullTank(f);var p=prototype(h,f);p.setPos(f.x-.7,81,-4.45);
        var old=v.occupant(VehicleDefinition.Job.DRIVER);
        h.runAfterDelay(40,()->{
            h.assertTrue(VehicleBoardingPayload.mount(v.getUUID()).handle(p),"rear access is measured against hull not distant driver");
            atGripTick(h,v,a->a.catchAt()+1,()->{
                var b=v.boarding();
                h.assertTrue(b!=null&&b.route()==VehicleBoarding.Route.STERN&&b.canTakeover(f.level.getGameTime())
                        &&p.getVehicle()==v,"stern route attached");
                var jump=new VehicleBoardingPayload(v.getUUID(),b.began(),VehicleBoardingPayload.Command.LEAP);
                h.assertTrue(jump.handle(p)&&!jump.handle(p)&&!VehicleBoardingPayload.takeover(v.getUUID(),b.began()).handle(p),
                        "jump releases the exterior grip and invalidates pending use");
            });
            atGripTick(h,v,a->a.catchAt()+7,()->{try(f){
                h.assertTrue(!VehicleHijackSystem.active(p)&&v.boarding()==null&&!v.controlLocked()&&v.getPassengers().size()==3,"no stranded exterior rider or lock");
                h.assertTrue(v.playerOwner()==null&&old.getVehicle()==v&&v.occupant(VehicleDefinition.Job.DRIVER)==old,"same operator returns to control");
            }h.succeed();});
        });
    }
    @GameTest(template="blackwatch_arena",batch="vehicleBoarding",timeoutTicks=150)
    public static void obstructionAfterRealMountStopsRoofTraversal(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,493000);
        var v=fullTank(f);var p=prototype(h,f);
        h.runAfterDelay(40,()->{
            h.assertTrue(VehicleBoardingPayload.mount(v.getUUID()).handle(p),"start");
            h.runAfterDelay(7,()->{
                h.assertTrue(p.getVehicle()==v, "physical latch at "+p.position()+", passengers="+v.getPassengers()
                        +", eligible="+VehicleHijackSystem.hijackEligible(p,true)+", hand="+p.getMainHandItem()+", plan="+v.boarding());
                var b=v.boarding();
                h.assertTrue(b!=null&&b.tick(f.level.getGameTime())<b.catchAt(),"still climbing before the hatch");
                var next=BoardingContact.world(v,BoardingPath.actor(b,b.catchAt()));
                f.level.setBlock(net.minecraft.core.BlockPos.containing(next.add(0,1.22,0)),
                        net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
            });
            h.runAfterDelay(28,()->{try(f){
                h.assertTrue(p.getVehicle()==null&&v.getPassengers().size()==3&&v.boarding()==null
                        &&v.playerOwner()==null&&!VehicleHijackSystem.active(p),"new obstruction before hatch interrupts without extraction");
            }h.succeed();});
        });
    }
    @GameTest(template="blackwatch_arena",batch="vehicleBoarding",timeoutTicks=160)
    public static void allExitsMustBeSafeBeforeAnyOriginalBodyMovesOut(GameTestHelper h){
        var f=new MilitaryVehicleGameTest.Fixture(h,494000);var v=fullTank(f);var p=prototype(h,f);
        var crew=java.util.List.copyOf(v.getPassengers());
        h.runAfterDelay(40,()->{
            h.assertTrue(VehicleBoardingPayload.mount(v.getUUID()).handle(p),"start");
            confirmAtContact(h,v,p);
            atGripTick(h,v,a->a.impact()-2,()->{
                h.assertTrue(v.boarding()!=null&&!v.boarding().awaitingTakeover()&&p.getVehicle()==v,
                        "all hatch pulls accepted before the exits become unsafe");
                for(int x=-6;x<=6;x++)for(int z=-7;z<=7;z++)
                    f.level.setBlock(new net.minecraft.core.BlockPos(f.x+x,80,z),net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),3);
            });
            h.runAfterDelay(64,()->{try(f){
                h.assertTrue(v.playerOwner()==null&&v.boarding()==null&&crew.stream().allMatch(m->m.getVehicle()==v),"no partial transfer into unsafe space");
            }h.succeed();});
        });
    }
}
