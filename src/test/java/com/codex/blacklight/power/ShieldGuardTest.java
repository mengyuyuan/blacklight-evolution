package com.codex.blacklight.power;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ShieldGuardTest {
    @Test void oneUseTimedGuard() {
        var guard=ShieldGuard.EMPTY.raise(100,true);
        assertFalse(guard.open(99));
        for(int i=0;i<8;i++) assertTrue(guard.open(100+i));
        assertFalse(guard.open(108));
        var spent=guard.consume(105);
        assertFalse(spent.open(105));
        assertTrue(spent.flashed(110));
        assertFalse(spent.flashed(111));
        assertFalse(spent.lower().raise(120,true).open(120));
        assertTrue(spent.lower().raise(121,true).open(121));
        assertFalse(guard.lower().raise(115,true).open(115));
        assertTrue(guard.lower().raise(116,true).open(116));
    }
    @Test void neitherChangingTypeNorRepairCanReopenTheWindow() {
        var s=UtilityState.EMPTY.withGuard(ShieldGuard.EMPTY.raise(2,true));
        assertFalse(s.guard().swap().swap().open(4));
        assertFalse(s.guard().swap().raise(100,true).open(100));
        assertFalse(s.guard().raise(100,false).open(100));
        var spent=s.health(0,210,5).health(250,0,210);
        assertFalse(spent.guard().open(6));
        assertFalse(spent.guard().open(210));
        assertTrue(s.health(70,0,5).guard().open(6));
    }
    @Test void networkCarriesStyleAndAnimationWithoutChangingHealth() {
        var packet=new UtilityState(157,0,140,PowerForm.ARMOR.bit(),141,ShieldGuard.EMPTY.raise(140,true).consume(141));
        var buf=new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),net.minecraft.core.RegistryAccess.EMPTY);
        try{
            UtilityState.STREAM_CODEC.encode(buf,packet);
            assertEquals(packet,UtilityState.STREAM_CODEC.decode(buf));
            assertEquals(0,buf.readableBytes());
        }finally {buf.release();}
    }

    @Test void theShortWindowAndFrontalWindowShareOneCharge() {
        var guard=ShieldGuard.EMPTY.raise(20,true);
        for(int age=-1;age<=10;age++){
            assertEquals(age>=0&&age<4,guard.allAround(20+age));
            assertEquals(age>=0&&age<8,guard.open(20+age));
        }
        var hit=ParryPulse.Contact.from(23,new net.minecraft.world.phys.Vec3(1,0,0),0,true,false);
        var spent=guard.consume(hit);
        assertSame(spent,spent.consume(23));
        assertFalse(spent.allAround(23));
        assertFalse(spent.open(24));
        assertEquals(39,spent.ready());
        assertEquals(ParryPulse.Contact.EMPTY,spent.swap().pulse());
        assertEquals(ParryPulse.Contact.EMPTY,spent.lower().pulse());
    }
    @Test void pulseStaysContinuousAcrossRearAndEndsAtRest() {
        var rear=ParryPulse.Contact.from(22,new net.minecraft.world.phys.Vec3(0,0,-1),0,true,false);
        var first=rear.sample(3,1);
        var next=rear.sample(3,-1);
        assertTrue(Math.abs(first.turn())>3);
        assertTrue(Math.abs(first.turn()-next.turn())<.04F);
        assertEquals(0,rear.sample(11.999F,0).settle(),.00001);
        assertFalse(rear.sample(12,0).active());
        assertFalse(rear.sample(-.1F,0).active());
        assertFalse(ParryPulse.Contact.EMPTY.sample(3,0).active());
    }
    @Test void responseTracksHaveDifferentPeaksAndBoundedGrowth() {
        for(int i=0;i<3;i++){
            var hit=ParryPulse.Contact.from(20,new net.minecraft.world.phys.Vec3(1,0,0),0,i==1,i==2);
            float peak=i==0?4.8F:i==1?6F:3.3F;
            assertEquals(1F,hit.sample(peak,0).extension(),.0001);
            assertEquals(1F,hit.sample(peak,0).thrust(),.0001);
            assertEquals(-Math.PI/2,hit.sample(peak,0).turn(),.001);
            for(int j=0;j<=240;j++){
                var p=hit.sample(j*.05F,0);
                assertTrue(p.extension()>=0&&p.extension()<=1);
                assertTrue(p.compression()>=0&&p.compression()<=1);
                assertTrue(p.thrust()>=0&&p.thrust()<=1);
                assertTrue(Float.isFinite(p.vibration()));
            }
        }
    }
    @Test void counterDirectionAndKindSurviveNetworkRoundTrip() {
        var packet=new UtilityState(157,0,140,PowerForm.ARMOR.bit(),141,ShieldGuard.EMPTY.raise(140,true).consume(new ParryPulse.Contact(141,-2.87F,1.02F,true,true)));
        var buf=new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),net.minecraft.core.RegistryAccess.EMPTY);
        try{
            UtilityState.STREAM_CODEC.encode(buf,packet);
            assertEquals(packet,UtilityState.STREAM_CODEC.decode(buf));
            assertEquals(0,buf.readableBytes());
        }finally {buf.release();}
    }
    @Test void oldSaveLoadsAndOnlyPreferenceAndLockoutPersist() {
        var legacy=new JsonObject();
        legacy.addProperty("shield",66);
        var old=UtilityState.CODEC.parse(JsonOps.INSTANCE,legacy).result().orElseThrow();
        assertEquals(66F,old.shield());
        assertEquals(ShieldGuard.EMPTY,old.guard());
        for(var state:new ShieldGuard.Timing[]{ShieldGuard.EMPTY.raise(5,true),ShieldGuard.EMPTY.raise(5,true).consume(6),ShieldGuard.EMPTY.swap()}) {
            var saved=UtilityState.CODEC.encodeStart(JsonOps.INSTANCE,old.withGuard(state)).result().orElseThrow();
            var restored=UtilityState.CODEC.parse(JsonOps.INSTANCE,saved).result().orElseThrow();
            assertEquals(state.lower(),restored.guard());
            assertEquals(66F,restored.shield());
        }
    }
}
