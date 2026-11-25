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
    private static net.minecraft.client.player.Input originalInput;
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
    private static boolean open(Minecraft mc,BlockPos at){
        var l=mc.level;
        if(!l.hasChunkAt(at)||l.getFluidState(at).is(net.minecraft.tags.FluidTags.LAVA))return false;
        var bs=l.getBlockState(at);
        if(bs.hasProperty(DoorBlock.OPEN)&&bs.getValue(DoorBlock.OPEN))return true;
        return bs.getCollisionShape(l,at).isEmpty();
    }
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
    private enum DoorPhase{NONE,EXITING_PROTOTYPE,CLICKING_DOOR,WALKING_THROUGH,RESTORING_PROTOTYPE}
    private static DoorPhase doorPhase=DoorPhase.NONE;
    private static BlockPos doorPos;
    private static Vec3 doorPassTarget,doorStartPos,doorSlabCenter,doorCrossDir;
    private static int doorPhaseTick;
    private static volatile Boolean serverDoorOpen,serverProtoActive;
    private static void pressPrototypeToggleKey(Minecraft mc){
        int key=org.lwjgl.glfw.GLFW.GLFW_KEY_B;
        int scan=org.lwjgl.glfw.GLFW.glfwGetKeyScancode(key);
        mc.keyboardHandler.keyPress(mc.getWindow().getWindow(),key,scan,org.lwjgl.glfw.GLFW.GLFW_PRESS,0);
        mc.keyboardHandler.keyPress(mc.getWindow().getWindow(),key,scan,org.lwjgl.glfw.GLFW.GLFW_RELEASE,0);
    }
    private static boolean startingInventoryOnly(net.minecraft.world.entity.player.Player p){
        int manuals=0;
        for(int i=0;i<p.getInventory().getContainerSize();i++){
            var stack=p.getInventory().getItem(i);
            if(stack.isEmpty())continue;
            if(stack.is(ModItems.SURVIVAL_MANUAL.get())&&stack.getCount()==1&&manuals==0){manuals++;continue;}
            return false;
        }
        return true;
    }
    private static boolean selectEmptyHand(Minecraft mc){
        var p=mc.player;
        for(int slot=0;slot<9;slot++)if(p.getInventory().getItem(slot).isEmpty()){p.getInventory().selected=slot;return true;}
        for(int slot=9;slot<36;slot++)if(p.getInventory().getItem(slot).isEmpty()){
            mc.gameMode.handleInventoryMouseClick(p.inventoryMenu.containerId,slot,8,ClickType.SWAP,p);
            p.getInventory().selected=8;return true;
        }
        return p.getMainHandItem().isEmpty();
    }
    private static boolean stepDoor(Minecraft mc,Path dir)throws Exception{
        if(doorPhase==DoorPhase.NONE||doorPos==null)return false;
        var p=mc.player;var server=mc.getSingleplayerServer();var state=p.getData(ModAttachments.PLAYER_STATE);
        if(tick-doorPhaseTick>240){
            Files.writeString(dir.resolve("journey.tsv"),tick+"\tdoor-timeout\tphase="+doorPhase+"\tdoor="+doorPos+"\tpos="+p.position()+"\tclientProto="+state.isPrototypeMode()+"\tserverProto="+serverProtoActive+"\tserverOpen="+serverDoorOpen+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
            doorPhase=DoorPhase.NONE;doorPos=null;return false;
        }
        if(doorPhase==DoorPhase.EXITING_PROTOTYPE){
            stop(mc);
            if(tick%4==0){var id=p.getUUID();server.execute(()->{var sp=server.getPlayerList().getPlayer(id);serverProtoActive=sp==null?null:sp.getData(ModAttachments.PLAYER_STATE).isPrototypeMode();});}
            if(!state.isPrototypeMode()&&Boolean.FALSE.equals(serverProtoActive)){
                Files.writeString(dir.resolve("journey.tsv"),tick+"\tdoor-exited-prototype\tdoor="+doorPos+"\tpos="+p.position()+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
                doorPhase=DoorPhase.CLICKING_DOOR;doorPhaseTick=tick;serverDoorOpen=null;return true;
            }
            if((tick-doorPhaseTick)%20==0&&state.isPrototypeMode()){
                pressPrototypeToggleKey(mc);
                Files.writeString(dir.resolve("journey.tsv"),tick+"\tdoor-key-b-exit\tdoor="+doorPos+"\tpos="+p.position()+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
            }
            return true;
        }
        if(doorPhase==DoorPhase.CLICKING_DOOR){
            stop(mc);
            if(tick%4==0){var id=p.getUUID();var target=doorPos;server.execute(()->{var sp=server.getPlayerList().getPlayer(id);if(sp==null){serverDoorOpen=null;return;}var bs=sp.serverLevel().getBlockState(target);serverDoorOpen=bs.hasProperty(DoorBlock.OPEN)&&bs.getValue(DoorBlock.OPEN);});}
            if(Boolean.TRUE.equals(serverDoorOpen)){
                Files.writeString(dir.resolve("journey.tsv"),tick+"\tdoor-opened\tdoor="+doorPos+"\tOPEN=true\tpos="+p.position()+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
                mark(mc,dir,"door-opened");
                doorPhase=DoorPhase.WALKING_THROUGH;doorPhaseTick=tick;return true;
            }
            if((tick-doorPhaseTick)%10==0&&selectEmptyHand(mc)){
                var level=p.level();var bs=level.getBlockState(doorPos);
                if(!bs.is(net.minecraft.tags.BlockTags.WOODEN_DOORS)){doorPhase=DoorPhase.RESTORING_PROTOTYPE;doorPhaseTick=tick;return true;}
                var shape=bs.getCollisionShape(level,doorPos);
                var center=shape.isEmpty()?doorPos.getCenter():shape.bounds().move(doorPos).getCenter();
                var hit=level.clip(new ClipContext(p.getEyePosition(),center,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,p));
                if(hit.getType()==HitResult.Type.BLOCK&&level.getBlockState(hit.getBlockPos()).is(net.minecraft.tags.BlockTags.WOODEN_DOORS)
                        &&(hit.getBlockPos().equals(doorPos)||hit.getBlockPos().equals(doorPos.above())||hit.getBlockPos().equals(doorPos.below()))){
                    aim(mc,hit.getLocation());mc.hitResult=hit;
                    mc.gameMode.useItemOn(p,InteractionHand.MAIN_HAND,hit);
                    p.swing(InteractionHand.MAIN_HAND);
                }
            }
            return true;
        }
        if(doorPhase==DoorPhase.WALKING_THROUGH){
            var originCenter=doorSlabCenter!=null?doorSlabCenter:Vec3.atCenterOf(doorPos);
            var forwardDir=doorCrossDir!=null?doorCrossDir:doorPassTarget.subtract(originCenter).multiply(1,0,1).normalize();
            double along=p.position().subtract(originCenter).multiply(1,0,1).dot(forwardDir);
            if(along>1.15||p.position().distanceToSqr(doorPassTarget)<0.49){
                stop(mc);
                Files.writeString(dir.resolve("journey.tsv"),tick+"\tdoor-crossed\tdoor="+doorPos+"\tfrom="+doorStartPos+"\tto="+p.position()+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
                mark(mc,dir,"door-crossed");
                doorPhase=DoorPhase.RESTORING_PROTOTYPE;doorPhaseTick=tick;serverProtoActive=null;return true;
            }
            var flat=new Vec3(doorPassTarget.x,p.getEyeY(),doorPassTarget.z);
            var diff=flat.subtract(p.getEyePosition());
            float yaw=(float)Math.toDegrees(Math.atan2(-diff.x,diff.z));
            p.setYRot(yaw);p.setYHeadRot(yaw);p.yBodyRot=yaw;
            aim(mc,flat);owner=mc;p.input=controls;
            controls.forward=1;controls.side=0;controls.jump=p.horizontalCollision;
            mc.options.keySprint.setDown(false);p.setSprinting(false);
            return true;
        }
        if(doorPhase==DoorPhase.RESTORING_PROTOTYPE){
            stop(mc);
            if(tick%4==0){var id=p.getUUID();server.execute(()->{var sp=server.getPlayerList().getPlayer(id);serverProtoActive=sp==null?null:sp.getData(ModAttachments.PLAYER_STATE).isPrototypeMode();});}
            if(state.isPrototypeMode()&&Boolean.TRUE.equals(serverProtoActive)){
                Files.writeString(dir.resolve("journey.tsv"),tick+"\tdoor-restored-prototype\tdoor="+doorPos+"\tpos="+p.position()+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
                if(originalInput!=null)p.input=originalInput;
                initialDoorDone=true;
                doorPhase=DoorPhase.NONE;doorPos=null;return false;
            }
            if((tick-doorPhaseTick)%20==0&&!state.isPrototypeMode()){
                pressPrototypeToggleKey(mc);
                Files.writeString(dir.resolve("journey.tsv"),tick+"\tdoor-key-b-restore\tdoor="+doorPos+"\tpos="+p.position()+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
            }
            return true;
        }
        return false;
    }
    private static void mark(Minecraft mc,Path dir,String key)throws Exception{
        if(!marks.add(key))return;var p=mc.player;
        Files.writeString(dir.resolve("journey.tsv"),tick+"\t"+key+"\t"+p.blockPosition().toShortString()+"\t"+p.level().dimension().location()+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
        try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){image.writeToFile(dir.resolve("journey-"+key+".png"));}
    }
    static void aim(Minecraft mc,Vec3 position){
        var d=position.subtract(mc.player.getEyePosition());
        float targetYaw=(float)Math.toDegrees(Math.atan2(-d.x,d.z));
        float targetPitch=(float)-Math.toDegrees(Math.atan2(d.y,d.horizontalDistance()));
        mc.player.setYRot(targetYaw);mc.player.setYHeadRot(targetYaw);mc.player.yBodyRot=targetYaw;
        mc.player.setXRot(targetPitch);
        if(com.codex.blacklight.client.camera.PrototypeChaseCamera.ownsView()){
            float dyaw=Mth.wrapDegrees(targetYaw-com.codex.blacklight.client.camera.PrototypeChaseCamera.controlYaw());
            float dpitch=Mth.clamp(targetPitch,-80,80)-com.codex.blacklight.client.camera.PrototypeChaseCamera.controlPitch();
            if(Math.abs(dyaw)>1e-3F||Math.abs(dpitch)>1e-3F){
                com.codex.blacklight.client.camera.PrototypeChaseCamera.mouse(dyaw/0.15,dpitch/0.15);
            }
        }
    }
    static void centerOver(Minecraft mc,BlockPos shaft){
        stop(mc);aim(mc,new Vec3(shaft.getX()+.5,mc.player.getEyeY(),shaft.getZ()+.5));
        mc.options.keySprint.setDown(false);mc.player.setSprinting(false);controls.forward=.36F;
    }
    static void stop(Minecraft mc){
        if(originalInput==null&&mc.player.input!=controls)originalInput=mc.player.input;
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
    private static boolean initialDoorDone;
    /** Ordinary right-click opens a nearby closed door instead of sprint-jumping against it. */
    static boolean openDoor(Minecraft mc,int tick){return openDoor(mc,tick,false);}
    static boolean openDoor(Minecraft mc,int tick,boolean wider){
        if(doorPhase!=DoorPhase.NONE)return true;
        var p=mc.player;var level=p.level();
        if(initialDoorDone&&level.canSeeSky(p.blockPosition().above()))return false;
        double inflate=wider?1.45:.55;
        var box=p.getBoundingBox().inflate(inflate,.15,inflate);
        for(var candidate:BlockPos.betweenClosed(Mth.floor(box.minX),Mth.floor(box.minY),Mth.floor(box.minZ),
                Mth.floor(box.maxX),Mth.floor(box.maxY),Mth.floor(box.maxZ))){
            var pos=candidate.immutable();var state=level.getBlockState(pos);
            if(!state.is(net.minecraft.tags.BlockTags.WOODEN_DOORS)||state.getValue(DoorBlock.OPEN))continue;
            var shape=state.getCollisionShape(level,pos);
            if(shape.isEmpty()||!shape.bounds().move(pos).intersects(box))continue;
            var center=shape.bounds().move(pos).getCenter();
            var hit=level.clip(new ClipContext(p.getEyePosition(),center,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,p));
            if(hit.getType()!=HitResult.Type.BLOCK||!level.getBlockState(hit.getBlockPos()).is(net.minecraft.tags.BlockTags.WOODEN_DOORS))continue;
            pos=hit.getBlockPos().immutable();
            var hitState=level.getBlockState(pos);
            var hitShape=hitState.getCollisionShape(level,pos);
            var slab=hitShape.isEmpty()?Vec3.atCenterOf(pos):hitShape.bounds().move(pos).getCenter();
            var facing=hitState.hasProperty(DoorBlock.FACING)?hitState.getValue(DoorBlock.FACING):Direction.NORTH;
            var normal=new Vec3(facing.getStepX(),0,facing.getStepZ());
            if(slab.subtract(p.position()).multiply(1,0,1).dot(normal)<0)normal=normal.scale(-1);
            stop(mc);
            doorPos=pos;
            doorStartPos=p.position();
            doorSlabCenter=slab;
            doorCrossDir=normal;
            doorPassTarget=new Vec3(slab.x+normal.x*2.2,p.getY(),slab.z+normal.z*2.2);
            serverDoorOpen=null;serverProtoActive=null;
            doorPhase=p.getData(ModAttachments.PLAYER_STATE).isPrototypeMode()?DoorPhase.EXITING_PROTOTYPE:DoorPhase.CLICKING_DOOR;
            doorPhaseTick=tick;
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
        if(!descend&&(Math.hypot(end.x-p.getX(),end.z-p.getZ())>2.5||noMotion>=1)){
            if(route.isEmpty()||tick%40==0)trail(mc,target);
            while(!route.isEmpty()&&Math.hypot(route.getFirst().getX()+.5-p.getX(),route.getFirst().getZ()+.5-p.getZ())<.55)route.removeFirst();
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
            if(freshWorld&&(!startingInventoryOnly(p)||p.getData(ModAttachments.PLAYER_STATE).isInfected()))throw new AssertionError("expected an empty uninfected spawn");
            if(!freshWorld&&!Files.isRegularFile(dir.resolve("journey-parent.json")))throw new AssertionError("unverified resume");
            if(!freshWorld){
                awakened=p.getData(ModAttachments.PLAYER_STATE).isInfected();
                if(p.getData(ModAttachments.GROWTH).absorbed()>0)marks.add("first-absorption");
                if(EvolutionProgression.infiniteUnlocked(p))marks.add("earned-late-game");
            }
            SurvivalLedger.observe(p.getUUID(),dir);
            if(!SurvivalLedger.REOPEN&&net.neoforged.fml.ModList.get().isLoaded("baritoe"))navigator=new SurvivalNavigator();
            mc.options.pauseOnLostFocus=false;
            mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0);
            mc.getSoundManager().updateSourceVolume(net.minecraft.sounds.SoundSource.MASTER,0.0F);
            origin=p.position();mark(mc,dir,freshWorld?"empty-spawn":"resumed-character");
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
        if(p.isDeadOrDying()){camp.reset(mc);if(navigator!=null)navigator.cancel();doorPhase=DoorPhase.NONE;doorPos=null;stop(mc);if(tick%20==0){deaths++;p.respawn();}return false;}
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
        if(stepDoor(mc,dir))return false;
        if(!state.isPrototypeMode()){if(tick%20==0)pressPrototypeToggleKey(mc);return false;}
        if(p.level().dimension()!=CrisisDistrict.SANDBOX){stop(mc);if(tick%100==0)p.connection.sendCommand(opened?"blacklightcity crisis resume":"blacklightcity crisis sandbox outbreak");return false;}
        opened=true;
        if(navigator!=null)navigator.setHuntMode(true);
        var missing=EvolutionProgression.missing(p);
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
        if(p.getData(ModAttachments.GRAB_STAGE)!=0||p.getData(ModAttachments.CONSUMING)){
            if(navigator!=null)navigator.cancel();
            stop(mc);
            if(tick%6==0)PacketDistributor.sendToServer(new ClawActionPayload(ClawActionPayload.Action.CONSUME));
            return false;
        }
        if(SurvivalLedger.purchased&&purchasedAt==0)purchasedAt=tick;
        if(Boolean.getBoolean("blacklight.survivalStopAfterPurchase")&&SurvivalLedger.purchased&&purchasedAt>0&&tick-purchasedAt>=100){
            stop(mc);
            Files.writeString(dir.resolve("journey.tsv"),tick+"\tstop-after-first-purchase\tEP="+state.getEvolutionPoints()+"\tremaining="+missing.size()+"\tabsorbed="+p.getData(ModAttachments.GROWTH).absorbed()+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
            return true;
        }
        boolean outdoors=p.level().canSeeSky(p.blockPosition().above());
        var quarry=p.level().getEntitiesOfClass(Mob.class,p.getBoundingBox().inflate(48),m->m.isAlive()&&!m.isPassenger()
                &&ConsumeSystem.eligibleBiomass(m)
                &&!StrategicHordeSystem.belongsTo(m,p.getUUID())
                &&Math.abs(m.getY()-p.getY())<5
                &&!ignoredQuarries.contains(m.getUUID())
                &&(p.hasLineOfSight(m)||outdoors&&p.level().canSeeSky(m.blockPosition().above())))
                .stream().min(Comparator.comparingDouble(m->p.distanceToSqr(m)-(m.getMaxHealth()>=20?400.0:0.0))).orElse(null);
        if(quarry!=null){
            if(!quarry.getUUID().equals(lastQuarryId)){lastQuarryId=quarry.getUUID();quarryChaseStart=tick;grabAimTicks=0;}
            else if(tick-quarryChaseStart>260){ignoredQuarries.add(quarry.getUUID());lastQuarryId=null;quarry=null;}
        }
        if(quarry!=null){
            double d2=p.distanceToSqr(quarry);
            if(d2>9.0){
                grabAimTicks=0;
                if(navigator!=null&&!outdoors){if(originalInput!=null&&p.input==controls)p.input=originalInput;navigator.travel(quarry.blockPosition(),p.blockPosition(),p,true,tick);}
                else if(navigator!=null&&d2>225){if(originalInput!=null&&p.input==controls)p.input=originalInput;navigator.travel(quarry.blockPosition(),p.blockPosition(),p,true,tick);}
                else{if(navigator!=null)navigator.cancel();walk(mc,quarry.blockPosition(),false);}
                return false;
            }
            if(navigator!=null)navigator.cancel();
            stop(mc);
            aim(mc,quarry.getBoundingBox().getCenter());
            float yaw=p.getYRot();p.setYHeadRot(yaw);p.yBodyRot=yaw;
            grabAimTicks++;
            if(d2>2.5){
                owner=mc;p.input=controls;controls.forward=1F;controls.side=0;controls.jump=false;
                boolean sprint=d2>3.5&&p.getFoodData().getFoodLevel()>6;
                p.setSprinting(sprint);mc.options.keySprint.setDown(sprint);
            }
            if(grabAimTicks>=2&&p.onGround()&&d2<=7.8){
                if(ConsumeSystem.healthReady(p,quarry)){
                    if(tick-lastGrabTick>=30){
                        lastGrabTick=tick;
                        PacketDistributor.sendToServer(new ClawActionPayload(ClawActionPayload.Action.GRAB));
                        Files.writeString(dir.resolve("journey.tsv"),tick+"\tgrab-attempt\ttarget="+quarry.getType().toShortString()+"\thp="+quarry.getHealth()+"/"+quarry.getMaxHealth()+"\td2="+String.format(Locale.ROOT,"%.2f",d2)+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
                    }else if(tick-lastGrabTick==3||tick-lastGrabTick==8){
                        PacketDistributor.sendToServer(new ClawActionPayload(ClawActionPayload.Action.CONSUME));
                    }
                }else if(tick%10==0){
                    if(state.getActivePower()==PowerForm.NONE && state.hasUnlocked(PowerForm.CLAWS))PacketDistributor.sendToServer(new ClawActionPayload(ClawActionPayload.Action.TOGGLE_CLAWS));
                    else if(state.getActivePower()==PowerForm.NONE){mc.gameMode.attack(p,quarry);p.swing(InteractionHand.MAIN_HAND);}
                    else PacketDistributor.sendToServer(new ClawActionPayload(ClawActionPayload.Action.ATTACK));
                }
            }
        }else{
            grabAimTicks=0;
            if(!outdoors){
                if(patrol==null||!p.level().canSeeSky(patrol.above())||patrol.closerToCenterThan(p.position(),1.5)||tick-patrolAt>200){
                    BlockPos skyExit=findWalkableSkyExit(mc);
                    if(skyExit!=null){patrol=skyExit;patrolAt=tick;}
                }
            }else if(patrol==null||patrol.closerToCenterThan(p.position(),5)||tick-patrolAt>900){
                var offsets=new int[][]{{-32,20},{-24,48},{-48,-16},{16,-36}};
                var d=offsets[patrolLeg++%offsets.length];patrol=p.blockPosition().offset(d[0],0,d[1]);patrolAt=tick;
            }
            if(patrol!=null){
                if(!outdoors&&patrol.distToCenterSqr(p.position())<64){if(navigator!=null)navigator.cancel();walk(mc,patrol,false);}
                else if(navigator!=null){if(originalInput!=null&&p.input==controls)p.input=originalInput;navigator.travel(patrol,p.blockPosition(),p,!outdoors,tick);}
                else walk(mc,patrol,false);
            }
            if(tick%200==0&&visitedStreets.add(CrisisDistrict.sector(p.blockPosition())))p.connection.sendCommand("blacklightcity crisis stage outbreak");
        }
        return false;
    }
    private static BlockPos findWalkableSkyExit(Minecraft mc){
        var p=mc.player;var start=p.blockPosition();
        var q=new ArrayDeque<Node>();var seen=new HashSet<BlockPos>();
        q.add(new Node(start,null,0,0));seen.add(start);
        while(!q.isEmpty()&&seen.size()<800){
            var n=q.poll();
            if(n.distance>0&&p.level().canSeeSky(n.pos.above())){
                route.clear();for(var cur=n;cur.prev!=null;cur=cur.prev)route.addFirst(cur.pos);
                return n.pos.immutable();
            }
            if(n.distance>=24)continue;
            for(var dir:Direction.Plane.HORIZONTAL){
                var col=n.pos.relative(dir);
                for(int dy:new int[]{0,1,-1}){
                    var to=col.above(dy);
                    if(!open(mc,to)||!open(mc,to.above())||dy>0&&!open(mc,n.pos.above(2)))continue;
                    if(open(mc,to.below())&&mc.level.getFluidState(to).isEmpty())continue;
                    if(seen.add(to))q.add(new Node(to,n,n.distance+1,0));
                    break;
                }
            }
        }
        return null;
    }
    private static BlockPos patrol;
    private static int patrolAt,patrolLeg,quarryChaseStart,grabAimTicks,lastGrabTick,purchasedAt;
    private static UUID lastQuarryId;
    private static final Set<UUID> ignoredQuarries=new HashSet<>();
    private static final Set<Long> visitedStreets=new HashSet<>();
}
