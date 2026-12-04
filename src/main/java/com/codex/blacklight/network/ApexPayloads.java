package com.codex.blacklight.network;

import com.codex.blacklight.apex.ApexWorldData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/** Network payloads for Apex Gene Mode activation, opening cinematic, and progressive infected sky sync. */
public final class ApexPayloads {
    private static final int MAX_MOD_LIST = 16;
    private static final int MAX_MOD_LEN = 48;

    private ApexPayloads() {}

    private static void writeModList(RegistryFriendlyByteBuf buf, List<String> mods) {
        int count = Math.min(mods.size(), MAX_MOD_LIST);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            String s = mods.get(i);
            buf.writeUtf(s == null ? "" : (s.length() > MAX_MOD_LEN ? s.substring(0, MAX_MOD_LEN) : s), MAX_MOD_LEN);
        }
    }

    private static List<String> readModList(RegistryFriendlyByteBuf buf) {
        int count = Mth.clamp(buf.readVarInt(), 0, MAX_MOD_LIST);
        List<String> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String s = buf.readUtf(MAX_MOD_LEN);
            if (!s.isEmpty()) out.add(s);
        }
        return List.copyOf(out);
    }

    public record ApexWorldSyncPayload(
            boolean active,
            int worldStage,
            int effectiveSkyStage,
            long lastStageUpAt,
            List<String> detectedParasiteMods) implements CustomPacketPayload {
        public static final Type<ApexWorldSyncPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "apex_world_sync"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ApexWorldSyncPayload> STREAM_CODEC = StreamCodec.of(
                (b, p) -> {
                    b.writeBoolean(p.active);
                    b.writeVarInt(p.worldStage);
                    b.writeVarInt(p.effectiveSkyStage);
                    b.writeLong(p.lastStageUpAt);
                    writeModList(b, p.detectedParasiteMods);
                },
                b -> new ApexWorldSyncPayload(
                        b.readBoolean(),
                        Mth.clamp(b.readVarInt(), 0, ApexWorldData.MAX_STAGE),
                        Mth.clamp(b.readVarInt(), 0, ApexWorldData.MAX_STAGE),
                        Math.max(0L, b.readLong()),
                        readModList(b)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record ApexIntroTriggerPayload(
            List<String> detectedParasiteMods,
            boolean replay) implements CustomPacketPayload {
        public static final Type<ApexIntroTriggerPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "apex_intro_trigger"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ApexIntroTriggerPayload> STREAM_CODEC = StreamCodec.of(
                (b, p) -> {
                    writeModList(b, p.detectedParasiteMods);
                    b.writeBoolean(p.replay);
                },
                b -> new ApexIntroTriggerPayload(readModList(b), b.readBoolean()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record ApexChoicePayload(boolean activate, boolean awakenPrototype) implements CustomPacketPayload {
        public static final Type<ApexChoicePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "apex_choice"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ApexChoicePayload> STREAM_CODEC = StreamCodec.of(
                (b, p) -> {
                    b.writeBoolean(p.activate);
                    b.writeBoolean(p.awakenPrototype);
                },
                b -> new ApexChoicePayload(b.readBoolean(), b.readBoolean()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record ApexStageBurstPayload(int newStage, boolean activationCrescendo) implements CustomPacketPayload {
        public static final Type<ApexStageBurstPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "apex_stage_burst"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ApexStageBurstPayload> STREAM_CODEC = StreamCodec.of(
                (b, p) -> {
                    b.writeVarInt(p.newStage);
                    b.writeBoolean(p.activationCrescendo);
                },
                b -> new ApexStageBurstPayload(Mth.clamp(b.readVarInt(), 0, ApexWorldData.MAX_STAGE), b.readBoolean()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record ApexDomainPayload() implements CustomPacketPayload {
        public static final Type<ApexDomainPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "apex_domain"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ApexDomainPayload> STREAM_CODEC =
                StreamCodec.of((b, p) -> {}, b -> new ApexDomainPayload());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
