package com.codex.blacklight.config;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Pure client-side battlefield spectacle and City Massing LOD settings,
 * persisted inside blacklight-client.toml under [battlefieldVisuals].
 * Supports instant hot-toggle and true zero-cost GPU/simulation release when disabled.
 */
public final class BattlefieldVisualConfig {
    public enum QualityPreset { OFF, MINIMAL, BALANCED, HIGH, CINEMATIC, CUSTOM }
    public enum MassingMode { AUTO, FORCE_ON, OFF }
    public enum DhPolicy { AUTO_COMPAT, DYNAMIC_WAR_ONLY, DISABLE_BRIDGE }

    public static ModConfigSpec.EnumValue<QualityPreset> PRESET;
    public static ModConfigSpec.EnumValue<MassingMode> MASSING_MODE;
    public static ModConfigSpec.IntValue MASSING_DISTANCE;
    public static ModConfigSpec.BooleanValue LIVING_SKYLINE_LIGHTS;
    public static ModConfigSpec.BooleanValue SKYLINE_WAR_ENABLED;
    public static ModConfigSpec.BooleanValue SKYLINE_SMOKE_SPORE;
    public static ModConfigSpec.BooleanValue SKYLINE_TRACERS_LIGHTS;
    public static ModConfigSpec.BooleanValue DISTANT_AUDIO_ENABLED;
    public static ModConfigSpec.DoubleValue DISTANT_AUDIO_VOLUME;
    public static ModConfigSpec.BooleanValue CROWD_PROXY_ENABLED;
    public static ModConfigSpec.IntValue CROWD_PROXY_CAP;
    public static ModConfigSpec.BooleanValue FAR_BILLBOARD_ENABLED;
    public static ModConfigSpec.BooleanValue MEGA_SIEGE_ENABLED;
    public static ModConfigSpec.IntValue MEGA_SIEGE_CAP;
    public static ModConfigSpec.BooleanValue ATMOSPHERE_SKY_FOG;
    public static ModConfigSpec.BooleanValue ATMOSPHERE_POST_GRADE;
    public static ModConfigSpec.DoubleValue ATMOSPHERE_POST_STRENGTH;
    public static ModConfigSpec.EnumValue<DhPolicy> DH_POLICY;

    private static final List<Runnable> LISTENERS = new CopyOnWriteArrayList<>();

    private BattlefieldVisualConfig() {}

    public static void define(ModConfigSpec.Builder b) {
        b.push("battlefieldVisuals");
        PRESET = b.comment("Master visual quality preset: OFF, MINIMAL, BALANCED (default), HIGH, CINEMATIC, or CUSTOM.")
                .defineEnum("preset", QualityPreset.BALANCED);
        MASSING_MODE = b.comment("Offline City Massing LOD mode: AUTO (yields to Distant Horizons when installed), FORCE_ON, or OFF.")
                .defineEnum("cityMassingMode", MassingMode.AUTO);
        MASSING_DISTANCE = b.comment("Maximum City Massing LOD skyline render distance in blocks (256-1600).")
                .defineInRange("cityMassingDistance", 1280, 256, 1600);
        LIVING_SKYLINE_LIGHTS = b.comment("Enable district-linked procedural window lights, aviation beacons, blackout darkness, and red-zone fire glow.")
                .define("livingSkylineLights", true);
        SKYLINE_WAR_ENABLED = b.comment("Master toggle for Tier 3 full-city macro battlefield effects.")
                .define("skylineWarEnabled", true);
        SKYLINE_SMOKE_SPORE = b.comment("Render distant battle smoke plumes, white artillery flares, and red-zone spore haze.")
                .define("skylineSmokeAndSpore", true);
        SKYLINE_TRACERS_LIGHTS = b.comment("Render cross-city naval/artillery tracer arcs and distant patrolling searchlight helicopters.")
                .define("skylineTracersAndSearchlights", true);
        DISTANT_AUDIO_ENABLED = b.comment("Play distance-delayed muffled artillery rumbles, air-raid tension, and distant horde ambience.")
                .define("distantBattleAudio", true);
        DISTANT_AUDIO_VOLUME = b.comment("Volume scale for distant battlefield soundscape (0.0-1.0).")
                .defineInRange("distantBattleAudioVolume", 0.75D, 0.0D, 1.0D);
        CROWD_PROXY_ENABLED = b.comment("Enable Tier 1 mid-range client-side batched low-poly crowd proxies (zero server TPS cost).")
                .define("crowdProxyEnabled", true);
        CROWD_PROXY_CAP = b.comment("Maximum mid-range batched crowd proxy figures (0-2500).")
                .defineInRange("crowdProxyCap", 600, 0, 2500);
        FAR_BILLBOARD_ENABLED = b.comment("Enable Tier 2 far-range animated flipbook cluster ribbons (140-450 blocks).")
                .define("farBillboardEnabled", true);
        MEGA_SIEGE_ENABLED = b.comment("Enable GPU-batched Fortress Mega-Siege horde waves & climbing body pyramids (zero server TPS cost).")
                .define("megaSiegeEnabled", true);
        MEGA_SIEGE_CAP = b.comment("Maximum GPU-batched Fortress Mega-Siege horde silhouettes (0-20000: BALANCED=3500, HIGH=10000, CINEMATIC=20000).")
                .defineInRange("megaSiegeCap", 3500, 0, 20000);
        ATMOSPHERE_SKY_FOG = b.comment("Enable Red/Yellow/Green crisis-stage dynamic sky and distance fog tinting.")
                .define("atmosphereSkyFog", true);
        ATMOSPHERE_POST_GRADE = b.comment("Enable lightweight crisis atmospheric PostChain grading (routes through ShaderPackCompat, yields to vision modes).")
                .define("atmospherePostGrade", true);
        ATMOSPHERE_POST_STRENGTH = b.comment("Intensity of lightweight crisis atmospheric PostChain grading (0.0-1.0).")
                .defineInRange("atmospherePostStrength", 0.65D, 0.0D, 1.0D);
        DH_POLICY = b.comment("Distant Horizons soft-compatibility mode: AUTO_COMPAT (recommended), DYNAMIC_WAR_ONLY, or DISABLE_BRIDGE.")
                .defineEnum("distantHorizonsPolicy", DhPolicy.AUTO_COMPAT);
        b.pop();
    }

    public static void addChangeListener(Runnable listener) {
        if (listener != null) LISTENERS.add(listener);
    }

    public static void notifyChanged() {
        for (var listener : LISTENERS) {
            try { listener.run(); } catch (Throwable ignored) {}
        }
    }

    /** Pure preset snapshot so unit tests and the in-game settings screen share identical defaults. */
    public record PresetValues(
            MassingMode massingMode,
            int massingDistance,
            boolean livingLights,
            boolean skylineWar,
            boolean smokeSpore,
            boolean tracersLights,
            boolean distantAudio,
            double audioVolume,
            boolean crowdProxy,
            int crowdCap,
            boolean farBillboard,
            boolean skyFog,
            boolean postGrade,
            double postStrength) {}

    public static PresetValues valuesFor(QualityPreset preset) {
        return switch (preset) {
            case OFF -> new PresetValues(MassingMode.OFF, 512, false, false, false, false, false, 0.0, false, 0, false, false, false, 0.0);
            case MINIMAL -> new PresetValues(MassingMode.AUTO, 768, false, true, true, false, false, 0.5, false, 0, false, true, false, 0.0);
            case BALANCED, CUSTOM -> new PresetValues(MassingMode.AUTO, 1280, true, true, true, true, true, 0.75, true, 600, true, true, true, 0.65);
            case HIGH -> new PresetValues(MassingMode.AUTO, 1440, true, true, true, true, true, 0.85, true, 1500, true, true, true, 0.80);
            case CINEMATIC -> new PresetValues(MassingMode.AUTO, 1600, true, true, true, true, true, 1.0, true, 2500, true, true, true, 1.0);
        };
    }

    public static boolean isLoaded() {
        return PRESET != null && PassiveHudConfig.SPEC != null && PassiveHudConfig.SPEC.isLoaded();
    }

    public static void applyPreset(QualityPreset preset) {
        if (preset == null || preset == QualityPreset.CUSTOM || !isLoaded()) return;
        var v = valuesFor(preset);
        PRESET.set(preset);
        MASSING_MODE.set(v.massingMode());
        MASSING_DISTANCE.set(v.massingDistance());
        LIVING_SKYLINE_LIGHTS.set(v.livingLights());
        SKYLINE_WAR_ENABLED.set(v.skylineWar());
        SKYLINE_SMOKE_SPORE.set(v.smokeSpore());
        SKYLINE_TRACERS_LIGHTS.set(v.tracersLights());
        DISTANT_AUDIO_ENABLED.set(v.distantAudio());
        DISTANT_AUDIO_VOLUME.set(v.audioVolume());
        CROWD_PROXY_ENABLED.set(v.crowdProxy());
        CROWD_PROXY_CAP.set(v.crowdCap());
        FAR_BILLBOARD_ENABLED.set(v.farBillboard());
        MEGA_SIEGE_ENABLED.set(megaSiegeCapFor(preset) > 0);
        MEGA_SIEGE_CAP.set(megaSiegeCapFor(preset));
        ATMOSPHERE_SKY_FOG.set(v.skyFog());
        ATMOSPHERE_POST_GRADE.set(v.postGrade());
        ATMOSPHERE_POST_STRENGTH.set(v.postStrength());
        PassiveHudConfig.SPEC.save();
        notifyChanged();
    }

    public static void markCustom(boolean saveToDisk) {
        if (!isLoaded()) return;
        PRESET.set(QualityPreset.CUSTOM);
        if (saveToDisk) PassiveHudConfig.SPEC.save();
        notifyChanged();
    }

    public static void markCustomAndSave() {
        markCustom(true);
    }

    public static void saveIfLoaded() {
        if (isLoaded()) PassiveHudConfig.SPEC.save();
    }

    public static int megaSiegeCapFor(QualityPreset preset) {
        if (preset == null) return 3500;
        return switch (preset) {
            case OFF, MINIMAL -> 0;
            case BALANCED, CUSTOM -> 3500;
            case HIGH -> 10000;
            case CINEMATIC -> 20000;
        };
    }

    public static boolean megaSiegeActive() {
        return isLoaded() && PRESET.get() != QualityPreset.OFF
                && MEGA_SIEGE_ENABLED.get() && MEGA_SIEGE_CAP.get() > 0;
    }

    public static boolean anyBattlefieldVisualEnabled() {
        if (!isLoaded()) return false;
        if (PRESET.get() == QualityPreset.OFF) return false;
        return MASSING_MODE.get() != MassingMode.OFF
                || SKYLINE_WAR_ENABLED.get()
                || CROWD_PROXY_ENABLED.get()
                || FAR_BILLBOARD_ENABLED.get()
                || (MEGA_SIEGE_ENABLED.get() && MEGA_SIEGE_CAP.get() > 0)
                || ATMOSPHERE_SKY_FOG.get()
                || ATMOSPHERE_POST_GRADE.get();
    }

    public static boolean smokeSporeActive() {
        return isLoaded() && PRESET.get() != QualityPreset.OFF
                && SKYLINE_WAR_ENABLED.get() && SKYLINE_SMOKE_SPORE.get();
    }

    public static boolean tracersAndLightsActive() {
        return isLoaded() && PRESET.get() != QualityPreset.OFF
                && SKYLINE_WAR_ENABLED.get() && SKYLINE_TRACERS_LIGHTS.get();
    }

    public static boolean distantAudioActive() {
        return isLoaded() && PRESET.get() != QualityPreset.OFF
                && SKYLINE_WAR_ENABLED.get()
                && DISTANT_AUDIO_ENABLED.get() && DISTANT_AUDIO_VOLUME.get() > 0.01D;
    }
}
