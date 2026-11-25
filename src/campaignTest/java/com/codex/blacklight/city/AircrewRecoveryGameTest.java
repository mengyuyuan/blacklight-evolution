package com.codex.blacklight.city;

import java.util.UUID;
import com.codex.blacklight.registry.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class AircrewRecoveryGameTest {
    @GameTest(template="blackwatch_arena",batch="recovery27",timeoutTicks=1300)
    public static void divertedPlaneThenOriginalPilotUnderCanopy(GameTestHelper h){
        var l=h.getLevel();var at=h.absolutePos(new BlockPos(6,24,6));var spare=at.south(36);
        var d=MilitaryCampaignData.get(l);
        var line=new DistrictCampaign(at.west(5),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),at);
        var carrier=new DistrictCampaign.Post(UUID.randomUUID(),at.west(4),false);
        var shore=new DistrictCampaign.Post(UUID.randomUUID(),spare.east(4),false);
        carrier.service="navy";shore.service="air";shore.company.commissioned=true;
        line.posts.add(carrier);line.posts.add(shore);d.lines.add(line);
        for(int x=(at.getX()-14)>>4;x<=(at.getX()+14)>>4;x++)for(int z=(at.getZ()-30)>>4;z<=(spare.getZ()+15)>>4;z++)l.setChunkForced(x,z,true);
        for(var pad:java.util.List.of(at,spare)){
            for(var floor:BlockPos.betweenClosed(pad.offset(-10,-1,-10),pad.offset(10,-1,10)))l.setBlockAndUpdate(floor,Blocks.STONE.defaultBlockState());
            l.setBlockAndUpdate(pad.below(),pad.equals(at)?Blocks.BLUE_CONCRETE.defaultBlockState():Blocks.GREEN_CONCRETE.defaultBlockState());
            l.setBlockAndUpdate(pad,Blocks.LODESTONE.defaultBlockState());l.setBlockAndUpdate(pad.east(),Blocks.BARREL.defaultBlockState());
            DistrictOperations.box(l,pad.east()).setItem(0,new ItemStack(Items.FIREWORK_ROCKET,2));
        }
        var plane=ModEntities.PATROL_FIGHTER.get().create(l);plane.setPos(at.above().getBottomCenter());l.addFreshEntity(plane);
        var pilot=ModEntities.MILITARY_SOLDIER.get().create(l);pilot.issueCrewKit("recovery27");pilot.setPersistenceRequired();pilot.setPos(plane.position());l.addFreshEntity(pilot);pilot.startRiding(plane,true);
        var identity=pilot.getUUID();var kit=pilot.getMainHandItem().copy();int reserve=pilot.reserveAmmo();
        carrier.aircraft.put(plane.getUUID(),at);carrier.company.assign(identity,ServiceCompany.Duty.FLIGHT);
        var army=d.theaters.computeIfAbsent(false,TheaterArmy::new);var front=army.register(shore.id,shore.box);
        var office=new CommandAccess.Office(army,TheaterArmy.Grade.CORPS,front.leaf,false);
        h.startSequence().thenWaitUntil(()->h.assertTrue(plane.fleet()&&l.isPositionEntityTicking(spare),"loaded original ship and shore"))
            .thenExecute(()->h.assertTrue(ReliefAirfield.register(l,d,office,spare),"commission a free physical stand"))
            .thenWaitUntil(()->h.assertTrue(plane.issue(l,at.north(18)),"original pilot launches"))
            .thenWaitUntil(()->h.assertTrue(plane.status().equals("out"),"airborne"))
            .thenExecute(()->l.removeBlock(at,false))
            .thenWaitUntil(()->h.assertTrue(plane.status().equals("berth")&&plane.position().distanceToSqr(spare.above().getBottomCenter())<1,"actual diversion and landing "+plane.status()+" "+plane.position()))
            .thenExecute(()->{
                h.assertTrue(plane.crewId().equals(identity)&&plane.getUUID().equals(DistrictCampaign.Post.read(shore.save()).reliefPlane),"saved berth and original crew");
                h.assertTrue(plane.issue(l,spare.north(12)),"relaunch from relief stand");
            }).thenWaitUntil(()->h.assertTrue(plane.status().equals("out"),"second sortie"))
            .thenExecute(()->{
                plane.hurt(l.damageSources().generic(),200);
                h.assertTrue(pilot.underCanopy()&&!pilot.isPassenger()&&shore.reliefPlane==null,"released pilot and berth");
                var n=new net.minecraft.nbt.CompoundTag();pilot.saveWithoutId(n);
                var copy=ModEntities.MILITARY_SOLDIER.get().create(l);copy.load(n);
                h.assertTrue(copy.underCanopy()&&copy.getUUID().equals(identity)&&copy.reserveAmmo()==reserve,"midair readback");
            }).thenWaitUntil(()->h.assertTrue(pilot.isAlive()&&!pilot.underCanopy()&&pilot.onGround(),"survivor landed"))
            .thenExecute(()->{
                h.assertTrue(l.getEntity(identity)==pilot&&ItemStack.matches(kit,pilot.getMainHandItem())&&pilot.reserveAmmo()==reserve&&!pilot.issueCrewKit("again"),"exact original gun and finite stock");
                System.out.println("AIRCREW27 diverted=true landed=true originalPilot="+identity+" reserve="+reserve);
                pilot.discard();d.lines.remove(line);army.fronts.remove(shore.id);
            }).thenSucceed();
    }
}
