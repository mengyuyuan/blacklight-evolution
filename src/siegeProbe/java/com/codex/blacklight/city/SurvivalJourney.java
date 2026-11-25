package com.codex.blacklight.city;

import com.codex.blacklight.network.*;
import com.codex.blacklight.combat.ConsumeSystem;
import com.codex.blacklight.power.*;
import com.codex.blacklight.registry.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.network.PacketDistributor;

/** Disposable ordinary world. The server supplies observations only; progress is made by player
 * movement, block breaking, looting, item use, purchases and the same public commands as the UI. */
public final class SurvivalJourney {
    static final boolean ON=Boolean.getBoolean("blacklight.survivalJourney");
    private static final String WORLD=System.getProperty("blacklight.survivalWorldName","Siege11");
    private static volatile BlockPos station,cache,mouth;
    static BlockPos naturalCore(){return mouth;}
    private static volatile String searchFailure;
    private static volatile int paid,field;
    private static boolean started,opened,awakened,freshWorld;
    static void selectedExistingWorld(){freshWorld=false;}
    static void createdFreshWorld(){freshWorld=true;}
    private static int tick,deaths,noMotion;
    private static Vec3 previous=Vec3.ZERO;
    private static Vec3 origin=Vec3.ZERO;
    private static BlockPos digging;
    private static Vec3 diggingAim;
    private static BlockPos obstruction;
    private static BlockPos lastHit;
    private static volatile String serverSample="pending";
    private static boolean lastDestroyStarted,lastDestroyContinued;private static int destroyStage;
    private static int miningTicks,requiredMiningTicks;private static boolean stopMiningSent;
    private static Minecraft owner;
    private static long inputTicks;
    private static final class RouteInput extends net.minecraft.client.player.Input{
        float forward,side;boolean jump;
        public void tick(boolean slow,float scale){inputTicks++;float factor=slow?scale:1;forwardImpulse=forward*factor;leftImpulse=side*factor;up=forward>0;down=forward<0;left=side>0;right=side<0;jumping=jump;}
    }
    private static final RouteInput controls=new RouteInput();
    private static SurvivalNavigator navigator;
    private static final SurvivalCamp camp=new SurvivalCamp();
    private static void captureTestCursor(Minecraft mc)throws ReflectiveOperationException{
        if(mc.screen!=null||mc.mouseHandler.isMouseGrabbed())return;
        mc.mouseHandler.grabMouse();
        if(!mc.mouseHandler.isMouseGrabbed()){
            var field=net.minecraft.client.MouseHandler.class.getDeclaredField("mouseGrabbed");field.setAccessible(true);field.setBoolean(mc.mouseHandler,true);
        }
    }
    private static final ArrayDeque<BlockPos> route=new ArrayDeque<>();
    private record Node(BlockPos pos,Node prev,int distance,double score){}
    private static boolean open(Minecraft mc,BlockPos at){var l=mc.level;return l.hasChunkAt(at)&&l.getBlockState(at).getCollisionShape(l,at).isEmpty()&&!l.getFluidState(at).is(net.minecraft.tags.FluidTags.LAVA);}
    private static void trail(Minecraft mc,BlockPos goal){
        route.clear();var start=mc.player.blockPosition();var todo=new PriorityQueue<Node>(Comparator.comparingDouble(Node::score));
        var seen=new HashSet<BlockPos>();Node best=new Node(start,null,0,0);todo.add(best);double closest=Math.hypot(start.getX()-goal.getX(),start.getZ()-goal.getZ());
        while(!todo.isEmpty()&&seen.size()<480){var n=todo.poll();if(!seen.add(n.pos))continue;double remaining=Math.hypot(n.pos.getX()-goal.getX(),n.pos.getZ()-goal.getZ());
            if(remaining<closest){best=n;closest=remaining;}if(remaining<.5||n.distance>=18)break;
            for(var dir:Direction.Plane.HORIZONTAL){var col=n.pos.relative(dir);for(int dy:new int[]{0,1,-1,-2}){var to=col.above(dy);if(!open(mc,to)||!open(mc,to.above())||dy>0&&!open(mc,n.pos.above(2)))continue;
                if(open(mc,to.below())&&mc.level.getFluidState(to).isEmpty())continue;
                if(!seen.contains(to))todo.add(new Node(to,n,n.distance+1,n.distance+1+1.24*Math.hypot(to.getX()-goal.getX(),to.getZ()-goal.getZ())));break;}}
        }
        for(var n=best;n.prev!=null;n=n.prev)route.addFirst(n.pos);
    }
    private static final Set<String> marks=new HashSet<>();
    private static void mark(Minecraft mc,Path dir,String key)throws Exception{
        if(!marks.add(key))return;var p=mc.player;
        Files.writeString(dir.resolve("journey.tsv"),tick+"\t"+key+"\t"+p.blockPosition().toShortString()+"\t"+p.level().dimension().location()+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
        try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){image.writeToFile(dir.resolve("journey-"+key+".png"));}
    }
    static void aim(Minecraft mc,Vec3 position){var d=position.subtract(mc.player.getEyePosition());mc.player.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));mc.player.setXRot((float)-Math.toDegrees(Math.atan2(d.y,d.horizontalDistance())));}
    static void centerOver(Minecraft mc,BlockPos shaft){
        stop(mc);aim(mc,new Vec3(shaft.getX()+.5,mc.player.getEyeY(),shaft.getZ()+.5));
        mc.options.keySprint.setDown(false);mc.player.setSprinting(false);controls.forward=.36F;
    }
    static void stop(Minecraft mc){
        controls.forward=controls.side=0;controls.jump=false;owner=mc;mc.player.input=controls;
        mc.options.keyUp.setDown(false);mc.options.keyJump.setDown(false);mc.options.keyLeft.setDown(false);mc.options.keyAttack.setDown(false);
        if(digging!=null&&mc.gameMode.isDestroying())mc.gameMode.stopDestroyBlock();
        digging=null;diggingAim=null;miningTicks=0;stopMiningSent=false;
    }
    static void dig(Minecraft mc,BlockHitResult hit){
        // Stand still and keep the crosshair on a visible face. Vanilla handles the
        // held attack, its hit delay, hardness, packets and the server acknowledgement.
        controls.forward=controls.side=0;controls.jump=false;
        mc.options.keySprint.setDown(false);mc.options.keyJump.setDown(false);
        var proposed=hit.getBlockPos().immutable();
        if(!proposed.equals(digging)||diggingAim==null){digging=proposed;diggingAim=hit.getLocation();}
        aim(mc,diggingAim);
        var actual=mc.player.pick(mc.player.blockInteractionRange(),1,false);
        if(!(actual instanceof BlockHitResult block)||actual.getType()!=HitResult.Type.BLOCK||block.getBlockPos().equals(cache)){
            mc.options.keyAttack.setDown(false);digging=null;return;
        }
        var at=block.getBlockPos().immutable();
        if(!at.equals(digging)){
            if(digging!=null&&mc.gameMode.isDestroying())mc.gameMode.stopDestroyBlock();
            digging=at;diggingAim=block.getLocation();aim(mc,diggingAim);
            actual=mc.player.pick(mc.player.blockInteractionRange(),1,false);
            if(!(actual instanceof BlockHitResult confirmed)||actual.getType()!=HitResult.Type.BLOCK||!confirmed.getBlockPos().equals(digging)){
                mc.options.keyAttack.setDown(false);return;
            }
            block=confirmed;miningTicks=0;stopMiningSent=false;lastDestroyStarted=false;
        }
        mc.hitResult=block;mc.options.keyAttack.setDown(true);
        lastDestroyContinued=mc.gameMode.isDestroying();
        destroyStage=mc.gameMode.getDestroyStage();mc.player.swing(InteractionHand.MAIN_HAND);
    }
    private static boolean clearSoftObstruction(Minecraft mc){
        var p=mc.player;
        if(digging!=null&&soft(p.level().getBlockState(digging))){
            obstruction=digging;aim(mc,Vec3.atCenterOf(digging));dig(mc,new BlockHitResult(Vec3.atCenterOf(digging),Direction.UP,digging,true));return true;
        }
        if(digging!=null)digging=null;
        var box=p.getBoundingBox().inflate(.15);BlockPos selected=null;double best=Double.MAX_VALUE;
        for(var at:BlockPos.betweenClosed(Mth.floor(box.minX),Mth.floor(box.minY),Mth.floor(box.minZ),Mth.floor(box.maxX),Mth.floor(box.maxY),Mth.floor(box.maxZ))){
            var state=p.level().getBlockState(at);
            if(!soft(state)||state.getCollisionShape(p.level(),at).isEmpty())continue;
            double d=at.distToCenterSqr(p.position());if(d<best){best=d;selected=at.immutable();}
        }
        obstruction=selected;if(selected==null)return false;
        aim(mc,Vec3.atCenterOf(selected));dig(mc,new BlockHitResult(Vec3.atCenterOf(selected),Direction.UP,selected,true));return true;
    }
    /** Ordinary right-click opens a nearby closed door instead of sprint-jumping against it. */
    static boolean openDoor(Minecraft mc,int tick){
        var p=mc.player;var level=p.level();
        var box=p.getBoundingBox().inflate(.35,.05,.35);
        for(var candidate:BlockPos.betweenClosed(Mth.floor(box.minX),Mth.floor(box.minY),Mth.floor(box.minZ),
                Mth.floor(box.maxX),Mth.floor(box.maxY),Mth.floor(box.maxZ))){
            var pos=candidate.immutable();var state=level.getBlockState(pos);
            if(!state.is(net.minecraft.tags.BlockTags.WOODEN_DOORS)||state.getValue(DoorBlock.OPEN))continue;
            var shape=state.getCollisionShape(level,pos);
            if(shape.isEmpty()||!shape.bounds().move(pos).intersects(box))continue;
            if(tick%10==0){
                var center=shape.bounds().move(pos).getCenter();
                var hit=level.clip(new ClipContext(p.getEyePosition(),center,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,p));
                if(hit.getType()!=HitResult.Type.BLOCK||!hit.getBlockPos().equals(pos))continue;
                stop(mc);
                for(int slot=0;slot<9;slot++)if(p.getInventory().getItem(slot).isEmpty()){p.getInventory().selected=slot;break;}
                aim(mc,hit.getLocation());mc.hitResult=hit;
                mc.gameMode.useItemOn(p,InteractionHand.MAIN_HAND,hit);
                p.swing(InteractionHand.MAIN_HAND);
            }
            return true;
        }
        return false;
    }
    private static boolean soft(net.minecraft.world.level.block.state.BlockState state){return state.is(net.minecraft.tags.BlockTags.LEAVES)||state.is(net.minecraft.tags.BlockTags.LOGS);}
    private static boolean affordableAndAvailable(BaseEvolutionCatalog.Requirement r,net.minecraft.world.entity.player.Player p){
        var state=p.getData(ModAttachments.PLAYER_STATE);var growth=p.getData(ModAttachments.GROWTH);
        return switch(r.kind()){
            case FORM->PowerForm.byId(r.id()).epCost()<=state.getEvolutionPoints();
            case MOVEMENT->{var u=MovementUpgrade.byId(r.id());yield u!=null&&state.getEvolutionPoints()>=u.epCost()
                    &&(u.requires()==null||state.hasMovementUpgrade(u.requires()))
                    &&(!u.wingUpgrade()||state.hasUnlocked(PowerForm.SOVEREIGN_WINGS));}
            case CLAW->{var u=ClawUpgrade.byId(r.id());yield u!=null&&state.getEvolutionPoints()>=u.epCost()&&state.hasUnlocked(PowerForm.CLAWS);}
            case COMBAT->{var u=CombatSkill.byId(r.id());yield u!=null&&state.getEvolutionPoints()>=u.epCost()
                    &&(u.requires()==null||state.hasCombatSkill(u.requires()))
                    &&(u.movementRequires()==null||state.hasMovementUpgrade(u.movementRequires()))
                    &&(u.powerRequires()==null||state.hasUnlocked(u.powerRequires()))
                    &&(!u.adaptivePassive()||EvolutionProgression.canLearn(p,u));}
            case GROWTH->{var u=GrowthUpgrade.byId(r.id());yield u!=null&&state.getEvolutionPoints()>=u.cost
                    &&(u.requires()==null||growth.owns(u.requires()));}
        };
    }
    private static void walk(Minecraft mc,BlockPos target,boolean descend){
        var p=mc.player;var end=target.getCenter();
        if(openDoor(mc,tick))return;
        if(digging!=null&&!p.level().getBlockState(digging).getCollisionShape(p.level(),digging).isEmpty()
                &&p.getEyePosition().distanceToSqr(digging.getCenter())<p.blockInteractionRange()*p.blockInteractionRange()){
            dig(mc,new BlockHitResult(digging.getCenter(),Direction.UP,digging,false));return;
        }
        if(digging!=null){digging=null;diggingAim=null;noMotion=0;route.clear();mc.options.keyAttack.setDown(false);}
        if(!descend&&Math.hypot(end.x-p.getX(),end.z-p.getZ())>5){
            if(route.isEmpty()||tick%40==0)trail(mc,target);
            while(!route.isEmpty()&&Math.hypot(route.getFirst().getX()+.5-p.getX(),route.getFirst().getZ()+.5-p.getZ())<.48)route.removeFirst();
            if(!route.isEmpty())end=route.getFirst().getCenter();
        }
        var flat=new Vec3(end.x,p.getEyeY(),end.z);var diff=flat.subtract(p.getEyePosition());
        boolean down=descend&&diff.horizontalDistance()<.8&&p.getY()>target.getY()+1;
        owner=mc;p.input=controls;
        if(!down&&diff.horizontalDistance()>.38){
            float yaw=(float)Math.toDegrees(Math.atan2(-diff.x,diff.z));p.setYRot(yaw);p.setYHeadRot(yaw);p.yBodyRot=yaw;
            aim(mc,flat);controls.forward=1;controls.side=0;p.setSprinting(p.getFoodData().getFoodLevel()>6);
        }else{controls.forward=controls.side=0;aim(mc,down?p.position().add(0,-2,0):flat);}
        controls.jump=!down&&(p.isInWater()||p.horizontalCollision||p.onClimbable()||!route.isEmpty()&&route.getFirst().getY()>p.getY()+.3);
        mc.options.keyUp.setDown(false);mc.options.keySprint.setDown(!down&&diff.horizontalDistance()>.38&&p.getFoodData().getFoodLevel()>6);
        mc.options.keyJump.setDown(false);
        if(tick%20==0){noMotion=p.position().subtract(previous).horizontalDistanceSqr()<.16?noMotion+1:0;previous=p.position();}
        mc.options.keyLeft.setDown(!down&&noMotion>2&&tick%120<35);
        if(!down&&noMotion<2){mc.options.keyAttack.setDown(false);return;}
        if(!down&&digging!=null&&p.position().distanceToSqr(Vec3.atCenterOf(digging))>36){
            if(mc.gameMode.isDestroying())mc.gameMode.stopDestroyBlock();
            digging=null;diggingAim=null;miningTicks=0;stopMiningSent=false;
        }
        if(!down&&noMotion>=2&&p.horizontalCollision&&digging!=null){
            if(p.level().getBlockState(digging).isAir()){
                if(mc.gameMode.isDestroying())mc.gameMode.stopDestroyBlock();
                digging=null;miningTicks=0;stopMiningSent=false;
            }
            else if(p.distanceToSqr(Vec3.atCenterOf(digging))<25){dig(mc,new BlockHitResult(Vec3.atCenterOf(digging),Direction.UP,digging,true));return;}
        }
        if(!down&&noMotion>=2&&p.horizontalCollision&&clearSoftObstruction(mc))return;
        var hit=p.level().clip(new ClipContext(p.getEyePosition(),down?p.position().add(0,-2,0):p.getEyePosition().add(diff.normalize().scale(2.6)),ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,p));
        if(hit.getType()!=HitResult.Type.BLOCK&&!down){var foot=p.position().add(0,.35,0);hit=p.level().clip(new ClipContext(foot,foot.add(diff.normalize().scale(2.2)),ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,p));}
        if(hit.getType()==HitResult.Type.BLOCK&&!hit.getBlockPos().equals(cache)){lastHit=hit.getBlockPos().immutable();aim(mc,hit.getLocation());dig(mc,hit);}
        else mc.options.keyAttack.setDown(false);
    }
    static boolean tick(Minecraft mc,Path dir)throws Exception{
        var p=mc.player;var server=mc.getSingleplayerServer();tick++;
        if(mc.screen instanceof net.minecraft.client.gui.screens.ReceivingLevelScreen){
            if(mc.level==null||p.level()!=mc.level||!mc.level.hasChunkAt(p.blockPosition()))return false;
            // Single-player's level handoff can keep this overlay alive indefinitely on an
            // inactive review desktop after the actual player chunk is already published.
            mc.setScreen(null);return false;
        }
        captureTestCursor(mc);
        if(!started){started=true;
            if(mc.gameMode.getPlayerMode()!=net.minecraft.world.level.GameType.SURVIVAL)throw new AssertionError("expected survival");
            if(freshWorld&&(!p.getInventory().isEmpty()||p.getData(ModAttachments.PLAYER_STATE).isInfected()))throw new AssertionError("expected an empty uninfected spawn");
            if(!freshWorld&&!Files.isRegularFile(dir.resolve("journey-parent.json")))throw new AssertionError("unverified resume");
            if(!freshWorld){
                awakened=p.getData(ModAttachments.PLAYER_STATE).isInfected();
                if(p.getData(ModAttachments.GROWTH).absorbed()>0)marks.add("first-absorption");
                if(EvolutionProgression.infiniteUnlocked(p))marks.add("earned-late-game");
            }
            SurvivalLedger.observe(p.getUUID(),dir);
            if(!SurvivalLedger.REOPEN&&net.neoforged.fml.ModList.get().isLoaded("baritoe"))navigator=new SurvivalNavigator();
            mc.options.pauseOnLostFocus=false;origin=p.position();mark(mc,dir,freshWorld?"empty-spawn":"resumed-character");
            Files.writeString(dir.resolve("journey-world.txt"),"world="+WORLD+"; createdFreshThisRun="+freshWorld+"; player="+p.getUUID()+"; seed="+server.overworld().getSeed()+"; gameTime="+server.overworld().getGameTime()+"; start="+origin+"; inventoryEmpty="+p.getInventory().isEmpty()+"; infected="+p.getData(ModAttachments.PLAYER_STATE).isInfected()+"; fullscreen="+mc.getWindow().isFullscreen()+" "+mc.getWindow().getWidth()+"x"+mc.getWindow().getHeight());
            if(!SurvivalLedger.REOPEN&&!p.getData(ModAttachments.PLAYER_STATE).isInfected()){var origin=p.blockPosition();server.execute(()->{try{
                var l=server.overworld();var structure=l.findNearestMapStructure(TagKey.create(Registries.STRUCTURE,ResourceLocation.fromNamespaceAndPath("blacklight","on_research_station_maps")),origin,32,false);
                if(structure==null){searchFailure="no station in the cartographer search";return;}
                 station=structure;
            }catch(Exception ex){searchFailure=ex.toString();}});}}
        if(SurvivalLedger.failure!=null)throw new AssertionError(SurvivalLedger.failure);
        if(SurvivalLedger.REOPEN){
            if(SurvivalLedger.reopened){mark(mc,dir,"reopened-field-ranks");Files.writeString(dir.resolve("siege-pass.txt"),"reopened ordinary world; original roster checked against live entities");return true;}
            if(tick>1200)throw new AssertionError("no original field unit observed on reopen");
            return false;
        }
        if(searchFailure!=null)throw new AssertionError(searchFailure);
        var state=p.getData(ModAttachments.PLAYER_STATE);
        if(tick%200==0){var inspect=obstruction!=null?obstruction:lastHit!=null?lastHit:p.blockPosition().below();var mine=digging==null?inspect:digging.immutable();var id=p.getUUID();server.execute(()->{var sp=server.getPlayerList().getPlayer(id);if(sp==null){serverSample="absent";return;}try{
                var gm=sp.gameMode.getClass();var active=gm.getDeclaredField("isDestroyingBlock");var pos=gm.getDeclaredField("destroyPos");var start=gm.getDeclaredField("destroyProgressStart");active.setAccessible(true);pos.setAccessible(true);start.setAccessible(true);
                serverSample=sp.blockPosition()+":hit="+sp.serverLevel().getBlockState(inspect)+":mine="+sp.serverLevel().getBlockState(mine)+":gm="+sp.gameMode.getGameModeForPlayer()+":breaking="+active.getBoolean(sp.gameMode)+":"+pos.get(sp.gameMode)+":"+start.getInt(sp.gameMode);
            }catch(Exception ex){serverSample=sp.blockPosition()+":error="+ex.getClass().getSimpleName();}});
            var material=digging==null?Blocks.AIR.defaultBlockState():p.level().getBlockState(digging);
             Files.writeString(dir.resolve("journey-motion.tsv"),tick+"\tposition="+p.position()+"\tdelta="+p.getDeltaMovement()+"\tinput="+controls.forward+","+controls.side+","+controls.jump+"\tpacketImpulse="+p.xxa+","+p.zza+"\tinputTicks="+inputTicks+"\tyaw="+p.getYRot()+"\tonGround="+p.onGround()+"\thCollision="+p.horizontalCollision+"\tbelow="+p.level().getBlockState(p.blockPosition().below())+"\tnoMotion="+noMotion+"\troute="+route.peek()+"\tobstruction="+obstruction+"\tlastHit="+lastHit+":"+(lastHit==null?"air":p.level().getBlockState(lastHit))+"\tmining="+digging+":"+material.getDestroyProgress(p,p.level(),digging==null?p.blockPosition():digging)+":"+p.blockActionRestricted(p.level(),digging==null?p.blockPosition():digging,mc.gameMode.getPlayerMode())+":"+lastDestroyStarted+":"+lastDestroyContinued+":"+destroyStage+":"+mc.gameMode.isDestroying()+"\tnavigator="+(navigator==null?"none":navigator.status(p))+"\tmouse="+mc.mouseHandler.isMouseGrabbed()+"\tattack="+mc.options.keyAttack.isDown()+"\tserver="+serverSample+"\tscreen="+(mc.screen==null?"null":mc.screen.getClass().getSimpleName())+"\tchunk="+p.level().hasChunkAt(p.blockPosition())+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);}
        if(tick%1200==0){Files.writeString(dir.resolve("journey.tsv"),tick+"\tposition="+p.blockPosition()+"\tstation="+station+"\tcache="+cache+"\tdeaths="+deaths+"\tEP="+state.getEvolutionPoints()+"\tremaining="+EvolutionProgression.missing(p).size()+"\tpaid="+paid+"\tpath="+route.peek()+"\tfeet="+p.level().getBlockState(p.blockPosition())+"\tscreen="+mc.screen+"\n",StandardOpenOption.APPEND);}
        if(navigator==null&&tick==1200&&p.position().subtract(origin).horizontalDistanceSqr()<4){
            Files.writeString(dir.resolve("journey-result.txt"),"DIAGNOSTIC: no horizontal displacement in 1200 client ticks; origin="+origin+" current="+p.position()+" screen="+mc.screen+" inputClass="+p.input.getClass().getName()+" inputTicks="+inputTicks+" forward="+controls.forward+" impulse="+p.input.forwardImpulse+" packet="+p.zza+" lastObstruction="+obstruction+" material="+(obstruction==null?"none":p.level().getBlockState(obstruction))+" lastHit="+lastHit+" lastMining="+digging+" started="+lastDestroyStarted+" continued="+lastDestroyContinued+" stage="+destroyStage+" destroying="+mc.gameMode.isDestroying()+" mouse="+mc.mouseHandler.isMouseGrabbed()+" attack="+mc.options.keyAttack.isDown()+" server="+serverSample);
            return true;
        }
        if(p.isDeadOrDying()){camp.reset(mc);if(navigator!=null)navigator.cancel();stop(mc);if(tick%20==0){deaths++;p.respawn();}return false;}
        if(!state.isInfected()){
            if(station==null)return false;int slot=-1;for(int i=0;i<9;i++)if(p.getInventory().getItem(i).is(ModItems.BLACKLIGHT_SAMPLE.get())){slot=i;break;}
            if(slot>=0&&mc.screen==null){stop(mc);mark(mc,dir,"looted-sample");p.getInventory().selected=slot;p.setXRot(90);if(tick%10==0)mc.gameMode.useItem(p,InteractionHand.MAIN_HAND);return false;}
             if(mc.screen instanceof net.minecraft.client.gui.screens.inventory.ContainerScreen){
                 for(var s:p.containerMenu.slots)if(s.container!=p.getInventory()&&s.getItem().is(ModItems.BLACKLIGHT_SAMPLE.get())){int free=0;while(free<8&&!p.getInventory().getItem(free).isEmpty())free++;mc.gameMode.handleInventoryMouseClick(p.containerMenu.containerId,s.index,free,ClickType.SWAP,p);break;}
                 p.closeContainer();return false;}
            if(camp.tick(mc,navigator,dir,tick))return false;
            if(Math.hypot(p.getX()-station.getX(),p.getZ()-station.getZ())<100&&cache==null&&tick%25==0){var anchor=station;server.execute(()->{var l=server.overworld();var chunk=new net.minecraft.world.level.ChunkPos(anchor);for(int dx=-2;dx<=2;dx++)for(int dz=-2;dz<=2;dz++){var c=l.getChunkSource().getChunkNow(chunk.x+dx,chunk.z+dz);if(c==null)continue;
                for(var be:c.getBlockEntities().values())if(be instanceof ChestBlockEntity chest&&chest.getLootTable()!=null&&chest.getLootTable().location().toString().equals("blacklight:chests/research_samples"))cache=chest.getBlockPos();}});}
            if(cache==null){if(navigator==null)walk(mc,station,false);else navigator.travel(station,p.blockPosition(),p,false,tick);return false;}
            var point=cache.getCenter();if(p.getEyePosition().distanceTo(point)<4.4){
                aim(mc,point);var hit=p.level().clip(new ClipContext(p.getEyePosition(),point,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,p));
                 if(hit.getBlockPos().equals(cache)&&hit.getType()==HitResult.Type.BLOCK){if(navigator!=null)navigator.cancel();stop(mc);if(tick%8==0)mc.gameMode.useItemOn(p,InteractionHand.MAIN_HAND,hit);return false;}
                 if(navigator==null&&hit.getType()==HitResult.Type.BLOCK){dig(mc,hit);return false;}}
             if(navigator==null)walk(mc,cache.north(),true);else navigator.travel(cache,p.blockPosition(),p,true,tick);return false;
        }
        if(!awakened){awakened=true;mark(mc,dir,"earned-awakening");}
        if(!state.isPrototypeMode()){if(tick%20==0)PacketDistributor.sendToServer(new PrototypeModePayload(true));return false;}
        if(p.level().dimension()!=CrisisDistrict.SANDBOX){stop(mc);if(tick%100==0)p.connection.sendCommand(opened?"blacklightcity crisis resume":"blacklightcity crisis sandbox outbreak");return false;}
        opened=true;var missing=EvolutionProgression.missing(p);
        if(!missing.isEmpty()&&tick%20==0)missing.stream().filter(r->affordableAndAvailable(r,p)).findFirst()
                .ifPresent(goal->PacketDistributor.sendToServer(new UpgradePurchasePayload(goal.id())));
        if(p.getData(ModAttachments.GROWTH).absorbed()>0)mark(mc,dir,"first-absorption");
        if(SurvivalLedger.purchased)mark(mc,dir,"first-purchase");
        if(missing.isEmpty()&&EvolutionProgression.infiniteUnlocked(p)){
            mark(mc,dir,"earned-late-game");if(tick%40==0){var id=p.getUUID();server.execute(()->{var sp=server.getPlayerList().getPlayer(id);var l=sp.serverLevel();mouth=com.codex.blacklight.infection.BuildingInfectionData.get(l).colonies.stream().filter(c->!c.dead&&c.autonomous).min(Comparator.comparingDouble(c->c.origin.distToCenterSqr(sp.position()))).map(c->c.origin).orElse(null);
                var a=MilitaryCampaignData.get(l).hordes.get(id);if(a!=null){paid=a.living();field=a.wings().stream().mapToInt(w->w.field.size()).sum();}});}
             if(mouth!=null&&(!SurvivalLedger.paid||paid<1)){if(mouth.closerToCenterThan(p.position(),10)){stop(mc);if(tick%40==0)PacketDistributor.sendToServer(new SwarmCampaignRequestPayload(SwarmCampaignRequestPayload.Action.HORDE_LINK,1,null));}else walk(mc,mouth,false);return false;}
             if(SurvivalLedger.paid&&paid>0){if(tick%60==0&&field==0)PacketDistributor.sendToServer(new SwarmCampaignRequestPayload(SwarmCampaignRequestPayload.Action.HORDE_RALLY,1,null));if(SurvivalLedger.deployed){mark(mc,dir,"original-field-ranks");Files.writeString(dir.resolve("siege-pass.txt"),"ordinary survival: actual core debit and owned live field UUIDs in survival-ledger.tsv");return true;}return false;}
        }
        if(p.getData(ModAttachments.GRAB_STAGE)!=0){stop(mc);if(tick%8==0)PacketDistributor.sendToServer(new ClawActionPayload(ClawActionPayload.Action.CONSUME));return false;}
        var quarry=p.level().getEntitiesOfClass(Mob.class,p.getBoundingBox().inflate(48),m->m.isAlive()&&p.hasLineOfSight(m)&&!m.isPassenger()).stream().min(Comparator.comparingDouble(p::distanceToSqr)).orElse(null);
        if(quarry!=null){if(p.distanceToSqr(quarry)>6){
            if(navigator!=null)navigator.travel(quarry.blockPosition(),p.blockPosition(),p,true,tick);else walk(mc,quarry.blockPosition(),false);return false;
        }if(navigator!=null)navigator.cancel();stop(mc);aim(mc,quarry.getEyePosition());
            if(tick%12==0){if(ConsumeSystem.healthReady(p,quarry)){PacketDistributor.sendToServer(new ClawActionPayload(ClawActionPayload.Action.GRAB));PacketDistributor.sendToServer(new ClawActionPayload(ClawActionPayload.Action.CONSUME));}
                 else if(state.getActivePower()==PowerForm.NONE && state.hasUnlocked(PowerForm.CLAWS))PacketDistributor.sendToServer(new ClawActionPayload(ClawActionPayload.Action.TOGGLE_CLAWS));
                 else if(state.getActivePower()==PowerForm.NONE){mc.gameMode.attack(p,quarry);p.swing(InteractionHand.MAIN_HAND);}
                 else PacketDistributor.sendToServer(new ClawActionPayload(ClawActionPayload.Action.ATTACK));}
        }else{
            if(patrol==null||patrol.closerToCenterThan(p.position(),5)||tick-patrolAt>1800){
                // Explore several adjoining streets instead of pushing due east into the same wall.
                var offsets=new int[][]{{-90,60},{-24,102},{124,-32},{32,-94}};
                var d=offsets[patrolLeg++%offsets.length];patrol=p.blockPosition().offset(d[0],0,d[1]);patrolAt=tick;
            }
            if(navigator!=null)navigator.travel(patrol,p.blockPosition(),p,false,tick);else walk(mc,patrol,false);
            if(tick%200==0&&visitedStreets.add(CrisisDistrict.sector(p.blockPosition())))p.connection.sendCommand("blacklightcity crisis stage outbreak");
        }
        return false;
    }
    private static BlockPos patrol;
    private static int patrolAt,patrolLeg;
    private static final Set<Long> visitedStreets=new HashSet<>();
}
