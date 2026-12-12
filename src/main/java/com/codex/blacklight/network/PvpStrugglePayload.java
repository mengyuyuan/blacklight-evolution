package com.codex.blacklight.network;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.forge.CustomPacketPayload;
import com.codex.blacklight.forge.codec.StreamCodec;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

/** C2S jump struggle input while held by another player in PvP consume HOLD stages. */
public record PvpStrugglePayload() implements CustomPacketPayload {
    public static final PvpStrugglePayload INSTANCE = new PvpStrugglePayload();
    public static final Type<PvpStrugglePayload> TYPE = new Type<>(
            new ResourceLocation(BlacklightNeoMod.MOD_ID, "pvp_struggle"));
    public static final StreamCodec<FriendlyByteBuf, PvpStrugglePayload> STREAM_CODEC =
            StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
