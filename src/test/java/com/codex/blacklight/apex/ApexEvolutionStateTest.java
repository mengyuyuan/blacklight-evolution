package com.codex.blacklight.apex;

import io.netty.buffer.Unpooled;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ApexEvolutionStateTest {
    @Test
    void codecRoundTripsStateAndHandlesEmptyLegacyTag() {
        ApexEvolutionState emptyDecoded = ApexEvolutionState.CODEC
                .parse(NbtOps.INSTANCE, new CompoundTag())
                .result()
                .orElseThrow();
        assertFalse(emptyDecoded.introResolved());
        assertEquals(0, emptyDecoded.stage());
        assertEquals(0, emptyDecoded.adaptationEntryCount());

        ApexEvolutionState state = new ApexEvolutionState();
        state.setIntroResolved(true);
        state.setStage(4);
        state.addPlunder(27, 4200, true, true);
        state.recordAdaptation("spore:evolved_knight", 6);
        state.setDomainCooldownUntil(12345L);
        state.setRetaliationCooldownUntil(6789L);

        Tag encoded = ApexEvolutionState.CODEC.encodeStart(NbtOps.INSTANCE, state).result().orElseThrow();
        ApexEvolutionState decoded = ApexEvolutionState.CODEC.parse(NbtOps.INSTANCE, encoded).result().orElseThrow();

        assertTrue(decoded.introResolved());
        assertEquals(4, decoded.stage());
        assertEquals(27, decoded.plunderStacks());
        assertEquals(4200, decoded.absorbedGeneMass());
        assertEquals(1, decoded.externalEliteKills());
        assertEquals(1, decoded.externalBossKills());
        assertEquals(6, decoded.adaptationRank("spore:evolved_knight"));
        assertEquals(12345L, decoded.domainCooldownUntil());
        assertEquals(6789L, decoded.retaliationCooldownUntil());
    }

    @Test
    void streamCodecRoundTripsAndLruEvictsAtThirtyTwoEntries() {
        ApexEvolutionState state = new ApexEvolutionState();
        state.setIntroResolved(true);
        state.setStage(3);
        for (int i = 0; i < 40; i++) {
            state.recordAdaptation("mod:mob_" + i, i % 15 + 1);
        }
        assertEquals(ApexEvolutionState.MAX_ADAPTATION_ENTRIES, state.adaptationEntryCount());
        assertEquals(0, state.adaptationRank("mod:mob_0"));
        assertEquals(0, state.adaptationRank("mod:mob_7"));
        assertTrue(state.adaptationRank("mod:mob_8") > 0);
        assertEquals(ApexEvolutionState.MAX_ADAPTATION_RANK, state.adaptationRank("mod:mob_9"));

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            ApexEvolutionState.STREAM_CODEC.encode(buf, state);
            ApexEvolutionState decoded = ApexEvolutionState.STREAM_CODEC.decode(buf);
            assertEquals(state.introResolved(), decoded.introResolved());
            assertEquals(state.stage(), decoded.stage());
            assertEquals(ApexEvolutionState.MAX_ADAPTATION_ENTRIES, decoded.adaptationEntryCount());
            assertEquals(state.adaptationRank("mod:mob_39"), decoded.adaptationRank("mod:mob_39"));
        } finally {
            buf.release();
        }
    }

    @Test
    void worldEpochIncrementsOnResetAndHandlesFourByteUtf8Keys() {
        var world = new ApexWorldData();
        assertEquals(0L, world.worldEpoch());
        world.activate(100L, 2);
        assertTrue(world.reset());
        assertEquals(1L, world.worldEpoch());

        ApexWorldData reloaded = ApexWorldData.fromTag(world.toTag());
        assertEquals(1L, reloaded.worldEpoch());

        ApexEvolutionState state = new ApexEvolutionState();
        state.setWorldEpoch(7L);
        String longUtf8Key = "\uD83D\uDE00".repeat(80);
        state.recordAdaptation(longUtf8Key, 4);

        Tag nbt = ApexEvolutionState.CODEC.encodeStart(NbtOps.INSTANCE, state).result().orElseThrow();
        ApexEvolutionState fromNbt = ApexEvolutionState.CODEC.parse(NbtOps.INSTANCE, nbt).result().orElseThrow();
        assertEquals(7L, fromNbt.worldEpoch());

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            ApexEvolutionState.STREAM_CODEC.encode(buf, state);
            ApexEvolutionState decoded = ApexEvolutionState.STREAM_CODEC.decode(buf);
            assertEquals(7L, decoded.worldEpoch());
            assertEquals(1, decoded.adaptationEntryCount());
            assertEquals(0, buf.readableBytes());
        } finally {
            buf.release();
        }
    }
}
