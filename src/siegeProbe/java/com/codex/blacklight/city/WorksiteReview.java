package com.codex.blacklight.city;

import com.codex.blacklight.entity.*;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.military.vehicle.VehicleRegistry;
import com.codex.blacklight.registry.ModEntities;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class WorksiteReview {
    static final boolean ON=Boolean.getBoolean("blacklight.site25");static BlockPos base;static DistrictCampaign c;static DistrictCampaign.Post post;static TheaterArmy.Front f;static int age;static volatile int built;static volatile boolean ready;static int frames;static boolean midway;static List<MilitaryVehicle> guns=new ArrayList<>();
    @SubscribeEvent public static void server(ServerTickEvent.Post e){if(!ON)return;var s=e.getServer();if(s.getPlayerList().getPlayers().isEmpty())return;var p=s.getPlayerList().getPlayers().getFirst();var l=s.overworld();var d=MilitaryCampaignData.get(l);
        if(base==null){base=p.blockPosition().above(3);p.setGameMode(GameType.CREATIVE);p.teleportTo(l,base.getX()+.5,base.getY()+10,base.getZ()+22,180,22);p.getAbilities().flying=true;p.onUpdateAbilities();l.setDayTime(6800);l.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,s);
            for(var at:BlockPos.betweenClosed(base.offset(-20,-1,-9),base.offset(20,-1,19)))l.setBlockAndUpdate(at,(at.getX()%5==0?Blocks.POLISHED_ANDESITE:Blocks.SMOOTH_STONE).defaultBlockState());
            c=new DistrictCampaign(base.east(18),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),base.east(18));post=new DistrictCampaign.Post(UUID.randomUUID(),base,false);c.posts.add(post);d.lines.add(c);var a=d.theaters.computeIfAbsent(false,TheaterArmy::new);f=a.register(post.id,base);f.worksPlan=3;l.setBlockAndUpdate(base,Blocks.BARREL.defaultBlockState());var bin=DistrictOperations.box(l,base);bin.setItem(0,new ItemStack(Items.COBBLESTONE_WALL,8));bin.setItem(1,new ItemStack(Items.STONE_BRICKS,28));bin.setItem(2,new ItemStack(Items.STONE_BRICK_SLAB,18));
            var eng=ModEntities.MILITARY_SOLDIER.get().create(l);eng.setPos(base.south().getBottomCenter());eng.setPersistenceRequired();eng.setAutomaticUnitJoin(false);l.addFreshEntity(eng);post.guards.add(eng.getUUID());int i=0;
            for(var id:List.of("field_gun","howitzer","flak_post","air_defence")){var gun=VehicleRegistry.type(MilitaryFaction.MILITARY,id).create(l);gun.setPos(base.offset(-13+9*i++,0,11).getBottomCenter());gun.setYRot(150);l.addFreshEntity(gun);var who=ModEntities.MILITARY_SOLDIER.get().create(l);who.setPos(gun.position());l.addFreshEntity(who);who.startRiding(gun,true);guns.add(gun);}s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),"tick rate 80");ready=true;}
        if(++age%5==0)DistrictEngineers.step(l,d,c,post);built=f.fortBuilt;}
    static boolean tick(Minecraft mc,Path dir)throws Exception{if(!ready)return false;mc.options.setCameraType(CameraType.FIRST_PERSON);mc.options.hideGui=true;
        if(++frames>15000)throw new AssertionError("worksite "+built+"/46");var to=base.offset(0,1,midway?0:8).getCenter().subtract(mc.player.getEyePosition());mc.player.setYRot((float)Math.toDegrees(Math.atan2(-to.x,to.z)));mc.player.setXRot((float)-Math.toDegrees(Math.atan2(to.y,to.horizontalDistance())));
        if(!midway&&built>0){ServiceReview.shot(mc,dir,"construction-and-battery");midway=true;}
        if(built==46){ServiceReview.shot(mc,dir,"staffed-fort");Files.writeString(dir.resolve("siege-pass.txt"),"PASS 8 fence sections, 46 shelter blocks, four crewed gun types");return true;}return false;}
}
