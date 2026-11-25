package com.codex.blacklight.city;

import com.codex.blacklight.client.ClientTargetLock;
import com.codex.blacklight.client.camera.PrototypeChaseCamera;
import com.codex.blacklight.entity.*;
import com.codex.blacklight.network.WeaponInputPayload;
import com.codex.blacklight.power.*;
import com.codex.blacklight.registry.*;
import com.codex.blacklight.swarm.SwarmController;
import com.mojang.blaze3d.platform.InputConstants;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Play through two short encounters with one integrated survival client. Only the fixture spawns bodies. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class FieldTrial {
    static final boolean ENABLED=Boolean.getBoolean("blacklight.fieldTrial");
    static final boolean FOOTWORK=Boolean.getBoolean("blacklight.fieldFootwork");
    static final boolean ARMY_ONLY=Boolean.getBoolean("blacklight.fieldArmyOnly");
    static final boolean STREET=Boolean.getBoolean("blacklight.futianStreet");
    static final Map<UUID,net.minecraft.world.phys.Vec3> sideStart=new HashMap<>();
    static ServerPlayer fighter;static net.minecraft.world.phys.Vec3 rollStart;
    static volatile double sideTravel,rollDistance;static volatile float startHealth;static volatile boolean rollSeen,sideReached;static boolean flankShot,rollShot;
    static final List<Mob> squad=new ArrayList<>(), opposition=new ArrayList<>(); // server thread only
    static volatile int scene,focusId,personalId,age,focusPeak,chorusPeak,ownHits,squadHits,enemyHits,friendHits,roundsSpent;
    static int issued;
    static volatile boolean returning,ready;
    static int frames,attempts,firstResponse;static boolean setup,shot,orderedRecall;static BlockPos origin;
    static final List<String> results=new ArrayList<>();

    static <T extends Mob>T spawn(ServerLevel l,EntityType<T> type,int x,int z){var mob=type.create(l);var intended=origin.offset(x,0,z);mob.moveTo(intended.getBottomCenter());if(STREET){var spots=BlockPos.betweenClosedStream(intended.offset(-3,-1,-3),intended.offset(3,2,3)).map(BlockPos::immutable).sorted(Comparator.comparingDouble(intended::distSqr)).toList();
        for(var point:spots){if(!l.getBlockState(point.below()).isFaceSturdy(l,point.below(),net.minecraft.core.Direction.UP))continue;mob.setPos(point.getBottomCenter());if(l.noCollision(mob)&&fighter.hasLineOfSight(mob)&&(!opposition.isEmpty()||squad.size()>=3||mob.distanceToSqr(fighter)<=64))break;}}
        mob.setPersistenceRequired();l.addFreshEntity(mob);return mob;}
    static void prepare(ServerPlayer p,int number){
        ready=false;var l=STREET?p.server.getLevel(CityTravel.CITY):p.serverLevel();for(var m:squad)m.discard();for(var m:opposition)m.discard();squad.clear();opposition.clear();
        origin=STREET?(Boolean.getBoolean("blacklight.alley")?new BlockPos(447,64,239):new BlockPos(303,64,149)):p.blockPosition().above(3);l.setDayTime(5500);l.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,l.getServer());
        if(STREET){for(int x=(origin.getX()>>4)-1;x<=(origin.getX()>>4)+1;x++)for(int z=(origin.getZ()>>4)-1;z<=(origin.getZ()>>4)+2;z++)l.getChunk(x,z);}
        else for(int x=-16;x<=16;x++)for(int z=-12;z<=28;z++){
            l.setBlockAndUpdate(origin.offset(x,-1,z),(Math.abs(x)==7?Blocks.SMOOTH_STONE:Blocks.GRAY_CONCRETE).defaultBlockState());
            if(Math.abs(x)==16||z==-12||z==28)for(int y=0;y<3;y++)l.setBlockAndUpdate(origin.offset(x,y,z),Blocks.STONE_BRICKS.defaultBlockState());}
        p.setGameMode(GameType.SURVIVAL);p.teleportTo(l,origin.getX()+.5,origin.getY(),origin.getZ()+.5,0,0);
        var form=number==1?PowerForm.WHIPFIST:PowerForm.HAMMERFISTS;var s=p.getData(ModAttachments.PLAYER_STATE);s.infect();s.setPrototypeMode(true);s.unlock(form);s.activate(form);p.setData(ModAttachments.PLAYER_STATE,s);p.syncData(ModAttachments.PLAYER_STATE);
        p.setData(ModAttachments.GROWTH,p.getData(ModAttachments.GROWTH).buy(GrowthUpgrade.ASSIMILATION).buy(GrowthUpgrade.ASSIMILATION_II));
        if(!FOOTWORK&&!ARMY_ONLY)p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);GrowthSystem.updateHealth(p);p.setHealth(p.getMaxHealth());startHealth=p.getHealth();fighter=p;
        squad.add(spawn(l,ModEntities.COMMON_INFECTED.get(),-2,number==1?6:2));if(STREET&&number==1&&Boolean.getBoolean("blacklight.hunterTeam"))squad.add(spawn(l,ModEntities.BLACKLIGHT_HUNTER.get(),2,4));else squad.add(spawn(l,ModEntities.COMMON_INFECTED.get(),3,number==1?6:2));squad.add(spawn(l,ModEntities.SPINE_BEAST.get(),-4,STREET&&number==1?5:1));
        for(var m:squad){SwarmController.handle(p,"recruit",1,m.getId(),null,List.of());if(!SwarmController.bound(m))throw new AssertionError("failed recruitment: "+SwarmController.claimStatus(p,m));}
        issued=roundsSpent=0;
        if(number==1){for(int[] pos:new int[][]{{1,STREET?7:9},{-2,3},{STREET?-3:9,STREET?10:12}}){var m=spawn(l,ModEntities.MILITARY_SOLDIER.get(),pos[0],pos[1]);m.initializeWeapon();issued+=m.magazineAmmo();opposition.add(m);}}
        else{opposition.add(spawn(l,ModEntities.CHOIR_ARBITER.get(),0,8));for(int x:new int[]{-3,2,4})opposition.add(spawn(l,ModEntities.COMMON_INFECTED.get(),x,9));}
        focusId=opposition.getFirst().getId();personalId=opposition.get(number==1?1:0).getId();
        scene=number;age=0;focusPeak=chorusPeak=ownHits=squadHits=enemyHits=friendHits=0;returning=false;ready=true;
    }
    @SubscribeEvent public static void server(ServerTickEvent.Post e){if(!ENABLED||!ready)return;age++;
        // The crosshair can legitimately pick any of the three identical infantry, not just
        // the first spawned UUID. Fight a different live soldier after the server acknowledges it.
        if(scene==1&&focusPeak==0)for(var m:squad){var t=SwarmController.order(m);if(!t.getBoolean("FieldFocus")||!t.hasUUID("Target"))continue;
            var chosen=opposition.stream().filter(o->o.getUUID().equals(t.getUUID("Target"))).findFirst().orElse(null);if(chosen==null)continue;
            focusId=chosen.getId();personalId=opposition.stream().filter(o->o!=chosen&&o.isAlive()).min(Comparator.comparingDouble(fighter::distanceToSqr)).orElse(chosen).getId();break;}
        int focused=0,followers=0,live=0;for(var m:squad)if(m.isAlive()){live++;var t=SwarmController.order(m);if(t.getBoolean("FieldFocus")&&m.getTarget()!=null&&m.getTarget().getId()==focusId)focused++;if(t.getString("Order").equals("follow"))followers++;}
        focusPeak=Math.max(focusPeak,focused);returning=focusPeak>0&&live>0&&followers==live;
        if(scene==2)chorusPeak=Math.max(chorusPeak,(int)opposition.stream().filter(m->m instanceof BlacklightCommonInfected r&&opposition.getFirst().getUUID().equals(r.chorusLeader())).count());
        if(FOOTWORK){for(var m:opposition)if(m instanceof BlacklightCommonInfected r){var mark=r.chorusSideMark();
            if(mark==null){sideStart.remove(r.getUUID());continue;}var start=sideStart.computeIfAbsent(r.getUUID(),unused->r.position());
            double travel=r.position().subtract(start).horizontalDistance();sideTravel=Math.max(sideTravel,travel);
            if(travel>1&&mark.closerToCenterThan(r.position(),2.5)&&r.distanceToSqr(fighter)>6.25)sideReached=true;}
            var roll=fighter.getData(ModAttachments.PLAYER_ACTION);if(roll.clipId().equals("basic_dodge_roll")&&roll.active(fighter.level().getGameTime())){
                if(!rollSeen){rollStart=fighter.position();rollSeen=true;}rollDistance=Math.max(rollDistance,fighter.position().subtract(rollStart).horizontalDistance());}}
        // Sample before casualties can drop equipment: missing gear must not count as fired rounds.
        if(scene==1&&opposition.stream().allMatch(m->m.isAlive()&&!m.getMainHandItem().isEmpty()))roundsSpent=Math.max(roundsSpent,issued-opposition.stream().mapToInt(m->((MilitarySoldier)m).magazineAmmo()).sum());
    }
    @SubscribeEvent public static void hit(LivingDamageEvent.Post e){if(!ENABLED||!ready||e.getNewDamage()<=0)return;var a=e.getSource().getEntity();var v=e.getEntity();
        if(a instanceof ServerPlayer&&opposition.contains(v))ownHits++;if(squad.contains(a)&&opposition.contains(v))squadHits++;
        if(opposition.contains(a)&&(v instanceof ServerPlayer||squad.contains(v)))enemyHits++;if(a instanceof ServerPlayer&&squad.contains(v))friendHits++;
    }
    static void click(int key){KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(key));}
    static boolean tick(Minecraft mc,Path dir)throws Exception{
        if(!setup){if(mc.screen!=null)return false;setup=true;frames=attempts=firstResponse=0;shot=orderedRecall=false;int n=FOOTWORK?2:scene+1;ready=false;
            mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
            server.execute(()->prepare(server.getPlayerList().getPlayer(id),n));return false;}
        if(!ready){if(++frames>500)throw new AssertionError("setup timeout");return false;}
        ++frames;boolean aimFocus=focusPeak==0;var m=mc.level.getEntity(aimFocus?focusId:personalId);
        if(focusPeak>0&&++firstResponse==4){try(var im=Screenshot.takeScreenshot(mc.getMainRenderTarget())){im.writeToFile(dir.resolve("field-"+scene+"-order.png"));}}
        if(!(m instanceof LivingEntity living)||!living.isAlive())m=mc.level.getEntity(focusId);
        if(m instanceof LivingEntity target&&target.isAlive()){
            var delta=target.getBoundingBox().getCenter().subtract(mc.player.getEyePosition());mc.player.setYRot((float)Math.toDegrees(Math.atan2(-delta.x,delta.z)));mc.player.setXRot((float)-Math.toDegrees(Math.atan2(delta.y,delta.horizontalDistance())));
            var view=mc.gameRenderer.getMainCamera();var direction=target.getBoundingBox().getCenter().subtract(view.getPosition());
            float yaw=(float)Math.toDegrees(Math.atan2(-direction.x,direction.z)),pitch=(float)-Math.toDegrees(Math.atan2(direction.y,direction.horizontalDistance()));
            PrototypeChaseCamera.mouse(net.minecraft.util.Mth.wrapDegrees(yaw-view.getYRot())/.15,(pitch-view.getXRot())/.15);
            boolean waitForRoll=FOOTWORK&&rollDistance<1.5;
            mc.options.keyUp.setDown(!aimFocus&&!waitForRoll&&delta.horizontalDistance()>1.7);
            if(waitForRoll&&focusPeak>0&&sideReached&&frames%7==0&&!rollSeen){var right=net.minecraft.world.phys.Vec3.directionFromRotation(0,view.getYRot()+90);boolean open=mc.level.noCollision(mc.player,mc.player.getBoundingBox().expandTowards(right.scale(2)));mc.options.keyRight.setDown(open);mc.options.keyLeft.setDown(!open);click(GLFW.GLFW_KEY_LEFT_ALT);}
            if(FOOTWORK&&rollSeen){mc.options.keyRight.setDown(false);mc.options.keyLeft.setDown(false);}
            if(aimFocus&&frames%7==0){if(attempts>=2&&ClientTargetLock.hasValidLock()&&ClientTargetLock.target()!=target)ClientTargetLock.clear();else if(attempts>=2&&!ClientTargetLock.hasValidLock())ClientTargetLock.toggle();click(GLFW.GLFW_KEY_COMMA);attempts++;}
            if(!aimFocus&&ClientTargetLock.hasValidLock()&&ClientTargetLock.target()!=target)ClientTargetLock.clear();
            if(STREET&&scene==1&&returning&&squadHits==0&&frames%15==0){if(!ClientTargetLock.hasValidLock())ClientTargetLock.toggle();click(GLFW.GLFW_KEY_COMMA);}
            // Keep the player's personal target distinct until the escorts have made contact.
            // Otherwise a strong player can erase their target first, which isn't a co-attack demonstration.
            if(!aimFocus&&!waitForRoll&&frames%9<=1)PacketDistributor.sendToServer(new WeaponInputPayload(frames%9==0&&(ownHits==0||squadHits>0||STREET&&scene==1&&target.getId()!=focusId)&&delta.horizontalDistance()<(scene==1?8:3.1),false));
        }else mc.options.keyUp.setDown(false);
        boolean contact=focusPeak>0&&ownHits>0&&squadHits>0&&(enemyHits>0||scene==1&&roundsSpent>0)&&(scene==1||chorusPeak>=2);
        if(FOOTWORK){contact&=sideReached&&rollDistance>=1.5;
            if(!flankShot&&sideReached){try(var im=Screenshot.takeScreenshot(mc.getMainRenderTarget())){im.writeToFile(dir.resolve("chorus-side.png"));}flankShot=true;}
            if(!rollShot&&rollDistance>.6){try(var im=Screenshot.takeScreenshot(mc.getMainRenderTarget())){im.writeToFile(dir.resolve("player-roll.png"));}rollShot=true;}}
        if(!shot&&(contact||age==50||age==51)){try(var im=Screenshot.takeScreenshot(mc.getMainRenderTarget())){im.writeToFile(dir.resolve("field-"+scene+"-contact.png"));}shot=contact;}
        if(contact&&!orderedRecall){orderedRecall=true;mc.options.keyUp.setDown(false);click(GLFW.GLFW_KEY_APOSTROPHE);}
        String status="scene="+scene+" ticks="+age+" keyPresses="+attempts+" focusPeak="+focusPeak+" chorusPeak="+chorusPeak+" playerHits="+ownHits+" squadHits="+squadHits+" enemyHits="+enemyHits+" roundsSpent="+roundsSpent+" friendlyHits="+friendHits+" followersBack="+returning;
        if(FOOTWORK)status+=String.format(Locale.ROOT," sideReached=%s sideTravel=%.2f rollSeen=%s rollDistance=%.2f",sideReached,sideTravel,rollSeen,rollDistance);
        if(FOOTWORK||ARMY_ONLY)status+=String.format(Locale.ROOT," normalHealth=%.1f",startHealth);
        if(age>500||mc.player.isDeadOrDying()||friendHits>0)throw new AssertionError(status);
        if(orderedRecall&&returning){results.add(status);Files.write(dir.resolve("field-results.txt"),results);mc.options.keyUp.setDown(false);ClientTargetLock.clear();setup=false;ready=false;
            if(scene==2||ARMY_ONLY){Files.writeString(dir.resolve("siege-pass.txt"),FOOTWORK?"PASS: occupied side lane, normal-health player dodge, weapon contacts and recall":ARMY_ONLY?"PASS: normal-health player and mixed squad versus three infantry":"PASS: two third-person fights, weapon input and current-group key orders");return true;}}
        return false;
    }
}
