package com.codex.blacklight.sailing;

import com.codex.blacklight.military.aircraft.WingAircraft;
import com.codex.blacklight.registry.ModEntities;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.gametest.*;
import net.minecraft.gametest.framework.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class SeaTrial {
    @GameTest(template="blackwatch_arena",batch="z_flotilla28",timeoutTicks=1100)
    public static void threeOriginalPlanesAndThreeHullsShareOneCourse(GameTestHelper h){
        var l=h.getLevel();var mark=new BlockPos(745,88,550);var two=mark.south(27);var three=mark.north(27);
        for(int x=(mark.getX()-50)>>4;x<=(mark.getX()+55)>>4;x++)for(int z=(mark.getZ()-46)>>4;z<=(mark.getZ()+47)>>4;z++)l.setChunkForced(x,z,true);
        for(var p:java.util.List.of(mark,two,three,mark.east(25),mark.west(25)))platform(l,p);
        for(var p:BlockPos.betweenClosed(three.south(6),two.north(6)))if(l.isEmptyBlock(p))l.setBlockAndUpdate(p,Blocks.OAK_PLANKS.defaultBlockState());
        var g=SeaGroup.get(l);g.carrier=null;g.escort=null;g.destination=null;
        var a=crewed(l,mark);var b=crewed(l,two);var c=crewed(l,three);var station=UUID.randomUUID();
        com.codex.blacklight.city.DeckMusterFixture.post(l,mark.west(200),station,ModEntities.MILITARY_SOLDIER.get().create(l));
        for(var plane:java.util.List.of(a,b,c))com.codex.blacklight.city.DeckMusterFixture.register(l,station,plane.getUUID(),plane.blockPosition().below());
        h.startSequence().thenWaitUntil(()->h.assertTrue(a.fleet()&&b.fleet()&&c.fleet(),"physical decks ready"))
          .thenExecute(()->{
              h.assertTrue(g.assemble(l,station,mark,a,true)&&g.embark(l,b)&&g.embark(l,c),"three unique booked planes");
              h.assertTrue(g.assemble(l,station,mark.east(25),null,false)&&g.assemble(l,station,mark.west(25),null,false),"two distinct escorts");
              h.assertTrue(g.course(l,mark.south(12)),"three ships accepted one route");
          })
          .thenWaitUntil(()->h.assertTrue(g.destination==null,"whole formation arrived"))
          .thenExecute(()->{
              var n=g.save(new net.minecraft.nbt.CompoundTag(),l.registryAccess());var copy=SeaGroup.load(n,l.registryAccess());
              var disk=copy.save(new net.minecraft.nbt.CompoundTag(),l.registryAccess());h.assertTrue(disk.getList("escorts",10).size()==1&&disk.getList("extraPads",10).size()==1,"primary + two escorts; primary + two extra bookings persist");
              for(var plane:java.util.List.of(a,b,c))h.assertTrue(plane.crewId()!=null&&plane.hull().equals(g.carrier.id()),"all original crews aboard");
              System.out.println("FLOTILLA28 hulls=3 planes=3 extraEscort="+disk.getList("escorts",10).getCompound(0).getUUID("id"));
              // Restore the shared level's fleet registry for the other independent GameTest batches.
              l.getDataStorage().set("blacklight_sea_group",new SeaGroup());
          }).thenSucceed();
    }
    @GameTest(template="blackwatch_arena",batch="y_rooms28",timeoutTicks=800)
    public static void compartmentsHoldTheirOwnWaterAndConsumeTheOriginalBucket(GameTestHelper h){
        var l=h.getLevel();var at=new BlockPos(702,85,712);var lamp=at.west(3);var dry=at.east(4);
        for(int x=(at.getX()-15)>>4;x<=(at.getX()+15)>>4;x++)for(int z=(at.getZ()-15)>>4;z<=(at.getZ()+15)>>4;z++)l.setChunkForced(x,z,true);
        var g=SeaGroup.get(l);g.escort=null;
        for(var pos:BlockPos.betweenClosed(at.offset(-6,0,-2),at.offset(6,0,2)))l.setBlockAndUpdate(pos,Blocks.IRON_BLOCK.defaultBlockState());
        for(var pos:BlockPos.betweenClosed(at.offset(-6,1,-2),at.offset(6,3,2)))if(pos.getZ()==at.getZ()-2||pos.getZ()==at.getZ()+2||pos.getX()==at.getX()||pos.getX()==at.getX()-6||pos.getX()==at.getX()+6||pos.getY()==at.getY()+3)l.setBlockAndUpdate(pos,Blocks.IRON_BLOCK.defaultBlockState());
        l.setBlockAndUpdate(at,Blocks.LODESTONE.defaultBlockState());l.setBlockAndUpdate(at.east(),Blocks.BARREL.defaultBlockState());for(var p:java.util.List.of(lamp,dry))l.setBlockAndUpdate(p,Blocks.SEA_LANTERN.defaultBlockState());
        h.startSequence().thenWaitUntil(()->h.assertTrue(l.isPositionEntityTicking(at),"shipyard loaded"))
          .thenExecute(()->{
            h.assertTrue(g.assemble(l,UUID.randomUUID(),at,null,false),"build compartmented escort");var ship=g.escort;var body=SeaGroup.body(l,ship.id());var rooms=g.rooms.get(ship.id());var fire=ship.slot().west(3).above();
            var bin=(Container)l.getBlockEntity(ship.slot().east());l.setBlockAndUpdate(fire,Blocks.FIRE.defaultBlockState());rooms.inspect(l,body);
            h.assertTrue(rooms.burning()==1&&!rooms.attend(l,ship.slot(),bin),"one fire; dry locker cannot extinguish");
            bin.setItem(0,new ItemStack(Items.WATER_BUCKET));h.assertTrue(rooms.attend(l,ship.slot(),bin)&&bin.getItem(0).is(Items.BUCKET)&&l.isEmptyBlock(fire),"one fire and one water debit");
            l.setBlockAndUpdate(fire,Blocks.WATER.defaultBlockState());rooms.inspect(l,body);h.assertTrue(rooms.wet()==1&&rooms.burning()==0,"bulkhead separates observed compartments");
            h.assertTrue(rooms.attend(l,ship.slot(),bin)&&bin.getItem(0).is(Items.WATER_BUCKET)&&l.isEmptyBlock(fire),"one original source bailed into one bucket");
            rooms.inspect(l,body);var copy=SeaGroup.load(g.save(new net.minecraft.nbt.CompoundTag(),l.registryAccess()),l.registryAccess());
            h.assertTrue(copy.rooms.get(ship.id()).wet()==0,"room ledger survives reload");System.out.println("ROOMS28 separate=true fire=1>0 water=1>0 bucket=1");
          }).thenSucceed();
    }
    @GameTest(template="blackwatch_arena",batch="replacement27",timeoutTicks=600)
    public static void destroyedPrimaryReturnsItsSlotToExistingPlane(GameTestHelper h){
        var l=h.getLevel();var marker=new BlockPos(650,80,790);var alternate=marker.east(26);
        for(int x=(marker.getX()-24)>>4;x<=(alternate.getX()+24)>>4;x++)for(int z=(marker.getZ()-24)>>4;z<=(marker.getZ()+24)>>4;z++)l.setChunkForced(x,z,true);
        platform(l,marker);platform(l,alternate);var first=crewed(l,marker);var replacement=crewed(l,alternate);var pilot=replacement.crewId();
        var g=SeaGroup.get(l);g.carrier=null;g.escort=null;g.secondPlane=null;g.secondSlot=null;g.destination=null;var station=UUID.randomUUID();
        com.codex.blacklight.city.DeckMusterFixture.post(l,marker.west(100),station,ModEntities.MILITARY_SOLDIER.get().create(l));
        com.codex.blacklight.city.DeckMusterFixture.register(l,station,first.getUUID(),marker);
        com.codex.blacklight.city.DeckMusterFixture.register(l,station,replacement.getUUID(),alternate);
        h.startSequence().thenWaitUntil(()->h.assertTrue(first.fleet()&&replacement.fleet(),"both original crews"))
            .thenExecute(()->{
                h.assertTrue(g.assemble(l,station,marker,first,true)&&!g.embark(l,replacement),"live primary cannot be overwritten");
                first.hurt(l.damageSources().generic(),200);
            })
            .thenWaitUntil(()->h.assertTrue(com.codex.blacklight.city.NavalAuthority.lost(l,station,first.getUUID()),"loss reported"))
            .thenExecute(()->h.assertTrue(g.embark(l,replacement)&&g.carrier.plane().equals(replacement.getUUID()),"reuse surrendered primary berth"))
            .thenWaitUntil(()->h.assertTrue(replacement.status().equals("berth")&&replacement.crewId().equals(pilot)&&g.carrier.id().equals(replacement.hull()),"incoming original lands at sea"))
            .thenExecute(()->{
                var copy=SeaGroup.load(g.save(new net.minecraft.nbt.CompoundTag(),l.registryAccess()),l.registryAccess());
                h.assertTrue(copy.carrier.plane().equals(replacement.getUUID())&&((Container)l.getBlockEntity(copy.carrier.slot().east())).getItem(0).getCount()==4,"booking reload with unchanged stores");
                System.out.println("REBOOK27 from="+first.getUUID()+" to="+replacement.getUUID()+" originalPilot="+pilot);
            }).thenSucceed();
    }
    @GameTest(template="blackwatch_arena",batch="double_deck26",timeoutTicks=2000)
    public static void twoCrewsShareDepartureLane(GameTestHelper h){
        var l=h.getLevel();var mark=new BlockPos(820,90,820);var second=mark.south(28);
        // Separate route record from the voyage trial, which also books the test world's flag ship.
        var g=SeaGroup.get(l);g.carrier=null;g.escort=null;g.destination=null;g.secondPlane=null;g.secondSlot=null;
        for(int x=-1;x<=2;x++)for(int z=-2;z<=3;z++)l.setChunkForced((mark.getX()>>4)+x,(mark.getZ()>>4)+z,true);
        platform(l,mark);platform(l,second);
        for(var at:BlockPos.betweenClosed(mark.south(7),second.north(7)))l.setBlockAndUpdate(at,Blocks.OAK_PLANKS.defaultBlockState());
        var first=crewed(l,mark);var next=crewed(l,second);var station=UUID.randomUUID();
        com.codex.blacklight.city.DeckMusterFixture.post(l,mark.west(200),station,ModEntities.MILITARY_SOLDIER.get().create(l));
        var one=first.crewId();var two=next.crewId();
        h.startSequence().thenWaitUntil(()->h.assertTrue(first.fleet()&&next.fleet()&&l.isPositionEntityTicking(second),"two ready aircraft"))
            .thenExecute(()->{
                h.assertTrue(g.assemble(l,station,mark,first,true)&&g.secondSlot!=null,"distinct real pads on one assembled hull");
                h.assertTrue(!g.embark(l,next),"foreign aircraft denied");
                com.codex.blacklight.city.DeckMusterFixture.register(l,station,next.getUUID(),second);
                h.assertTrue(g.embark(l,next)&&!g.embark(l,next),"second assigned original booked once");
            })
            .thenWaitUntil(()->h.assertTrue(first.issue(l,mark.north(14)),"first flight released"))
            .thenExecute(()->h.assertTrue(!next.issue(l,second.south(12))&&!next.store(),"busy launch lane leaves second store in barrel"))
            .thenWaitUntil(()->h.assertTrue(next.issue(l,second.south(12)),"second release after first clears"))
            .thenWaitUntil(()->h.assertTrue(first.status().equals("berth")&&next.status().equals("berth"),"both originals back at berths"))
            .thenExecute(()->{
                var copy=SeaGroup.load(g.save(new net.minecraft.nbt.CompoundTag(),l.registryAccess()),l.registryAccess());
                h.assertTrue(copy.secondPlane.equals(next.getUUID())&&copy.secondSlot.equals(g.secondSlot)&&one.equals(first.crewId())&&two.equals(next.crewId()),"second booking reload and both original crews");
                for(var pad:java.util.List.of(g.carrier.slot(),g.secondSlot))h.assertTrue(((Container)l.getBlockEntity(pad.east())).getItem(0).getCount()==3,"one store used per booked pad");
                System.out.println("DECK26 first="+first.getUUID()+" second="+next.getUUID()+" stores=3+3");
                // Remove one side of both model decks, leaving their connecting spine and both barrels.
                for(var slot:java.util.List.of(g.carrier.slot(),g.secondSlot)){
                    for(var p:BlockPos.betweenClosed(slot.offset(-4,0,-6),slot.offset(-1,0,6)))l.removeBlock(p,false);
                }
            })
            .thenWaitUntil(()->{
                var survey=g.surveys.get(g.carrier.id());
                h.assertTrue(survey.state()==2&&survey.depth()<=2,"watching the original hull begin its descent");
                h.assertTrue(!first.issue(l,mark.north(14))&&!next.issue(l,second.south(12)),"flight operations closed");
            })
            .thenWaitUntil(()->h.assertTrue(g.surveys.get(g.carrier.id()).state()==3,"waiting for wreck to settle"))
            .thenExecute(()->{
                var wreck=SeaGroup.body(l,g.carrier.id());var s=g.surveys.get(g.carrier.id());
                var copy=SeaGroup.load(g.save(new net.minecraft.nbt.CompoundTag(),l.registryAccess()),l.registryAccess());
                h.assertTrue(wreck!=null&&wreck.logicalPose().position().y()<g.carrier.waterline()-8,"original ship sank gradually");
                h.assertTrue(copy.surveys.get(g.carrier.id()).state()==3&&copy.secondPlane.equals(next.getUUID()),"wreck and bookings persisted");
                h.assertTrue(((Container)l.getBlockEntity(g.carrier.slot().east())).getItem(0).getCount()==3&&first.crewId().equals(one),"original cargo and crew");
                System.out.println("WRECK26 id="+g.carrier.id()+" height="+wreck.logicalPose().position().y()+" started="+g.carrier.waterline()+" sections="+s.failed()+" stored=3");
                next.hurt(l.damageSources().generic(),next.getMaxHealth()*2);
            })
            .thenWaitUntil(()->h.assertTrue(l.getEntity(next.getUUID())==null&&com.codex.blacklight.city.NavalAuthority.lost(l,station,next.getUUID()),"destroyed airframe recorded as lost"))
            .thenExecute(()->h.assertTrue(first.isAlive()&&first.crewId().equals(one)&&SeaGroup.body(l,g.carrier.id())!=null,"loss did not erase the neighboring craft or wreck"))
            .thenSucceed();
    }
    private static WingAircraft crewed(ServerLevel l,BlockPos mark){
        var craft=ModEntities.PATROL_FIGHTER.get().create(l);craft.setPos(mark.above().getBottomCenter());l.addFreshEntity(craft);
        var pilot=ModEntities.MILITARY_SOLDIER.get().create(l);pilot.setPos(craft.position());l.addFreshEntity(pilot);pilot.startRiding(craft,true);return craft;
    }
    static void platform(ServerLevel l,BlockPos at){for(var p:BlockPos.betweenClosed(at.offset(-4,0,-6),at.offset(4,0,6)))l.setBlockAndUpdate(p,Blocks.OAK_PLANKS.defaultBlockState());l.setBlockAndUpdate(at,Blocks.LODESTONE.defaultBlockState());l.setBlockAndUpdate(at.below(),Blocks.BLUE_CONCRETE.defaultBlockState());l.setBlockAndUpdate(at.east(),Blocks.BARREL.defaultBlockState());((Container)l.getBlockEntity(at.east())).setItem(0,new ItemStack(Items.FIREWORK_ROCKET,4));}
    @GameTest(template="blackwatch_arena",batch="a_voyage",timeoutTicks=1400)
    public static void originalAirframeReturnsToTheTurningBookedHull(GameTestHelper h){var l=h.getLevel();var mark=new BlockPos(520,80,520);var other=mark.west(22);var chunks=new java.util.ArrayList<net.minecraft.world.level.ChunkPos>();
        var clean=SeaGroup.get(l);clean.carrier=null;clean.escort=null;clean.secondSlot=null;clean.secondPlane=null;clean.destination=null;
        for(int x=(other.getX()-28)>>4;x<=(mark.getX()+64)>>4;x++)for(int z=(mark.getZ()-40)>>4;z<=(mark.getZ()+48)>>4;z++)if(l.setChunkForced(x,z,true))chunks.add(new net.minecraft.world.level.ChunkPos(x,z));
        platform(l,mark);for(var pos:BlockPos.betweenClosed(mark.west(16).north(13),mark.east(16).south(13)))if(l.isEmptyBlock(pos))l.setBlockAndUpdate(pos,Blocks.OAK_PLANKS.defaultBlockState());platform(l,other);var v=ModEntities.PATROL_FIGHTER.get().create(l);v.setPos(mark.above().getBottomCenter());l.addFreshEntity(v);var pilot=ModEntities.MILITARY_SOLDIER.get().create(l);pilot.setPersistenceRequired();pilot.setPos(v.position());l.addFreshEntity(pilot);pilot.startRiding(v,true);var g=SeaGroup.get(l);var dest=mark.east(32).south(12);boolean[] turned={false},departed={false},diverted={false},turnOnLanding={false};float[] landingYaw={0};com.codex.blacklight.entity.MilitarySoldier[] worker={null};
        h.startSequence().thenWaitUntil(()->h.assertTrue(v.fleet()&&l.isPositionEntityTicking(dest),"pilot and marked seabed"))
          .thenExecute(()->{h.assertTrue(g.assemble(l,UUID.randomUUID(),mark,v,true)&&g.assemble(l,UUID.randomUUID(),other,null,false),"two distinct real hulls");h.assertTrue(v.hull()!=null&&g.course(l,dest),"booked carrier and active group");})
          .thenWaitUntil(()->h.assertTrue(v.issue(l,mark.north(19)),"depart from rotating deck"))
          .thenWaitUntil(()->{var d=SeaGroup.locate(l,v.hull(),g.carrier.slot(),v.getUUID());var escort=SeaGroup.body(l,g.escort.id());h.assertTrue(d!=null&&escort!=null,"both hulls loaded");departed[0]|=v.position().y-d.touchdown().y>7;turned[0]|=Math.abs(d.yaw())>12;
             if(v.status().equals("land")){if(!diverted[0]){landingYaw[0]=d.yaw();diverted[0]=g.course(l,mark.east(9).south(36));}else turnOnLanding[0]|=Math.abs(net.minecraft.util.Mth.wrapDegrees(d.yaw()-landingYaw[0]))>2;}
             h.assertTrue(departed[0]&&turned[0]&&turnOnLanding[0]&&"berth".equals(v.status())&&v.position().distanceToSqr(d.touchdown())<1&&d.touchdown().distanceToSqr(mark.getCenter())>64&&Math.abs(escort.logicalPose().position().x()-other.getX())>3,"leg="+v.status()+" frame="+d+" plane="+v.position()+" departed="+departed[0]+" turningInApproach="+turnOnLanding[0]);})
          .thenExecute(()->{var d=SeaGroup.locate(l,v.hull(),g.carrier.slot(),v.getUUID());var bin=(Container)l.getBlockEntity(d.store());h.assertTrue(v.getFirstPassenger()==pilot&&bin.getItem(0).getCount()==3&&l.getBlockEntity(mark.east())==null,"original crew and single stores");var copy=SeaGroup.load(g.save(new net.minecraft.nbt.CompoundTag(),l.registryAccess()),l.registryAccess());h.assertTrue(copy.carrier.equals(g.carrier)&&copy.escort.equals(g.escort)&&java.util.Objects.equals(g.destination,copy.destination),"route and original bookings persist");System.out.println("SEA24 plane="+v.getUUID()+" pilot="+pilot.getUUID()+" carrier="+v.hull()+" escort="+g.escort.id()+" yaw="+d.yaw()+" at="+d.touchdown()+" remaining=3");
              var tech=ModEntities.MILITARY_SOLDIER.get().create(l);worker[0]=tech;var hull=SeaGroup.body(l,v.hull());var perch=g.carrier.slot().west(10);tech.setPos(hull.logicalPose().transformPosition(perch.above().getBottomCenter()));tech.setPersistenceRequired();tech.setAutomaticUnitJoin(false);tech.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED).setBaseValue(0);l.addFreshEntity(tech);com.codex.blacklight.city.DeckMusterFixture.post(l,mark.east(300),g.carrier.station(),tech);
              h.assertTrue(g.muster(l,g.carrier,tech)&&!g.muster(l,g.escort,tech),"original crew signed aboard the right ship once");v.setHealth(v.getMaxHealth()-8);bin.setItem(1,new ItemStack(com.codex.blacklight.military.vehicle.VehicleRegistry.item("vehicle_repair_parts")));})
          .thenWaitUntil(()->h.assertTrue(v.getHealth()==v.getMaxHealth(),"deck mechanic hp="+v.getHealth()+" where="+worker[0].position()+" plane="+v.position()+" local="+SeaGroup.body(l,v.hull()).logicalPose().transformPositionInverse(worker[0].position())+" slot="+g.carrier.slot()+" roll="+g.save(new net.minecraft.nbt.CompoundTag(),l.registryAccess()).getCompound("watchBill")+" los="+worker[0].hasLineOfSight(v)+" avail="+worker[0].tacticsAvailable()))
          .thenExecute(()->{var desk=(Container)l.getBlockEntity(g.carrier.slot().east());h.assertTrue(desk.getItem(1).isEmpty()&&desk.getItem(0).getCount()==3,"used a part not another rocket");System.out.println("DECKCREW25 originalRepair=true hp="+v.getHealth()+" oneSpare=true");chunks.forEach(c->l.setChunkForced(c.x,c.z,false));}).thenSucceed();}
}
