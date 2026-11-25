package com.codex.blacklight.city;

import com.codex.blacklight.entity.MilitarySoldier;
import java.nio.file.*;
import net.minecraft.client.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;

final class CrisisReview {
    private static int frames;
    private static volatile int phase;
    private static volatile BlockPos look;
    static boolean tick(Minecraft mc,Path dir)throws Exception{
        if(++frames>3500)throw new AssertionError("district preview "+phase+" position="+mc.player.blockPosition()+" dim="+mc.player.level().dimension()+" aim="+look);
        var s=mc.getSingleplayerServer();var id=mc.player.getUUID();
        if(phase==0){phase=1;s.execute(()->{
            var p=s.getPlayerList().getPlayer(id);p.setGameMode(GameType.CREATIVE);
            s.getCommands().performPrefixedCommand(p.createCommandSourceStack(),"blacklightcity crisis story");
            s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),"tick rate 80");});return false;}
        if(frames%5==0)s.execute(()->{
            var p=s.getPlayerList().getPlayer(id);var l=p.serverLevel();
            if(!CrisisDistrict.lab(l.dimension()))return;
            var data=CrisisDistrict.get(l);var w=data.ward(phase<6?new BlockPos(670,64,820):new BlockPos(1280,64,960));
            if(phase==1&&l.dimension()==CrisisDistrict.STORY&&w.market!=null&&w.stage==0){
                var parcels=l.getEntitiesOfClass(CityResident.class,new AABB(w.center).inflate(35),
                        r->r.getOffhandItem().is(net.minecraft.world.item.Items.BREAD));
                if(!parcels.isEmpty()){look=parcels.getFirst().blockPosition();camera(p,look);phase=2;}
            }else if(phase==3&&w.stage>=1&&w.issued>=1){
                var police=l.getEntitiesOfClass(MilitarySoldier.class,new AABB(w.center).inflate(64),m->m.civicUniform()==1);
                if(!police.isEmpty()){look=police.getFirst().blockPosition();camera(p,look);phase=4;}
            }else if(phase==5){phase=6;s.getCommands().performPrefixedCommand(p.createCommandSourceStack(),"blacklightcity crisis sandbox outbreak");}
            else if(phase==6&&l.dimension()==CrisisDistrict.SANDBOX&&w.base!=null&&w.shelter!=null&&w.cordon!=null&&w.issued>=10){
                look=w.base;camera(p,look);phase=7;
            }
            else if(phase==8){phase=9;var city=s.getLevel(CityTravel.CITY);
                var room=HarborLayout.FORD.offset(43,-5,148);
                p.teleportTo(city,room.getX()+.5,room.getY(),room.getZ()+.5,0,0);
                look=room.south(8).east(2);}
        });
        var at=look;if(at!=null){
            mc.options.setCameraType(CameraType.FIRST_PERSON);mc.options.hideGui=true;
            var d=at.above().getCenter().subtract(mc.player.getEyePosition());mc.player.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));mc.player.setXRot((float)-Math.toDegrees(Math.atan2(d.y,d.horizontalDistance())));
        }
        if(frames%40!=0)return false;
        if(phase==2){ServiceReview.shot(mc,dir,"street-market");phase=3;}
        else if(phase==4){ServiceReview.shot(mc,dir,"local-police");phase=5;}
        else if(phase==7){ServiceReview.shot(mc,dir,"outbreak-base");phase=8;}
        else if(phase==9&&mc.player.level().dimension()==CityTravel.CITY&&mc.player.level().getBlockState(mc.player.blockPosition().below()).is(net.minecraft.world.level.block.Blocks.SMOOTH_STONE)){
            ServiceReview.shot(mc,dir,"ship-passage");phase=10;
            s.execute(()->{
                var p=s.getPlayerList().getPlayer(id);var room=HarborLayout.FORD.offset(48,-5,148);
                p.teleportTo(p.serverLevel(),room.getX()+.5,room.getY(),room.getZ()+.5,-60,10);
                look=HarborLayout.FORD.offset(53,-6,152);phase=11;
            });
        }else if(phase==11){
            ServiceReview.shot(mc,dir,"crew-cabin");Files.writeString(dir.resolve("siege-pass.txt"),"carrier sleeping cabin and passage, ordinary story entry, civilian delivery, first local police, separate outbreak sandbox");return true;}
        return false;
    }
    private static void camera(net.minecraft.server.level.ServerPlayer p,BlockPos at){var l=p.serverLevel();l.setDayTime(6000);p.teleportTo(l,at.getX()+8,at.getY()+5,at.getZ()+7,0,10);p.getAbilities().flying=true;p.onUpdateAbilities();}
}
