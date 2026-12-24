package com.codex.blacklight.client.audio;

import com.codex.blacklight.client.PresentationSettings;
import com.codex.blacklight.registry.ModWeaponSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;

/** Only client-observed sounds. Gameplay and damage cues remain server-side. */
public final class ActionAudio {
    private ActionAudio() {}

    public static void lock(boolean switched) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || mc.level == null || mc.isPaused()) return;
        float gain = PresentationSettings.audio();
        if (gain <= 0) return;
        var sound = ModWeaponSounds.event(switched ? "focus.switch" : "focus.lock");
        if (sound != null) mc.getSoundManager().play(
                net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(sound, 1F, .41F * gain));
    }

    public static void wing(Player player, String cue, float volume, float pitch) {
        if (player.isSilent() || player.isSpectator()) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()
                || player.distanceToSqr(mc.gameRenderer.getMainCamera().getPosition()) > 24*24) return;
        float gain = PresentationSettings.audio();
        if (gain <= 0) return;
        var sound = ModWeaponSounds.event(cue);
        if (sound != null) player.level().playLocalSound(player.getX(), player.getY(), player.getZ(),
                sound, SoundSource.PLAYERS, volume * gain, pitch, false);
    }
}
