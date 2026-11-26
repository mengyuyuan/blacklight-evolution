package com.codex.blacklight.client;

import com.codex.blacklight.config.BattlefieldVisualConfig;
import com.codex.blacklight.network.TheaterSkylinePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Low-frequency distance-delayed muffled spatial battlefield soundscape (artillery rumbles,
 * distant city clashes, eerie red-zone ambience). Zero cost when toggled OFF or muted.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class DistantBattleAudio {
    private static int cooldownTicks;

    private DistantBattleAudio() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused()) return;
        if (!BattlefieldVisualConfig.distantAudioActive()) {
            cooldownTicks = 0;
            return;
        }
        var skyline = CityMassingData.skyline();
        if (skyline == null || skyline.hotspots().isEmpty()) return;

        if (cooldownTicks > 0) {
            cooldownTicks--;
            return;
        }
        // Pick a distant active combat hotspot (70..900 blocks away)
        TheaterSkylinePayload.Hotspot chosen = null;
        double bestDist = Double.MAX_VALUE;
        for (var spot : skyline.hotspots()) {
            double dist = Math.hypot(spot.x() - mc.player.getX(), spot.z() - mc.player.getZ());
            if (dist >= 70.0 && dist <= 900.0 && dist < bestDist) {
                bestDist = dist;
                chosen = spot;
            }
        }
        if (chosen == null) {
            cooldownTicks = 80;
            return;
        }

        float volScale = BattlefieldVisualConfig.DISTANT_AUDIO_VOLUME.get().floatValue();
        float distAtten = (float) Math.clamp(1.0 - (bestDist - 70.0) / 850.0, 0.12, 0.72);
        float vol = Math.clamp(0.32F * distAtten * volScale, 0.02F, 0.45F);
        // Project sound source 28 blocks along direction toward the distant district for stereo spatial cue
        double dx = chosen.x() - mc.player.getX();
        double dz = chosen.z() - mc.player.getZ();
        double len = Math.max(1.0, Math.hypot(dx, dz));
        double sx = mc.player.getX() + (dx / len) * 28.0;
        double sy = mc.player.getY() + 8.0;
        double sz = mc.player.getZ() + (dz / len) * 28.0;

        if (chosen.kind() == TheaterSkylinePayload.HOTSPOT_ARTILLERY || chosen.kind() == TheaterSkylinePayload.HOTSPOT_BATTLE_SMOKE) {
            mc.level.playLocalSound(sx, sy, sz, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.AMBIENT,
                    vol, 0.42F + mc.level.random.nextFloat() * 0.18F, true);
            cooldownTicks = 90 + mc.level.random.nextInt(110);
        } else {
            mc.level.playLocalSound(sx, sy, sz, SoundEvents.WARDEN_HEARTBEAT, SoundSource.AMBIENT,
                    vol * 0.7F, 0.55F + mc.level.random.nextFloat() * 0.15F, true);
            cooldownTicks = 130 + mc.level.random.nextInt(120);
        }
    }
}
