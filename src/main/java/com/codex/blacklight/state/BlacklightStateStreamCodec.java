package com.codex.blacklight.state;

import java.math.BigInteger;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

/** Kept separate so plain JVM tests for progression state do not need Minecraft networking classes. */
public final class BlacklightStateStreamCodec {
    public static final StreamCodec<RegistryFriendlyByteBuf, BlacklightState> CODEC = new StreamCodec<>() {
        @Override
        public BlacklightState decode(RegistryFriendlyByteBuf buffer) {
            return new BlacklightState(
                    buffer.readBoolean(),
                    readBiomass(buffer),
                    buffer.readVarInt(),
                    buffer.readVarInt(),
                    buffer.readUtf(32),
                    buffer.readUtf(128),
                    buffer.readBoolean(),
                    buffer.readVarInt(),
                    buffer.readVarInt(),
                    buffer.readVarInt(),
                    buffer.readBoolean(),
                    buffer.readVarInt()
            );
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buffer, BlacklightState state) {
            buffer.writeBoolean(state.isInfected());
            writeBiomass(buffer,state.biomassBalance());
            buffer.writeVarInt(state.getEvolutionPoints());
            buffer.writeVarInt(state.getUnlockedMask());
            buffer.writeUtf(state.getActivePower().id(), 32);
            buffer.writeUtf(state.getDisguiseIdentity(), 128);
            buffer.writeBoolean(state.isDisguised());
            buffer.writeVarInt(state.getAlert());
            buffer.writeVarInt(state.getClawUpgradeMask());
            buffer.writeVarInt(state.getMovementUpgradeMask());
            buffer.writeBoolean(state.isPrototypeMode());
            buffer.writeVarInt(state.getCombatSkillMask());
        }
    };

    // Existing non-negative VarInts remain byte-for-byte compatible. A negative
    // sentinel introduces an exact magnitude only for a balance above 2^31-1.
    static void writeBiomass(net.minecraft.network.FriendlyByteBuf buffer,BigInteger value) {
        if(value.bitLength()<=31) buffer.writeVarInt(value.intValue());
        else {
            buffer.writeVarInt(-1);
            buffer.writeByteArray(value.toByteArray());
        }
    }

    static BigInteger readBiomass(net.minecraft.network.FriendlyByteBuf buffer) {
        int code=buffer.readVarInt();
        if(code>=0) return BigInteger.valueOf(code);
        if(code!=-1) throw new IllegalArgumentException("Unknown biomass encoding");
        int length=buffer.readVarInt();
        if(length<1 || length>buffer.readableBytes()) throw new IllegalArgumentException("Invalid biomass size");
        byte[] magnitude=new byte[length];
        buffer.readBytes(magnitude);
        return new BigInteger(1,magnitude);
    }

    private BlacklightStateStreamCodec() {
    }
}
