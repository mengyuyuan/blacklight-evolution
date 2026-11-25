package com.codex.blacklight.city;

import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;

/** Observe a real generated escort in a disposable integrated-server world. */
final class HullReview {
    private static volatile int phase;
    private static int frames;
    private static final boolean CARRIER=Boolean.getBoolean("blacklight.carrierReview");
    private static final int SHIP=CARRIER?0:1;
    private static final String KIND=CARRIER?"carrier":"escort";
    private static final BlockPos BIN=CARRIER?HarborLayout.FORD.offset(43,1,188):new BlockPos(540,69,HarborLayout.NORTH+190);
    static boolean tick(Minecraft mc,Path dir)throws Exception{
        if(++frames>3600)throw new AssertionError("harbor wreck phase "+phase);
        var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
        if(phase==0){
            mc.options.renderDistance().set(12);mc.options.broadcastOptions();phase=1;server.execute(()->{
                var l=server.getLevel(CityTravel.CITY);var p=server.getPlayerList().getPlayer(id);p.setGameMode(GameType.CREATIVE);
                p.teleportTo(l,CARRIER?475:572,CARRIER?115:94,HarborLayout.NORTH+(CARRIER?152:173),52,25);p.getAbilities().flying=true;p.onUpdateAbilities();l.setDayTime(6000);
                for(int x=(CARRIER?23:32);x<=(CARRIER?29:34);x++)for(int z=(HarborLayout.NORTH+(CARRIER?0:104))>>4;z<=(HarborLayout.NORTH+(CARRIER?337:260))>>4;z++)l.setChunkForced(x,z,true);
            });return false;
        }
        mc.options.setCameraType(CameraType.FIRST_PERSON);mc.options.hideGui=true;
        var to=BIN.getCenter().subtract(mc.player.getEyePosition());
        mc.player.setYRot((float)Math.toDegrees(Math.atan2(-to.x,to.z)));mc.player.setXRot((float)-Math.toDegrees(Math.atan2(to.y,to.horizontalDistance())));
        if(frames%20!=0||mc.player.level().dimension()!=CityTravel.CITY)return false;
        if(phase==1)server.execute(()->{
            var l=server.getLevel(CityTravel.CITY);if(phase!=1||frames<150||!l.isPositionEntityTicking(BIN)||l.isEmptyBlock(BIN.below()))return;
            var d=HarborCondition.get(l);for(int strip=0;strip<16;strip++)d.observe(l,SHIP,strip);
            if(d.report(SHIP)!=85)return;
            l.setBlockAndUpdate(BIN,Blocks.BARREL.defaultBlockState());DistrictOperations.box(l,BIN).setItem(0,new ItemStack(Items.BREAD,3));phase=2;
        });
        if(phase==2){
            ServiceReview.shot(mc,dir,KIND+"-before");phase=3;
            server.execute(()->{
                var l=server.getLevel(CityTravel.CITY);
                // Cut away the port half of three sections. Survivors, stores, and the fourth section stay in the world.
                var from=CARRIER?HarborLayout.FORD.offset(0,-4,0):new BlockPos(530,64,HarborLayout.NORTH+105);
                var toPos=CARRIER?HarborLayout.FORD.offset(44,0,252):new BlockPos(539,69,HarborLayout.NORTH+220);
                for(var p:BlockPos.betweenClosed(from,toPos)){
                    var model=HarborLayout.block(p.getX(),p.getY(),p.getZ());
                    if(model!=null&&model!=Blocks.WATER&&l.getBlockState(p).is(model)&&l.getBlockEntity(p)==null)l.setBlock(p,Blocks.AIR.defaultBlockState(),2);
                }
                for(int strip=0;strip<16;strip++)HarborCondition.get(l).observe(l,SHIP,strip);
                phase=4;
            });return false;
        }
        if(phase==4){
            ServiceReview.shot(mc,dir,KIND+"-breached");phase=5;
            server.execute(()->{
                var l=server.getLevel(CityTravel.CITY);var d=HarborCondition.get(l);
                if((d.report(SHIP)&256)==0){phase=-1;return;}
                // Accelerate the same bounded settling work normally performed by level ticks.
                for(int i=0;i<(CARRIER?2700:350);i++)d.settle(l,SHIP);
                var copy=HarborCondition.load(d.save(new net.minecraft.nbt.CompoundTag(),l.registryAccess()),l.registryAccess());
                var aft=CARRIER?HarborLayout.FORD.offset(42,0,312):new BlockPos(541,68,HarborLayout.NORTH+249);
                var deck=HarborLayout.block(aft.getX(),aft.getY(),aft.getZ());
                phase=(copy.report(SHIP)&256)!=0&&l.isEmptyBlock(aft)&&l.getBlockState(aft.below(CARRIER?5:9)).is(deck)
                    &&DistrictOperations.box(l,BIN).getItem(0).getCount()==3?6:-1;
            });return false;
        }
        if(phase<0)throw new AssertionError("hull flags, retained barrel or settled stern");
        if(phase==6&&frames%100==0){ServiceReview.shot(mc,dir,KIND+"-wreck");Files.writeString(dir.resolve("siege-pass.txt"),KIND+" intact, three sections breached, grounded wreck, NBT reload, original barrel holds 3 bread");return true;}
        return false;
    }
}
