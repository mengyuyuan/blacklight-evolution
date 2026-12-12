package com.codex.blacklight.client;

import com.codex.blacklight.client.camera.GoddessExecutionCamera;
import com.codex.blacklight.client.camera.HydraCinematicCamera;
import com.codex.blacklight.client.camera.PrototypeChaseCamera;
import com.codex.blacklight.client.renderer.CombatImpactRenderer;
import com.codex.blacklight.client.renderer.ConsumeExteriorWrap;
import com.codex.blacklight.client.renderer.ConsumeStrikeEffects;
import com.codex.blacklight.client.renderer.ContactTerrainDebris;
import com.codex.blacklight.client.renderer.AuthoredInfectionParts;
import com.codex.blacklight.client.renderer.GreeneMoltRenderer;
import com.codex.blacklight.client.renderer.InfectedWoundTextures;
import com.codex.blacklight.client.renderer.TerrainRipple;
import com.codex.blacklight.client.renderer.WallRunStreamlineRenderer;
import com.codex.blacklight.client.renderer.WhipTetherRenderer;
import com.codex.blacklight.combat.GoddessEncounter;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Releases static client-side world and entity caches on disconnect or client world unload. */
@Mod.EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class ClientSessionCleanup {
    private ClientSessionCleanup() {}

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        clearAll();
        AuthoredInfectionParts.reload();
        InfectedWoundTextures.reload();
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide()) return;
        clearAll();
    }

    public static void clearAll() {
        SupremeHunterBossBar.clearClientState();
        ConsumeStrikeEffects.clearClientState();
        CombatImpactRenderer.clearClientState();
        com.codex.blacklight.client.renderer.CityImpactVisuals.clearClientState();
        com.codex.blacklight.client.audio.MovementAudio.clear();
        TerrainRipple.clearClientState();
        WhipTetherRenderer.clearClientState();
        ConsumeExteriorWrap.clearClientState();
        GoddessExecutionCamera.clearClientState();
        WallRunStreamlineRenderer.clearClientState();
        com.codex.blacklight.client.renderer.GlideTrailRenderer.clearClientState();
        ClientLandingVisuals.clearClientState();
        GreeneMoltRenderer.clearClientState();
        HydraCinematicCamera.clearClientState();
        ContactTerrainDebris.clear();
        GoddessEncounter.clearAllClientTrackers();
        PrototypeChaseCamera.clearClientState();
        ShaderPackCompat.clearClientState();
        com.codex.blacklight.client.camera.ClientDevastatorCamera.clearClientState();
        com.codex.blacklight.client.camera.SourceCameraViewport.clearClientState();
        BlockThrowCamera.clearClientState();
        PrototypeHealthHud.clearClientState();
        ClientBlockThrowInput.clearClientState();
        ClientWeaponCombat.clearClientState();
        GazeInput.clearClientState();
        ClientCarryPlacement.clearClientState();
        ClientConsumeActor.clearClientState();
        ClientConsumeVictim.clearClientState();
        ClientDevastatorMovement.clearClientState();
        ClientTerrainGrab.clearClientState();
        ClientTargetLock.clearClientState();
        ClientBlockThrowAim.clearClientState();
        com.codex.blacklight.client.renderer.SpiderPainEffect.reset();
        com.codex.blacklight.client.renderer.DevastatorEffectRenderer.clearClientState();
        com.codex.blacklight.client.renderer.InfectionCombatVisuals.clearClientState();
        com.codex.blacklight.client.camera.OpeningAwakeningCamera.clearClientState();
        ApexClientState.clearClientState();
        ClientOutbreakTuning.clearClientState();
        ClientMorphState.clearClientState();
        MorphKeyRouter.clearClientState();
        com.codex.blacklight.client.camera.PrototypeModeCamera.clearClientState();
        com.codex.blacklight.client.renderer.WoundBlood.clearClientState();
        com.codex.blacklight.client.renderer.DismemberVisuals.clearClientState();
        com.codex.blacklight.client.renderer.AdaptiveRagdoll.invalidateModels();
        com.codex.blacklight.client.renderer.PigRagdoll.clearClientState();
        com.codex.blacklight.client.animation.ImpactRagdoll.clearClientState();
        com.codex.blacklight.client.renderer.AnatomicalTissue.clearClientState();
        CombatCinematics.close();
        ClientEntityTracker.clearClientState();
        ClientSharedDepthBuffer.release();
    }
}
