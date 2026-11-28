package com.codex.blacklight.city;

import com.codex.blacklight.client.CityMassingData;
import com.codex.blacklight.client.CityMassingRenderer;
import com.codex.blacklight.client.CrisisAtmosphereSystem;
import com.codex.blacklight.client.CrowdProxySimulation;
import com.codex.blacklight.client.DistantHorizonsCompat;
import com.codex.blacklight.client.ShaderPackCompat;
import com.codex.blacklight.config.BattlefieldVisualConfig;
import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.network.BattlefieldVisualSubPayload;
import com.codex.blacklight.network.SwarmFormationPayload;
import com.codex.blacklight.network.TheaterSkylinePayload;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.state.EvolutionMilestones;
import com.codex.blacklight.swarm.SwarmController;
import com.codex.blacklight.swarm.SwarmFormationPlanner;
import com.mojang.blaze3d.platform.NativeImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Isolated real-graphics client verification probe for swarm.35 R3 review fixes:
 * - P1-09: Isolated skyline depth + 3-cycle repeated OFF hot-toggle starting from genuinely allocated VBO + TextureTarget + PostChain
 * - P1-10: 8-chunk render distance, 4-frame controlled GPU pixel-diff occlusion test (100m foreground wall vs 110m background smoke)
 * - P1-11: Stationary empty-skyline buildCount invariance
 * - Perf 01: 10 consecutive identical TheaterSkylinePayload snapshots => 0 extra VBO uploads & 0 extra crowd rebuilds
 * - Perf 04: Real non-FakePlayer singleplayer ServerPlayer C2S subscription ON vs OFF packet & build counts
 * - Perf 06: Real C2S SwarmFormationPayload wire transmission (sent==1, received==1, accepted==8, 8/8 snapped slots, 1 wild rejected)
 */
final class VisualReviewProbe {
    private static int phase;
    private static int frames;
    private static int waitFrames;
    private static int toggleCycle;
    private static int stationaryBaseBuilds = -1;
    private static int stationaryBaseUploads = -1;
    private static int perfBaseUploads;
    private static int perfBaseCrowdRebuilds;
    private static int perfBaseDistrictRev;
    private static int perfBaseHotspotRev;
    private static int stableLastUploads = -1;
    private static int stableStreak;
    private static int emptyLastBuilds = -1;
    private static int emptyStableStreak;
    private static final List<String> log = new ArrayList<>();
    private static volatile boolean teleported;
    private static volatile boolean corridorCleared;
    private static volatile boolean wallBuilt;
    private static volatile boolean corridorReopened;

    // Controlled 4-frame center-patch pixel snapshots for P1-10 GPU occlusion proof
    private static int[] patchNoWallNoSmoke;
    private static int[] patchNoWallWithSmoke;
    private static int[] patchWallNoSmoke;

    // Live singleplayer network verification state (Perf 04 & Perf 06)
    private static volatile boolean netStepDone;
    private static volatile String netStepError;
    private static volatile List<Integer> formationAllIds;
    private static volatile List<BlacklightCommonInfected> formationOwnedEntities;
    private static volatile BlacklightCommonInfected formationWildEntity;
    private static volatile BlockPos formationStart;
    private static volatile BlockPos formationEnd;

    private record PixelDiff(int totalPixels, int changedPixels, double meanAbsRgbDiff, double maxChannelDiff) {}

    private VisualReviewProbe() {}

    static boolean tick(Minecraft mc, Path directory) throws Exception {
        if (++frames > 2800) {
            throw new AssertionError("VisualReviewProbe timeout at phase=" + phase + " log=" + log);
        }
        if (mc.player == null || mc.getSingleplayerServer() == null) return false;
        if (netStepError != null) {
            throw new AssertionError("Server probe failure at phase=" + phase + ": " + netStepError + " log=" + log);
        }

        if (phase == 0) {
            CommandUiReview.verifyDesktop(mc);
            mc.getSoundManager().updateSourceVolume(net.minecraft.sounds.SoundSource.MASTER, 0.0F);
            mc.options.pauseOnLostFocus = false;
            mc.options.renderDistance().set(8);
            mc.options.cloudStatus().set(CloudStatus.OFF);
            BattlefieldVisualConfig.applyPreset(BattlefieldVisualConfig.QualityPreset.BALANCED);
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            server.execute(() -> {
                var p = server.getPlayerList().getPlayer(id);
                var sandbox = server.getLevel(CrisisDistrict.SANDBOX);
                if (p != null && sandbox != null) {
                    p.setGameMode(GameType.CREATIVE);
                    p.getAbilities().flying = true;
                    p.onUpdateAbilities();
                    sandbox.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
                    sandbox.setWeatherParameters(12000, 0, false, false);
                    // Pause background server skyline pushes while visual probe injects deterministic fixtures
                    TheaterSkylineSync.setSubscribed(id, false);
                    p.teleportTo(sandbox, 670.5, 118.0, 920.5, 180.0F, 8.0F);
                    sandbox.setDayTime(18000L);
                    teleported = true;
                }
            });
            phase = 1;
            waitFrames = 0;
            return false;
        }

        // Phase 1: Wait for Futian SANDBOX arrival, push Stage 5 red-zone crisis skyline so VBO + TextureTarget + PostChain ALL allocate
        if (phase == 1) {
            if (!teleported || mc.player.level().dimension() != CrisisDistrict.SANDBOX) return false;
            injectCrisisSkyline(mc, 5, TheaterSkylinePayload.DISTRICT_RED, 670, 920 - 110);
            if (++waitFrames < 45) return false;
            boolean hasVbo = CityMassingRenderer.hasAllocatedBuffer();
            boolean hasRt = CityMassingRenderer.hasAllocatedRenderTarget();
            boolean hasPost = CrisisAtmosphereSystem.hasAllocatedChain();
            boolean hasMega = com.codex.blacklight.client.MegaSiegeHordeRenderer.hasAllocatedBuffer();
            int megaCount = com.codex.blacklight.client.MegaSiegeSimulation.activeCount();
            if (!(hasVbo && hasRt && hasPost && hasMega && megaCount > 0) && waitFrames < 140) return false;
            log.add("alloc_initial hasVbo=" + hasVbo + " hasTarget=" + hasRt + " hasPostChain=" + hasPost
                    + " hasMegaVbo=" + hasMega + " megaCount=" + megaCount
                    + " quads=" + CityMassingRenderer.lastQuadCount()
                    + " builds=" + CityMassingRenderer.buildCount()
                    + " uploads=" + CityMassingRenderer.uploadCount());
            if (!hasVbo || !hasRt || !hasPost || !hasMega || megaCount <= 0) {
                throw new AssertionError("Expected all GPU resources (including MegaSiege) allocated before OFF hot-toggle: " + log.getLast());
            }
            screenshot(mc, directory, "r3-crisis-sandbox-vanilla");
            perfBaseUploads = CityMassingRenderer.uploadCount();
            perfBaseCrowdRebuilds = CrowdProxySimulation.rebuildCount();
            phase = 2;
            waitFrames = 0;
            return false;
        }

        // Phase 2 (Perf 01): Settle 8-chunk streaming, then send 10 consecutive identical snapshots -> 0 rebuilds/uploads
        if (phase == 2) {
            if (waitFrames == 0) {
                int curUp = CityMassingRenderer.uploadCount();
                if (curUp == stableLastUploads) {
                    stableStreak++;
                } else {
                    stableLastUploads = curUp;
                    stableStreak = 0;
                }
                if (stableStreak < 15 && frames < 400) return false;
                if (mc.level.getGameTime() % 40 > 15) return false;
                injectCrisisSkyline(mc, 5, TheaterSkylinePayload.DISTRICT_RED, 670, 920 - 110);
                waitFrames = 1;
                return false;
            }
            if (waitFrames == 2) {
                perfBaseUploads = CityMassingRenderer.uploadCount();
                perfBaseCrowdRebuilds = CrowdProxySimulation.rebuildCount();
                perfBaseDistrictRev = CityMassingData.districtColorRevision();
                perfBaseHotspotRev = CityMassingData.frontHotspotsRevision();
                for (int i = 0; i < 10; i++) {
                    injectCrisisSkyline(mc, 5, TheaterSkylinePayload.DISTRICT_RED, 670, 920 - 110);
                }
            }
            if (++waitFrames < 12) return false;
            int uploadDelta = CityMassingRenderer.uploadCount() - perfBaseUploads;
            int crowdDelta = CrowdProxySimulation.rebuildCount() - perfBaseCrowdRebuilds;
            int distRevDelta = CityMassingData.districtColorRevision() - perfBaseDistrictRev;
            int hotRevDelta = CityMassingData.frontHotspotsRevision() - perfBaseHotspotRev;
            log.add("perf01_identical_10_snapshots distRevDelta=" + distRevDelta + " hotRevDelta=" + hotRevDelta
                    + " uploadDelta=" + uploadDelta + " crowdRebuildDelta=" + crowdDelta);
            if (distRevDelta != 0 || hotRevDelta != 0 || uploadDelta != 0 || crowdDelta != 0) {
                throw new AssertionError("Identical snapshots caused redundant rebuilds: " + log.getLast());
            }
            toggleCycle = 0;
            BattlefieldVisualConfig.applyPreset(BattlefieldVisualConfig.QualityPreset.OFF);
            phase = 3;
            waitFrames = 0;
            return false;
        }

        // Phase 3: Repeated OFF -> BALANCED -> OFF hot-toggle (3 full cycles from allocated state)
        if (phase == 3) {
            if (++waitFrames < 12) return false;
            boolean offVbo = CityMassingRenderer.hasAllocatedBuffer();
            boolean offRt = CityMassingRenderer.hasAllocatedRenderTarget();
            boolean offPost = CrisisAtmosphereSystem.hasAllocatedChain();
            boolean offMega = com.codex.blacklight.client.MegaSiegeHordeRenderer.hasAllocatedBuffer();
            int offMegaCount = com.codex.blacklight.client.MegaSiegeSimulation.activeCount();
            log.add("hot_toggle_cycle_" + toggleCycle + "_OFF hasVbo=" + offVbo + " hasTarget=" + offRt + " hasPostChain=" + offPost
                    + " hasMegaVbo=" + offMega + " megaCount=" + offMegaCount
                    + " crowdActive=" + CrowdProxySimulation.activeCount());
            if (offVbo || offRt || offPost || offMega || offMegaCount != 0 || CrowdProxySimulation.activeCount() != 0) {
                throw new AssertionError("GPU/crowd resources leaked after OFF toggle: " + log.getLast());
            }
            if (toggleCycle == 0) {
                screenshot(mc, directory, "r3-crisis-sandbox-off");
            }
            toggleCycle++;
            if (toggleCycle >= 3) {
                BattlefieldVisualConfig.applyPreset(BattlefieldVisualConfig.QualityPreset.BALANCED);
                phase = 5;
                waitFrames = 0;
                return false;
            }
            BattlefieldVisualConfig.applyPreset(BattlefieldVisualConfig.QualityPreset.BALANCED);
            phase = 4;
            waitFrames = 0;
            return false;
        }

        // Phase 4: Re-allocate all resources before next OFF toggle cycle
        if (phase == 4) {
            injectCrisisSkyline(mc, 5, TheaterSkylinePayload.DISTRICT_RED, 670, 920 - 110);
            if (++waitFrames < 20) return false;
            boolean onVbo = CityMassingRenderer.hasAllocatedBuffer();
            boolean onRt = CityMassingRenderer.hasAllocatedRenderTarget();
            boolean onPost = CrisisAtmosphereSystem.hasAllocatedChain();
            boolean onMega = com.codex.blacklight.client.MegaSiegeHordeRenderer.hasAllocatedBuffer();
            int onMegaCount = com.codex.blacklight.client.MegaSiegeSimulation.activeCount();
            if (!(onVbo && onRt && onPost && onMega && onMegaCount > 0) && waitFrames < 90) return false;
            log.add("hot_toggle_cycle_" + toggleCycle + "_REALLOC hasVbo=" + onVbo + " hasTarget=" + onRt + " hasPostChain=" + onPost
                    + " hasMegaVbo=" + onMega + " megaCount=" + onMegaCount);
            if (!onVbo || !onRt || !onPost || !onMega || onMegaCount <= 0) {
                throw new AssertionError("Failed to reallocate GPU resources (including MegaSiege) on BALANCED toggle: " + log.getLast());
            }
            BattlefieldVisualConfig.applyPreset(BattlefieldVisualConfig.QualityPreset.OFF);
            phase = 3;
            waitFrames = 0;
            return false;
        }

        // Phase 5: Prepare P1-10 controlled 4-frame pixel-diff occlusion test (clear corridor, no wall first)
        if (phase == 5) {
            log.add("post_3cycle_balanced shaderCompatActive=" + ShaderPackCompat.active()
                    + " dhCompatInstalled=" + DistantHorizonsCompat.installed()
                    + " massingActive=" + CityMassingRenderer.isActiveNow());
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            server.execute(() -> {
                var p = server.getPlayerList().getPlayer(id);
                var sandbox = server.getLevel(CrisisDistrict.SANDBOX);
                if (p != null && sandbox != null) {
                    // Re-pause background server skyline sync (Phase 3's BALANCED toggle re-subscribed C2S) so Phases 60-63 & 7 stay deterministic.
                    TheaterSkylineSync.setSubscribed(id, false);
                    // Elevate to y=148 above all surrounding rooftops so the 100m sightline corridor to z=810 is 100% open sky!
                    p.teleportTo(sandbox, 670.5, 148.0, 920.5, 180.0F, 0.0F);
                    sandbox.setDayTime(18000L);
                    for (int x = 640; x <= 700; x++) {
                        for (int y = 122; y <= 178; y++) {
                            sandbox.setBlockAndUpdate(new BlockPos(x, y, 820), Blocks.AIR.defaultBlockState());
                        }
                    }
                    corridorCleared = true;
                }
            });
            phase = 60;
            waitFrames = 0;
            return false;
        }

        // Phase 60 (Frame A): No wall + Smoke OFF baseline
        if (phase == 60) {
            if (!corridorCleared) return false;
            injectDepthSkyline(mc, false);
            if (++waitFrames < 20) return false;
            patchNoWallNoSmoke = captureCenterPatch(mc, null, null);
            phase = 61;
            waitFrames = 0;
            return false;
        }

        // Phase 61 (Frame B): No wall + 110m Red-Spore Smoke ON -> MUST show strong visible smoke pixel diff!
        if (phase == 61) {
            injectDepthSkyline(mc, true);
            if (++waitFrames < 18) return false;
            patchNoWallWithSmoke = captureCenterPatch(mc, directory, "r3-depth-smoke110-no-wall");
            PixelDiff noWallDiff = comparePatches(patchNoWallWithSmoke, patchNoWallNoSmoke);
            log.add(String.format(Locale.ROOT,
                    "p1_10_no_wall_smoke_control renderDist=%d smokeZ=810 playerZ=%d totalPx=%d changedPx=%d meanAbsRgb=%.3f maxDiff=%.1f",
                    mc.options.getEffectiveRenderDistance(), Math.round(mc.player.getZ()),
                    noWallDiff.totalPixels(), noWallDiff.changedPixels(), noWallDiff.meanAbsRgbDiff(), noWallDiff.maxChannelDiff()));
            if (noWallDiff.changedPixels() < 150 || noWallDiff.meanAbsRgbDiff() < 1.5) {
                throw new AssertionError("Control frame failed to render visible 110m smoke plume before wall: " + log.getLast());
            }
            // Now build the solid 100m foreground obsidian wall at z=820
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var sandbox = server.getLevel(CrisisDistrict.SANDBOX);
                if (sandbox != null) {
                    for (int x = 640; x <= 700; x++) {
                        for (int y = 122; y <= 178; y++) {
                            sandbox.setBlockAndUpdate(new BlockPos(x, y, 820), Blocks.OBSIDIAN.defaultBlockState());
                        }
                    }
                    wallBuilt = true;
                }
            });
            phase = 62;
            waitFrames = 0;
            return false;
        }

        // Phase 62 (Frame C): 100m Obsidian Wall + Smoke OFF baseline
        if (phase == 62) {
            if (!wallBuilt) return false;
            injectDepthSkyline(mc, false);
            if (++waitFrames < 35) return false;
            patchWallNoSmoke = captureCenterPatch(mc, null, null);
            phase = 63;
            waitFrames = 0;
            return false;
        }

        // Phase 63 (Frame D): 100m Obsidian Wall + 110m Smoke ON -> MUST show 0 bleed-through pixels behind the wall!
        if (phase == 63) {
            injectDepthSkyline(mc, true);
            if (++waitFrames < 18) return false;
            int[] patchWallWithSmoke = captureCenterPatch(mc, directory, "r3-depth-wall100-smoke110-8chunks");
            PixelDiff wallSmokeDiff = comparePatches(patchWallWithSmoke, patchWallNoSmoke);
            PixelDiff wallVsNoWall = comparePatches(patchWallWithSmoke, patchNoWallWithSmoke);
            log.add(String.format(Locale.ROOT,
                    "p1_10_wall100_smoke110_occlusion renderDist=%d wallZ=820 smokeZ=810 totalPx=%d bleedPx=%d bleedMeanRgb=%.4f bleedMax=%.1f wallVsNoWallChangedPx=%d",
                    mc.options.getEffectiveRenderDistance(),
                    wallSmokeDiff.totalPixels(), wallSmokeDiff.changedPixels(), wallSmokeDiff.meanAbsRgbDiff(),
                    wallSmokeDiff.maxChannelDiff(), wallVsNoWall.changedPixels()));
            if (wallSmokeDiff.changedPixels() > 0 || wallSmokeDiff.meanAbsRgbDiff() > 0.5) {
                throw new AssertionError("110m smoke bled through 100m obsidian foreground wall: " + log.getLast());
            }
            if (wallVsNoWall.changedPixels() < 150) {
                throw new AssertionError("100m obsidian wall did not visibly replace smoke control frame: " + log.getLast());
            }

            // Proceed to Phase 64 (R4 far-clip boundary proof): 605m smoke BEYOND far=512m at renderDist=8 behind the 100m wall!
            phase = 64;
            waitFrames = 0;
            return false;
        }

        // Phase 64 (Frame E): 100m Obsidian Wall + 605m Beyond-Far Smoke ON (z=315, > far=512m) -> MUST show 0 bleed-through!
        if (phase == 64) {
            injectFarDepthSkyline(mc, true);
            if (++waitFrames < 18) return false;
            int[] patchWallWithFarSmoke = captureCenterPatch(mc, directory, "r4-depth-wall100-smoke605-beyond-far");
            PixelDiff farWallDiff = comparePatches(patchWallWithFarSmoke, patchWallNoSmoke);
            log.add(String.format(Locale.ROOT,
                    "p1_10_wall100_smoke605_beyond_far_occlusion renderDist=%d wallZ=820 smokeZ=315 totalPx=%d bleedPx=%d bleedMeanRgb=%.4f bleedMax=%.1f",
                    mc.options.getEffectiveRenderDistance(),
                    farWallDiff.totalPixels(), farWallDiff.changedPixels(), farWallDiff.meanAbsRgbDiff(), farWallDiff.maxChannelDiff()));
            if (farWallDiff.changedPixels() > 0 || farWallDiff.meanAbsRgbDiff() > 0.5) {
                throw new AssertionError("605m beyond-far smoke bled through 100m obsidian foreground wall: " + log.getLast());
            }
            // Now remove the obsidian wall so Phase 65 proves the 605m beyond-far smoke IS visibly rendered against sky via GL_DEPTH_CLAMP!
            corridorReopened = false;
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var sandbox = server.getLevel(CrisisDistrict.SANDBOX);
                if (sandbox != null) {
                    for (int x = 640; x <= 700; x++) {
                        for (int y = 122; y <= 178; y++) {
                            sandbox.setBlockAndUpdate(new BlockPos(x, y, 820), Blocks.AIR.defaultBlockState());
                        }
                    }
                    corridorReopened = true;
                }
            });
            phase = 65;
            waitFrames = 0;
            return false;
        }

        // Phase 65: Wait until client chunks ACTUALLY finish remeshing the removed obsidian wall back to clean sky (smoke OFF == patchNoWallNoSmoke)!
        if (phase == 65) {
            if (!corridorReopened) return false;
            injectFarDepthSkyline(mc, false);
            if (!mc.level.getBlockState(new BlockPos(670, 148, 820)).isAir()) return false;
            if (++waitFrames < 15) return false;
            int[] reopenedClean = captureCenterPatch(mc, null, null);
            PixelDiff cleanCheck = comparePatches(reopenedClean, patchNoWallNoSmoke);
            if (cleanCheck.changedPixels() > 0 && waitFrames < 90) return false;
            log.add(String.format(Locale.ROOT,
                    "p1_10_wall_removal_confirmed renderDist=%d reopenedVsCleanChangedPx=%d meanAbsRgb=%.4f",
                    mc.options.getEffectiveRenderDistance(), cleanCheck.changedPixels(), cleanCheck.meanAbsRgbDiff()));
            if (cleanCheck.changedPixels() > 0) {
                throw new AssertionError("Client wall removal failed to remesh back to clean sky baseline: " + log.getLast());
            }
            phase = 66;
            waitFrames = 0;
            return false;
        }

        // Phase 66 (Frame F): Confirmed No-Wall + 605m Beyond-Far Smoke ON -> MUST visibly render over sky (not far-clipped)!
        if (phase == 66) {
            injectFarDepthSkyline(mc, true);
            if (++waitFrames < 18) return false;
            int[] patchNoWallWithFarSmoke = captureCenterPatch(mc, directory, "r4-depth-smoke605-no-wall");
            PixelDiff farSkyDiff = comparePatches(patchNoWallWithFarSmoke, patchNoWallNoSmoke);
            PixelDiff farVsWallDiff = comparePatches(patchNoWallWithFarSmoke, patchWallNoSmoke);
            log.add(String.format(Locale.ROOT,
                    "p1_10_no_wall_smoke605_beyond_far_control renderDist=%d smokeZ=315 playerZ=%d totalPx=%d changedPx=%d meanAbsRgb=%.3f maxDiff=%.1f vsWallChangedPx=%d",
                    mc.options.getEffectiveRenderDistance(), Math.round(mc.player.getZ()),
                    farSkyDiff.totalPixels(), farSkyDiff.changedPixels(), farSkyDiff.meanAbsRgbDiff(), farSkyDiff.maxChannelDiff(),
                    farVsWallDiff.changedPixels()));
            if (farSkyDiff.changedPixels() < 80 || farSkyDiff.meanAbsRgbDiff() < 0.8 || farVsWallDiff.changedPixels() < 150) {
                throw new AssertionError("605m beyond-far smoke failed to render visibly against confirmed clean sky under GL_DEPTH_CLAMP: " + log.getLast());
            }

            // Proceed to P1-11: set MASSING_DISTANCE=256 while renderDist=16 so 0 unloaded massing quads exist
            mc.options.renderDistance().set(16);
            BattlefieldVisualConfig.MASSING_DISTANCE.set(256);
            BattlefieldVisualConfig.notifyChanged();
            phase = 7;
            waitFrames = 0;
            return false;
        }

        // Phase 7 (P1-11): Stationary empty-skyline cache check
        if (phase == 7) {
            waitFrames++;
            if (stationaryBaseBuilds < 0) {
                int curBuilds = CityMassingRenderer.buildCount();
                if (CityMassingRenderer.lastQuadCount() == 0 && CityMassingRenderer.isMeshBuilt() && curBuilds == emptyLastBuilds) {
                    emptyStableStreak++;
                } else {
                    emptyLastBuilds = curBuilds;
                    emptyStableStreak = 0;
                }
                if (emptyStableStreak >= 20 || waitFrames >= 300) {
                    stationaryBaseBuilds = CityMassingRenderer.buildCount();
                    stationaryBaseUploads = CityMassingRenderer.uploadCount();
                    waitFrames = 0;
                    log.add("p1_11_empty_start quads=" + CityMassingRenderer.lastQuadCount()
                            + " meshBuilt=" + CityMassingRenderer.isMeshBuilt()
                            + " builds=" + stationaryBaseBuilds
                            + " settleStreak=" + emptyStableStreak);
                }
                return false;
            }
            if (waitFrames >= 40) {
                int buildDelta = CityMassingRenderer.buildCount() - stationaryBaseBuilds;
                int uploadDelta = CityMassingRenderer.uploadCount() - stationaryBaseUploads;
                log.add("p1_11_empty_after_40_ticks buildDelta=" + buildDelta + " uploadDelta=" + uploadDelta
                        + " quads=" + CityMassingRenderer.lastQuadCount()
                        + " meshBuilt=" + CityMassingRenderer.isMeshBuilt());
                if (buildDelta != 0 || uploadDelta != 0 || CityMassingRenderer.lastQuadCount() != 0 || !CityMassingRenderer.isMeshBuilt()) {
                    throw new AssertionError("Empty skyline rebuilt or failed to stay cached while stationary: " + log.getLast());
                }
                // Move to Phase 80: Perf 04 REAL non-FakePlayer singleplayer C2S subscribe ON -> OFF verification
                BattlefieldVisualConfig.applyPreset(BattlefieldVisualConfig.QualityPreset.BALANCED);
                PacketDistributor.sendToServer(new BattlefieldVisualSubPayload(true));
                phase = 80;
                waitFrames = 0;
                return false;
            }
            return false;
        }

        // Phase 80 (Perf 04 ON): Verify real non-FakePlayer receives 1 packet & 1 snapshot build when subscribed via C2S packet
        if (phase == 80) {
            if (++waitFrames < 10) return false;
            if (waitFrames == 10) {
                netStepDone = false;
                var srv = mc.getSingleplayerServer();
                var pid = mc.player.getUUID();
                srv.execute(() -> {
                    try {
                        var sp = srv.getPlayerList().getPlayer(pid);
                        var sandbox = srv.getLevel(CrisisDistrict.SANDBOX);
                        if (sp == null || sandbox == null) throw new AssertionError("Missing server player/sandbox");
                        if (sp instanceof FakePlayer) throw new AssertionError("Singleplayer ServerPlayer must NOT be a FakePlayer");
                        if (!TheaterSkylineSync.isSubscribed(pid)) throw new AssertionError("Expected C2S subscribe(true) to take effect");
                        TheaterSkylineSync.resetMetricsForTest();
                        int sentOn = TheaterSkylineSync.syncLevel(sandbox);
                        int buildsOn = TheaterSkylineSync.snapshotBuildCount();
                        int pktsOn = TheaterSkylineSync.packetsSentCount();
                        log.add("perf04_real_player_subscribed isFake=false sent=" + sentOn + " builds=" + buildsOn + " packets=" + pktsOn);
                        if (sentOn != 1 || buildsOn != 1 || pktsOn != 1) {
                            throw new AssertionError("Subscribed real player expected 1/1/1, got " + sentOn + "/" + buildsOn + "/" + pktsOn);
                        }
                        netStepDone = true;
                    } catch (Throwable t) {
                        netStepError = String.valueOf(t);
                    }
                });
                return false;
            }
            if (!netStepDone) return false;
            // Now send real C2S unsubscribe(false) packet!
            PacketDistributor.sendToServer(new BattlefieldVisualSubPayload(false));
            phase = 81;
            waitFrames = 0;
            return false;
        }

        // Phase 81 (Perf 04 OFF): Verify real non-FakePlayer gets 0 builds & 0 packets when unsubscribed via C2S packet
        if (phase == 81) {
            if (++waitFrames < 10) return false;
            if (waitFrames == 10) {
                netStepDone = false;
                var srv = mc.getSingleplayerServer();
                var pid = mc.player.getUUID();
                srv.execute(() -> {
                    try {
                        var sp = srv.getPlayerList().getPlayer(pid);
                        var sandbox = srv.getLevel(CrisisDistrict.SANDBOX);
                        if (sp == null || sandbox == null) throw new AssertionError("Missing server player/sandbox");
                        if (sp instanceof FakePlayer) throw new AssertionError("Singleplayer ServerPlayer must NOT be a FakePlayer");
                        if (TheaterSkylineSync.isSubscribed(pid)) throw new AssertionError("Expected C2S subscribe(false) to take effect");
                        TheaterSkylineSync.resetMetricsForTest();
                        int sentOff = TheaterSkylineSync.syncLevel(sandbox);
                        int buildsOff = TheaterSkylineSync.snapshotBuildCount();
                        int pktsOff = TheaterSkylineSync.packetsSentCount();
                        log.add("perf04_real_player_unsubscribed isFake=false sent=" + sentOff + " builds=" + buildsOff + " packets=" + pktsOff);
                        if (sentOff != 0 || buildsOff != 0 || pktsOff != 0) {
                            throw new AssertionError("Unsubscribed real player expected 0/0/0, got " + sentOff + "/" + buildsOff + "/" + pktsOff);
                        }
                        netStepDone = true;
                    } catch (Throwable t) {
                        netStepError = String.valueOf(t);
                    }
                });
                return false;
            }
            if (!netStepDone) return false;
            // Proceed to Phase 82: Perf 06 real C2S SwarmFormationPayload network round-trip!
            phase = 82;
            waitFrames = 0;
            return false;
        }

        // Phase 82 (Perf 06 setup): Prepare 8 owned units + 1 unowned wild unit around the real singleplayer player
        if (phase == 82) {
            if (waitFrames == 0) {
                netStepDone = false;
                var srv = mc.getSingleplayerServer();
                var pid = mc.player.getUUID();
                srv.execute(() -> {
                    try {
                        var sp = srv.getPlayerList().getPlayer(pid);
                        var sandbox = srv.getLevel(CrisisDistrict.SANDBOX);
                        if (sp == null || sandbox == null) throw new AssertionError("Missing server player/sandbox");
                        BlockPos base = new BlockPos(670, 148, 920);
                        for (int dx = -12; dx <= 12; dx++) {
                            for (int dz = -12; dz <= 12; dz++) {
                                sandbox.setBlockAndUpdate(base.offset(dx, -1, dz), Blocks.STONE.defaultBlockState());
                                for (int dy = 0; dy <= 4; dy++) {
                                    sandbox.setBlockAndUpdate(base.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
                                }
                            }
                        }
                        sp.teleportTo(sandbox, base.getX() + 0.5, base.getY(), base.getZ() + 0.5, 180.0F, 0.0F);
                        var state = sp.getData(ModAttachments.PLAYER_STATE);
                        state.infect();
                        state.setPrototypeMode(true);
                        sp.setData(ModAttachments.PLAYER_STATE, state);
                        sp.setData(ModAttachments.EVOLUTION_MILESTONES, new EvolutionMilestones(EvolutionMilestones.INFINITE));

                        var owned = new ArrayList<BlacklightCommonInfected>();
                        var ids = new ArrayList<Integer>();
                        for (int i = 0; i < 8; i++) {
                            var u = ModEntities.COMMON_INFECTED.get().create(sandbox);
                            u.setPos(base.offset(-3 + (i % 4) * 2, 0, -4 + (i / 4) * 2).getBottomCenter());
                            u.setNoAi(false);
                            sandbox.addFreshEntity(u);
                            SwarmController.handle(sp, "recruit", 1, u.getId(), null, List.of());
                            if (!SwarmController.bound(u)) throw new AssertionError("Failed to recruit formation unit #" + i);
                            owned.add(u);
                            ids.add(u.getId());
                        }
                        var wild = ModEntities.COMMON_INFECTED.get().create(sandbox);
                        wild.setPos(base.offset(6, 0, -4).getBottomCenter());
                        wild.setNoAi(true);
                        sandbox.addFreshEntity(wild);
                        ids.add(wild.getId());

                        formationOwnedEntities = owned;
                        formationWildEntity = wild;
                        formationAllIds = List.copyOf(ids);
                        formationStart = base.offset(-4, 0, 4);
                        formationEnd = base.offset(4, 0, 4);
                        netStepDone = true;
                    } catch (Throwable t) {
                        netStepError = String.valueOf(t);
                    }
                });
                waitFrames = 1;
                return false;
            }
            if (!netStepDone) return false;
            // Send 1 real C2S SwarmFormationPayload from client thread!
            SwarmFormationPayload.resetMetricsForTest();
            SwarmFormationPayload.send("move", 1, formationStart, formationEnd, formationAllIds);
            phase = 83;
            waitFrames = 0;
            return false;
        }

        // Phase 83 (Perf 06 verify): Wait for real server receipt over NeoForge networking, verify exact counters & slots, then finish!
        if (phase == 83) {
            if (++waitFrames < 10) return false;
            if (SwarmFormationPayload.receivedPacketCount() == 0 && waitFrames < 40) return false;
            netStepDone = false;
            var srv = mc.getSingleplayerServer();
            var pid = mc.player.getUUID();
            srv.execute(() -> {
                try {
                    var sandbox = srv.getLevel(CrisisDistrict.SANDBOX);
                    int sent = SwarmFormationPayload.sentPacketCount();
                    int recv = SwarmFormationPayload.receivedPacketCount();
                    int accepted = SwarmFormationPayload.lastAcceptedUnits();
                    var expected = SwarmFormationPlanner.assignSnapped(sandbox, formationStart, formationEnd,
                            new ArrayList<>(formationOwnedEntities));
                    int matched = 0;
                    for (var u : formationOwnedEntities) {
                        BlockPos actual = BlockPos.of(SwarmController.order(u).getLong("Pos"));
                        if (actual.equals(expected.get(u.getId()))) matched++;
                    }
                    boolean wildUntouched = !SwarmController.bound(formationWildEntity);
                    log.add("perf06_real_c2s_formation sentPackets=" + sent + " receivedPackets=" + recv
                            + " acceptedUnits=" + accepted + " slotsMatched=" + matched + "/" + formationOwnedEntities.size()
                            + " wildRejected=" + wildUntouched);
                    if (sent != 1 || recv != 1 || accepted != 8 || matched != 8 || !wildUntouched) {
                        throw new AssertionError("Real C2S SwarmFormationPayload check failed: " + log.getLast());
                    }
                    // Clean up temporary entities and restore daylight/subscription
                    for (var u : formationOwnedEntities) u.discard();
                    if (formationWildEntity != null) formationWildEntity.discard();
                    sandbox.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(true, srv);
                    TheaterSkylineSync.setSubscribed(pid, true);
                    netStepDone = true;
                } catch (Throwable t) {
                    netStepError = String.valueOf(t);
                }
            });
            phase = 84;
            waitFrames = 0;
            return false;
        }

        if (phase == 84) {
            if (!netStepDone) return false;
            PacketDistributor.sendToServer(new BattlefieldVisualSubPayload(true));
            Files.write(directory.resolve("visual-review.txt"), log);
            Files.writeString(directory.resolve("siege-pass.txt"),
                    "R4 VisualReviewProbe PASS: allocated 3-cycle OFF hot-toggle, Perf01 zero-rebuild, P1-10 110m & 605m-beyond-far GL_DEPTH_CLAMP pixel-diff occlusion proof, P1-11 empty-skyline cache, Perf04 real non-FakePlayer C2S subscribe/unsubscribe, Perf06 real C2S SwarmFormationPayload sent=1/recv=1/accepted=8.");
            return true;
        }

        return false;
    }

    private static void injectCrisisSkyline(Minecraft mc, int stage, int districtState, int spotX, int spotZ) {
        int[] states = new int[12];
        java.util.Arrays.fill(states, districtState);
        var spots = List.of(
                new TheaterSkylinePayload.Hotspot(spotX, 65, spotZ, TheaterSkylinePayload.HOTSPOT_FORTRESS_SIEGE, 96, 450, 1520),
                new TheaterSkylinePayload.Hotspot(spotX, 118, spotZ, TheaterSkylinePayload.HOTSPOT_BATTLE_SMOKE, 95, 450, 1520),
                new TheaterSkylinePayload.Hotspot(spotX + 40, 120, spotZ - 20, TheaterSkylinePayload.HOTSPOT_ARTILLERY, 85, 450, 1520),
                new TheaterSkylinePayload.Hotspot(spotX - 35, 115, spotZ - 15, TheaterSkylinePayload.HOTSPOT_HELI_PATROL, 85, 450, 1520)
        );
        CityMassingData.acceptSkyline(new TheaterSkylinePayload(mc.level.dimension().location(), stage, states, spots));
    }

    private static void injectDepthSkyline(Minecraft mc, boolean smokeEnabled) {
        int[] states = new int[12];
        java.util.Arrays.fill(states, TheaterSkylinePayload.DISTRICT_GREEN);
        var spots = smokeEnabled ? List.of(
                new TheaterSkylinePayload.Hotspot(662, 124, 810, TheaterSkylinePayload.HOTSPOT_RED_SPORE, 100, 0, 0),
                new TheaterSkylinePayload.Hotspot(668, 132, 810, TheaterSkylinePayload.HOTSPOT_RED_SPORE, 100, 0, 0),
                new TheaterSkylinePayload.Hotspot(672, 140, 810, TheaterSkylinePayload.HOTSPOT_RED_SPORE, 100, 0, 0)
        ) : List.<TheaterSkylinePayload.Hotspot>of();
        CityMassingData.acceptSkyline(new TheaterSkylinePayload(mc.level.dimension().location(), 0, states, spots));
    }

    private static void injectFarDepthSkyline(Minecraft mc, boolean smokeEnabled) {
        int[] states = new int[12];
        java.util.Arrays.fill(states, TheaterSkylinePayload.DISTRICT_GREEN);
        var spots = smokeEnabled ? List.of(
                new TheaterSkylinePayload.Hotspot(648, 112, 315, TheaterSkylinePayload.HOTSPOT_RED_SPORE, 100, 0, 0),
                new TheaterSkylinePayload.Hotspot(660, 122, 315, TheaterSkylinePayload.HOTSPOT_RED_SPORE, 100, 0, 0),
                new TheaterSkylinePayload.Hotspot(670, 130, 315, TheaterSkylinePayload.HOTSPOT_RED_SPORE, 100, 0, 0),
                new TheaterSkylinePayload.Hotspot(682, 138, 315, TheaterSkylinePayload.HOTSPOT_RED_SPORE, 100, 0, 0)
        ) : List.<TheaterSkylinePayload.Hotspot>of();
        CityMassingData.acceptSkyline(new TheaterSkylinePayload(mc.level.dimension().location(), 0, states, spots));
    }

    private static int[] captureCenterPatch(Minecraft mc, Path directory, String saveName) throws Exception {
        try (NativeImage image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            if (directory != null && saveName != null) {
                image.writeToFile(directory.resolve(saveName + ".png"));
            }
            int w = image.getWidth();
            int h = image.getHeight();
            int cx = w / 2;
            int cy = h / 2;
            int rx = Math.max(8, Math.min(50, w / 8));
            int ry = Math.max(8, Math.min(36, h / 8));
            int pw = rx * 2 + 1;
            int ph = ry * 2 + 1;
            int[] pixels = new int[pw * ph];
            int idx = 0;
            for (int y = cy - ry; y <= cy + ry; y++) {
                for (int x = cx - rx; x <= cx + rx; x++) {
                    pixels[idx++] = image.getPixelRGBA(x, y);
                }
            }
            return pixels;
        }
    }

    private static PixelDiff comparePatches(int[] a, int[] b) {
        int n = Math.min(a.length, b.length);
        int changed = 0;
        long sumDiff = 0L;
        int maxDiff = 0;
        for (int i = 0; i < n; i++) {
            int pa = a[i], pb = b[i];
            int dr = Math.abs((pa & 0xFF) - (pb & 0xFF));
            int dg = Math.abs(((pa >>> 8) & 0xFF) - ((pb >>> 8) & 0xFF));
            int db = Math.abs(((pa >>> 16) & 0xFF) - ((pb >>> 16) & 0xFF));
            int pxMax = Math.max(dr, Math.max(dg, db));
            if (pxMax > maxDiff) maxDiff = pxMax;
            sumDiff += (dr + dg + db);
            if (dr + dg + db >= 12) changed++;
        }
        return new PixelDiff(n, changed, n == 0 ? 0.0 : sumDiff / (double) (n * 3), maxDiff);
    }

    private static void screenshot(Minecraft mc, Path directory, String name) throws Exception {
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            image.writeToFile(directory.resolve(name + ".png"));
        }
    }
}
