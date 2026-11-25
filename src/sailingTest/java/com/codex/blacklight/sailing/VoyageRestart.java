package com.codex.blacklight.sailing;

import java.nio.file.*;
import java.util.*;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.military.aircraft.WingAircraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid="blacklight_sailing",value=Dist.DEDICATED_SERVER)
public final class VoyageRestart {
    static final BlockPos START=new BlockPos(520,80,520),END=START.east(42).south(14);static int stage,age;static boolean finished;static WingAircraft v;static UUID pilot;
    @SubscribeEvent public static void tick(ServerTickEvent.Post e){var phase=System.getProperty("blacklight.voyage");if(phase==null||finished)return;var s=e.getServer();var l=s.overworld();var dir=Path.of(System.getProperty("blacklight.voyageDir"));try{if(++age>2200)throw new IllegalStateException("timeout stage="+stage+" craft="+(v==null?null:v.status()+v.position().toString()));var g=SeaGroup.get(l);
        if(stage==0){for(int x=29;x<=37;x++)for(int z=29;z<=36;z++)l.setChunkForced(x,z,true);stage++;return;}
        if(!l.isPositionEntityTicking(START)||!l.isPositionEntityTicking(END))return;
        if(phase.equals("first")){
            if(stage==1){SeaTrial.platform(l,START);SeaTrial.platform(l,START.west(22));v=ModEntities.PATROL_FIGHTER.get().create(l);v.setPos(START.above().getBottomCenter());l.addFreshEntity(v);var p=ModEntities.MILITARY_SOLDIER.get().create(l);p.setPos(v.position());p.setPersistenceRequired();l.addFreshEntity(p);p.startRiding(v,true);pilot=p.getUUID();stage++;return;}
            if(stage==2&&v.fleet()){if(!g.assemble(l,UUID.randomUUID(),START,v,true)||!g.assemble(l,UUID.randomUUID(),START.west(22),null,false)||!g.course(l,END))throw new IllegalStateException("group setup");stage++;return;}
            if(Boolean.getBoolean("blacklight.wreckRestart")){
                if(stage==3){
                    var slot=g.carrier.slot();for(var block:BlockPos.betweenClosed(slot.offset(-4,0,-6),slot.offset(-1,0,6)))l.removeBlock(block,false);
                    stage++;
                }
                var hull=g.surveys.get(g.carrier.id());
                if(stage==4&&hull.depth()>=2){
                    Files.write(dir.resolve("voyage-ids.txt"),List.of(v.getUUID().toString(),pilot.toString(),g.carrier.id().toString(),g.escort.id().toString()));
                    Files.writeString(dir.resolve("depth.txt"),Double.toString(hull.depth()));
                    finished=true;s.saveEverything(true,true,true);Files.writeString(dir.resolve("first.complete"),"saved foundering at "+hull.depth());s.halt(false);
                }
                return;
            }
            if(stage==3&&v.issue(l,START.north(18)))stage++;
            if(stage==4&&v.status().equals("out")&&g.destination!=null){Files.write(dir.resolve("voyage-ids.txt"),List.of(v.getUUID().toString(),pilot.toString(),g.carrier.id().toString(),g.escort.id().toString()));finished=true;s.saveEverything(true,true,true);Files.writeString(dir.resolve("first.complete"),"saved in flight "+v.position()+" course="+g.destination);s.halt(false);}
        }else{var ids=Files.readAllLines(dir.resolve("voyage-ids.txt")).stream().map(UUID::fromString).toList();
            if(Boolean.getBoolean("blacklight.wreckRestart")){
                if(!(l.getEntity(ids.getFirst()) instanceof WingAircraft plane))return;
                var hull=g.surveys.get(ids.get(2));if(hull==null||!g.carrier.id().equals(ids.get(2))||!g.escort.id().equals(ids.get(3))||hull.depth()<Double.parseDouble(Files.readString(dir.resolve("depth.txt"))))throw new IllegalStateException("wreck survey or ship identity lost");
                if(hull.state()!=3)return;
                var frame=SeaGroup.locate(l,ids.get(2),g.carrier.slot(),plane.getUUID());
                if(frame==null||frame.operational()||!ids.get(1).equals(plane.crewId())||((Container)l.getBlockEntity(frame.store())).getItem(0).getCount()!=4||plane.issue(l,END))throw new IllegalStateException("wreck cargo, crew or launch restriction");
                finished=true;s.saveEverything(true,true,true);Files.writeString(dir.resolve("reload.complete"),"same wreck="+ids.get(2)+" plane="+ids.get(0)+" crew="+ids.get(1)+" depth="+hull.depth()+" stock=4");s.halt(false);return;
            }
            if(stage==1){if(!(l.getEntity(ids.get(0)) instanceof WingAircraft plane))return;v=plane;pilot=ids.get(1);if(!g.carrier.id().equals(ids.get(2))||!g.escort.id().equals(ids.get(3))||!END.equals(g.destination)||!v.status().equals("out"))throw new IllegalStateException("not original in-flight route "+g.destination+" "+v.status());stage++;}
            var d=SeaGroup.locate(l,g.carrier.id(),g.carrier.slot(),ids.getFirst());if(d==null)return;
            if(stage==2&&g.destination==null&&v.status().equals("berth")&&v.position().distanceToSqr(d.touchdown())<1){if(!pilot.equals(v.crewId())||((Container)l.getBlockEntity(d.store())).getItem(0).getCount()!=3||l.getBlockEntity(START.east())!=null)throw new IllegalStateException("identity or store mismatch");
                finished=true;s.saveEverything(true,true,true);Files.writeString(dir.resolve("reload.complete"),"original ship pair="+ids.subList(2,4)+" originalPlane="+ids.get(0)+" pilot="+pilot+" arrived="+v.position()+" deck="+d.touchdown()+" store=3");s.halt(false);}}
    }catch(Throwable ex){finished=true;try{Files.writeString(dir.resolve("failed.txt"),ex.toString());}catch(Exception ignored){}ex.printStackTrace();s.halt(false);}}
}
