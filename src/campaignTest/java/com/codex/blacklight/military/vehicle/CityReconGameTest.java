package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.city.*;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.infection.OutbreakData;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.network.CityFrontView.Event;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class CityReconGameTest {
    @GameTest(template="blackwatch_arena",batch="actual_city_scout",timeoutTicks=1600)
    public static void alliedScoutVehiclesCrossIntoUnsurveyedSectorAndReportOnArrival(GameTestHelper h){
        var l=h.getLevel().getServer().getLevel(CityTravel.CITY);var at=new BlockPos(2294,185,2352);
        var forced=new ArrayList<ChunkPos>();var vehicles=new ArrayList<MilitaryVehicle>();
        for(int x=(at.getX()-12)>>4;x<=(at.getX()+48)>>4;x++)for(int z=(at.getZ()-10)>>4;z<=(at.getZ()+20)>>4;z++){
            var cp=new ChunkPos(x,z);if(!l.getForcedChunks().contains(cp.toLong())){l.setChunkForced(x,z,true);forced.add(cp);}l.getChunk(x,z);
        }
        var spawn=l.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);boolean previous=spawn.get();spawn.set(true,l.getServer());
        var outbreak=OutbreakData.get(l.getServer()).save(new CompoundTag(),l.registryAccess());OutbreakData.get(l.getServer()).start(l.getGameTime());
        var eco=CityEcologyData.get(l);var old=eco.save(new CompoundTag(),l.registryAccess());
        eco.observe(CityEcology.key(l,at),l.getGameTime(),24000,2,24000,new DistrictThreat.Signal(20,3,2,4,0,0));
        for(var p:BlockPos.betweenClosed(at.offset(-7,-1,-5),at.offset(45,-1,15)))l.setBlock(p,Blocks.STONE.defaultBlockState(),2);
        var data=MilitaryCampaignData.get(l);var since=l.getGameTime();
        java.util.function.Supplier<List<CompoundTag>> reports=()->{
            var rows=new ArrayList<CompoundTag>();for(var v:data.save(new CompoundTag(),l.registryAccess()).getList("cityReports",10)){
                var r=(CompoundTag)v;if(r.getLong("time")>=since&&BlockPos.of(r.getLong("at")).distSqr(at)<50*50)rows.add(r);}
            return rows;
        };
        h.startSequence().thenWaitUntil(()->h.assertTrue(l.isPositionEntityTicking(at)&&l.isPositionEntityTicking(at.east(38)),"city street ticking"))
            .thenExecute(()->{
                vehicles.add(RedZoneVehicleSpawns.spawn(l,"truck",MilitaryFaction.MILITARY,at,90).orElseThrow());
                vehicles.add(RedZoneVehicleSpawns.spawn(l,"truck",MilitaryFaction.MILITARY,at.south(10),90).orElseThrow());
                var fleet=VehicleFleetSavedData.get(l).vehicleFleet(vehicles.getFirst().getUUID()).orElseThrow();
                h.assertTrue(CityReconPatrol.step(l,fleet,vehicles.getFirst()),"automatic dispatcher accepted the road");
                h.assertTrue(reports.get().stream().anyMatch(r->r.getInt("event")==Event.RECON_SENT.ordinal()&&r.getInt("amount")==2),"two original cars assigned");
                h.assertTrue(reports.get().stream().noneMatch(r->r.getInt("event")==Event.RECON_REPORT.ordinal()),"departure is not a sighting");
            }).thenWaitUntil(()->{
                var report=reports.get().stream().filter(r->r.getInt("event")==Event.RECON_REPORT.ordinal()).findFirst();
                h.assertTrue(report.isPresent(),"waiting for physical arrival; lead="+vehicles.getFirst().blockPosition());
                var pos=BlockPos.of(report.get().getLong("to"));
                h.assertTrue(pos.getX()>=2304&&vehicles.getFirst().getPassengers().size()>0&&pos.distSqr(at)>=12*12,"actual crew crossed district boundary");
                var n=data.save(new CompoundTag(),l.registryAccess());
                h.assertTrue(n.getList("urbanSurvey",10).stream().map(v->(CompoundTag)v).anyMatch(c->c.getIntArray("v")[0]==9&&c.getLong("recon")==report.get().getLong("time")),"destination census carries arrival time");
                System.out.println("CITY15 scout="+vehicles.getFirst().getUUID()+" departure="+at+" arrival="+pos+" assigned=2 arrived="+report.get().getInt("amount"));
            }).thenExecute(()->{
                for(var v:vehicles){var id=VehicleFleetSavedData.get(l).vehicleFleet(v.getUUID()).orElseThrow().id();VehicleFleetSystem.remove(l,id);
                    for(var crew:List.copyOf(v.getPassengers()))crew.discard();v.discard();}
                for(var cp:forced)l.setChunkForced(cp.x,cp.z,false);
                spawn.set(previous,l.getServer());l.getServer().overworld().getDataStorage().set("blacklight_outbreak",OutbreakData.load(outbreak,l.registryAccess()));
                l.getDataStorage().set("blacklight_city_ecology",CityEcologyData.load(old,l.registryAccess()));
            }).thenSucceed();
    }
}
