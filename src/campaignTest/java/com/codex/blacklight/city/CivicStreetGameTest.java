package com.codex.blacklight.city;

import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.registry.ModEntities;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class CivicStreetGameTest {
    @GameTest(template="blackwatch_arena",batch="street29",timeoutTicks=4800)
    public static void originalResidentsDeliverServeAndReopen(GameTestHelper h){
        var level=h.getLevel().getServer().getLevel(CrisisDistrict.SANDBOX);
        var origin=new BlockPos(670,64,820);
        var district=CrisisDistrict.get(level);
        var ward=district.ward(origin);
        var street=ward.street;
        var chunks=new ArrayList<net.minecraft.world.level.ChunkPos>();
        for(int x=(670-32)>>4;x<=(670+48)>>4;x++)for(int z=(820-32)>>4;z<=(820+32)>>4;z++){
            if(level.setChunkForced(x,z,true))chunks.add(new net.minecraft.world.level.ChunkPos(x,z));
        }
        var area=new AABB(origin).inflate(58);
        var before=new ArrayList<UUID>();
        var volunteerIds=new HashSet<UUID>();
        var initialPolice=new HashSet<UUID>();
        var police= (java.util.function.Supplier<List<MilitarySoldier>>)()->level.getEntitiesOfClass(MilitarySoldier.class,area,
                m->m.isAlive()&&m.civicUniform()==1&&m.getPersistentData().getLong(CrisisDistrict.HOME)==origin.asLong());
        var state=new int[1];
        h.onEachTick(()->{
            if(h.getTick()%40==0&&level.isPositionEntityTicking(origin))district.step(level,ward);
            if(state[0]==1&&h.getTick()%20==0){
                for(var person:level.getEntitiesOfClass(CityResident.class,area))person.setInvulnerable(true);
            }
        });
        h.startSequence().thenExecute(()->{level.getServer().overworld().setDayTime(1000);h.assertTrue(level.getDayTime()==1000,"open street market clock");})
            .thenWaitUntil(()->h.assertTrue(ward.civilians==8&&street.isOpen(level,ward)&&police.get().size()==2,
                    "original shopkeeper at stall and police on regular duty; locals="+ward.civilians))
            .thenExecute(()->{
                var snapshot=street.save();
                for(var entry:snapshot.getList("residents",Tag.TAG_INT_ARRAY))before.add(NbtUtils.loadUUID(entry));
                police.get().forEach(m->initialPolice.add(m.getUUID()));
                h.assertTrue(ward.stage==0&&ward.issued==0,"patrol before any dispatch");
            })
            .thenWaitUntil(()->h.assertTrue(street.save().getLong("delivered")>=4,
                    "first actual delivery; rider="+level.getEntity(before.get(1)).position()+" hand="+((CityResident)level.getEntity(before.get(1))).getOffhandItem()))
            .thenExecute(()->{
                var depot=BlockPos.of(street.save().getLong("depot"));
                var bin=DistrictOperations.box(level,depot);
                int equivalent=0;
                for(int i=0;i<bin.getContainerSize();i++){
                    var stack=bin.getItem(i);
                    equivalent+=stack.is(Items.WHEAT)?stack.getCount():stack.is(Items.BREAD)?3*stack.getCount():0;
                }
                var courier=(CityResident)level.getEntity(before.get(1));
                h.assertTrue(equivalent+3*(courier.getOffhandItem().getCount()+street.save().getLong("delivered"))==84,"finite bakery and parcel stock");
                state[0]=1;
                // An isolated cluster raises pressure without relying on random combat outcomes.
                for(int i=0;i<9;i++){
                    var source=ModEntities.COMMON_INFECTED.get().create(level);
                    source.setPos(origin.east(40).above(7).getCenter());source.setNoAi(true);source.setNoGravity(true);
                    source.setPersistenceRequired();level.addFreshEntity(source);
                }
            })
            .thenWaitUntil(()->h.assertTrue(ward.stage>=3&&ward.shelter!=null&&street.save().getList("volunteers",Tag.TAG_INT_ARRAY).size()==2,"militia and staffed restricted street"))
            .thenExecute(()->{
                for(var entry:street.save().getList("volunteers",Tag.TAG_INT_ARRAY))volunteerIds.add(NbtUtils.loadUUID(entry));
                h.assertTrue(before.containsAll(volunteerIds)&&!street.isOpen(level,ward),"original residents mobilized; market closed");
                var restored=CrisisDistrict.load(district.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
                h.assertTrue(restored.ward(origin).street.save().equals(street.save()),"reload preserves staff, original households, shipments and volunteers");
                for(var m:level.getEntitiesOfClass(Mob.class,area,BlacklightInfectionSystem::isInfected))m.discard();
                var casualty=police.get().getFirst();casualty.kill();
            })
            .thenWaitUntil(()->h.assertTrue(police.get().size()==2&&police.get().stream().anyMatch(m->!initialPolice.contains(m.getUUID())),"confirmed casualty relieved"))
            .thenWaitUntil(()->h.assertTrue(ward.stage==0&&street.isOpen(level,ward)&&street.save().getList("volunteers",Tag.TAG_INT_ARRAY).isEmpty(),"same street reopens after stand-down"))
            .thenExecute(()->{
                for(var id:volunteerIds)h.assertTrue(level.getEntity(id) instanceof CityResident r&&r.isAlive(),"same civilian returned");
                var seller=(CityResident)level.getEntity(before.getFirst());
                h.assertTrue(ward.market.closerToCenterThan(seller.position(),4),"same seller back at original market");
                h.assertTrue(!street.save().getBoolean("ownsBar"),"temporary gate withdrawn");
                System.out.println("STREET29 seller="+seller.getUUID()+" originalMilitia="+volunteerIds+" delivered="+street.save().getLong("delivered")+" reopened="+ward.stage);
                chunks.forEach(c->level.setChunkForced(c.x,c.z,false));
            }).thenSucceed();
    }
    @GameTest(template="blackwatch_arena",batch="crossing29",timeoutTicks=1200)
    public static void staffedCrossingInspectsTheMovingVehicle(GameTestHelper h){
        var level=h.getLevel().getServer().getLevel(CrisisDistrict.SANDBOX);
        var gate=new BlockPos(700,240,550);
        var ward=CrisisDistrict.get(level).ward(gate);
        var chunks=new ArrayList<net.minecraft.world.level.ChunkPos>();
        for(int x=(700-18)>>4;x<=(700+18)>>4;x++)for(int z=(550-18)>>4;z<=(550+18)>>4;z++){
            if(level.setChunkForced(x,z,true))chunks.add(new net.minecraft.world.level.ChunkPos(x,z));
        }
        var truck=ModEntities.MILITARY_TRUCK.get().create(level);
        var driver=ModEntities.CITY_RESIDENT.get().create(level);
        double line=gate.getZ()+2.5;
        h.startSequence().thenWaitUntil(()->h.assertTrue(level.isPositionEntityTicking(gate),"crossing loaded"))
            .thenExecute(()->{
                for(var floor:BlockPos.betweenClosed(gate.offset(-15,-1,-15),gate.offset(15,-1,15)))
                    level.setBlockAndUpdate(floor,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                ward.stage=3;ward.cordon=gate;
                // Real duty assignment, at an otherwise empty crossing used by this fixture.
                var officer=ModEntities.MILITARY_SOLDIER.get().create(level);
                officer.setPos(gate.east(4).getBottomCenter());officer.getPersistentData().putLong(CrisisDistrict.HOME,ward.center.asLong());
                officer.getPersistentData().putInt("CrisisDuty",2);officer.setPersistenceRequired();h.assertTrue(level.addFreshEntity(officer),"inspector added");
                ward.street.staff(level,ward,List.of(officer),null);
                truck.setPos(gate.getX()-.5,gate.getY(),line-.1);truck.setYRot(0);level.addFreshEntity(truck);
                driver.setPos(truck.position());level.addFreshEntity(driver);h.assertTrue(driver.startRiding(truck),"actual driver");
            })
            .thenWaitUntil(()->{
                ward.street.staff(level,ward,level.getEntitiesOfClass(Mob.class,new AABB(gate).inflate(20)),null);
                h.assertTrue(ward.street.inspector(level,ward),"waiting for a present inspector; staff="+ward.street.save().getCompound("staff"));
            })
            .thenExecute(()->{
                h.assertTrue(truck.moveVehicle(.4,0).distance()==0&&truck.getZ()<line,"ordinary vehicle stays on approach");
                truck.fitEquipment(com.codex.blacklight.military.vehicle.FieldEquipment.KITCHEN);
                h.assertTrue(truck.loadServiceStock(4)==4&&truck.moveVehicle(.4,0).distance()==0,"loaded vehicle waits for inspection");
                h.assertTrue(truck.getPersistentData().contains("CivicQueueStart"),"queue reason="+truck.stopReason()+" inspector="+ward.street.inspector(level,ward)+" vehicle="+truck.position()+" payload="+truck.serviceStock());
            })
            .thenIdle(42)
            .thenExecute(()->{
                h.assertTrue(truck.moveVehicle(.4,0).distance()>0&&truck.getZ()>=line,"same supplied truck actually crosses after inspection, reason="+truck.stopReason()+" t="+level.getGameTime()+" "+truck.getPersistentData()+" staff="+level.getEntitiesOfClass(MilitarySoldier.class,new AABB(gate).inflate(24)).stream().map(m->m.blockPosition()+"/"+m.tacticsAvailable()+"/"+m.civicUniform()).toList());
                h.assertTrue(ward.street.save().getLong("passed")==1,"one clearance for one vehicle");
                ward.stage=0;
                h.assertTrue(truck.moveVehicle(-.4,0).distance()<0&&truck.getZ()<line,"reverse passage on reopened road");
                chunks.forEach(c->level.setChunkForced(c.x,c.z,false));
                System.out.println("CROSSING29 driver="+driver.getUUID()+" truck="+truck.getUUID()+" checked=1 reopened=true");
            }).thenSucceed();
    }
}
