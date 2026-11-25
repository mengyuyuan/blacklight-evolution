package com.codex.blacklight.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** One local front, not one network message per marching body. */
public record HordeVistaPayload(ResourceLocation dimension,BlockPos center,long seed,int engaged,int approaching) implements CustomPacketPayload {
    public static final Type<HordeVistaPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight","horde_vista"));
    public static final StreamCodec<RegistryFriendlyByteBuf,HordeVistaPayload> CODEC=StreamCodec.of(
            (b,p)->{b.writeResourceLocation(p.dimension);b.writeBlockPos(p.center);b.writeLong(p.seed);b.writeVarInt(p.engaged);b.writeVarInt(p.approaching);},
            b->new HordeVistaPayload(b.readResourceLocation(),b.readBlockPos(),b.readLong(),b.readVarInt(),b.readVarInt()));
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
