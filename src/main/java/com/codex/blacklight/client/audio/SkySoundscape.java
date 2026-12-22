package com.codex.blacklight.client.audio;

import com.codex.blacklight.client.PresentationSettings;
import com.codex.blacklight.client.camera.CosmicOpeningTimeline;
import com.codex.blacklight.config.PassiveHudConfig;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;

/** Local, non-looping stems. Only our own instances are stopped on a cut or on exit. */
public final class SkySoundscape {
    private static final List<SoundInstance> OPENING = new ArrayList<>(6);
    private static SoundInstance transition;

    private SkySoundscape() {}

    private static SoundInstance play(String clip, float gain, boolean overhead) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("blacklight", "sky." + clip);
        // Listener-relative mono for the pull. Stereo stems stay fixed across camera cuts.
        SoundInstance sound = new SimpleSoundInstance(id, SoundSource.AMBIENT, gain, 1,
                SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE,
                overhead ? -0.48 : 0, overhead ? 0.82 : 0, overhead ? -0.32 : 0, true);
        Minecraft.getInstance().getSoundManager().play(sound);
        return sound;
    }

    public static void opening(int tick) {
        String stem = switch (tick) {
            case 0 -> "telemetry";
            case CosmicOpeningTimeline.OVERVIEW_END_TICKS -> "approach";
            case CosmicOpeningTimeline.METEOR_IMPACT_TICKS -> "contact";
            case CosmicOpeningTimeline.SUN_END_TICKS -> "umbra";
            case CosmicOpeningTimeline.MOON_END_TICKS -> "orbit";
            case CosmicOpeningTimeline.EARTH_END_TICKS -> "return";
            default -> null;
        };
        if (stem == null) return;
        float gain = 0.80F * PresentationSettings.audio();
        if (gain > 0) OPENING.add(play(stem, gain, false));
    }

    public static void stopOpening() {
        if (OPENING.isEmpty()) return;
        var manager = Minecraft.getInstance().getSoundManager();
        OPENING.forEach(manager::stop);
        OPENING.clear();
    }

    public static void stage(int stage) {
        stopStage();
        if (!PassiveHudConfig.skyEffectsEnabled() || PresentationSettings.audio() <= 0) return;
        transition = play("stage_" + stage, 0.82F * PresentationSettings.audio(), stage == 4);
    }

    public static void stopStage() {
        if (transition != null) {
            Minecraft.getInstance().getSoundManager().stop(transition);
            transition = null;
        }
    }
}
