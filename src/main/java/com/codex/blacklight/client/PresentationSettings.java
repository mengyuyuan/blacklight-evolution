package com.codex.blacklight.client;

import com.codex.blacklight.config.PassiveHudConfig;
import com.codex.blacklight.config.CameraPreset;
import net.minecraft.network.chat.Component;
import net.minecraftforge.common.ForgeConfigSpec;

/** Client settings only. No packet or server state is changed by the menu. */
public final class PresentationSettings {
    private PresentationSettings() {}

    private static ForgeConfigSpec.DoubleValue option(String id) {
        return switch (id) {
            case "camera_fov" -> PassiveHudConfig.CAMERA_FOV;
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

    public static CameraPreset preset(){
        return PassiveHudConfig.SPEC.isLoaded()?PassiveHudConfig.CAMERA_PRESET.get():CameraPreset.STANDARD;
    }
    public static Component presetLabel(){
        return Component.translatable("setting.blacklight.camera_preset."+preset().name().toLowerCase(java.util.Locale.ROOT));
    }
    public static boolean cycleCamera(String id){
        if(!PassiveHudConfig.SPEC.isLoaded())return false;
        switch(id){
            case "camera_preset" -> PassiveHudConfig.CAMERA_PRESET.set(preset().next());
            case "camera_execution" -> PassiveHudConfig.CAMERA_EXECUTION.set(!PassiveHudConfig.CAMERA_EXECUTION.get());
            case "camera_depth" -> PassiveHudConfig.CAMERA_DEPTH.set(!PassiveHudConfig.CAMERA_DEPTH.get());
            default -> {return false;}
        }
        PassiveHudConfig.SPEC.save();
        return true;
    }
    public static float shake(){
        return (float)preset().scale(PassiveHudConfig.SPEC.isLoaded()?PassiveHudConfig.CAMERA_SHAKE.get():.75);
    }
    public static double fov(){
        return preset().scale(PassiveHudConfig.SPEC.isLoaded()?PassiveHudConfig.CAMERA_FOV.get():1);
    }
    public static boolean execution(){
        return preset().active(!PassiveHudConfig.SPEC.isLoaded()||PassiveHudConfig.CAMERA_EXECUTION.get());
    }
    public static boolean depth(){
        return preset().active(PassiveHudConfig.SPEC.isLoaded()&&PassiveHudConfig.CAMERA_DEPTH.get());
    }
    public static float blur() { return PassiveHudConfig.SPEC.isLoaded() ? PassiveHudConfig.MOTION_BLUR.get().floatValue() : 0.75F; }
    public static float effects() { return PassiveHudConfig.SPEC.isLoaded() ? PassiveHudConfig.EXTRA_EFFECTS.get().floatValue() : 1F; }
    public static float audio() { return PassiveHudConfig.SPEC.isLoaded() ? PassiveHudConfig.DYNAMIC_AUDIO.get().floatValue() : 0.75F; }
}
