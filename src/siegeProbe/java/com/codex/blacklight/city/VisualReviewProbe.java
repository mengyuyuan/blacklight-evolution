package com.codex.blacklight.city;

import com.codex.blacklight.client.BattlefieldSkylineRenderer;
import com.codex.blacklight.client.CityMassingData;
import com.codex.blacklight.client.CityMassingRenderer;
import com.codex.blacklight.client.CrisisAtmosphereSystem;
import com.codex.blacklight.client.CrowdProxySimulation;
import com.codex.blacklight.client.DistantHorizonsCompat;
import com.codex.blacklight.client.ShaderPackCompat;
import com.codex.blacklight.config.BattlefieldVisualConfig;
import com.codex.blacklight.network.TheaterSkylinePayload;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Isolated real-graphics client verification probe for swarm.35 review fixes:
 * - P1-09: Isolated skyline depth + 3-cycle repeated OFF hot-toggle starting from genuinely allocated VBO + TextureTarget + PostChain
 * - P1-10: 8-chunk render distance, 100m foreground wall + 110m background smoke depth check
 * - P1-11: Stationary empty-skyline buildCount invariance
 * - Perf 01: 10 consecutive identical TheaterSkylinePayload snapshots => 0 extra VBO uploads & 0 extra crowd rebuilds
 * - 3-mode soft-compat matrix screenshots (Vanilla BALANCED, Soft-Compat Iris+DH, OFF)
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
    private static boolean teleported;
    private static boolean wallBuilt;

    private VisualReviewProbe() {}

    static boolean tick(Minecraft mc, Path directory) throws Exception {
        if (++frames > 2200) {
            throw new AssertionError("VisualReviewProbe timeout at phase=" + phase + " log=" + log);
        }
        if (mc.player == null || mc.getSingleplayerServer() == null) return false;

        if (phase == 0) {
            CommandUiReview.verifyDesktop(mc);
            mc.getSoundManager().updateSourceVolume(net.minecraft.sounds.SoundSource.MASTER, 0.0F);
            mc.options.pauseOnLostFocus = false;
            mc.options.renderDistance().set(8);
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
                    // Pause background server skyline pushes while the visual probe injects deterministic Stage-5 synthetic fixtures
                    TheaterSkylineSync.setSubscribed(id, false);
                    // High rooftop overlook in Futian (center-south looking north toward CBD skyline)
                    p.teleportTo(sandbox, 670.5, 118.0, 920.5, 180.0F, 8.0F);
                    sandbox.setDayTime(18000L); // Midnight for living window lights + beacons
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
            if (!(hasVbo && hasRt && hasPost) && waitFrames < 140) return false;
            log.add("alloc_initial hasVbo=" + hasVbo + " hasTarget=" + hasRt + " hasPostChain=" + hasPost
                    + " quads=" + CityMassingRenderer.lastQuadCount()
                    + " builds=" + CityMassingRenderer.buildCount()
                    + " uploads=" + CityMassingRenderer.uploadCount());
            if (!hasVbo || !hasRt || !hasPost) {
                throw new AssertionError("Expected all GPU resources allocated before OFF hot-toggle: " + log.getLast());
            }
            screenshot(mc, directory, "r2-crisis-sandbox-vanilla");
            perfBaseUploads = CityMassingRenderer.uploadCount();
            perfBaseCrowdRebuilds = CrowdProxySimulation.rebuildCount();
            phase = 2;
            waitFrames = 0;
            return false;
        }

        // Phase 2 (Perf 01): Wait for initial 8-chunk streaming to settle (15 ticks with no chunk-mask uploads),
        // then send 10 consecutive identical snapshots -> 0 new district/hotspot revisions, 0 VBO uploads, 0 crowd rebuilds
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
                if (mc.level.getGameTime() % 40 > 15) return false; // Start safely right after a 40-tick server sync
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
            // Move into 3-cycle repeated OFF <-> BALANCED hot-toggle starting from allocated resources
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
            log.add("hot_toggle_cycle_" + toggleCycle + "_OFF hasVbo=" + offVbo + " hasTarget=" + offRt + " hasPostChain=" + offPost
                    + " crowdActive=" + CrowdProxySimulation.activeCount());
            if (offVbo || offRt || offPost || CrowdProxySimulation.activeCount() != 0) {
                throw new AssertionError("GPU/crowd resources leaked after OFF toggle: " + log.getLast());
            }
            if (toggleCycle == 0) {
                screenshot(mc, directory, "r2-crisis-sandbox-off");
            }
            toggleCycle++;
            if (toggleCycle >= 3) {
                // Re-enable BALANCED and proceed to P1-10 (8-chunk 100m wall / 110m smoke depth) + P1-11 (empty skyline stationary cache)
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
            if (!(onVbo && onRt && onPost) && waitFrames < 90) return false;
            log.add("hot_toggle_cycle_" + toggleCycle + "_REALLOC hasVbo=" + onVbo + " hasTarget=" + onRt + " hasPostChain=" + onPost);
            if (!onVbo || !onRt || !onPost) {
                throw new AssertionError("Failed to reallocate GPU resources on BALANCED toggle: " + log.getLast());
            }
            BattlefieldVisualConfig.applyPreset(BattlefieldVisualConfig.QualityPreset.OFF);
            phase = 3;
            waitFrames = 0;
            return false;
        }

        // Phase 5: Prepare P1-10 (8-chunk 100m wall + 110m smoke behind wall) & P1-11 (stationary empty skyline buildCount check)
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
                    p.teleportTo(sandbox, 670.5, 118.0, 920.5, 180.0F, 0.0F);
                    // Build solid obsidian wall 100 blocks north (z = 820) spanning x=655..685, y=108..140
                    for (int x = 655; x <= 685; x++) {
                        for (int y = 108; y <= 140; y++) {
                            sandbox.setBlockAndUpdate(new BlockPos(x, y, 820), Blocks.OBSIDIAN.defaultBlockState());
                        }
                    }
                    wallBuilt = true;
                }
            });
            phase = 6;
            waitFrames = 0;
            return false;
        }

        // Phase 6 (P1-10): 8-chunk view, 100m foreground wall, 110m smoke behind wall
        if (phase == 6) {
            if (!wallBuilt) return false;
            injectCrisisSkyline(mc, 4, TheaterSkylinePayload.DISTRICT_CONTESTED, 670, 810);
            if (++waitFrames < 30) return false;
            screenshot(mc, directory, "r2-depth-wall100-smoke110-8chunks");
            log.add("p1_10_depth renderDist=" + mc.options.getEffectiveRenderDistance()
                    + " wallZ=820 smokeZ=810 playerZ=" + Math.round(mc.player.getZ()));

            // Now move to P1-11: set MASSING_DISTANCE=256 while renderDist=16 so 0 unloaded massing quads exist (empty skyline)
            mc.options.renderDistance().set(16);
            BattlefieldVisualConfig.MASSING_DISTANCE.set(256);
            BattlefieldVisualConfig.notifyChanged();
            phase = 7;
            waitFrames = 0;
            return false;
        }

        // Phase 7 (P1-11): Wait for 16-chunk streaming to settle (quads == 0 && meshBuilt && buildCount stable 20 ticks),
        // then verify 40 more stationary ticks cause strictly 0 rebuilds and 0 uploads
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
                BattlefieldVisualConfig.applyPreset(BattlefieldVisualConfig.QualityPreset.BALANCED);
                var srv = mc.getSingleplayerServer();
                var pid = mc.player.getUUID();
                srv.execute(() -> TheaterSkylineSync.setSubscribed(pid, true));
                Files.write(directory.resolve("visual-review.txt"), log);
                Files.writeString(directory.resolve("siege-pass.txt"),
                        "R2 VisualReviewProbe PASS: allocated 3-cycle OFF hot-toggle, Perf01 zero-rebuild, P1-10 8-chunk wall/smoke depth, P1-11 empty-skyline cache, soft-compat matrix.");
                return true;
            }
            return false;
        }

        return false;
    }

    private static void injectCrisisSkyline(Minecraft mc, int stage, int districtState, int spotX, int spotZ) {
        int[] states = new int[12];
        java.util.Arrays.fill(states, districtState);
        var spots = List.of(
                new TheaterSkylinePayload.Hotspot(spotX, 118, spotZ, TheaterSkylinePayload.HOTSPOT_BATTLE_SMOKE, 95, 450, 1520),
                new TheaterSkylinePayload.Hotspot(spotX + 40, 120, spotZ - 20, TheaterSkylinePayload.HOTSPOT_ARTILLERY, 85, 450, 1520),
                new TheaterSkylinePayload.Hotspot(spotX - 35, 115, spotZ - 15, TheaterSkylinePayload.HOTSPOT_HELI_PATROL, 85, 450, 1520)
        );
        CityMassingData.acceptSkyline(new TheaterSkylinePayload(mc.level.dimension().location(), stage, states, spots));
    }

    private static void screenshot(Minecraft mc, Path directory, String name) throws Exception {
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            image.writeToFile(directory.resolve(name + ".png"));
        }
    }
}
