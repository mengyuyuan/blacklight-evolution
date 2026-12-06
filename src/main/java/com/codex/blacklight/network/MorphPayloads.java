package com.codex.blacklight.network;

import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/** Network payloads for Live Symbiont Morph control, skill activation, and keybind customization. */
public final class MorphPayloads {
    private MorphPayloads() {}

    public record MorphSkillTriggerPayload(int slotIndex, float chargeRatio) implements CustomPacketPayload {
        public static final Type<MorphSkillTriggerPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "morph_skill_trigger"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MorphSkillTriggerPayload> STREAM_CODEC = StreamCodec.of(
                (b, p) -> {
                    b.writeVarInt(p.slotIndex);
                    b.writeFloat(Float.isFinite(p.chargeRatio) ? Mth.clamp(p.chargeRatio, 0.0F, 1.0F) : 0.0F);
                },
                b -> {
                    int slot = b.readVarInt();
                    float raw = b.readFloat();
                    return new MorphSkillTriggerPayload(slot, Float.isFinite(raw) ? Mth.clamp(raw, 0.0F, 1.0F) : 0.0F);
                });

        public MorphSkillTriggerPayload(int slotIndex) {
            this(slotIndex, 0.0F);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record MorphRebindPayload(int revision, int identityIndex, int skillIndex, int newKeyCode)
            implements CustomPacketPayload {
        public static final Type<MorphRebindPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "morph_rebind"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MorphRebindPayload> STREAM_CODEC = StreamCodec.of(
                (b, p) -> {
                    b.writeVarInt(p.revision);
                    b.writeVarInt(p.identityIndex);
                    b.writeVarInt(p.skillIndex);
                    b.writeInt(p.newKeyCode);
                },
                b -> new MorphRebindPayload(b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record MorphLibraryActionPayload(int revision, int identityIndex, int action)
            implements CustomPacketPayload {
        public static final int ACTION_RANDOMIZE_KEYS = 0;
        public static final int ACTION_TOGGLE_FAVORITE = 1;
        public static final int ACTION_DELETE_ENTRY = 2;

        public static final Type<MorphLibraryActionPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "morph_library_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MorphLibraryActionPayload> STREAM_CODEC = StreamCodec.of(
                (b, p) -> {
                    b.writeVarInt(p.revision);
                    b.writeVarInt(p.identityIndex);
                    b.writeVarInt(p.action);
                },
                b -> new MorphLibraryActionPayload(b.readVarInt(), b.readVarInt(), b.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record MorphBodySyncPayload(UUID playerId, int bodyEntityId) implements CustomPacketPayload {
        public static final Type<MorphBodySyncPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "morph_body_sync"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MorphBodySyncPayload> STREAM_CODEC = StreamCodec.of(
                (b, p) -> {
                    b.writeUUID(p.playerId);
                    b.writeVarInt(p.bodyEntityId);
                },
                b -> new MorphBodySyncPayload(b.readUUID(), b.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record MorphCooldownSyncPayload(int slotIndex, long readyAtTick, int durationTicks)
            implements CustomPacketPayload {
        public MorphCooldownSyncPayload(int slotIndex, long readyAtTick) {
            this(slotIndex, readyAtTick, 0);
        }

        public static final Type<MorphCooldownSyncPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight", "morph_cooldown_sync"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MorphCooldownSyncPayload> STREAM_CODEC = StreamCodec.of(
                (b, p) -> {
                    b.writeVarInt(p.slotIndex);
                    b.writeVarLong(p.readyAtTick);
                    b.writeVarInt(Math.max(0, p.durationTicks));
                },
                b -> new MorphCooldownSyncPayload(
                        Mth.clamp(b.readVarInt(), -1, 5),
                        Math.max(0L, b.readVarLong()),
                        Math.max(0, b.readVarInt())));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
