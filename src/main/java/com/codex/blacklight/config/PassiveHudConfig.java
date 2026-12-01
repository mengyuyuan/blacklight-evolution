package com.codex.blacklight.config;
import net.neoforged.neoforge.common.ModConfigSpec;
/** Local display only: never used by damage, healing or server-side progression. */
public final class PassiveHudConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue SHOW_ZONE;
    public static final ModConfigSpec.DoubleValue HEALTH_X,HEALTH_Y;
    public static final ModConfigSpec.BooleanValue CINEMATIC_COMBAT,FULLSCREEN_MENU_CURSOR;
    public static final ModConfigSpec.DoubleValue CINEMATIC_STRENGTH;
    public static final ModConfigSpec.BooleanValue DISTANT_CROWD_MODELS;
    public static final ModConfigSpec.BooleanValue SHOW_KEYBIND_HINTS;
    static {
        var b = new ModConfigSpec.Builder();
        SHOW_ZONE=b.comment("Show the server-owned infection zone label. Display only.").define("showInfectionZone",true);
        HEALTH_X = b.comment("Health HUD horizontal placement, 0 = left, 1 = right.").defineInRange("healthHudX",0D,0D,1D);
        HEALTH_Y = b.comment("Health HUD vertical placement, 0 = top, 1 = bottom.").defineInRange("healthHudY",0D,0D,1D);
        CINEMATIC_COMBAT=b.comment("Local hit accents: impact flash, zoom blur, colour split, red vignette and FOV punch. Display only.").define("cinematicCombat",true);
        CINEMATIC_STRENGTH=b.comment("Strength of the local hit accents. Also scaled by vanilla Screen Effect and FOV Effect sliders.").defineInRange("cinematicStrength",1D,.25D,1.5D);
        FULLSCREEN_MENU_CURSOR=b.comment("Draw a software cursor in fullscreen menus, for drivers that hide the native pointer. Windowed mode and camera controls keep their native cursor behavior.").define("fullscreenMenuCursor",true);
        DISTANT_CROWD_MODELS=b.comment("Use low-detail bodies for distant ordinary infected and soldiers in battles of 128 or more.").define("distantCrowdModels",true);
        SHOW_KEYBIND_HINTS=b.comment("Show GTA-style contextual keybind hints in the corner matching your current vehicle, firearm, prototype or command mode. Toggle anytime with F9.").define("showKeybindHints",true);
        BattlefieldVisualConfig.define(b);
        SPEC = b.build();
    }
    private PassiveHudConfig() {}
    public static void cycleCinematicStrength(){double v=CINEMATIC_STRENGTH.get();CINEMATIC_STRENGTH.set(v<.6?.75:v<.9?1:v<1.15?1.25:.5);SPEC.save();}
}
