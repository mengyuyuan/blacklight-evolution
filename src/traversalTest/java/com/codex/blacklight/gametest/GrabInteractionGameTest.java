package com.codex.blacklight.gametest;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.registry.EncounterEntities;
import com.codex.blacklight.entity.EncounterKind;
import com.codex.blacklight.world.GreeneHiveCave;

import com.codex.blacklight.combat.*;
import com.codex.blacklight.item.GreeneTissueItem;
import com.codex.blacklight.registry.ModItems;
import com.codex.blacklight.mode.PrototypeSurvivalLock;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import com.codex.blacklight.network.ClawActionPayload.Action;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.*;
import java.util.UUID;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class GrabInteractionGameTest {
    // A queued action on this close cow is accepted on frame 30 (tick 10).
    // Idle pickup still uses the full 26-tick settling clip.
    private static final int CONTACT_TICK = 10;
    private static com.codex.blacklight.entity.BlacklightInfectedHost evolvedBody(net.minecraft.server.level.ServerLevel level,Vec3 pos){
        var mob=ModEntities.INFECTED_HOST.get().create(level);
        var tag=new net.minecraft.nbt.CompoundTag();mob.saveWithoutId(tag);
        var host=new net.minecraft.nbt.CompoundTag();
        host.putString("Type","minecraft:zombie");host.putString("Family","ground");host.putBoolean("Evolved",true);
        host.putBoolean("Humanoid",true);host.putFloat("Width",1.064F);host.putFloat("Height",2.4192F);
        tag.put("BlacklightHost",host);mob.load(tag);mob.setPos(pos);mob.setNoAi(true);mob.setNoGravity(true);
        level.addFreshEntity(mob);return mob;
    }
    private static void face(ServerPlayer p,Vec3 point){
        var v=point.subtract(p.getEyePosition());
        p.setYRot((float)Math.toDegrees(Math.atan2(-v.x,v.z)));
        p.setXRot((float)-Math.toDegrees(Math.atan2(v.y,v.horizontalDistance())));
    }
    private static final net.minecraft.server.level.TicketType<UUID> CAVE_TICKET=
            net.minecraft.server.level.TicketType.create("blacklight_cave_throw_qa",UUID::compareTo,1260);
    @GameTest(template="wall_test",batch="cave_throw",timeoutTicks=1200)
    public static void feedsFromNaturalCaveFloor(GameTestHelper h){
        var l=h.getLevel().getServer().getLevel(com.codex.blacklight.city.CityTravel.WORLD);
        var den=GreeneHiveCave.site(l.getSeed(),0);
        // The far throw crosses the structure boundary and a fake player loads no chunks.
        var chunk=new net.minecraft.world.level.ChunkPos(den);var lease=UUID.randomUUID();
        l.getChunkSource().addRegionTicket(CAVE_TICKET,chunk,5,lease);
        // The mouth is south of the site. A 29-block throw can start three chunks from the origin.
        // Pin the farthest chunk itself. With the den near a chunk edge, z+35 can
        // fall in a third chunk. Off-thread entity storage must finish before the shot.
        var lane=new net.minecraft.world.level.ChunkPos(den.south(35));
        l.getChunkSource().addRegionTicket(CAVE_TICKET,lane,4,lease);
        for(int dx=-3;dx<=3;dx++)for(int dz=-3;dz<=3;dz++)l.getChunk((den.getX()>>4)+dx,(den.getZ()>>4)+dz);
        // Synchronous block access alone is insufficient for entity queries across chunk boundaries.
        h.startSequence().thenWaitUntil(()->{
            for(int dx : new int[]{-2,0,5})for(int dz : new int[]{0,8,20,32,35}){
                var pos=den.offset(dx,0,dz);
                h.assertTrue(l.isPositionEntityTicking(pos),"cave throw lane is not ticking yet at "+pos);
            }
        }).thenExecute(()->runCave(h,l,den,chunk,lease));
    }
    private static void runCave(GameTestHelper h,net.minecraft.server.level.ServerLevel l,net.minecraft.core.BlockPos den,
            net.minecraft.world.level.ChunkPos chunk,UUID lease){
        var b=EncounterEntities.CREATURES.get(EncounterKind.ELIZABETH_GREENE).get().create(l);
        int ground=GreeneHiveCave.column(den,den.getX(),den.getZ()).floor();
        b.moveTo(den.getX()+.5,ground,den.getZ()+.5,0,0);b.setNoGravity(true);b.startGreeneOutbreak();l.addFreshEntity(b);
        var p=FakePlayerFactory.get(l,new GameProfile(UUID.randomUUID(),"cave-throw"));p.tickCount=100;
        var powers=ModAttachments.getData(p,ModAttachments.PLAYER_STATE);powers.infect();powers.setPrototypeMode(true);powers.activate(PowerForm.CLAWS);
        var bodies=new java.util.ArrayList<net.minecraft.world.entity.Mob>();
        // Manual player ticks don't advance the level clock used by grab and lock input.
        // Allow four ticks for a new grab, retaining the mouth lock until the rim swap.
        b.setHealth(b.getMaxHealth()*.50F);float hp=b.getHealth();
        Runnable cleanup=()->{
            ConsumeSystem.cancel(p);for(var m:bodies)m.discard();b.discard();
            l.getChunkSource().removeRegionTicket(CAVE_TICKET,chunk,5,lease);
            l.getChunkSource().removeRegionTicket(CAVE_TICKET,new net.minecraft.world.level.ChunkPos(den.south(35)),4,lease);
        };
        java.util.function.IntConsumer attempt=shot->{
            try{
                // Advance the encounter only during the scripted attempts, not the input gaps.
                b.setNoAi(false);
                boolean blocked=shot==0, jump=shot==2;
                var state=b.spiderData().copy();state.putLong("NextMeal",0);state.putLong("NextMove",l.getGameTime()+500);
                b.spiderData(state);b.tickCount=100;
                var mouth=b.spider.mouth(1);var stand=mouth.add(0,0,shot==1?29:17);
                var col=net.minecraft.core.BlockPos.containing(stand);
                int y=GreeneHiveCave.column(den,col.getX(),col.getZ()).floor();
                var feet=new net.minecraft.core.BlockPos(col.getX(),y,col.getZ());
                h.assertTrue(!l.getBlockState(feet.below()).getCollisionShape(l,feet.below()).isEmpty(),"natural floor supports the shooter");
                p.setPos(stand.x,y,stand.z);p.setDeltaMovement(Vec3.ZERO);p.setOnGround(true);face(p,mouth);
                var cargo=evolvedBody(l,p.position().add(0,0,-1.85));bodies.add(cargo);
                b.spider.tick();
                h.assertTrue(!b.spider.feeding(),"full-health evolved survives natural selection");
                cargo.setHealth(cargo.getMaxHealth()*.32F);
                var food=ModEntities.COMMON_INFECTED.get().create(l);food.moveTo(mouth.x+4,mouth.y,mouth.z+5,0,0);food.setNoGravity(true);food.setNoAi(true);l.addFreshEntity(food);bodies.add(food);
                b.spider.tick();
                h.assertTrue(b.spider.feeding() && b.spiderData().getUUID("Prey").equals(food.getUUID()),"meal selects ordinary food while the evolved is wounded");
                var feeding=b.spiderData().copy();feeding.putBoolean("PreyLeft",shot!=1);b.spiderData(feeding);
                if(shot!=1)CombatTargeting.requestLock(p,b.getId(),SpiderAnatomy.MOUTH);
                h.assertTrue(CombatTargeting.locked(p)==b,"can prelock the mouth from the cave floor");
                ClawCombatSystem.handle(p,Action.GRAB);tick(p,ConsumeVisual.captureDuration(PowerForm.CLAWS));
                h.assertTrue(ConsumeSystem.holding(p) && CombatTargeting.locked(p)==b,"prelocked mouth does not block grabbing wounded host");
                ClawCombatSystem.handle(p,Action.IMPLANT_HELD);h.assertTrue(cargo.getPersistentData().getBoolean(SpiderPhase.TUMOR),"X implants held host");
                if(jump){CombatTargeting.requestLock(p,-1);p.setOnGround(false);p.move(net.minecraft.world.entity.MoverType.SELF,new Vec3(0,1.05,0));tick(p,1);}
                if(shot==1){
                    CombatTargeting.requestLock(p,b.getId(),SpiderAnatomy.RIM);
                    h.assertTrue(CombatTargeting.lockedSelection(p).region()==SpiderAnatomy.RIM,"outer ring is preselected before aiming into the open gap");
                }
                face(p,mouth);
                var wall=net.minecraft.core.BlockPos.containing(p.getEyePosition().lerp(mouth,.28));
                ClawCombatSystem.handle(p,Action.GRAB_THROW_START);ClawCombatSystem.handle(p,Action.GRAB_THROW_RELEASE);
                if(blocked)for(int x=-2;x<=2;x++)for(int j=-2;j<=3;j++)l.setBlockAndUpdate(wall.offset(x,j,0),Blocks.STONE.defaultBlockState());
                tick(p,6);
                h.assertTrue(ConsumeSystem.inFlight(cargo),"release launches cargo on "+shot);
                int flight=0;var start=cargo.position();
                while(ConsumeSystem.inFlight(cargo) && flight++<41){ConsumeSystem.thrown(new com.codex.blacklight.combat.ForgeEntityTickEvent.Pre(cargo));SpiderPhase.settle(l);}
                if(blocked){
                    h.assertTrue(b.spiderData().getInt("Oral")==0 && b.getHealth()==hp && food.isAlive(),"solid wall prevents feeding");
                    for(int x=-2;x<=2;x++)for(int j=-2;j<=3;j++)l.setBlockAndUpdate(wall.offset(x,j,0),Blocks.CAVE_AIR.defaultBlockState());
                    var reset=b.spiderData().copy();reset.remove("Prey");reset.remove("PreyId");b.spiderData(reset);
                }else{
                    h.assertTrue(b.spiderData().getInt("Oral")==shot && food.isAlive() && b.getHealth()==hp,
                            "mouth outcome "+shot+" ticks="+flight+" launch="+start+" impact="+cargo.position()+" mouth="+mouth+" blast="+b.spiderData().getInt("BlastPart"));
                    System.out.println("CAVE_OFFER distance="+p.getEyePosition().distanceTo(mouth)+" jump="+jump+" flightTicks="+flight+" oral="+shot);
                }
                cargo.discard();food.discard();
                b.setNoAi(true);
            }catch(RuntimeException|Error ex){cleanup.run();throw ex;}
        };
        Runnable legCheck=()->{
            b.setNoAi(false);
            h.assertTrue(b.spider.sealed(),"two physical mouth hits permanently seal healing");
            // After sealing the mouth, throw an ordinary body at a visible leg from the same cave floor.
            var at=p.position();int floorY=GreeneHiveCave.column(den,(int)Math.floor(at.x),(int)Math.floor(at.z)).floor();
            p.setPos(at.x,floorY,at.z);p.setOnGround(true);
            var leg=TargetSelection.choices(p,b).stream().filter(s->s.region()>=SpiderAnatomy.FIRST_LEG && !SpiderAnatomy.tendon(s.region()) && s.visibleWithinRange(p,48))
                    .min(java.util.Comparator.comparingDouble(s->s.distanceSquared(p))).orElseThrow();
            var aim=leg.point(p);face(p,aim);
            CombatTargeting.requestLock(p,b.getId(),leg.region());
            var ordinary=EntityType.COW.create(l);var forward=aim.subtract(p.getEyePosition()).multiply(1,0,1).normalize();
            ordinary.setPos(p.position().add(forward.scale(1.5)));ordinary.setNoAi(true);l.addFreshEntity(ordinary);bodies.add(ordinary);
            ClawCombatSystem.handle(p,Action.GRAB);tick(p,ConsumeVisual.captureDuration(PowerForm.CLAWS));
            h.assertTrue(ConsumeSystem.holding(p),"pick cargo with leg preselected");
            ClawCombatSystem.handle(p,Action.GRAB_THROW_START);ClawCombatSystem.handle(p,Action.GRAB_THROW_RELEASE);tick(p,6);
            float before=b.getHealth();int flight=0;
            while(ConsumeSystem.inFlight(ordinary) && flight++<41)ConsumeSystem.thrown(new com.codex.blacklight.combat.ForgeEntityTickEvent.Pre(ordinary));
            int limb=SpiderAnatomy.legForRegion(leg.region());
            h.assertTrue(b.getHealth()<before && b.spiderData().getFloat("Wear"+limb)>0,
                    "quick throw hits preselected leg "+limb+" start="+p.position()+" impact="+ordinary.position()+" target="+aim);
            System.out.println("CAVE_JOINT_THROW leg="+limb+" distance="+p.getEyePosition().distanceTo(aim)+" flightTicks="+flight);
        };
        h.startSequence().thenExecute(()->attempt.accept(0)).thenIdle(5)
                .thenExecute(()->attempt.accept(1)).thenIdle(5)
                .thenExecute(()->attempt.accept(2)).thenIdle(5)
                .thenExecute(()->{try{legCheck.run();}finally{cleanup.run();}})
                .thenSucceed();
    }
    @GameTest(template="wall_test",batch="crowd_grab",timeoutTicks=30)
    public static void nearbyAvailableBodyWinsInACrowd(GameTestHelper h){
        var p=player(h);var far=h.spawn(EntityType.COW,3,2,7);far.setNoAi(true);
        var resistant=h.spawn(EntityType.IRON_GOLEM,3,2,5);resistant.setNoAi(true);
        var side=h.spawn(EntityType.COW,5,2,4);side.setNoAi(true);
        p.setPos(p.position().add(0,15,0));far.setPos(p.position().add(0,0,5.7));side.setPos(p.position().add(1.9,0,.75));resistant.setPos(p.position().add(0,0,2.4));
        CombatTargeting.requestLock(p,far.getId());h.assertTrue(CombatTargeting.locked(p)==far,"far lock fixture; enabled="+ExplicitTarget.enabled(p)+" sight="+CombatTargeting.visibleWithinRange(p,far,32));
        ClawCombatSystem.handle(p,Action.GRAB);tick(p,ConsumeVisual.captureDuration(PowerForm.CLAWS));
        h.assertTrue(ConsumeSystem.holding(p) && ConsumeControl.protectedEntity(side) && CombatTargeting.locked(p)==far,
                "within reach, prefer a grabbable body even with an unreachable combat lock");
        ConsumeSystem.cancel(p);side.discard();far.discard();resistant.discard();h.succeed();
    }
    private static ServerPlayer player(GameTestHelper h) {
        for(int x=1;x<10;x++)for(int z=1;z<10;z++)h.setBlock(x,1,z,Blocks.STONE);
        var p=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.randomUUID(),"grab-input"));
        p.setPos(h.absoluteVec(new Vec3(3,2,3)));p.setYRot(0);p.setXRot(0);p.setOnGround(true);p.tickCount=100;
        var s=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE);s.infect();s.setPrototypeMode(true);s.activate(PowerForm.CLAWS);
        com.codex.blacklight.registry.ModAttachments.setData(p, ModAttachments.PLAYER_STATE,s);p.setHealth(10);return p;
    }
    private static void tick(ServerPlayer p,int count) {for(int i=0;i<count;i++){p.tickCount++;ConsumeSystem.tick(new net.minecraftforge.event.TickEvent.PlayerTickEvent(net.minecraftforge.event.TickEvent.Phase.END,p));}}
    private static Vec3 carryAnchor(ServerPlayer p,net.minecraft.world.entity.Mob victim) {
        var v=com.codex.blacklight.registry.ModAttachments.getData(victim, ModAttachments.CONSUME_VISUAL);
        return ConsumePlacementTrack.carryAnchor(p.position(),p.getYRot(),victim,GrappleMotion.key(p,v),GrappleMotion.progress(p,v,0)).orElseThrow();
    }
    @GameTest(template="wall_test",timeoutTicks=35)
    public static void livingTissueAcceptsEitherHandAndYieldsToGrab(GameTestHelper h) {
        var p = player(h);
        long seed = h.getLevel().getSeed();
        var den = com.codex.blacklight.world.GreeneHiveCave.site(seed,1);
        var above = den.above(30);
        h.assertTrue(com.codex.blacklight.world.GreeneHiveCave.nearest(seed,above).equals(den)
                && com.codex.blacklight.world.GreeneHiveCave.guidance(den,Vec3.atCenterOf(above)).y < -.99, "a player above the nearest hive is directed down");
        var tracker = ModItems.GREENE_TISSUE.get();
        h.assertTrue(tracker != ModItems.MOTHER_CORE.get(), "new loot has its own registry ID");
        for (var hand : InteractionHand.values()) {
            var stack = new ItemStack(hand == InteractionHand.MAIN_HAND ? tracker : ModItems.MOTHER_CORE.get());
            p.setItemInHand(hand, stack);
            var use = new PlayerInteractEvent.RightClickItem(p, hand);
            PrototypeSurvivalLock.onRightClickItem(use);
            h.assertTrue(!use.isCanceled(), "Prototype input permits both fresh and old tissue");
            h.assertTrue(p.gameMode.useItem(p, p.level(), stack, hand).consumesAction() && p.isUsingItem()
                    && p.getUsedItemHand() == hand, "normal item entry starts sensing");
            h.assertTrue(GreeneTissueItem.opening(0) == 0 && GreeneTissueItem.opening(8) == 1
                    && GreeneTissueItem.opening(21) == 2 && GreeneTissueItem.opening(32) == 0, "valves open and close");
            p.releaseUsingItem();
            h.assertTrue(!p.isUsingItem() && stack.getCount() == 1, "interrupted listening preserves tissue");
            var echo = stack.getItem().finishUsingItem(stack, p.level(), p);
            h.assertTrue(echo == stack && echo.getCount() == 1 && p.getCooldowns().isOnCooldown(stack.getItem()), "complete scan is reusable");
            p.setItemInHand(hand, ItemStack.EMPTY);
        }
        p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(tracker));
        var cow = h.spawn(EntityType.COW,3,2,5);
        cow.setNoAi(true);
        ClawCombatSystem.handle(p,Action.GRAB);
        tick(p,ConsumeVisual.captureDuration(PowerForm.CLAWS));
        var duringHold = new PlayerInteractEvent.RightClickItem(p,InteractionHand.OFF_HAND);
        PrototypeSurvivalLock.onRightClickItem(duringHold);
        h.assertTrue(duringHold.isCanceled(), "a captive keeps ownership of the use input");
        ClawCombatSystem.handle(p,Action.GRAB_THROW_START);
        ClawCombatSystem.handle(p,Action.GRAB_THROW_RELEASE);
        tick(p,6);
        h.assertTrue(cow.isAlive() && !ConsumeSystem.holding(p) && cow.getDeltaMovement().length() > 1, "tissue in the other hand permits a primary throw");
        cow.discard();
        h.succeed();
    }

    @GameTest(template="wall_test",timeoutTicks=30)
    public static void bladeImpalesWithRightArmThenConsumesWithoutDroppingVictim(GameTestHelper h) {
        for(var type:new EntityType<?>[]{EntityType.CHICKEN,EntityType.COW}) {
            var p=player(h);var state=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE);
            state.unlock(PowerForm.BLADE);state.activate(PowerForm.BLADE);
            var mob=(net.minecraft.world.entity.Mob)h.spawn(type,3,2,5);mob.setNoAi(true);
            var before=mob.position();ConsumeSystem.request(p);tick(p,5);
            h.assertTrue(mob.position().distanceToSqr(before)<.0001,"wind-up must not drag the victim before blade contact");
            tick(p,ConsumeVisual.captureDuration(PowerForm.BLADE)-5);h.assertTrue(ConsumeSystem.holding(p),"blade capture reaches a decision hold");
            for(float yaw:new float[]{0,90,180,270})for(float pitch:new float[]{-60,0,60}) {
                p.setYRot(yaw);p.setXRot(pitch);tick(p,5);
                var expected=carryAnchor(p,mob);
                h.assertTrue(mob.position().distanceTo(expected)<.03,"right blade body anchor follows view");
            }
            p.setXRot(0);tick(p,5);var origin=p.position();ConsumeSystem.consume(p);
            int completion=ConsumeSequence.completionTick(PowerForm.BLADE,false);
            for(int t=1;t<completion;t++) {
                tick(p,1);
                h.assertTrue(mob.isAlive()&&p.getHealth()==10,"paired blade scene cannot pay before completion");
                h.assertTrue(mob.position().distanceTo(origin)<8,"paired receiver remains within the consume scene");
            }
            tick(p,2);h.assertTrue(mob.isRemoved()&&p.getHealth()>10&&!com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.CONSUMING),"blade consumes once and unlocks");
        }
        h.succeed();
    }
    @GameTest(template="wall_test",timeoutTicks=30)
    public static void bladeThrowReleasesOnRightArmSwingWithoutConsumeRewards(GameTestHelper h) {
        var p=player(h);var state=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE);
        state.unlock(PowerForm.BLADE);state.activate(PowerForm.BLADE);
        var cow=h.spawn(EntityType.COW,3,2,5);cow.setNoAi(true);
        ConsumeSystem.request(p);tick(p,ConsumeVisual.captureDuration(PowerForm.BLADE));ConsumeSystem.throwTarget(p);tick(p,5);
        h.assertTrue(Math.abs(net.minecraft.util.Mth.wrapDegrees(cow.getYRot()-p.getYRot()))<.01F,
                "blade grip keeps the receiver facing until the sixth tick");
        h.assertTrue(com.codex.blacklight.registry.ModAttachments.getData(cow, ModAttachments.CONSUME_VISUAL).stage()==ConsumeVisual.THROW,"retain body before release");
        tick(p,1);h.assertTrue(com.codex.blacklight.registry.ModAttachments.getData(cow, ModAttachments.CONSUME_VISUAL).stage()==ConsumeVisual.FLIGHT&&p.getHealth()==10&&state.getEvolutionPoints()==0,"blade throw releases without reward");
        cow.discard();h.succeed();
    }
    @GameTest(template="wall_test",timeoutTicks=30)
    public static void smallVictimsStayAtPalmHeightAndFollowTurns(GameTestHelper h) {
        for(boolean baby:new boolean[]{false,true}) {
            var p=player(h);var chicken=h.spawn(EntityType.CHICKEN,3,2,5);chicken.setBaby(baby);chicken.setNoAi(true);
            ConsumeSystem.request(p);tick(p,ConsumeVisual.captureDuration(com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getActivePower()));
            h.assertTrue(ConsumeSystem.holding(p),"chicken must be held");
            tick(p,1);
            h.assertTrue(chicken.position().distanceTo(carryAnchor(p,chicken))<.03,
                    "small bodies meet palm height instead of hovering below it");
            for(float yaw:new float[]{90,180,270,0}) for(float pitch:new float[]{75,-75,0}) {
                p.setYRot(yaw);p.setXRot(pitch);tick(p,5);
                var forward=net.minecraft.world.phys.Vec3.directionFromRotation(0,yaw);
                var contact=chicken.position().add(0,chicken.getBbHeight()*.6,0).subtract(forward.scale(chicken.getBbWidth()*.4));
                var hand=GrabPlacement.palm(p.position(),yaw,p.getXRot());
                h.assertTrue(chicken.position().distanceTo(carryAnchor(p,chicken))<.03&&ConsumeSystem.holding(p),"turning, looking up or down must not detach the held chicken");
            }
            ConsumeSystem.cancel(p);chicken.discard();
        }
        h.succeed();
    }
    @GameTest(template="wall_test",timeoutTicks=30)
    public static void consumeCannotAcquireButCanQueueWithinExistingCapture(GameTestHelper h) {
        var p=player(h);var cow=h.spawn(EntityType.COW,3,2,5);cow.setNoAi(true);
        ClawCombatSystem.handle(p,Action.CONSUME);
        h.assertTrue(!com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.CONSUMING),"secondary intent without held target does not auto-grab");
        com.codex.blacklight.power.GrowthSystem.updateHealth(p);
        p.setHealth(10);
        float maximum=p.getMaxHealth(), units=com.codex.blacklight.power.CombatScale.units(p);
        var quoted=com.codex.blacklight.power.AssimilationSystem.quote(p,cow);
        ClawCombatSystem.handle(p,Action.GRAB);ClawCombatSystem.handle(p,Action.CONSUME);
        ClawCombatSystem.handle(p,Action.CONSUME);
        tick(p,CONTACT_TICK);
        h.assertTrue(com.codex.blacklight.registry.ModAttachments.getData(cow, ModAttachments.CONSUME_VISUAL).stage()==ConsumeVisual.CONSUME&&cow.isAlive()&&p.getHealth()==10,"RC49 queued right click starts consume only after capture");
        tick(p,ConsumeSequence.completionTick(PowerForm.CLAWS,false,ModAttachments.getData(cow, ModAttachments.CONSUME_VISUAL).variant())-1);
        h.assertTrue(cow.isAlive()&&p.getHealth()==10,"queue cannot shorten the consume sequence");
        tick(p,2);ClawCombatSystem.handle(p,Action.CONSUME);tick(p,20);
        double expectedMax=maximum+quoted.gain().totalHealth()*units;
        double expectedHealth=Math.min(expectedMax,10.0/maximum*expectedMax+quoted.healing()*units);
        h.assertTrue(cow.isRemoved()&&Math.abs(p.getHealth()-expectedHealth)<.001
                &&Math.abs(p.getMaxHealth()-expectedMax)<.001&&ModAttachments.getData(p, ModAttachments.GROWTH).absorbed()==1
                &&com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getEvolutionPoints()==3,"queued consume and repeated input pay exactly once");
        h.succeed();
    }
    @GameTest(template="wall_test",timeoutTicks=30)
    public static void consumeConfirmsDuringFirstFourServerTicks(GameTestHelper h) {
        confirmAfterDelay(h,1);
    }
    private static void confirmAfterDelay(GameTestHelper h,int delay) {
        var p=player(h);var cow=h.spawn(EntityType.COW,3,2,5);cow.setNoAi(true);
        ClawCombatSystem.handle(p,Action.GRAB);
        // The FakePlayer helper advances player ticks only. Input debounce reads level time.
        h.runAfterDelay(delay,()->{
            tick(p,delay);
            ClawCombatSystem.handle(p,Action.CONSUME);
            tick(p,CONTACT_TICK-delay-1);
            h.assertTrue(ModAttachments.getData(p, ModAttachments.GRAB_STAGE)==ConsumeVisual.CAPTURE,"confirmation advanced before contact at delay "+delay);
            tick(p,1);
            h.assertTrue(ModAttachments.getData(p, ModAttachments.GRAB_STAGE)==ConsumeVisual.CONSUME,"missed confirmation at delay "+delay);
            ConsumeSystem.cancel(p);cow.discard();
            if(delay==4)h.succeed();
            else confirmAfterDelay(h,delay+1);
        });
    }
    @GameTest(template="wall_test",timeoutTicks=30)
    public static void grabKeyKeepsBodyAndPrimaryReleaseThrowsOnce(GameTestHelper h) {
        for (boolean early : new boolean[]{false,true}) {
            var p=player(h);var cow=h.spawn(EntityType.COW,3,2,5);cow.setNoAi(true);
            ClawCombatSystem.handle(p,Action.GRAB);
            if (!early) {
                tick(p,ConsumeVisual.captureDuration(PowerForm.CLAWS));
                ClawCombatSystem.handle(p,Action.GRAB);
                ClawCombatSystem.handle(p,Action.GRAB_THROW_START);
                ClawCombatSystem.handle(p,Action.GRAB_THROW_CANCEL);
                ClawCombatSystem.handle(p,Action.GRAB_THROW_RELEASE);
                h.assertTrue(com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.GRAB_STAGE) == ConsumeVisual.HOLD,"repeated grab and cancelled release keep the body");
            }
            ClawCombatSystem.handle(p,Action.GRAB_THROW_START);
            ClawCombatSystem.handle(p,Action.GRAB_THROW_RELEASE);
            if (early) {
                h.assertTrue(com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.GRAB_STAGE) == ConsumeVisual.CAPTURE,"tap during capture waits for the hand");
                tick(p,CONTACT_TICK-1);
                h.assertTrue(ModAttachments.getData(p, ModAttachments.GRAB_STAGE) == ConsumeVisual.CAPTURE,
                        "a buffered throw cannot start before contact");
                tick(p,1);
            }
            p.setXRot(75);
            for(int age=1;age<GrabThrowMotion.RELEASE_TICK;age++){
                tick(p,1);
                h.assertTrue(Math.abs(net.minecraft.util.Mth.wrapDegrees(cow.getYRot()-p.getYRot()))<.01F,
                        "ground throw keeps the held facing before release at tick "+age);
            }
            h.assertTrue(com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.GRAB_STAGE)==ConsumeVisual.THROW,"throw waits for hand release");
            tick(p,1);ClawCombatSystem.handle(p,Action.THROW);ClawCombatSystem.handle(p,Action.CONSUME);
            h.assertTrue(cow.isAlive()&&com.codex.blacklight.registry.ModAttachments.getData(cow, ModAttachments.CONSUME_VISUAL).stage()==ConsumeVisual.FLIGHT&&!com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.CONSUMING),"throw releases hold and begins free flight");
            var freeze=new com.codex.blacklight.combat.ForgeEntityTickEvent.Pre(cow);ConsumeSystem.freeze(freeze);
            h.assertTrue(!freeze.isCanceled(),"flight is not held by the capture freeze");
            h.assertTrue(cow.getDeltaMovement().z>1&&cow.getDeltaMovement().y>0,"victim launches in look direction");
            h.assertTrue(p.getHealth()==10&&com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getBiomass()==250&&com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getEvolutionPoints()==0,"throw and duplicate packets award no consumption resources");
            Vec3 launch=cow.position();
            for(int i=0;i<3;i++)ConsumeSystem.thrown(new com.codex.blacklight.combat.ForgeEntityTickEvent.Pre(cow));
            h.assertTrue(cow.position().distanceToSqr(launch)>4,"real flight displacement must work even for pre-existing NoAI victims");
            h.assertTrue(cow.isNoAi(),"flight must not change the original persistent NoAI setting");
            cow.discard();
        }
        h.succeed();
    }
    @GameTest(template="wall_test",timeoutTicks=65)
    public static void chargedPrimaryThrowsAlongDownwardReleaseAim(GameTestHelper h) {
        var p=player(h);var cow=h.spawn(EntityType.COW,3,2,5);cow.setNoAi(true);
        ClawCombatSystem.handle(p,Action.GRAB);
        tick(p,ConsumeVisual.captureDuration(PowerForm.CLAWS));
        ClawCombatSystem.handle(p,Action.GRAB_THROW_START);
        h.runAfterDelay(10,()->ClawCombatSystem.handle(p,Action.GRAB_THROW_START));
        h.runAfterDelay(20,()->ClawCombatSystem.handle(p,Action.GRAB_THROW_START));
        h.runAfterDelay(31,()->{
            p.setXRot(70);
            ClawCombatSystem.handle(p,Action.GRAB_THROW_RELEASE);
            p.setXRot(-70);
            tick(p,6);
            var velocity=cow.getDeltaMovement();
            h.assertTrue(velocity.y < -1.9 && velocity.z > .6,
                    "fully charged body keeps downward pitch from the button release: "+velocity);
            h.succeed();
        });
    }
    @GameTest(template="wall_test",timeoutTicks=30)
    public static void heldTargetFollowsWalkingAndTurning(GameTestHelper h) {
        var p=player(h);var cow=h.spawn(EntityType.COW,3,2,5);cow.setNoAi(true);
        ClawCombatSystem.handle(p,Action.GRAB);tick(p,ConsumeVisual.captureDuration(com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getActivePower()));Vec3 before=cow.position();
        // Forward travel and a turn cannot cancel each other at the new left-palm pivot.
        for(int i=0;i<20;i++){p.setPos(p.position().add(0,0,.07));p.setYRot(i*4);tick(p,1);}
        h.assertTrue(ConsumeSystem.holding(p),"turning while walking must preserve the held state");
        Vec3 forward=Vec3.directionFromRotation(0,p.getYRot());
        Vec3 expected=carryAnchor(p,cow);
        h.assertTrue(expected.distanceToSqr(before)>.01,"walking and turning must produce a different contact point");
        h.assertTrue(cow.position().distanceToSqr(expected)<.0025,"held body follows the rotated palm after walking; gap="+cow.position().distanceTo(expected));ConsumeSystem.cancel(p);cow.discard();h.succeed();
    }
    @GameTest(template="wall_test",timeoutTicks=30)
    public static void heldClicksDoNotStartGroundspikeOrClawAttack(GameTestHelper h) {
        var p=player(h);var cow=h.spawn(EntityType.COW,3,2,5);cow.setNoAi(true);
        ClawCombatSystem.handle(p,Action.GRAB);tick(p,ConsumeVisual.captureDuration(com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getActivePower()));
        for(var action:new Action[]{Action.GROUND_SPIKE_CHARGE_START,Action.CYCLE_FORM,Action.TOGGLE_CLAWS})ClawCombatSystem.handle(p,action);
        h.assertTrue(ConsumeSystem.holding(p)&&com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.CLAW_COMBAT).action()==ClawCombatState.Action.IDLE,"held actions exclude combat and morph");
        ConsumeSystem.cancel(p);cow.discard();h.succeed();
    }
    @GameTest(template="wall_test",timeoutTicks=30)
    public static void carryingCanSprintTurnAndThrowWithoutStoppingOrHittingVictim(GameTestHelper h) {
        var p=player(h);p.setPos(h.absoluteVec(new Vec3(5,25,3)));
        var chicken=h.spawn(EntityType.CHICKEN,5,25,5);chicken.setNoAi(true);
        ConsumeSystem.request(p);tick(p,ConsumeVisual.captureDuration(com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getActivePower()));float health=chicken.getHealth();
        double traveled=0;
        com.codex.blacklight.movement.PrototypeMovementSystem.acceptInput(p,false,false,1,0,true,false);
        p.setDeltaMovement(0,0,.6);
        for(int i=0;i<8;i++) {
            // Stay inside the bounded test arena while covering a full running turn.
            p.setYRot(i*45);p.setOnGround(true);p.setDeltaMovement(Vec3.directionFromRotation(0,p.getYRot()).scale(.6));
            com.codex.blacklight.movement.PrototypeMovementSystem.onPlayerTick(new net.minecraftforge.event.TickEvent.PlayerTickEvent(net.minecraftforge.event.TickEvent.Phase.END,p));
            h.assertTrue(p.isSprinting()&&p.getDeltaMovement().horizontalDistance()>.45,"held state accepts actual sprint input and acceleration");
            traveled+=p.getDeltaMovement().horizontalDistance();p.setPos(p.position().add(p.getDeltaMovement().multiply(1,0,1)));tick(p,1);
            var anchor=carryAnchor(p,chicken);
            h.assertTrue(ConsumeSystem.holding(p)&&chicken.position().distanceTo(anchor)<.03,"sprinting and turning keeps victim at palm: step="+i+" held="+ConsumeSystem.holding(p)+" gap="+chicken.position().distanceTo(anchor)+" player="+p.position()+" target="+chicken.position()+" anchor="+anchor);
        }
        h.assertTrue(traveled>4&&chicken.getHealth()==health,"running neither drops nor body-checks the carried chicken");
        p.setYRot(0);p.setDeltaMovement(0,0,.7);ConsumeSystem.throwTarget(p);
        for(int i=0;i<6;i++){p.setPos(p.position().add(0,0,.7));tick(p,1);}
        h.assertTrue(!com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.CONSUMING)&&com.codex.blacklight.registry.ModAttachments.getData(chicken, ModAttachments.CONSUME_VISUAL).stage()==ConsumeVisual.FLIGHT,"throw releases while carrier is moving");
        h.assertTrue(p.getDeltaMovement().z>.65&&chicken.getDeltaMovement().z>1.8,"throw preserves running speed and inherits carrier momentum");
        chicken.discard();h.succeed();
    }
    @GameTest(template="wall_test",timeoutTicks=30)
    public static void leavingPrototypeModeReleasesHeldBody(GameTestHelper h) {
        var p=player(h);var cow=h.spawn(EntityType.COW,3,2,5);
        ClawCombatSystem.handle(p,Action.GRAB);tick(p,ConsumeVisual.captureDuration(com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getActivePower()));com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).setPrototypeMode(false);tick(p,1);
        h.assertTrue(!com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.CONSUMING)&&com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.GRAB_STAGE)==0&&!com.codex.blacklight.registry.ModAttachments.getData(cow, ModAttachments.CONSUME_VISUAL).active()&&!cow.isNoAi(),"mode change frees target without persisting NoAI");
        h.assertTrue(p.getHealth()==10&&cow.isAlive(),"release is not consume");cow.discard();h.succeed();
    }
    @GameTest(template="wall_test",timeoutTicks=30)
    public static void heldBodyKeepsTheSharedGlideGripWithoutBreakingTheClaim(GameTestHelper h) {
        var p=player(h);var cow=h.spawn(EntityType.COW,3,2,5);cow.setNoAi(true);
        ConsumeSystem.request(p);tick(p,ConsumeVisual.captureDuration(PowerForm.CLAWS));
        h.assertTrue(ConsumeSystem.holding(p),"fixture reaches a real held state");
        p.setPos(p.position().add(0,3,0));cow.setPos(cow.position().add(0,3,0));p.setOnGround(false);
        com.codex.blacklight.registry.ModAttachments.setData(p, ModAttachments.GLIDE_UNTIL,p.level().getGameTime()+100);
        for(int step=0;step<8;step++) {
            tick(p,1);var visual=com.codex.blacklight.registry.ModAttachments.getData(cow, ModAttachments.CONSUME_VISUAL);
            var expected=GrappleMotion.carryAnchor(p,cow,visual,p.position(),p.getYRot(),0).orElseThrow();
            h.assertTrue(ConsumeSystem.holding(p)&&cow.position().distanceTo(expected)<.03,"gliding keeps the server's collision-resolved body on the shared anchor");
        }
        h.assertTrue(com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.MOVEMENT_STATE).carryPosture().sample(p.tickCount,true,1)==1,"glide grip transition completes");
        ConsumeSystem.cancel(p);cow.discard();h.succeed();
    }
}
