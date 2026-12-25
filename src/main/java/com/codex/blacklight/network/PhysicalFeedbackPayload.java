package com.codex.blacklight.network;

import com.codex.blacklight.BlacklightNeoMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Small server-to-client impulse used for camera and FOV feedback. */
public record PhysicalFeedbackPayload(Effect effect, float intensity) implements CustomPacketPayload {
    public static final Type<PhysicalFeedbackPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(BlacklightNeoMod.MOD_ID, "physical_feedback"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PhysicalFeedbackPayload> STREAM_CODEC =
            StreamCodec.of(PhysicalFeedbackPayload::encode, PhysicalFeedbackPayload::decode);

    public PhysicalFeedbackPayload {
        if (!Float.isFinite(intensity)) intensity = 0.0F;
        intensity = Math.max(0.0F, Math.min(1.75F, intensity));
    }

    private static void encode(RegistryFriendlyByteBuf buffer, PhysicalFeedbackPayload payload) {
        buffer.writeVarInt(payload.effect.ordinal());
        buffer.writeFloat(payload.intensity);
    }

    private static PhysicalFeedbackPayload decode(RegistryFriendlyByteBuf buffer) {
        return new PhysicalFeedbackPayload(Effect.byId(buffer.readVarInt()), buffer.readFloat());
    }

    public boolean combatImpact() {
        return effect.combatImpact();
    }

    public int lateralSign() {
        return effect.lateralSign();
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public enum Effect {
        JUMP_LAUNCH,
        AIR_DASH,
        LIGHT_LANDING,
        HEAVY_LANDING,
        DEVASTATING_LANDING,
        CLAW_HIT,
        CLAW_HEAVY,
        GROUND_SPIKE,
        SPRINT_COLLISION,
        SPRINT_START,
        WALL_RUN_START,
        WALL_MANTLE,
        BLADE_CUT,
        BLADE_RETURN,
        BLADE_HEAVY,
        BOSS_ARMOR, BOSS_HIT, BOSS_WEAK, BOSS_BREAK, BOSS_STRIKE,
        // Append only: existing enum ordinals are network identifiers.
        CLAW_RETURN,
        HAMMER_IMPACT,
        HAMMER_SLAM,
        MUSCLE_IMPACT,
        UPPERCUT_LAUNCH,
        WHIP_SNAP,
        WHIP_RETURN_SNAP,
        CHARGE_SURGE,
        SHIELD_PARRY,
        SHIELD_BRACE,
        SPINE_SHOT_LEFT,
        SPINE_SHOT_RIGHT,
        SPINE_VOLLEY,

        // Delayed and environmental impacts can arrive during an unrelated stroke.
        // Keep IDs append-only and the original VarInt + float layout on the wire.
        WEB_PULL(WHIP_RETURN_SNAP),
        WEB_TEAR(WHIP_SNAP),
        HOST_RUPTURE(HAMMER_IMPACT),
        REMOTE_SLAM(HAMMER_SLAM),
        WAVE_LIFT(UPPERCUT_LAUNCH),
        BODY_COLLISION(CLAW_HEAVY),
        HULL_BODY(MUSCLE_IMPACT),
        HULL_BLOCK(HAMMER_IMPACT);

        private final Effect pattern;

        Effect() { this.pattern = this; }
        Effect(Effect pattern) { this.pattern = pattern; }
        public Effect pattern() { return pattern; }

        public boolean combatImpact() {
            return switch (pattern) {
                case CLAW_HIT, CLAW_HEAVY, CLAW_RETURN,
                     GROUND_SPIKE,
                     BLADE_CUT, BLADE_RETURN, BLADE_HEAVY,
                     BOSS_ARMOR, BOSS_HIT, BOSS_WEAK, BOSS_BREAK, BOSS_STRIKE,
                     HAMMER_IMPACT, HAMMER_SLAM, MUSCLE_IMPACT, UPPERCUT_LAUNCH,
                     WHIP_SNAP, WHIP_RETURN_SNAP,
                     SHIELD_PARRY, SHIELD_BRACE,
                     SPINE_SHOT_LEFT, SPINE_SHOT_RIGHT, SPINE_VOLLEY -> true;
                default -> false;
            };
        }

        public int lateralSign() {
            // Delayed impacts have no anatomical left/right side on the current swing.
            return switch (this) {
                case BLADE_RETURN, CLAW_RETURN, WHIP_RETURN_SNAP, SPINE_SHOT_LEFT -> -1;
                case BLADE_CUT, BLADE_HEAVY, CLAW_HIT, CLAW_HEAVY,
                     HAMMER_IMPACT, MUSCLE_IMPACT, WHIP_SNAP, SPINE_SHOT_RIGHT -> 1;
                default -> 0;
            };
        }

        private static Effect byId(int id) {
            Effect[] values = values();
            return id >= 0 && id < values.length ? values[id] : LIGHT_LANDING;
        }
    }
}
