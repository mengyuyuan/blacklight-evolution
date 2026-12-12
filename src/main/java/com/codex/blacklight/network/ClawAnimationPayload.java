package com.codex.blacklight.network;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.animation.PlayerAction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server acknowledgement that starts the server-approved visual action for the actor and nearby observers. */
public record ClawAnimationPayload(int entityId, Animation animation) implements CustomPacketPayload {
    public ClawAnimationPayload(Animation animation) {
        this(-1, animation);
    }

    public static final Type<ClawAnimationPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(BlacklightNeoMod.MOD_ID, "claw_animation"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ClawAnimationPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT,
                    ClawAnimationPayload::entityId,
                    ByteBufCodecs.VAR_INT.map(Animation::byId, Animation::id),
                    ClawAnimationPayload::animation,
                    ClawAnimationPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public enum Animation {
        TRANSFORM(0),
        AUTO_1(1),
        AUTO_2(2),
        AUTO_3(3),
        GROUND_SPIKE(4),
        SPRINT_ATTACK(5),
        DASHING_SLICE(6),
        CHARGED_JUMP(7);

        private final int id;

        Animation(int id) {
            this.id = id;
        }

        public int id() {
            return id;
        }

        public static Animation byId(int id) {
            return switch (id) {
                case 1 -> AUTO_1;
                case 2 -> AUTO_2;
                case 3 -> AUTO_3;
                case 4 -> GROUND_SPIKE;
                case 5 -> SPRINT_ATTACK;
                case 6 -> DASHING_SLICE;
                case 7 -> CHARGED_JUMP;
                default -> TRANSFORM;
            };
        }

        public static Animation from(
                PlayerAction accessor) {
            if (accessor == PlayerAction.TRANSFORM_CLAWS) return TRANSFORM;
            if (accessor == PlayerAction.CLAW_AUTO_1) return AUTO_1;
            if (accessor == PlayerAction.CLAW_AUTO_2) return AUTO_2;
            if (accessor == PlayerAction.CLAW_AUTO_3) return AUTO_3;
            if (accessor == PlayerAction.CLAW_GROUNDSPIKE) return GROUND_SPIKE;
            if (accessor == PlayerAction.CLAW_SPRINT_ATTACK) return SPRINT_ATTACK;
            if (accessor == PlayerAction.CLAW_DASHING_SLICE) return DASHING_SLICE;
            if (accessor == PlayerAction.CHARGED_JUMP) return CHARGED_JUMP;
            return null;
        }
    }
}
