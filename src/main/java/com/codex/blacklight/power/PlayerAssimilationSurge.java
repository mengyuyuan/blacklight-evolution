package com.codex.blacklight.power;

import com.codex.blacklight.forge.codec.ByteBufCodecs;
import com.codex.blacklight.forge.codec.StreamCodec;
import com.codex.blacklight.util.MathCompat;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.FriendlyByteBuf;

/** Temporary combat & mobility surge granted after consuming another player. */
public record PlayerAssimilationSurge(long expiresAt, int tier, int stolenEp, String victimName) {
    public static final PlayerAssimilationSurge EMPTY = new PlayerAssimilationSurge(0L, 0, 0, "");

    public static final Codec<PlayerAssimilationSurge> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.LONG.optionalFieldOf("expires_at", 0L).forGetter(PlayerAssimilationSurge::expiresAt),
            Codec.INT.optionalFieldOf("tier", 0).forGetter(PlayerAssimilationSurge::tier),
            Codec.INT.optionalFieldOf("stolen_ep", 0).forGetter(PlayerAssimilationSurge::stolenEp),
            Codec.STRING.optionalFieldOf("victim_name", "").forGetter(PlayerAssimilationSurge::victimName)
    ).apply(i, PlayerAssimilationSurge::new));

    public static final StreamCodec<FriendlyByteBuf, PlayerAssimilationSurge> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_LONG, PlayerAssimilationSurge::expiresAt,
            ByteBufCodecs.VAR_INT, PlayerAssimilationSurge::tier,
            ByteBufCodecs.VAR_INT, PlayerAssimilationSurge::stolenEp,
            ByteBufCodecs.STRING_UTF8, PlayerAssimilationSurge::victimName,
            PlayerAssimilationSurge::new);

    public PlayerAssimilationSurge {
        tier = MathCompat.clamp(tier, 0, 3);
        stolenEp = Math.max(0, stolenEp);
        victimName = victimName == null ? "" : victimName;
    }

    public boolean active(long now) {
        return tier > 0 && expiresAt > now;
    }

    public int remainingTicks(long now) {
        return active(now) ? (int) Math.min(Integer.MAX_VALUE, expiresAt - now) : 0;
    }

    public int remainingSeconds(long now) {
        int ticks = remainingTicks(now);
        return ticks <= 0 ? 0 : (ticks + 19) / 20;
    }

    public double damageBonus() {
        return switch (tier) {
            case 3 -> 0.35D;
            case 2 -> 0.25D;
            case 1 -> 0.15D;
            default -> 0.0D;
        };
    }

    public double speedBonus() {
        return switch (tier) {
            case 3 -> 0.22D;
            case 2 -> 0.16D;
            case 1 -> 0.10D;
            default -> 0.0D;
        };
    }

    public double baseHealthBonus() {
        return switch (tier) {
            case 3 -> 12.0D;
            case 2 -> 8.0D;
            case 1 -> 4.0D;
            default -> 0.0D;
        };
    }

    public double armorBonus() {
        return switch (tier) {
            case 3 -> 6.0D;
            case 2 -> 4.0D;
            case 1 -> 2.0D;
            default -> 0.0D;
        };
    }
}
