package com.codex.blacklight.config;
import net.minecraftforge.common.ForgeConfigSpec;
/** Local display only: never used by damage, healing or server-side progression. */
public final class PassiveHudConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.IntValue SLOW_FRAME_MS;
    public static final ForgeConfigSpec.BooleanValue SHOW_ZONE;
    public static final ForgeConfigSpec.DoubleValue HEALTH_X,HEALTH_Y;
    public static final ForgeConfigSpec.BooleanValue CINEMATIC_COMBAT,FULLSCREEN_MENU_CURSOR,SKY_EFFECTS,APEX_MEMORY_CAPTIONS;
    public static final ForgeConfigSpec.DoubleValue CINEMATIC_STRENGTH, CAMERA_SHAKE, MOTION_BLUR, EXTRA_EFFECTS, DYNAMIC_AUDIO;
    public static final ForgeConfigSpec.EnumValue<CameraPreset> CAMERA_PRESET;
    public static final ForgeConfigSpec.DoubleValue CAMERA_FOV;
    public static final ForgeConfigSpec.BooleanValue CAMERA_EXECUTION,CAMERA_DEPTH;
    public static final ForgeConfigSpec.IntValue SHADER_MOB_SHADOW_DISTANCE;
    static {
        var b = new ForgeConfigSpec.Builder();
        SHOW_ZONE=b.comment("Show the server-owned infection zone label. Display only.").define("showInfectionZone",true);
        HEALTH_X = b.comment("Health HUD horizontal placement, 0 = left, 1 = right.").defineInRange("healthHudX",0D,0D,1D);
        HEALTH_Y = b.comment("Health HUD vertical placement, 0 = top, 1 = bottom.").defineInRange("healthHudY",0D,0D,1D);
        CINEMATIC_COMBAT=b.comment("Local hit accents: impact flash, zoom blur, colour split, red vignette and FOV punch. Display only.").define("cinematicCombat",true);
        CINEMATIC_STRENGTH=b.comment("Strength of the local hit accents. Also scaled by vanilla Screen Effect and FOV Effect sliders.").defineInRange("cinematicStrength",1D,.25D,1.5D);
        FULLSCREEN_MENU_CURSOR=b.comment("Draw a software cursor in fullscreen menus, for drivers that hide the native pointer. Windowed mode and camera controls keep their native cursor behavior.").define("fullscreenMenuCursor",true);
        SKY_EFFECTS=b.comment("Render Apex infected sky dome, eclipse clouds, horizon fog tint and sky spore particles. Display only.").define("skyEffects",true);
        APEX_MEMORY_CAPTIONS=b.comment("Brief New York memory captions at each sky stage. Hidden-sky warnings still work when off.").define("apexMemoryCaptions",true);
        CAMERA_PRESET=b.comment("Local camera intensity. OFF keeps movement, targeting and collision handling.").defineEnum("cameraPreset",CameraPreset.STANDARD);
        CAMERA_FOV=b.comment("Additional combat and traversal lens response.").defineInRange("cameraFov",1D,0D,1D);
        CAMERA_EXECUTION=b.comment("Automatic third-person composition for a paired action.").define("cameraExecution",true);
        CAMERA_DEPTH=b.comment("Optional depth of field in supported third-person shots.").define("cameraDepth",false);
        CAMERA_SHAKE=b.comment("Shake from strikes, movement and executions.").defineInRange("cameraShake",0.75D,0D,1D);
        MOTION_BLUR=b.comment("Directional speed and impact blur.").defineInRange("motionBlur",0.75D,0D,1D);
        EXTRA_EFFECTS=b.comment("Strength of ambient and secondary combat effects.").defineInRange("extraEffects",1D,0D,1D);
        DYNAMIC_AUDIO=b.comment("Local wind, sub impacts and reflections.").defineInRange("dynamicAudio",0.75D,0D,1D);
        SHADER_MOB_SHADOW_DISTANCE=b.comment(
                "Local mob shadow range in blocks for Iris/Oculus. 0 keeps the pack setting.",
                "Affects ordinary mobs from all mods. Players, mounts, bosses and large mobs keep their shadows.",
                "普通生物光影投影距离，单位为格。0 沿用光影包设置。游戏内用 /blshadow 调整。")
                .defineInRange("shaderMobShadowDistance",0,0,256);
        SLOW_FRAME_MS = b.comment("Local slow event summaries in latest.log, milliseconds. Set 0 to disable.",
                "客户端慢帧诊断阈值（毫秒），仅记录到本机日志。设为 0 关闭。")
                .defineInRange("slowFrameThresholdMs",50,0,5000);
        SPEC = b.build();
    }
    private PassiveHudConfig() {}
    public static boolean apexMemoryCaptions(){return !SPEC.isLoaded()||APEX_MEMORY_CAPTIONS.get();}
    public static boolean skyEffectsEnabled(){return !SPEC.isLoaded()||SKY_EFFECTS.get();}
    public static void cycleCinematicStrength(){double v=CINEMATIC_STRENGTH.get();CINEMATIC_STRENGTH.set(v<.6?.75:v<.9?1:v<1.15?1.25:.5);SPEC.save();}
}
