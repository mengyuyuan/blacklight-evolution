package com.codex.blacklight.city;

import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid="blacklight",value=Dist.DEDICATED_SERVER)
public final class CivicRestart {
    private static int ticks;
    private static boolean finished;
    @SubscribeEvent public static void tick(ServerTickEvent.Post event)throws Exception{
        var mode=System.getProperty("blacklight.streetRestart");
        if(mode==null||finished)return;
        var server=event.getServer();var level=server.getLevel(CrisisDistrict.STORY);
        var origin=new BlockPos(670,64,820);var data=CrisisDistrict.get(level);var w=data.ward(origin);
        try{
            if(ticks++==0){
                server.tickRateManager().setTickRate(100);
                for(int x=39;x<=43;x++)for(int z=49;z<=53;z++)level.setChunkForced(x,z,true);
                if(mode.equals("first"))level.getServer().overworld().setDayTime(2000);
            }
            if(ticks>1800)throw new IllegalStateException("no original parcel at phase "+mode);
            if(!level.isPositionEntityTicking(origin))return;
            if(mode.equals("first")&&ticks%40==0)data.step(level,w);
            var street=w.street.save();var members=street.getList("residents",Tag.TAG_INT_ARRAY);
            if(members.size()<2||w.market==null||w.street.depot()==null)return;
            var id=NbtUtils.loadUUID(members.get(1));
            if(!(level.getEntity(id) instanceof CityResident courier)||!courier.getOffhandItem().is(Items.BREAD))return;
            var box=DistrictOperations.box(level,w.market);var bakery=DistrictOperations.box(level,w.street.depot());
            if(box==null||bakery==null)return;
            // Isolate persistence from a customer legitimately buying a meal during server startup.
            for(var member:members){
                var entity=level.getEntity(NbtUtils.loadUUID(member));
                if(!(entity instanceof CityResident person))return;
                person.setNoAi(mode.equals("first"));
            }
            var result=List.of(id.toString(),Integer.toString(courier.getOffhandItem().getCount()),Integer.toString(DistrictOperations.stock(box)),
                    Integer.toString(DistrictOperations.stock(bakery)),members.toString(),street.getCompound("staff").toString());
            if(mode.equals("reload")&&!Files.readAllLines(Path.of("first.complete")).equals(result))throw new IllegalStateException("parcel, staff or barrel changed "+result);
            finished=true;server.saveEverything(true,true,true);
            Files.write(Path.of(mode+".complete"),result);server.halt(false);
        }catch(Exception error){finished=true;Files.writeString(Path.of("restart-failed.txt"),error.toString());server.halt(false);}
    }
}
