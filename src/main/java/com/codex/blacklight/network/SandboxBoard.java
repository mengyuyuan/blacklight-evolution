package com.codex.blacklight.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record SandboxBoard(int stage, BlockPos at, String state, long time) implements CustomPacketPayload {
    public static final Type<SandboxBoard> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight","sandbox_board"));
    public static final StreamCodec<FriendlyByteBuf,SandboxBoard> CODEC=StreamCodec.of((b,p)->{
        b.writeInt(p.stage);b.writeBlockPos(p.at);b.writeUtf(p.state,32);b.writeLong(p.time);
    },b->new SandboxBoard(b.readInt(),b.readBlockPos(),b.readUtf(32),b.readLong()));
    public Type<SandboxBoard> type(){return TYPE;}
}
