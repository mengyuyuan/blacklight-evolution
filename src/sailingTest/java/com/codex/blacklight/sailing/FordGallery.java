package com.codex.blacklight.sailing;

import com.codex.blacklight.city.*;
import com.codex.blacklight.military.aircraft.WingAircraft;
import java.nio.file.*;
import java.util.UUID;
import net.minecraft.client.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

final class FordGallery {
    static final BlockPos pad=FordDeparture.primary(),guard=pad.east(75);
    static int stage,age; static volatile int shown; static volatile boolean launched;
    static WingAircraft plane;static UUID pilot;
    static void server(MinecraftServer s){
        var l=s.getLevel(CityTravel.CITY);var p=s.getPlayerList().getPlayers().getFirst();
        if(stage==0){
            p.setGameMode(GameType.CREATIVE);p.teleportTo(l,474,119,1518,55,24);p.getAbilities().flying=true;p.onUpdateAbilities();l.setDayTime(6000);
            for(int x=22;x<=32;x++)for(int z=84;z<=109;z++)l.setChunkForced(x,z,true);
            stage++;return;
        }
        if(++age>2000)throw new AssertionError("Ford gallery stage "+stage);
        if(stage==1){
            if(!l.isPositionEntityTicking(new BlockPos(450,83,1712))||!l.isPositionEntityTicking(new BlockPos(416,83,1376)))return;
            var station=DeckMusterFixture.harbor(l);if(station==null)return;
            plane=l.getEntitiesOfClass(WingAircraft.class,new AABB(pad).inflate(4),v->v.fleet()&&v.crewId()!=null).stream().findFirst().orElse(null);if(plane==null)return;
            pilot=plane.crewId();FleetGallery.x=pad.getX();FleetGallery.y=pad.getY()+2;FleetGallery.z=pad.getZ()+35;FleetGallery.live=true;
            if(shown==0)return;
            var g=SeaGroup.get(l);long start=System.nanoTime();
            if(!g.launchFord(l,station,plane))throw new AssertionError("full-size selection refused; selected="+FordDeparture.blocks(l).size());
            SeaTrial.platform(l,guard);if(!g.assemble(l,UUID.randomUUID(),guard,null,false))throw new AssertionError("escort");
            var body=SeaGroup.body(l,g.carrier.id());var origin=body.logicalPose().position();
            if(!g.course(l,BlockPos.containing(origin.x(),origin.y(),origin.z()+18)))throw new AssertionError("course");
            System.out.println("FORD28 assemblyMs="+(System.nanoTime()-start)/1000000+" hull="+g.carrier.id()+" slot="+g.carrier.slot()+" extent="+body.getPlot().getBoundingBox());stage++;
        }
        if(stage==2){
            var g=SeaGroup.get(l);var deck=SeaGroup.locate(l,g.carrier.id(),g.carrier.slot(),plane.getUUID());if(deck==null)return;
            FleetGallery.x=deck.touchdown().x;FleetGallery.y=deck.touchdown().y+2;FleetGallery.z=deck.touchdown().z+35;
            if(g.destination==null&&deck.touchdown().distanceToSqr(pad.above().getBottomCenter())>64){
                if(!pilot.equals(plane.crewId())||!plane.hull().equals(g.carrier.id())||l.getBlockEntity(pad.east())!=null||!(l.getBlockEntity(deck.store()) instanceof net.minecraft.world.Container bin)||bin.getItem(0).getCount()+ (plane.store()?1:0)!=4)throw new AssertionError("ship, pilot or inventory mismatch");
                System.out.println("FORD28 sailed deck="+deck.touchdown()+" plane="+plane.getUUID()+" pilot="+pilot);launched=true;stage++;
            }
        }
    }
    static void client(Minecraft mc)throws Exception{
        if(shown==0&&mc.player.tickCount>160){photo(mc,"ford-moored");shown++;}
        if(launched&&shown++>45){photo(mc,"ford-underway");Files.writeString(mc.gameDirectory.toPath().resolve("gallery.pass"),"337-block original Ford with aboard stores, plane and pilot "+pilot);FleetGallery.done=true;mc.stop();}
    }
    private static void photo(Minecraft mc,String name)throws Exception{try(var im=Screenshot.takeScreenshot(mc.getMainRenderTarget())){im.writeToFile(mc.gameDirectory.toPath().resolve(name+".png"));}}
}
