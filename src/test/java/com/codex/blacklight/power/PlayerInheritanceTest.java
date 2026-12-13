package com.codex.blacklight.power;

import com.codex.blacklight.infection.EvolutionGain;
import com.codex.blacklight.infection.EvolutionTraits;
import com.codex.blacklight.state.GrowthProgress;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;
import java.util.Map;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class PlayerInheritanceTest {
    private static EvolutionGain meal(){
        return new EvolutionGain(1.125,.037,.012,.005,.004,
                new EvolutionTraits(.1,.2,.3,.4,.5,.6,.7,.8,.9,1,1.1,1.2));
    }
    @Test void oldSavesKeepProgressWithoutRetroactiveGains(){
        var tag=new CompoundTag();
        tag.putInt("upgrades",GrowthUpgrade.ASSIMILATION.bit);
        tag.putInt("absorbed",42);
        var old=GrowthProgress.CODEC.parse(NbtOps.INSTANCE,tag).result().orElseThrow();
        assertEquals(new GrowthProgress(GrowthUpgrade.ASSIMILATION.bit,42),old);
        assertEquals(EvolutionGain.EMPTY,old.inheritance());
        var one=old.consume(meal()).buy(GrowthUpgrade.VITALITY);
        assertEquals(43,one.absorbed());
        assertTrue(one.owns(GrowthUpgrade.ASSIMILATION)&&one.owns(GrowthUpgrade.VITALITY));
        assertEquals(meal(),one.inheritance());
        assertEquals(meal(),one.consume().inheritance());
    }
    @Test void countCeilingDoesNotLoseFractionalGainsAcrossSaveAndSync(){
        var full=new GrowthProgress(0,1000000).consume(meal()).consume(meal());
        assertEquals(1000000,full.absorbed());
        assertEquals(meal().plus(meal()),full.inheritance());
        var tag=GrowthProgress.CODEC.encodeStart(NbtOps.INSTANCE,full).result().orElseThrow();
        assertEquals(full,GrowthProgress.CODEC.parse(NbtOps.INSTANCE,tag).result().orElseThrow());
        var buffer=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try{
            GrowthProgress.STREAM_CODEC.encode(buffer,full);
            GrowthProgress.STREAM_CODEC.encode(buffer,GrowthProgress.EMPTY);
            assertEquals(full,GrowthProgress.STREAM_CODEC.decode(buffer));
            assertEquals(GrowthProgress.EMPTY,GrowthProgress.STREAM_CODEC.decode(buffer));
            assertFalse(buffer.isReadable());
        }finally{buffer.release();}
    }
    @Test void carrierDefersOnlySupplyAndKeepsTheOriginalDonor(){
        var source=new AssimilationSystem.Snapshot(UUID.randomUUID(),UUID.randomUUID(),meal());
        var reward=new AssimilationSystem.Yield(6,35,70,null,0,Map.of(),source);
        var carrier=reward.progressOnly();
        assertSame(source,carrier.snapshot());
        assertEquals(0,carrier.biomass());
        assertEquals(0F,carrier.healing());
        assertEquals(70,carrier.ep());
        assertEquals(meal(),carrier.gain());
        assertEquals(EvolutionGain.EMPTY,new AssimilationSystem.Yield(2,35,0,null,0).gain());
    }

    @org.junit.jupiter.api.Test void reflexShortensOnlyRecovery() {
        org.junit.jupiter.api.Assertions.assertEquals(40,PlayerInheritance.accelerate(20,40,0));
        org.junit.jupiter.api.Assertions.assertEquals(30,PlayerInheritance.accelerate(20,40,1));
        org.junit.jupiter.api.Assertions.assertEquals(21,PlayerInheritance.accelerate(20,40,1000));
        org.junit.jupiter.api.Assertions.assertEquals(18,PlayerInheritance.accelerate(20,18,1));
    }
}
