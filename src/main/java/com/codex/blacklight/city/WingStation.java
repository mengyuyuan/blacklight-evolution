package com.codex.blacklight.city;

import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.registry.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;

/** Crew the existing harbor or airfield once, after both physical berths are present. */
final class WingStation {
    static int commission(ServerLevel l,boolean fleet){
        var data=MilitaryCampaignData.get(l);var post=HarborLayout.post(fleet);var depot=post.north(4);
        if(!CommandAccess.commandEnabled(l)||fleet&&HarborCondition.unavailable(l,false))return 0;
        if(data.issuedConvoys.contains(depot.asLong())){if(fleet)registerEscort(l,data,depot);else reserveStand(l,data,depot);return 0;}
        if(data.lines.size()>=MilitaryCampaignData.MAX_LINES||!l.isPositionEntityTicking(depot)||!l.isEmptyBlock(post)||!l.isEmptyBlock(depot))return 0;
        for(int i=0;i<2;i++){var p=HarborLayout.pad(fleet,i);if(!l.isPositionEntityTicking(p)||!l.getBlockState(p).is(Blocks.LODESTONE)||!l.getBlockState(p.below()).is(fleet?Blocks.BLUE_CONCRETE:Blocks.GREEN_CONCRETE)||!l.isEmptyBlock(p.east()))return 0;}
        // Register a real supply line, including its original truck, driver and local guards.
        var truck=ModEntities.MILITARY_TRUCK.get().create(l);truck.setPos(depot.west(5).getBottomCenter());if(!l.noCollision(truck)||!l.addFreshEntity(truck))return 0;
        MilitarySoldier driver=crew(l,truck.blockPosition(),true);driver.setCommandRole(com.codex.blacklight.military.MilitaryRole.OFFICER);driver.startRiding(truck,true);
        var chief=crew(l,post.south(2));chief.setCommandRole(com.codex.blacklight.military.MilitaryRole.COMMANDER);
        var extra=new java.util.ArrayList<MilitarySoldier>();for(int i=1;i<3;i++)extra.add(crew(l,post.offset(i,0,2)));
        l.setBlockAndUpdate(depot,Blocks.BARREL.defaultBlockState());l.setBlockAndUpdate(post,Blocks.BARREL.defaultBlockState());
        if(!DistrictScenarios.bind(l,depot,post,null,truck)){driver.discard();truck.discard();chief.discard();extra.forEach(MilitarySoldier::discard);l.removeBlock(depot,false);l.removeBlock(post,false);return 0;}
        var line=data.lineAt(depot);line.headquarters=line.civilianSupply=true;var station=line.posts.getFirst();var army=data.theaters.computeIfAbsent(false,TheaterArmy::new);
        var front=army.register(station.id,post);TheaterCommand.post(chief,army,front,TheaterArmy.Grade.BATTALION);data.setDirty();
        station.service=fleet?"navy":"air";data.issuedConvoys.add(depot.asLong());
        station.company.commissioned=true;for(var id:station.guards)station.company.assign(id,ServiceCompany.Duty.STATION);station.company.assign(driver.getUUID(),ServiceCompany.Duty.STATION);
        DistrictOperations.box(l,depot).setItem(0,new ItemStack(Items.BREAD,16));line.depotStock=16;DistrictOperations.box(l,post).setItem(0,new ItemStack(Items.BREAD,8));station.stock=8;
        for(int i=0;i<2;i++){
            var pad=HarborLayout.pad(fleet,i);l.setBlockAndUpdate(pad.east(),Blocks.BARREL.defaultBlockState());
            var bin=DistrictOperations.box(l,pad.east());
            bin.setItem(0,new ItemStack(Items.FIREWORK_ROCKET,4));
            if(i==0){
                bin.setItem(1,new ItemStack(com.codex.blacklight.military.vehicle.VehicleRegistry.item("jdam_bomb"),6));
                bin.setItem(2,new ItemStack(com.codex.blacklight.military.vehicle.VehicleRegistry.item("aam_missile"),6));
                bin.setItem(3,new ItemStack(com.codex.blacklight.military.vehicle.VehicleRegistry.item("helicopter_cannon_round"),64));
            }else{
                bin.setItem(1,new ItemStack(com.codex.blacklight.military.vehicle.VehicleRegistry.item("gau8_30mm_belt"),12));
                bin.setItem(2,new ItemStack(com.codex.blacklight.military.vehicle.VehicleRegistry.item("agm_missile"),8));
                bin.setItem(3,new ItemStack(com.codex.blacklight.military.vehicle.VehicleRegistry.item("helicopter_70mm_rocket"),28));
            }
            var craft=(i==0?ModEntities.PATROL_FIGHTER:ModEntities.STRIKE_PLANE).get().create(l);craft.setPos(pad.above().getBottomCenter());l.addFreshEntity(craft);
            var pilot=crew(l,pad.above(),true);if(pilot.startRiding(craft,true)){station.pilots.put(craft.getUUID(),pilot.getUUID());station.company.assign(pilot.getUUID(),ServiceCompany.Duty.FLIGHT);}
            station.aircraft.put(craft.getUUID(),pad);
            var tech=crew(l,pad.east(10).above());station.company.assign(tech.getUUID(),ServiceCompany.Duty.LINE);
        }
        com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.get(l).syncStrategicStates(l);
        if(fleet)registerEscort(l,data,depot);else reserveStand(l,data,depot);return 1;
    }
    private static void reserveStand(ServerLevel l,MilitaryCampaignData data,BlockPos depot){
        var route=data.lineAt(depot);if(route==null||route.posts.isEmpty())return;
        var station=route.posts.getFirst();
        if(!station.service.equals("air"))return;
        var at=HarborLayout.pad(false,2);
        if(station.reliefPad==null&&l.isPositionEntityTicking(at)
                &&l.getBlockState(at).is(Blocks.LODESTONE)&&l.getBlockState(at.below()).is(Blocks.GREEN_CONCRETE)){
            if(l.isEmptyBlock(at.east()))l.setBlockAndUpdate(at.east(),Blocks.BARREL.defaultBlockState());
            if(ReliefAirfield.marked(l,at)){station.reliefPad=at;data.setDirty();}
        }
        var extra=HarborLayout.pad(false,3);
        if(!station.extraReliefPads.contains(extra)&&l.isPositionEntityTicking(extra)
                &&l.getBlockState(extra).is(Blocks.LODESTONE)&&l.getBlockState(extra.below()).is(Blocks.GREEN_CONCRETE)){
            if(l.isEmptyBlock(extra.east()))l.setBlockAndUpdate(extra.east(),Blocks.BARREL.defaultBlockState());
            if(ReliefAirfield.marked(l,extra)){station.extraReliefPads.add(extra);data.setDirty();}
        }
    }
    static final BlockPos ESCORT=new BlockPos(537,69,HarborLayout.NORTH+219);
    private static void registerEscort(ServerLevel l,MilitaryCampaignData d,BlockPos depot){
        if(HarborCondition.unavailable(l,true))return;
        var line=d.lineAt(depot);if(line==null||line.posts.isEmpty()||line.posts.getFirst().escortRegistered||!l.isPositionEntityTicking(ESCORT)||!l.getBlockState(ESCORT.below()).is(Blocks.GRAY_CONCRETE)||!l.isEmptyBlock(ESCORT))return;
        var officer=crew(l,ESCORT.south(2));officer.setCommandRole(com.codex.blacklight.military.MilitaryRole.OFFICER);
        l.setBlockAndUpdate(ESCORT,Blocks.BARREL.defaultBlockState());if(!DistrictScenarios.extend(l,line,new DistrictScenarios.Stop(ESCORT,false))){officer.discard();l.removeBlock(ESCORT,false);return;}
        var escort=line.posts.getLast();escort.service="escort";line.posts.getFirst().escortRegistered=true;
        escort.company.commissioned=true;for(var who:escort.guards)escort.company.assign(who,ServiceCompany.Duty.STATION);
        var army=d.theaters.get(false);TheaterCommand.post(officer,army,army.register(escort.id,ESCORT),TheaterArmy.Grade.COMPANY);d.setDirty();
    }
    private static MilitarySoldier crew(ServerLevel l,BlockPos at){return crew(l,at,false);}
    private static MilitarySoldier crew(ServerLevel l,BlockPos at,boolean operator){
        var s=ModEntities.MILITARY_SOLDIER.get().create(l);s.setPos(at.getBottomCenter());s.setPersistenceRequired();s.setAutomaticUnitJoin(false);
        if(operator)s.issueCrewKit("wing-crew:"+s.getUUID());else s.initializeNativeLoadout("wing-station:"+s.getUUID());
        l.addFreshEntity(s);return s;
    }
    private WingStation(){}
}
