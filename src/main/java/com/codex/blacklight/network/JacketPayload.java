package com.codex.blacklight.network;

import net.minecraft.network.FriendlyByteBuf;
import com.codex.blacklight.forge.codec.StreamCodec;
import com.codex.blacklight.forge.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 0 clears the public jacket. 1 and 2 are the two hood states. No target id is accepted. */
public record JacketPayload(int choice) implements CustomPacketPayload {
    public static final Type<JacketPayload> TYPE=new Type<>(new ResourceLocation("blacklight","jacket"));
    public static final StreamCodec<FriendlyByteBuf,JacketPayload> STREAM_CODEC=StreamCodec.of(
            (buffer,value)->buffer.writeByte(value.choice),buffer->new JacketPayload(buffer.readUnsignedByte()));
    public static boolean valid(int choice){return choice>=0&&choice<=2;}
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
