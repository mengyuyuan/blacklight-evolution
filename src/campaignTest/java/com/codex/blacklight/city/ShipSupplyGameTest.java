package com.codex.blacklight.city;

import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.military.vehicle.VehicleRegistry;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class ShipSupplyGameTest {
    @GameTest(template="blackwatch_arena",batch="ship_stores25",timeoutTicks=650)
    public static void registeredShipHandSuppliesOnlyAnAvailableGun(GameTestHelper h){var l=h.getLevel();var at=h.absolutePos(new BlockPos(6,45,6));for(int x=-7;x<12;x++)for(int z=-6;z<10;z++)l.setBlockAndUpdate(at.offset(x,-1,z),Blocks.STONE.defaultBlockState());var d=MilitaryCampaignData.get(l);var c=new DistrictCampaign(at.north(6),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),at.north(6));var p=new DistrictCampaign.Post(UUID.randomUUID(),at,false);p.service="escort";p.company.commissioned=true;c.posts.add(p);d.lines.add(c);var a=d.theaters.computeIfAbsent(false,TheaterArmy::new);var f=a.register(p.id,at);var office=new CommandAccess.Office(a,TheaterArmy.Grade.CORPS,f.leaf,false);
        var bench=at.south(2);l.setBlockAndUpdate(bench,Blocks.CARTOGRAPHY_TABLE.defaultBlockState());l.setBlockAndUpdate(bench.east(),Blocks.BARREL.defaultBlockState());var bin=DistrictOperations.box(l,bench.east());bin.setItem(0,new ItemStack(VehicleRegistry.item("vehicle_repair_parts")));bin.setItem(1,new ItemStack(VehicleRegistry.item("autocannon_round"),2));var worker=ModEntities.MILITARY_SOLDIER.get().create(l);worker.setAutomaticUnitJoin(false);worker.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0);worker.setPos(bench.east(2).south(2).getBottomCenter());l.addFreshEntity(worker);
        // The real district tick owns maintenance; adding a second test-side tick would transfer twice.
        c.civilianSupply=true;var gun=ModEntities.MILITARY_FLAK.get().create(l);gun.setPos(bench.east(7).getBottomCenter());l.addFreshEntity(gun);gun.setPlayerOwner(UUID.randomUUID());h.assertTrue(ServiceCompany.expand(l,d,office,p,bench,ServiceCompany.Duty.STATION),"original idle soldier and one paid station");
        var relief=new com.codex.blacklight.entity.MilitarySoldier[1];
        h.startSequence().thenExecuteAfter(120,()->{h.assertTrue(gun.serviceStock()==0&&bin.getItem(1).getCount()==2,"private gun not supplied");gun.setPlayerOwner(null);})
          .thenWaitUntil(()->h.assertTrue(gun.serviceStock()==1,"waiting for first physical transfer: worker="+worker.position()+" job="+p.company.names+" avail="+worker.tacticsAvailable()+" contact="+worker.getTarget()+" sees="+worker.hasLineOfSight(gun)+" at="+gun.position()+" stock="+gun.serviceStock()+" retreat="+p.retreat+" occupied="+d.occupied(p.box)+" barrels="+bin.getItem(1)+" time="+l.getGameTime()))
          .thenExecute(()->l.setBlockAndUpdate(bench,Blocks.AIR.defaultBlockState())).thenExecuteAfter(120,()->{h.assertTrue(bin.getItem(1).getCount()==1&&gun.serviceStock()==1,"dismantled station stops supply");l.setBlockAndUpdate(bench,Blocks.CARTOGRAPHY_TABLE.defaultBlockState());})
           .thenWaitUntil(()->h.assertTrue(bin.getItem(1).isEmpty()&&gun.serviceStock()==2,"restored station completes remaining transfer"))
           .thenExecute(()->{
               relief[0]=ModEntities.MILITARY_SOLDIER.get().create(l);relief[0].setPos(bench.west(2).above().getBottomCenter());
               relief[0].setPersistenceRequired();relief[0].setAutomaticUnitJoin(false);l.addFreshEntity(relief[0]);
               worker.getPersistentData().putLong("BlacklightWatch",l.getGameTime()/12000-1);
           })
           .thenWaitUntil(()->h.assertTrue(p.company.knows(relief[0].getUUID())&&!p.company.knows(worker.getUUID()),"replacement walks onto an already paid watch"))
           .thenExecute(()->{
               h.assertTrue(!ServiceCompany.release(l,d,null,p,bench),"no authority to end duty");
               l.setBlockAndUpdate(bench,Blocks.AIR.defaultBlockState());
               h.assertTrue(ServiceCompany.release(l,d,office,p,bench),"officer can end a dismantled posting");
               var copy=new ServiceCompany();copy.load(p.company.save());
                h.assertTrue(!copy.knows(worker.getUUID())&&!copy.knows(relief[0].getUUID())&&worker.isAlive()&&bin.getItem(0).isEmpty(),"release persists without replacement people or spares");
                System.out.println("WATCH27 original="+worker.getUUID()+" relievedBy="+relief[0].getUUID()+" stock=0");relief[0].discard();worker.discard();gun.discard();d.lines.remove(c);a.fronts.remove(p.id);}).thenSucceed();}
}
