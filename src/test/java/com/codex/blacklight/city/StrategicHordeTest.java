package com.codex.blacklight.city;

import com.codex.blacklight.infection.ColonySupply;
import com.codex.blacklight.network.SwarmCampaignRequestPayload.Action;
import com.codex.blacklight.network.SwarmCampaignStatePayload;
import io.netty.buffer.Unpooled;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.UUID;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class StrategicHordeTest {
    @Test void millionPaidBroodMarchReturnAndReloadInConstantSpace() throws Exception {
        var h = new StrategicHorde();
        var stock = new ColonySupply();
        assertEquals(0, h.provision(stock, 12));
        for (int i = 0; i < 5000; i++) {
            assertEquals(2400, stock.receive(2400));
            assertEquals(200, h.provision(stock, 12));
        }
        assertEquals(1_000_000, h.living());
        stock.receive(2400);
        assertEquals(0, h.provision(stock, 12));
        assertEquals(2400, stock.reserve());
        var id = UUID.randomUUID();
        for (int i = 0; i < 100; i++) {
            assertEquals(1_000_000, h.dispatch(id, StrategicHorde.CAPACITY, 100));
            assertEquals(0, h.dispatch(id, StrategicHorde.CAPACITY, 100));
            var bytes = new ByteArrayOutputStream();
            NbtIo.write(h.save(), new DataOutputStream(bytes));
            assertTrue(bytes.size() < 2500,"million ranks plus four independent action receipts stay bounded");
            if (i == 0) System.out.println("Strategic horde: living=1000000 physical=0 paid=12000000 NBT bytes=" + bytes.size());
            h = StrategicHorde.load(h.save());
            assertEquals(1_000_000, h.marching);
            assertEquals(id, h.operation);
            h.withdraw();
            h.withdraw();
            assertEquals(1_000_000, h.ready);
        }
    }

    @Test void mixedWingsRetainTheirSpeciesThroughTransfersFieldLossAndHealing(){
        var army=new StrategicHorde();army.ready=1_000_000;army.brood.born(army.ready);
        assertEquals(62_500,java.util.Arrays.stream(army.brood.ready).sum());
        assertEquals(3906,army.brood.count(HordeBrood.Kind.ARBITER));
        var first=army.send(UUID.randomUUID(),32000,0);var second=army.send(UUID.randomUUID(),16000,0);
        assertNotNull(second);var before=java.util.Arrays.stream(HordeBrood.Kind.values()).mapToInt(k->army.wings().stream().mapToInt(w->w.brood.count(k)).sum()).toArray();
        var id=UUID.randomUUID();assertTrue(second.deploy(id,HordeBrood.Kind.SPITTER));
        var wounded=UUID.randomUUID();assertTrue(first.deploy(wounded,HordeBrood.Kind.ARBITER));first.returnField(wounded,true);
        var copy=StrategicHorde.load(army.save());var detached=copy.ordered(second.operation);
        assertEquals(HordeBrood.Kind.SPITTER,detached.brood.field.get(id));assertTrue(detached.loseField(id));assertFalse(detached.loseField(id));
        for(var wing:copy.wings())wing.withdraw();
        copy.collect();
        var food=new ColonySupply();food.receive(6);assertEquals(1,copy.provision(food,12));
        for(var k:HordeBrood.Kind.values())assertEquals(before[k.ordinal()]-(k==HordeBrood.Kind.SPITTER?1:0),copy.brood.count(k));
        assertEquals(999999,copy.ready);assertEquals(1,copy.losses);
        var old=copy.save();old.remove("brood");var legacy=StrategicHorde.load(old);
        assertEquals(copy.ready,legacy.ready);assertEquals(0,java.util.Arrays.stream(legacy.brood.ready).sum());
    }

    @Test void smallDetachmentsCannotStrandAWoundedSpecialistBehindCommonRanks(){
        int[] from={0,2,0},to=new int[3];
        HordeBrood.move(from,to,3,1);
        assertArrayEquals(new int[]{0,1,0},to);
        HordeBrood.move(from,to,2,2);
        assertArrayEquals(new int[]{0,2,0},to);assertEquals(0,java.util.Arrays.stream(from).sum());
    }
    @Test void repeatedDestinationKeepsTwoActionsAndWaitsForLateFieldLoss(){
        var a=new StrategicHorde();a.ready=32;a.brood.ready[2]=8;a.brood.ready[5]=2;var goal=UUID.randomUUID();
        var first=a.send(goal,8,100);assertTrue(a.selectComposition(first,new int[]{0,0,7,0,0,1},0));
        var chief=first.captain;assertTrue(first.deploy(chief,HordeBrood.Kind.ARBITER));a.withdraw();
        assertTrue(a.archive.isEmpty());a=StrategicHorde.load(a.save());assertTrue(a.loseField(chief));a.collect();
        assertEquals(1,a.archive.getFirst().fallen().get(5));assertEquals(7,a.archive.getFirst().ranks());
        assertNotNull(a.send(goal,8,100));a.withdraw();assertEquals(2,a.archive.size());
        assertNotEquals(a.archive.getFirst().assignment(),a.archive.getLast().assignment());assertEquals(32,a.living()+a.losses);
    }
    @Test void twoRemoteCompositionsAndThePhysicalSuccessorSurviveRecall(){
        var plain=new StrategicHorde();plain.ready=256;plain.dispatch(UUID.randomUUID(),256,0);
        var root=new StrategicHorde();root.ready=512;root.brood.ready[HordeBrood.Kind.SPINE.ordinal()]=128;
        root.brood.ready[HordeBrood.Kind.ARBITER.ordinal()]=4;
        var first=root.send(UUID.randomUUID(),256,0);var second=root.send(UUID.randomUUID(),256,0);
        plain.skirmish(64);second.skirmish(64);
        assertTrue(second.losses>0&&second.losses<plain.losses);
        UUID original=first.captain;assertTrue(first.deploy(original,HordeBrood.Kind.ARBITER));
        assertTrue(first.loseField(original));assertNotNull(first.captain);assertNotEquals(original,first.captain);
        var restored=StrategicHorde.load(root.save());assertEquals(first.captain,restored.captain);
        assertEquals(original,restored.previous);assertEquals(2,restored.wings().size());
        for(var wing:restored.wings())wing.withdraw();restored.collect();restored=StrategicHorde.load(restored.save());
        assertEquals(2,restored.archive.size());assertEquals(512,restored.living()+restored.losses);
        assertEquals(1,restored.brood.lost(HordeBrood.Kind.ARBITER));assertEquals(1,restored.archive.stream().filter(w->original.equals(w.previous())).count());
        var buf=new FriendlyByteBuf(Unpooled.buffer());
        try{var message=new com.codex.blacklight.network.MindWeb(List.of(),List.of(),com.codex.blacklight.network.MindWeb.EMPTY.strength(),restored.archive);
            message.write(buf);assertEquals(message,com.codex.blacklight.network.MindWeb.read(buf));assertFalse(buf.isReadable());}finally{buf.release();}
    }

    @Test void fieldLossInjuryAndFailedJoinsAreConserved() {
        var h = new StrategicHorde();
        var stock = new ColonySupply();
        stock.receive(120);
        assertEquals(10, h.provision(stock, 12));
        var mission = UUID.randomUUID();
        h.dispatch(mission, 8, 0);
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var c = UUID.randomUUID();
        assertTrue(h.deploy(a)); assertFalse(h.deploy(a));
        assertTrue(h.deploy(b)); assertTrue(h.deploy(c));
        h.cancelDeployment(c); h.cancelDeployment(c);
        h = StrategicHorde.load(h.save());
        assertTrue(h.loseField(a)); assertFalse(h.loseField(a));
        assertTrue(h.returnField(b, true)); assertFalse(h.returnField(b, false));
        h.withdraw();
        assertEquals(8, h.ready); assertEquals(1, h.wounded); assertEquals(1, h.losses);
        assertEquals(9, h.living());
        assertEquals(0, h.provision(stock, 12));
        stock.receive(6);
        assertEquals(1, h.provision(stock, 12));
        assertEquals(9, h.ready); assertEquals(0, h.wounded);
    }

    @Test void legacyCampaignAndRemoteMilitaryLosses() {
        assertTrue(MilitaryCampaignData.load(new CompoundTag(), null).hordes.isEmpty());
        var data = new MilitaryCampaignData();
        var owner = UUID.randomUUID();
        var h = new StrategicHorde();
        var stock = new ColonySupply(); stock.receive(2400);
        h.provision(stock, 12);
        h.dispatch(UUID.randomUUID(), 150, 200);
        for (int i = 0; i < 9; i++) assertFalse(h.skirmish(12));
        assertTrue(h.skirmish(12));
        h.withdraw();
        data.hordes.put(owner, h);
        var reloaded = MilitaryCampaignData.load(data.save(new CompoundTag(), null), null).hordes.get(owner);
        assertEquals(170, reloaded.ready);
        assertEquals(30, reloaded.losses);
        assertEquals(12, reloaded.lastRetreat);
        assertEquals(30, reloaded.lastBattleLoss);
        assertNull(reloaded.operation);
    }

    @Test void fullHordeBattleReportFitsOneSmallSnapshot() {
        var target = UUID.randomUUID();
        var home = new BlockPos(-41, 65, 947);
        var horde = new SwarmCampaignStatePayload.Horde(127, 998_700, 173, 1_000, 4_000_000_000L,
                home, target, BlockPos.ZERO, 1_000, 12, 30);
        var packet = new SwarmCampaignStatePayload(1, true, true, 8, 0, 1024, false, List.of(), null, null,
                null, null, Action.HORDE_MARCH, 1_000_000, horde);
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            SwarmCampaignStatePayload.STREAM_CODEC.encode(buf, packet);
            assertTrue(buf.readableBytes() < 160);
            assertEquals(packet, SwarmCampaignStatePayload.STREAM_CODEC.decode(buf));
            assertFalse(buf.isReadable());
        } finally { buf.release(); }
    }
}
