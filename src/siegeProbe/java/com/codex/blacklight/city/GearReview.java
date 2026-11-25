package com.codex.blacklight.city;

import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.military.aircraft.WingAircraft;
import net.minecraft.client.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import java.nio.file.*;

final class GearReview {
    private static volatile int phase;
    private static volatile boolean outbound,back;
    private static int ticks;
    private static WingAircraft craft;
    static boolean tick(Minecraft mc,Path dir)throws Exception{
        if(++ticks>1800)throw new AssertionError("gear status="+phase+" craft="+(craft==null?"none":craft.status()));
        var s=mc.getSingleplayerServer();var id=mc.player.getUUID();
        if(phase==0){phase=1;s.execute(()->{
            var p=s.getPlayerList().getPlayer(id);var l=p.serverLevel();var at=p.blockPosition().above(4);p.setGameMode(GameType.CREATIVE);
            p.teleportTo(l,at.getX()+20,at.getY()+6,at.getZ()+8,0,0);p.getAbilities().flying=true;p.onUpdateAbilities();l.setDayTime(5500);
            for(var b:BlockPos.betweenClosed(at.offset(-9,-1,-12),at.offset(9,-1,12)))l.setBlockAndUpdate(b,Blocks.GRAY_CONCRETE.defaultBlockState());
            l.setBlockAndUpdate(at,Blocks.LODESTONE.defaultBlockState());l.setBlockAndUpdate(at.below(),Blocks.BLUE_CONCRETE.defaultBlockState());l.setBlockAndUpdate(at.east(),Blocks.BARREL.defaultBlockState());
            DistrictOperations.box(l,at.east()).setItem(0,new ItemStack(Items.FIREWORK_ROCKET,2));
            craft=ModEntities.PATROL_FIGHTER.get().create(l);craft.setPos(at.above().getBottomCenter());l.addFreshEntity(craft);
            var pilot=ModEntities.MILITARY_SOLDIER.get().create(l);pilot.setPos(craft.position());l.addFreshEntity(pilot);pilot.startRiding(craft,true);phase=2;
        });return false;}
        if(phase<2||!(mc.level.getEntity(craft.getId()) instanceof WingAircraft v))return false;
        mc.options.setCameraType(CameraType.FIRST_PERSON);mc.options.hideGui=true;
        var d=v.position().add(0,1.7,0).subtract(mc.player.getEyePosition());
        mc.player.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));mc.player.setXRot((float)-Math.toDegrees(Math.atan2(d.y,d.horizontalDistance())));
        if(phase==2&&ticks>120){ServiceReview.shot(mc,dir,"gear-on-deck");phase=3;}
        if(phase==3)s.execute(()->{if(phase==3&&craft.issue(s.overworld(),craft.berth().south(22)))phase=4;});
        if(phase==4&&v.gear(1)==0&&!outbound){ServiceReview.shot(mc,dir,"gear-cruise");outbound=true;}
        if(phase==4&&outbound&&v.gear(1)==1&&!back&&v.getY()>craft.berth().getY()+3){ServiceReview.shot(mc,dir,"gear-on-approach");back=true;}
        if(back&&craft.status().equals("berth")){Files.writeString(dir.resolve("siege-pass.txt"),"networked gear down/up/down; original plane returned");return true;}return false;
    }
}
