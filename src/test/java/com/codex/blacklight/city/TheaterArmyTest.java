package com.codex.blacklight.city;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.codex.blacklight.city.TheaterArmy.*;

final class TheaterArmyTest {
    @Test void theaterCommandIsUniquePerBranchAndVacancySurvivesReload(){
        for(boolean watch:new boolean[]{true,false}){
            var a=new TheaterArmy(watch);var f=a.register(UUID.randomUUID(),BlockPos.ZERO);
            var remote=a.register(UUID.randomUUID(),new BlockPos(256,64,0));
            var chief=UUID.randomUUID();
            assertTrue(a.appoint(f.leaf,Grade.CORPS,chief));
            assertFalse(a.appoint(remote.leaf,Grade.CORPS,UUID.randomUUID()));
            var copy=TheaterArmy.load(a.save());assertEquals(chief,copy.supremeCommander());
            copy.lostOfficer(chief);assertNull(copy.supremeCommander());
            var successor=UUID.randomUUID();assertTrue(copy.appoint(remote.leaf,Grade.CORPS,successor));
            assertEquals(successor,TheaterArmy.load(copy.save()).supremeCommander());
            assertEquals(a.establishment,copy.living()+copy.fallen);
        }
    }
    @Test void citywideYearUsesFiniteWheatAndKeepsTenMillionResidents(){
        var households=new CityHouseholds();households.start(10_000_000);households.advance(0);
        for(long cell:households.sectors())households.receiveGrain(cell,households.homes(cell)*3L*3650);
        for(int day=1;day<=365;day++){
            households.advance(day*24000L);
            if(day%30==0){var copy=new CityHouseholds();copy.load(households.save());households=copy;}
        }
        long baked=0,grain=0,eaten=0,missed=0,left=0,people=0;
        var balances=households.save().getCompound("stores");for(long cell:households.sectors()){
            var b=balances.getLongArray(Long.toString(cell));left+=b[0];eaten+=b[1];missed+=b[2];grain+=b[4];baked+=b[5];people+=households.homes(cell);
        }
        assertEquals(10_000_000,people);assertEquals(36_500_000_000L,baked);assertEquals(baked,eaten);
        assertEquals(0,grain);assertEquals(0,missed);assertEquals(30_000_000,left);
    }
    @Test void blackwatchGroupsUseDistinctRollsAndLegacyHasNoNewDeduction(){var a=new TheaterArmy(true);var id=UUID.randomUUID();var f=a.register(id,BlockPos.ZERO);assertEquals(3050,a.ready());assertEquals(1560,a.mobilize(f,Grade.BRIGADE,3000));assertEquals(0,a.mobilize(f,Grade.DIVISION,3050));assertFalse(a.covers(Grade.BRIGADE,f.leaf,64*4));assertTrue(a.covers(Grade.CORPS,f.leaf,64*9));var saved=TheaterArmy.load(a.save());assertEquals(1490,saved.ready());assertEquals(1560,saved.committed());var old=TheaterArmy.load(new TheaterArmy(16384).save());assertNull(old.layout);assertEquals(16384,old.living());}
    @Test void municipalScenarioConservesTenMillionAndDoesNotBackfillOldData(){var c=new CityHouseholds();c.load(new net.minecraft.nbt.CompoundTag());assertFalse(c.enabled());assertTrue(c.start(10_000_000));assertFalse(c.start(20_000_000));var k=DistrictTerritory.cell(BlockPos.ZERO);for(int to:new int[]{1,2,3,4})assertTrue(c.move(k,to-1,to));assertFalse(c.move(k,2,3));var old=c.save();var copy=new CityHouseholds();copy.load(old);assertArrayEquals(c.counts(k),copy.counts(k));assertEquals(10_000_000,old.getAllKeys().stream().mapToInt(s->java.util.Arrays.stream(old.getIntArray(s)).sum()).sum());}
    @Test void everyRegularBattalionCanHoldItsOwnPostingWithoutGrowingTheOldArmy(){
        var a=new TheaterArmy(102400);var ids=new UUID[200];var officer=UUID.randomUUID();
        for(int i=0;i<200;i++){ids[i]=UUID.randomUUID();var f=a.register(ids[i],new BlockPos(i*256,64,0));assertEquals(i,f.leaf/64);assertEquals(8,a.mobilize(f,Grade.SECTION,8));assertEquals(8,f.reinforcements[i]);}
        var last=a.fronts.get(ids[199]);a.order(new Instruction(officer,last.leaf,Grade.BRIGADE,Policy.RELIEF,800));assertTrue(a.appoint(last.leaf,Grade.BRIGADE,officer));
        var disk=TheaterArmy.load(a.save());assertEquals(Policy.RELIEF,disk.policy(disk.fronts.get(ids[198]),400));assertEquals(Policy.AUTO,disk.policy(disk.fronts.get(ids[194]),400));
        assertFalse(Grade.DIVISION.covers(last.leaf,last.leaf));assertTrue(Grade.CORPS.covers(0,last.leaf));assertEquals(102400,disk.living());
        assertNotEquals(office(4097,Grade.SECTION),office(4,Grade.PLATOON));assertEquals(4096,new TheaterArmy(49152).postingLeaves());
    }
    @Test void referenceDivisionCannotDrawTheMarineRegimentAndSuppliesFollowActualPackages(){
        var a=new TheaterArmy(false);var army=a.register(UUID.randomUUID(),BlockPos.ZERO);var mar=a.register(UUID.randomUUID(),new BlockPos(24*256,64,0));
        assertFalse(a.covers(Grade.DIVISION,army.leaf,mar.leaf));assertEquals(13430,a.mobilize(army,Grade.DIVISION,50000));assertEquals(2440,a.ready());
        assertEquals(2440,a.mobilize(mar,Grade.BRIGADE,50000));assertEquals(0,a.ready());assertEquals(0,a.depot.vehicles());assertEquals(0,a.casualty(mar,0));
        var copy=TheaterArmy.load(a.save());assertEquals(15870,copy.living());assertEquals(28,copy.packages.length);assertTrue(new TheaterArmy(102400).packages.length==200);
    }
    @Test void tenMillionOneYearMealsAreConservedAcrossMonthlyRestarts(){var c=new CityHouseholds();assertTrue(c.start(10_000_000));long k=DistrictTerritory.cell(BlockPos.ZERO);c.advance(0);var first=c.next(k,0);var later=c.citizen(k,1,10000);assertNotEquals(first.id(),later.id());assertTrue(c.move(k,0,2));assertEquals(later.id(),c.next(k,0).id());
        for(int day=1;day<=365;day++){assertTrue(c.advance(day*24000L));if(day%30==0){var copy=new CityHouseholds();copy.load(c.save());c=copy;}assertFalse(c.advance(day*24000L));}long spent=0,missed=0,left=0;var stores=c.save().getCompound("stores");for(var cell:stores.getAllKeys()){var row=stores.getLongArray(cell);left+=row[0];spent+=row[1];missed+=row[2];}assertEquals(30_000_000,spent+left);assertEquals(9_999_999L*3650,spent+missed);assertTrue(c.next(k,0).hungry());assertEquals(later.id(),c.next(k,0).id());System.out.println("CIVYEAR24 households=10000000 days=365 reloads=12 eaten="+spent+" missed="+missed+" stored="+left);}
    @Test void legacyHullCountsAcquireUniqueSerialsAcrossDepotFrontAndOneParkedBody(){
        var army=new TheaterArmy(49152);var id=UUID.randomUUID();var front=army.register(id,BlockPos.ZERO);army.mobilize(front,Grade.BATTALION,512);
        var tank=CorpsStores.Asset.TANK;front.gun=tank;front.vehicle=UUID.randomUUID();front.fleet=UUID.randomUUID();
        front.arms.hulls[tank.ordinal()]--;front.serial=front.arms.drawSerial(tank,0);
        var tag=army.save();tag.remove("packages");tag.remove("lostHulls");tag.getCompound("depot").remove("serials");
        var old=tag.getList("fronts",10).getCompound(0);old.remove("serial");old.getCompound("arms").remove("serials");
        var copy=TheaterArmy.load(tag);var deployed=copy.fronts.get(id);
        var union=(java.util.BitSet)copy.depot.serials.clone();assertFalse(union.intersects(deployed.arms.serials));union.or(deployed.arms.serials);
        assertFalse(union.get(deployed.serial));union.set(deployed.serial);assertEquals(CorpsStores.issue(49152).serials,union);
        assertEquals(front.vehicle,deployed.vehicle);assertEquals(deployed.arms.vehicles(),deployed.arms.serials.cardinality());
        var reopened=TheaterArmy.load(copy.save());assertEquals(deployed.serial,reopened.fronts.get(id).serial);
        int total=copy.depot.vehicles()+deployed.arms.vehicles();copy.standDown(deployed);
        assertEquals(total,copy.depot.vehicles());assertFalse(copy.depot.serials.get(deployed.serial));
    }
    @Test void anOrderAffectsOnlyTheOccupiedBranchAndNarrowerOrdersWin(){
        var a=new TheaterArmy(false);var left=a.register(UUID.randomUUID(),new BlockPos(1,64,1));
        var neighbour=a.register(UUID.randomUUID(),new BlockPos(35,64,1));var other=a.register(UUID.randomUUID(),new BlockPos(351,64,1));
        assertTrue(Grade.PLATOON.covers(left.leaf,neighbour.leaf));assertFalse(Grade.PLATOON.covers(left.leaf,other.leaf));
        var officer=UUID.randomUUID();a.order(new Instruction(officer,left.leaf,Grade.CORPS,Policy.RELIEF,800));
        a.order(new Instruction(officer,left.leaf,Grade.PLATOON,Policy.CLEAR,400));
        assertEquals(Policy.CLEAR,a.policy(neighbour,399));assertEquals(Policy.RELIEF,a.policy(other,399));
        assertEquals(Policy.RELIEF,a.policy(neighbour,400));assertEquals(Policy.AUTO,a.policy(left,800));
        neighbour.observed=left.observed=100;left.needs=3;neighbour.needs=10;
        assertEquals(Grade.SECTION,a.allocation(left,120));assertEquals(Grade.CORPS,a.allocation(neighbour,120));
    }
    @Test void fullCorpsCannotBeAssignedTwiceAndItsSurvivorsReturnExactlyOnce(){
        var a=new TheaterArmy(CAPACITY);var first=a.register(UUID.randomUUID());var second=a.register(UUID.randomUUID());
        assertEquals(32768,a.mobilize(first,Grade.CORPS,32768));assertEquals(0,a.mobilize(second,Grade.CORPS,32768));
        int hulls=first.arms.vehicles(),rounds=a.depot.ammunition();
        a.depot.supply(first.arms,first.committed());assertEquals(0,a.depot.ammunition());assertEquals(rounds,first.arms.ammunition());
        assertTrue(a.embody(first,UUID.randomUUID()));a.casualty(first,107);
        a.standDown(first);a.standDown(first);
        assertEquals(32768-108,a.ready());assertEquals(hulls,a.depot.vehicles());assertEquals(rounds,a.depot.ammunition());
        var saved=TheaterArmy.load(a.save());assertEquals(32768,saved.living()+saved.fallen);assertEquals(1,saved.field.size());
    }
    @Test void parkedAirDefenceCannotSpendOnGroundWaves(){
        var s=new CorpsStores();var k=CorpsStores.Asset.AIR_DEFENCE;int i=k.ordinal();s.hulls[i]=4;s.rounds[i]=480;
        assertEquals(0,s.fire(0,64,10000,false,true));assertEquals(480,s.rounds[i]);
        assertTrue(s.fire(20,64,10000,true,true)>0);assertTrue(s.rounds[i]<480);
    }
    @Test void attachedDivisionsCanServeASecondFrontAndReturnWithoutReplacingTheirDead(){
        var a=new TheaterArmy(49152);int stock=a.depot.ammunition(),hulls=a.depot.vehicles();
        var id=UUID.randomUUID();var home=a.register(UUID.randomUUID());var second=a.register(id);
        assertEquals(32768,a.mobilize(home,Grade.CORPS,32768));
        assertEquals(0,a.mobilize(second,Grade.DIVISION,8192));
        assertEquals(16384,a.mobilize(second,Grade.CORPS,32768));
        assertEquals(0,a.mobilize(home,Grade.CORPS,49152));assertEquals(0,a.ready());
        a.depot.supply(home.arms,home.committed());a.depot.supply(second.arms,second.committed());
        assertEquals(stock,home.arms.ammunition()+second.arms.ammunition()+a.depot.ammunition());
        var member=UUID.randomUUID();assertTrue(a.embody(second,member));assertEquals(17,a.casualty(second,17));
        a=TheaterArmy.load(a.save());assertTrue(a.field.get(member)>=64);
        a.standDown(a.fronts.get(id));a.standDown(a.fronts.get(id));
        assertEquals(16366,a.ready());assertEquals(32768,a.committed());assertEquals(49152,a.living()+a.fallen);
        assertEquals(hulls,a.fronts.values().stream().mapToInt(f->f.arms.vehicles()).sum()+a.depot.vehicles());
    }
}
