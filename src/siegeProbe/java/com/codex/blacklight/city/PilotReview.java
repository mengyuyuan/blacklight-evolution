package com.codex.blacklight.city;

import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.military.aircraft.WingAircraft;
import com.codex.blacklight.registry.ModEntities;
import net.minecraft.client.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import java.nio.file.*;

final class PilotReview {
    private static volatile int stage;
    private static int frames;
    private static WingAircraft craft;
    private static MilitarySoldier survivor;
    static boolean tick(Minecraft mc,Path dir)throws Exception{
        if(++frames>1600)throw new AssertionError("pilot review "+stage);
        var server=mc.getSingleplayerServer();var player=mc.player.getUUID();
        if(stage==0){
            stage=1;server.execute(()->{
                var l=server.overworld();var p=server.getPlayerList().getPlayer(player);var at=p.blockPosition().above(26);
                p.setGameMode(GameType.CREATIVE);p.teleportTo(l,at.getX()+14,at.getY()+11,at.getZ()+10,0,0);p.getAbilities().flying=true;p.onUpdateAbilities();
                l.setDayTime(6000);l.setBlockAndUpdate(at,Blocks.LODESTONE.defaultBlockState());l.setBlockAndUpdate(at.below(),Blocks.BLUE_CONCRETE.defaultBlockState());
                l.setBlockAndUpdate(at.east(),Blocks.BARREL.defaultBlockState());DistrictOperations.box(l,at.east()).setItem(0,new ItemStack(Items.FIREWORK_ROCKET));
                craft=ModEntities.PATROL_FIGHTER.get().create(l);craft.setPos(at.above().getBottomCenter());l.addFreshEntity(craft);
                survivor=ModEntities.MILITARY_SOLDIER.get().create(l);survivor.issueCrewKit("gallery");survivor.setPersistenceRequired();survivor.setPos(craft.position());l.addFreshEntity(survivor);survivor.startRiding(craft,true);stage=2;
            });return false;
        }
        if(stage==2){server.execute(()->{if(stage==2&&craft.berth()!=null&&craft.issue(server.overworld(),craft.berth().north(15)))stage=3;});return false;}
        if(stage==3){server.execute(()->{if(stage==3&&craft.status().equals("out")){craft.hurt(server.overworld().damageSources().generic(),200);stage=4;}});return false;}
        if(stage<4)return false;
        var person=mc.level.getEntity(survivor.getId());if(!(person instanceof MilitarySoldier pilot))return false;
        mc.options.setCameraType(CameraType.FIRST_PERSON);mc.options.hideGui=true;
        var delta=pilot.position().add(0,2.6,0).subtract(mc.player.getEyePosition());
        mc.player.setYRot((float)Math.toDegrees(Math.atan2(-delta.x,delta.z)));mc.player.setXRot((float)-Math.toDegrees(Math.atan2(delta.y,delta.horizontalDistance())));
        if(stage==4&&pilot.underCanopy()&&frames%16==0){ServiceReview.shot(mc,dir,"original-pilot-under-canopy");stage=5;}
        if(stage==5&&!pilot.underCanopy()&&pilot.onGround()){
            Files.writeString(dir.resolve("siege-pass.txt"),"Original pilot landed "+pilot.getUUID());return true;
        }
        return false;
    }
}
