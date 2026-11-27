package com.codex.blacklight.client;

import com.codex.blacklight.config.BattlefieldVisualConfig;
import com.codex.blacklight.network.TheaterSkylinePayload;
import java.util.ArrayDeque;
import java.util.Deque;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Low-frequency distance-delayed muffled spatial battlefield soundscape (artillery rumbles,
 * distant city clashes, eerie red-zone ambience). Zero cost when toggled OFF or muted.
 * Projects directional emitters safely inside Minecraft's 16-block attenuation sphere (~6.7m)
 * while preserving distance-scaled loudness and realistic propagation delay.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class DistantBattleAudio {
    public static final double PROXY_HORIZ_DIST = 6.5;
    public static final double PROXY_VERT_OFFSET = 1.5;
    public static final double CLOSE_BRIDGE_MIN_DIST = 36.0;
    public static final double MIN_BATTLE_DIST = 70.0;
    public static final double MAX_BATTLE_DIST = 900.0;
    public static final double SOUND_BLOCKS_PER_TICK = 24.0;

    /** Smooth mid-range audio crossfade volume across [36..70)m eliminating the close/far soundscape dead-zone. */
    public static float closeBridgeVolume(double dist, float volScale) {
        if (dist < CLOSE_BRIDGE_MIN_DIST || dist >= MIN_BATTLE_DIST) return 0.0F;
        float ramp = (float) ((dist - CLOSE_BRIDGE_MIN_DIST) / (MIN_BATTLE_DIST - CLOSE_BRIDGE_MIN_DIST));
        return Math.clamp(0.28F * ramp * Math.clamp(volScale, 0.0F, 1.0F), 0.0F, 0.32F);
    }

    public record SpatialCue(double x, double y, double z, double emitterDist, float volume, int delayTicks) {}
    private record PendingCue(long playAtTick, double spotX, double spotZ, boolean artillery, float volScale, float pitch) {}

    private static int cooldownTicks;
    private static final Deque<PendingCue> PENDING = new ArrayDeque<>();
    private static Object lastWorld;

    private DistantBattleAudio() {}

    /** Pure directional audio projector: keeps emitter strictly < 16m for OpenAL audibility while preserving stereo direction, distance attenuation, and acoustic delay. */
    public static SpatialCue computeSpatialCue(double playerX, double playerY, double playerZ,
                                               double spotX, double spotZ, float volScale) {
        double dx = spotX - playerX;
        double dz = spotZ - playerZ;
        double dist = Math.hypot(dx, dz);
        double len = Math.max(1.0, dist);
        double sx = playerX + (dx / len) * PROXY_HORIZ_DIST;
        double sy = playerY + PROXY_VERT_OFFSET;
        double sz = playerZ + (dz / len) * PROXY_HORIZ_DIST;
        double emitterDist = Math.sqrt((sx - playerX) * (sx - playerX)
                + (sy - playerY) * (sy - playerY) + (sz - playerZ) * (sz - playerZ));
        float distAtten = (float) Math.clamp(1.0 - (dist - MIN_BATTLE_DIST) / 850.0, 0.14, 0.78);
        float vol = Math.clamp(0.45F * distAtten * Math.clamp(volScale, 0.0F, 1.0F), 0.03F, 0.65F);
        int delayTicks = Math.clamp((int) Math.round(dist / SOUND_BLOCKS_PER_TICK), 3, 38);
        return new SpatialCue(sx, sy, sz, emitterDist, vol, delayTicks);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        PENDING.clear();
        cooldownTicks = 0;
        lastWorld = null;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused()) return;
        if (mc.level != lastWorld) {
            PENDING.clear();
            cooldownTicks = 0;
            lastWorld = mc.level;
        }
        if (!BattlefieldVisualConfig.distantAudioActive()) {
            cooldownTicks = 0;
            PENDING.clear();
            return;
        }
        long now = mc.level.getGameTime();
        while (!PENDING.isEmpty() && PENDING.peekFirst().playAtTick() <= now) {
            var cue = PENDING.removeFirst();
            // Project relative to LIVE player position on dequeue so fast-moving/gliding players never outrun the 16m attenuation sphere.
            SpatialCue live = computeSpatialCue(mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                    cue.spotX(), cue.spotZ(), cue.volScale());
            float vol = cue.artillery() ? live.volume() : live.volume() * 0.72F;
            mc.level.playLocalSound(live.x(), live.y(), live.z(),
                    cue.artillery() ? SoundEvents.LIGHTNING_BOLT_THUNDER : SoundEvents.WARDEN_HEARTBEAT,
                    SoundSource.AMBIENT, vol, cue.pitch(), false);
        }

        var skyline = CityMassingData.skyline();
        if (skyline == null || skyline.hotspots().isEmpty()) return;

        if (cooldownTicks > 0) {
            cooldownTicks--;
            return;
        }
        // Pick nearest active combat hotspot across [36..900]m (smoothly bridging 36..70m into >=70m distant artillery).
        TheaterSkylinePayload.Hotspot chosen = null;
        double bestDist = Double.MAX_VALUE;
        for (var spot : skyline.hotspots()) {
            double dist = Math.hypot(spot.x() - mc.player.getX(), spot.z() - mc.player.getZ());
            if (dist >= CLOSE_BRIDGE_MIN_DIST && dist <= MAX_BATTLE_DIST && dist < bestDist) {
                bestDist = dist;
                chosen = spot;
            }
        }
        if (chosen == null) {
            cooldownTicks = 80;
            return;
        }

        float volScale = BattlefieldVisualConfig.DISTANT_AUDIO_VOLUME.get().floatValue();
        if (bestDist < MIN_BATTLE_DIST) {
            float bridgeVol = closeBridgeVolume(bestDist, volScale);
            if (bridgeVol > 0.01F) {
                SpatialCue live = computeSpatialCue(mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                        chosen.x(), chosen.z(), volScale);
                mc.level.playLocalSound(live.x(), live.y(), live.z(),
                        SoundEvents.GENERIC_EXPLODE.value(),
                        SoundSource.AMBIENT, bridgeVol, 0.65F + mc.level.random.nextFloat() * 0.25F, false);
            }
            cooldownTicks = 65 + mc.level.random.nextInt(70);
            return;
        }
        SpatialCue cue = computeSpatialCue(mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                chosen.x(), chosen.z(), volScale);
        boolean artillery = chosen.kind() == TheaterSkylinePayload.HOTSPOT_ARTILLERY
                || chosen.kind() == TheaterSkylinePayload.HOTSPOT_BATTLE_SMOKE;
        float pitch = artillery
                ? (0.42F + mc.level.random.nextFloat() * 0.18F)
                : (0.55F + mc.level.random.nextFloat() * 0.15F);
        if (PENDING.size() < 8) {
            PENDING.addLast(new PendingCue(now + cue.delayTicks(), chosen.x(), chosen.z(), artillery, volScale, pitch));
        }
        cooldownTicks = artillery ? (90 + mc.level.random.nextInt(110)) : (130 + mc.level.random.nextInt(120));
    }
}
