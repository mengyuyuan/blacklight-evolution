package com.codex.blacklight.sailing;

import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.military.aircraft.WingAircraft;
import java.nio.file.*;
import java.util.UUID;
import net.minecraft.client.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid="blacklight_sailing",value=Dist.CLIENT)
public final class FleetGallery {
    static final boolean ON=Boolean.getBoolean("blacklight.fleetGallery");static boolean creating,shot1,shot2,done;static int stage,age;static volatile String fail;static volatile boolean live,air,landed;static volatile double x,y,z;
    static final BlockPos mark=new BlockPos(520,65,520);static WingAircraft plane;static UUID pilot;
    @SubscribeEvent public static void server(ServerTickEvent.Post e){if(!ON||done)return;var s=e.getServer();if(s.getPlayerList().getPlayers().isEmpty())return;var p=s.getPlayerList().getPlayers().getFirst();var l=s.overworld();try{
        if(Boolean.getBoolean("blacklight.fordGallery")){FordGallery.server(s);return;}
        if(stage==0){p.setGameMode(GameType.CREATIVE);p.teleportTo(l,mark.getX()+27,mark.getY()+16,mark.getZ()-25,25,20);p.getAbilities().flying=true;p.onUpdateAbilities();l.setDayTime(5700);stage++;}
        if(!l.isPositionEntityTicking(mark)||!l.isPositionEntityTicking(mark.west(22)))return;
        var g=SeaGroup.get(l);if(stage==1){for(var at:BlockPos.betweenClosed(mark.offset(-40,-3,-25),mark.offset(43,-2,37)))l.setBlock(at,Blocks.WATER.defaultBlockState(),2);
            SeaTrial.platform(l,mark);SeaTrial.platform(l,mark.west(22));plane=ModEntities.PATROL_FIGHTER.get().create(l);plane.setPos(mark.above().getBottomCenter());l.addFreshEntity(plane);var crew=ModEntities.MILITARY_SOLDIER.get().create(l);crew.setPos(plane.position());crew.setPersistenceRequired();l.addFreshEntity(crew);crew.startRiding(plane,true);pilot=crew.getUUID();stage++;}
        else if(stage==2&&plane.fleet()){if(!g.assemble(l,UUID.randomUUID(),mark,plane,true)||!g.assemble(l,UUID.randomUUID(),mark.west(22),null,false)||!g.course(l,mark.east(22).south(10)))throw new IllegalStateException("commission");stage++;}
        if(stage>=3){var deck=SeaGroup.locate(l,g.carrier.id(),g.carrier.slot(),plane.getUUID());if(deck==null)return;live=true;x=deck.touchdown().x-5;y=deck.touchdown().y+1;z=deck.touchdown().z;
            if(stage==3&&++age>90&&plane.issue(l,mark.north(12)))stage++;if(stage==4&&plane.status().equals("out")){air=true;stage++;}if(stage==5&&plane.status().equals("berth")&&plane.crewId().equals(pilot)&&plane.position().distanceToSqr(deck.touchdown())<1)landed=true;}
    }catch(Throwable ex){fail=ex.toString();ex.printStackTrace();}}
    @SubscribeEvent public static void client(ClientTickEvent.Post e){if(!ON||done)return;var mc=Minecraft.getInstance();try{if(mc.screen instanceof AccessibilityOnboardingScreen){mc.screen.onClose();return;}
        if(!creating&&mc.screen instanceof TitleScreen){creating=true;mc.options.pauseOnLostFocus=false;mc.createWorldOpenFlows().createFreshLevel("Fleet24",new LevelSettings("Fleet24",GameType.CREATIVE,false,Difficulty.NORMAL,true,new GameRules(),WorldDataConfiguration.DEFAULT),new WorldOptions(23L,false,false),r->r.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),mc.screen);return;}
        if(fail!=null)throw new IllegalStateException(fail);if(mc.player==null||!live)return;mc.options.setCameraType(CameraType.FIRST_PERSON);mc.options.hideGui=true;var d=new net.minecraft.world.phys.Vec3(x,y,z).subtract(mc.player.getEyePosition());mc.player.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));mc.player.setXRot((float)-Math.toDegrees(Math.atan2(d.y,d.horizontalDistance())));
        if(Boolean.getBoolean("blacklight.fordGallery")){FordGallery.client(mc);return;}
        if(mc.player.tickCount>1800)throw new IllegalStateException("gallery timeout stage="+stage+" leg="+(plane==null?null:plane.status()));
        if(!shot1&&air||!shot2&&landed){String key=!shot1?"flight":"recovered";try(var im=Screenshot.takeScreenshot(mc.getMainRenderTarget())){im.writeToFile(mc.gameDirectory.toPath().resolve("fleet-"+key+".png"));}if(!shot1)shot1=true;else{shot2=true;done=true;Files.writeString(mc.gameDirectory.toPath().resolve("gallery.pass"),"plane="+plane.getUUID()+" pilot="+pilot);mc.stop();}}
    }catch(Throwable ex){ex.printStackTrace();done=true;mc.stop();}}
}
