package com.codex.blacklight.client;

import com.codex.blacklight.config.PassiveHudConfig;
import net.minecraftforge.common.ForgeConfigSpec;

/** Client settings only. No packet or server state is changed by the menu. */
public final class PresentationSettings {
    private PresentationSettings() {}

    private static ForgeConfigSpec.DoubleValue option(String id) {
        return switch (id) {
            case "camera_shake" -> PassiveHudConfig.CAMERA_SHAKE;
            case "motion_blur" -> PassiveHudConfig.MOTION_BLUR;
            case "extra_effects" -> PassiveHudConfig.EXTRA_EFFECTS;
            case "dynamic_audio" -> PassiveHudConfig.DYNAMIC_AUDIO;
            default -> null;
        };
    }

    public static boolean local(String id) { return option(id) != null; }
    public static long percent(String id) { return Math.round(option(id).get() * 100); }

    public static void cycle(String id) {
        var value = option(id);
        if (value == null || !PassiveHudConfig.SPEC.isLoaded()) return;
        int step = (int)Math.round(value.get() * 4);
        value.set(((step + 1) % 5) * .25);
        PassiveHudConfig.SPEC.save();
    }

    public static float shake() { return PassiveHudConfig.SPEC.isLoaded() ? PassiveHudConfig.CAMERA_SHAKE.get().floatValue() : 0.75F; }
    public static float blur() { return PassiveHudConfig.SPEC.isLoaded() ? PassiveHudConfig.MOTION_BLUR.get().floatValue() : 0.75F; }
    public static float effects() { return PassiveHudConfig.SPEC.isLoaded() ? PassiveHudConfig.EXTRA_EFFECTS.get().floatValue() : 1F; }
    public static float audio() { return PassiveHudConfig.SPEC.isLoaded() ? PassiveHudConfig.DYNAMIC_AUDIO.get().floatValue() : 0.75F; }
}
