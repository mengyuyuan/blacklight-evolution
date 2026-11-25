package com.codex.blacklight.city;

import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import com.codex.blacklight.registry.ModEntities;

@EventBusSubscriber(modid="blacklight",value=Dist.DEDICATED_SERVER)
public final class SandboxRestart {
    private static final BlockPos MARKET=new BlockPos(677,225,847),OTHER=MARKET.east(192);
    private static final UUID OWNER=UUID.fromString("e81d4351-24dd-43eb-bcaf-cd14e1c9c933");
    private static int ticks;private static boolean done;
    @SubscribeEvent public static void tick(ServerTickEvent.Post e)throws Exception{
        var phase=System.getProperty("blacklight.sandboxRestart");if(phase==null||done)return;
        var server=e.getServer();var l=server.getLevel(CrisisDistrict.SANDBOX);var city=CrisisDistrict.get(l);
        var data=MilitaryCampaignData.get(l);
        try{
            if(++ticks==1){for(var p:List.of(MARKET,OTHER))for(int x=(p.getX()-16)>>4;x<=(p.getX()+16)>>4;x++)
                for(int z=(p.getZ()-16)>>4;z<=(p.getZ()+16)>>4;z++)l.setChunkForced(x,z,true);}
            if(ticks>1400)throw new IllegalStateException("sandbox restart deadline");
            if(!l.isPositionEntityTicking(MARKET)||!l.isPositionEntityTicking(OTHER)||SwarmFieldBattle.ground(l,MARKET).isEmpty()&&ticks<60)return;
            var a=city.ward(MARKET);var b=city.ward(OTHER);
            if(phase.equals("first")){
                l.getServer().overworld().setDayTime(1000);
                if(a.market==null){
                    for(var w:List.of(a,b)){for(var floor:BlockPos.betweenClosed(w.center.offset(-15,-1,-15),w.center.offset(15,-1,15)))l.setBlockAndUpdate(floor,Blocks.STONE.defaultBlockState());
                        w.market=w.center;l.setBlockAndUpdate(w.center,Blocks.BARREL.defaultBlockState());
                        var resident=ModEntities.CITY_RESIDENT.get().create(l);resident.setNoAi(true);resident.setPersistenceRequired();
                        resident.setPos(w.center.south().getBottomCenter());l.addFreshEntity(resident);w.street.enroll(resident);}
                    DistrictOperations.transfer(DistrictOperations.box(l,MARKET),16,true);
                    var army=new StrategicHorde();army.ready=512;army.brood.born(512);data.hordes.put(OWNER,army);
                    for(var point:List.of(MARKET,OTHER)){var wing=army.send(UUID.randomUUID(),256,0);
                        wing.rally=wing.orderedAt=point;wing.mandate="rally";}
                    data.setDirty();
                }
                a.street.staff(l,a,List.of(),null);city.freight.observe(l,a);city.freight.observe(l,b);
                b.relief.step(l,city,b);if(b.relief.waybill==0)return;
                city.freight.drive(l,city);city.setDirty();
            }
            boolean partial=Boolean.getBoolean("blacklight.partialReceipt");
            if(partial&&phase.equals("first")){
                var bin=DistrictOperations.box(l,OTHER);for(int slot=1;slot<bin.getContainerSize();slot++)bin.setItem(slot,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE,64));
                bin.setItem(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BREAD,62));
                long clock=l.getGameTime()/200+2;for(int i=0;i<1500&&!b.relief.arrived;i++){city.freight.drive(l,city);city.freight.advance(l,city,clock++*200);}
                if(!b.relief.arrived||b.relief.received||b.relief.waiting!=2)throw new IllegalStateException("did not stop at first signature: "+city.freight.save().getList("loads",10));
                if(!city.freight.returnBill(b.relief.waybill,CrisisDistrict.sector(MARKET)))throw new IllegalStateException("partial return not accepted");
                city.setDirty();
            }
            var army=data.hordes.get(OWNER);if(army==null||army.wings().size()!=2||army.living()!=512)throw new IllegalStateException("two-wing balance");
            var fleet=city.freight.save().getCompound("carriers").getCompound(""+CrisisDistrict.sector(MARKET));
            if(!fleet.hasUUID("truck")||fleet.getInt("cargo")!=(partial?2:4)||b.relief.waybill!=1)throw new IllegalStateException("carrier or bill changed");
            var roll=new ArrayList<String>();roll.add(fleet.getUUID("truck").toString());roll.add(fleet.getUUID("driver").toString());
            roll.add("food="+DistrictOperations.stock(DistrictOperations.box(l,MARKET))+":"+DistrictOperations.stock(DistrictOperations.box(l,OTHER))+" cargo="+fleet.getInt("cargo"));
            roll.add(a.street.save().getList("residents",Tag.TAG_INT_ARRAY).toString());for(var w:army.wings())roll.add(w.operation+" "+w.captain+" "+w.marching);
            if(phase.equals("reload")&&!roll.equals(Files.readAllLines(Path.of("first.complete"))))throw new IllegalStateException("changed after restart: "+roll);
            if(partial&&phase.equals("reload")){
                long clock=city.freight.save().getLong("last")/200+1;
                for(int i=0;i<1500&&b.relief.waybill!=0;i++){city.freight.drive(l,city);city.freight.advance(l,city,clock++*200);}
                var receipts=city.freight.save().getList("receipts",10);var receipt=receipts.getCompound(0);
                if(receipts.size()!=1||receipt.getLong("bill")!=1||receipt.getInt("signed")!=2||receipt.getInt("returned")!=2||receipt.getInt("lost")!=0
                    ||!receipt.getUUID("truck").equals(fleet.getUUID("truck"))||!receipt.getUUID("driver").equals(fleet.getUUID("driver"))
                    ||DistrictOperations.stock(DistrictOperations.box(l,MARKET))!=14||DistrictOperations.stock(DistrictOperations.box(l,OTHER))!=64)throw new IllegalStateException("restart return ledger "+receipt);
                roll.add("partialRestart=2 signed + 2 returned; terminalReceipts=1; source=14; destination=64");city.setDirty();
            }
            done=true;server.saveEverything(true,true,true);Files.write(Path.of(phase+".complete"),roll);server.halt(false);
        }catch(Throwable ex){done=true;Files.writeString(Path.of("restart-failed.txt"),ex.toString());server.halt(false);}
    }
}
