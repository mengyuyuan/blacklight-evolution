package com.codex.blacklight.city;

import com.codex.blacklight.firearms.*;
import com.codex.blacklight.client.renderer.GunplayVisuals;
import net.minecraft.client.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.ItemStack;
import java.nio.file.*;

final class OrdnanceReview {
    private static volatile int phase;
    private static int ticks,shot;
    private static long before;
    static boolean tick(Minecraft mc,Path dir)throws Exception{
        var s=mc.getSingleplayerServer();var id=mc.player.getUUID();if(++ticks>1200)throw new AssertionError("impact scene "+phase);
        if(phase==0){
            phase=1;s.execute(()->{
                var p=s.getPlayerList().getPlayer(id);var l=p.serverLevel();var at=p.blockPosition().above(4);
                for(var floor:BlockPos.betweenClosed(at.offset(-11,-1,-4),at.offset(11,-1,24)))l.setBlockAndUpdate(floor,Blocks.SMOOTH_STONE.defaultBlockState());
                for(var wall:BlockPos.betweenClosed(at.offset(-9,0,16),at.offset(9,7,16)))l.setBlockAndUpdate(wall,Blocks.STONE_BRICKS.defaultBlockState());
                p.setGameMode(GameType.CREATIVE);p.teleportTo(l,at.getX()+.5,at.getY(),at.getZ()+.5,0,0);l.setDayTime(5000);
                var w=FirearmsRegistry.weapon(WeaponCatalog.THERMOBARIC.id());p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(w));p.getInventory().add(new ItemStack(FirearmsRegistry.ammo(WeaponCatalog.THERMOBARIC.ammoId()),1));
                if(!w.reload(p,InteractionHand.MAIN_HAND))throw new AssertionError("one finite round refused");phase=2;
            });return false;
        }
        mc.options.setCameraType(CameraType.FIRST_PERSON);mc.options.hideGui=false;
        if(phase==2&&ticks>155){
            ServiceReview.shot(mc,dir,"thermal-before");before=GunplayVisuals.received();phase=3;
            s.execute(()->{
                var p=s.getPlayerList().getPlayer(id);var w=FirearmsRegistry.weapon(WeaponCatalog.THERMOBARIC.id());
                var hand=p.getMainHandItem();if(FirearmItem.state(hand,0).magazine()!=1||!w.use(p.level(),p,InteractionHand.MAIN_HAND).getResult().consumesAction()||FirearmItem.state(hand,0).magazine()!=0)throw new AssertionError("held launcher debit");
            });
        }
        if(phase==3&&GunplayVisuals.received()>=before+2){phase=4;shot=ticks;}
        if(phase==4&&ticks-shot==4)ServiceReview.shot(mc,dir,"thermal-impact");
        if(phase==4&&ticks-shot>=35){ServiceReview.shot(mc,dir,"thermal-cleared");Files.writeString(dir.resolve("siege-pass.txt"),"one actual thermal round loaded, fired, impact receipt, afterglow expired");return true;}
        return false;
    }
}
