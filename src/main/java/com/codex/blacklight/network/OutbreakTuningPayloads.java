package com.codex.blacklight.network;

import com.codex.blacklight.infection.OutbreakData;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server-validated world outbreak sliders (0%..500% => 0.0x..5.0x) and authoritative S2C sync. */
public final class OutbreakTuningPayloads {
    private OutbreakTuningPayloads() {}

    public static boolean validPercent(int percent) {
        return percent >= OutbreakData.MIN_RATE_PERCENT && percent <= OutbreakData.MAX_RATE_PERCENT;
    }

    public static boolean valid(int spawnRatePercent, int infectionChancePercent, int infectionSpeedPercent) {
        return validPercent(spawnRatePercent)
                && validPercent(infectionChancePercent)
                && validPercent(infectionSpeedPercent);
    }

    public record SetOutbreakTuningPayload(
            int spawnRatePercent,
            int infectionChancePercent,
            int infectionSpeedPercent) implements CustomPacketPayload {
        public static final Type<SetOutbreakTuningPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "set_outbreak_tuning"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SetOutbreakTuningPayload> STREAM_CODEC =
                StreamCodec.of(
                        (b, p) -> {
                            b.writeVarInt(p.spawnRatePercent);
                            b.writeVarInt(p.infectionChancePercent);
                            b.writeVarInt(p.infectionSpeedPercent);
                        },
                        b -> new SetOutbreakTuningPayload(b.readVarInt(), b.readVarInt(), b.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record SyncOutbreakTuningPayload(
            int spawnRatePercent,
            int infectionChancePercent,
            int infectionSpeedPercent) implements CustomPacketPayload {
        public static final Type<SyncOutbreakTuningPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "sync_outbreak_tuning"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SyncOutbreakTuningPayload> STREAM_CODEC =
                StreamCodec.of(
                        (b, p) -> {
                            b.writeVarInt(p.spawnRatePercent);
                            b.writeVarInt(p.infectionChancePercent);
                            b.writeVarInt(p.infectionSpeedPercent);
                        },
                        b -> new SyncOutbreakTuningPayload(b.readVarInt(), b.readVarInt(), b.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
