package com.codex.blacklight.client;

import com.codex.blacklight.city.FortressBastionLayout;
import com.codex.blacklight.config.BattlefieldVisualConfig;
import com.codex.blacklight.network.TheaterSkylinePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Pure client-side flat-array Mega-Siege Horde Simulation powering Resident Evil 5-scale
 * 3,500–20,000+ surging silhouette assaults against Futian's South Fortress Bastion.
 * - Zero per-agent Java object allocations (flat primitive arrays only).
 * - Zero server TPS overhead; driven solely by TheaterSkylinePayload.HOTSPOT_FORTRESS_SIEGE.
 * - Models a 300m-wide x 310m-deep 3-sided tsunami, 4 dynamic wall-climbing body-pyramid ramps,
 *   and 4 synchronized artillery blast craters that carve temporary gaps refilled from behind.
 * - Strictly masks < 48m around camera so real embodied entities own close-range combat.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class MegaSiegeSimulation {
    public static final int MAX_SILHOUETTES = 20000;
    public static final double EXCLUSION_RADIUS = 48.0;
    public static final double EXCLUSION_RADIUS_SQ = EXCLUSION_RADIUS * EXCLUSION_RADIUS;

    public static final byte KIND_RUNNER = 0;
    public static final byte KIND_CLIMBER = 1;
    public static final byte KIND_BRUTE = 2;
    public static final byte KIND_FLANKER = 3;

    // 4 cyclic artillery impact points carving gaps across the kill-zone plain (synced with BattlefieldSkylineRenderer)
    public static final float[][] CRATERS = {
            {138.0F, 1502.0F, 0.00F},
            {196.0F, 1470.0F, 0.25F},
            {162.0F, 1418.0F, 0.50F},
            {174.0F, 1530.0F, 0.75F}
    };
    public static final float CRATER_RADIUS = 14.5F;

    private static float[] px = new float[0];
    private static float[] py = new float[0];
    private static float[] pz = new float[0];
    private static float[] baseX = new float[0];
    private static float[] baseZ = new float[0];
    private static float[] speed = new float[0];
    private static byte[] kind = new byte[0];
    private static int[] seed = new int[0];

    private static int activeCount;
    private static int builtCap = -1;
    private static int builtWallX = Integer.MIN_VALUE;
    private static int builtWallZ = Integer.MIN_VALUE;
    private static int simVersion;
    private static ClientLevel lastWorld;

    static {
        BattlefieldVisualConfig.addChangeListener(MegaSiegeSimulation::onConfigChanged);
    }

    private MegaSiegeSimulation() {}

    public static int activeCount() { return activeCount; }
    public static int simVersion() { return simVersion; }
    public static int wallX() { return builtWallX == Integer.MIN_VALUE ? FortressBastionLayout.CX : builtWallX; }
    public static int wallZ() { return builtWallZ == Integer.MIN_VALUE ? FortressBastionLayout.WALL_Z : builtWallZ; }
    public static float[] posX() { return px; }
    public static float[] posY() { return py; }
    public static float[] posZ() { return pz; }
    public static byte[] kinds() { return kind; }
    public static int[] seeds() { return seed; }

    public static boolean isExcludedNearCamera(double distSq) {
        return distSq < EXCLUSION_RADIUS_SQ;
    }

    public static void onConfigChanged() {
        if (!BattlefieldVisualConfig.megaSiegeActive()) {
            clear();
            MegaSiegeHordeRenderer.onConfigDisabled();
        } else {
            builtCap = -1;
        }
    }

    public static void clear() {
        activeCount = 0;
        px = new float[0];
        py = new float[0];
        pz = new float[0];
        baseX = new float[0];
        baseZ = new float[0];
        speed = new float[0];
        kind = new byte[0];
        seed = new int[0];
        builtCap = -1;
        builtWallX = Integer.MIN_VALUE;
        builtWallZ = Integer.MIN_VALUE;
        simVersion++;
        lastWorld = null;
    }

    /**
     * Dynamic climbing body-pyramid height against the exterior north faces of the 4 fortress MG bastions (z in [1540, 1559]).
     * Rises smoothly from ground (y=64) up to the parapet rim (y=72.6) without embedding inside solid z=1559..1568 concrete bastions.
     */
    public static float bodyPyramidHeight(double wx, double wz, int wallCenterX, int wallZ) {
        float dz = (float) ((wallZ - 9.2) - wz); // 0 at bastion exterior face z=1558.8, positive northward
        if (dz < -1.0F || dz > 19.0F) return 64.0F;
        float best = 64.0F;
        int[] offsets = {-40, -14, 14, 40};
        for (int off : offsets) {
            float dx = (float) (wx - (wallCenterX + off));
            float distX = Math.abs(dx);
            if (distX > 15.0F) continue;
            float slopeZ = Math.clamp(1.0F - Math.max(0.0F, dz) / 18.5F, 0.0F, 1.0F);
            float slopeX = Math.clamp(1.0F - distX / 15.0F, 0.0F, 1.0F);
            float mound = 64.0F + 8.6F * slopeZ * slopeZ * (0.45F + 0.55F * slopeX);
            if (mound > best) best = mound;
        }
        return best;
    }

    /** Returns blast clearing factor [0..1] for cyclic artillery craters (1 = just blasted clear, 0 = refilled). */
    public static float craterShockFactor(int craterIndex, float time) {
        float phase = (time * 0.011F + CRATERS[craterIndex][2]) % 1.0F;
        if (phase > 0.28F) return 0.0F;
        return 1.0F - (phase / 0.28F);
    }

    /** Pure headless-testable population builder (zero Minecraft client dependency). */
    public static void populate(int cap, int wallCenterX, int wallZ, int intensity) {
        int target = Math.clamp(cap, 0, MAX_SILHOUETTES);
        if (target <= 0) {
            clear();
            return;
        }
        px = new float[target];
        py = new float[target];
        pz = new float[target];
        baseX = new float[target];
        baseZ = new float[target];
        speed = new float[target];
        kind = new byte[target];
        seed = new int[target];

        long rng = 0x5EED10A5L ^ ((long) wallCenterX * 31L) ^ ((long) wallZ * 131L);
        for (int i = 0; i < target; i++) {
            rng = rng * 6364136223846793005L + 1442695040888963407L;
            int h1 = (int) (rng >>> 33);
            rng = rng * 6364136223846793005L + 1442695040888963407L;
            int h2 = (int) (rng >>> 33);
            float u = (h1 & 0xFFFF) / 65535.0F;
            float v = (h2 & 0xFFFF) / 65535.0F;
            seed[i] = h1 ^ (h2 << 11);

            int roleRoll = Math.floorMod(h1, 100);
            if (roleRoll < 14) {
                // Wall-foot climbing pyramid wave surging directly onto the 4 bastion body-ramps
                int pileIdx = Math.floorMod(h2, 4);
                int[] offsets = {-40, -14, 14, 40};
                baseX[i] = wallCenterX + offsets[pileIdx] + (u - 0.5F) * 26.0F;
                baseZ[i] = (wallZ - 24.0F) + v * 20.5F;
                speed[i] = 0.20F + (v * 0.14F);
                kind[i] = KIND_CLIMBER;
            } else if (roleRoll < 38) {
                // Wide NW & NE enveloping pincer wings (300m total frontage: wallCenterX +- 150m!)
                float side = (i & 1) == 0 ? -1.0F : 1.0F;
                baseX[i] = wallCenterX + side * (58.0F + u * 94.0F);
                baseZ[i] = (wallZ - 295.0F) + v * 275.0F;
                speed[i] = 0.30F + (u * 0.16F);
                kind[i] = KIND_FLANKER;
            } else if (roleRoll < 44) {
                // Towering Brute / Juggernaut siege-breaker peaks punctuating the sea of bodies
                baseX[i] = wallCenterX + (u - 0.5F) * 180.0F;
                baseZ[i] = (wallZ - 260.0F) + v * 235.0F;
                speed[i] = 0.22F + (u * 0.08F);
                kind[i] = KIND_BRUTE;
            } else {
                // Dense central tsunami flood surging south from Futian skyline across 180m main plain
                float spread = 120.0F + (1.0F - v) * 140.0F;
                baseX[i] = wallCenterX + (u - 0.5F) * spread;
                baseZ[i] = (wallZ - 305.0F) + v * 284.0F;
                speed[i] = 0.28F + ((h2 >>> 16) & 255) / 255.0F * 0.18F;
                kind[i] = KIND_RUNNER;
            }
            px[i] = baseX[i];
            pz[i] = baseZ[i];
            py[i] = bodyPyramidHeight(px[i], pz[i], wallCenterX, wallZ);
        }
        activeCount = target;
        builtCap = cap;
        builtWallX = wallCenterX;
        builtWallZ = wallZ;
        simVersion++;
    }

    /** Advance all active silhouettes cleanly without any object allocations. */
    public static void step(float time) {
        if (activeCount <= 0) return;
        int wx = wallX();
        int wz = wallZ();
        float wallFaceZ = wz - 9.2F;
        float backZ = wz - 306.0F;
        float spanZ = wallFaceZ - backZ;

        float[] shocks = {
                craterShockFactor(0, time),
                craterShockFactor(1, time),
                craterShockFactor(2, time),
                craterShockFactor(3, time)
        };

        for (int i = 0; i < activeCount; i++) {
            float phase = ((seed[i] & 0xFFFF) / 65535.0F) * Mth.TWO_PI;
            byte k = kind[i];
            if (k == KIND_CLIMBER) {
                float cycle = ((time * speed[i] * 0.045F) + ((seed[i] >>> 8) & 1023) / 1023.0F) % 1.0F;
                float cz = (wallFaceZ - 18.5F) + cycle * 18.2F;
                float cx = baseX[i] + Mth.sin(time * 0.14F + phase) * 1.4F;
                px[i] = cx;
                pz[i] = cz;
                py[i] = bodyPyramidHeight(cx, cz, wx, wz) + Math.abs(Mth.sin(time * 0.45F + phase)) * 0.25F;
            } else {
                float advance = (baseZ[i] - backZ + time * speed[i]) % spanZ;
                if (advance < 0.0F) advance += spanZ;
                float cz = backZ + advance;
                float funnel = advance / spanZ; // 0 far north -> 1 at fortress wall
                float cx = baseX[i];
                if (k == KIND_FLANKER) {
                    // Curve enveloping wings inward as they approach the bastion flanks
                    float pull = (wx - cx) * (funnel * funnel * 0.42F);
                    cx += pull + Mth.sin(time * 0.10F + phase) * 2.2F;
                } else {
                    cx += Mth.sin(time * 0.09F + phase) * 1.8F;
                }

                // Artillery blast crater radial pushback creating living craters that refill behind the shockwave
                for (int c = 0; c < 4; c++) {
                    float shock = shocks[c];
                    if (shock <= 0.02F) continue;
                    float dx = cx - CRATERS[c][0];
                    float dz = cz - CRATERS[c][1];
                    float d2 = dx * dx + dz * dz;
                    float rad = CRATER_RADIUS * (0.45F + 0.55F * shock);
                    if (d2 < rad * rad && d2 > 0.01F) {
                        float d = Mth.sqrt(d2);
                        float push = (rad - d) * 1.15F;
                        cx += (dx / d) * push;
                        cz += (dz / d) * push;
                    }
                }

                px[i] = cx;
                pz[i] = Math.min(wallFaceZ, cz);
                py[i] = bodyPyramidHeight(cx, pz[i], wx, wz);
            }
        }
        simVersion++;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
        MegaSiegeHordeRenderer.releaseGpuResources();
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null || !BattlefieldVisualConfig.megaSiegeActive()) {
            if (activeCount > 0) clear();
            if (MegaSiegeHordeRenderer.hasAllocatedBuffer()) MegaSiegeHordeRenderer.releaseGpuResources();
            return;
        }
        if (level != lastWorld) {
            clear();
            MegaSiegeHordeRenderer.releaseGpuResources();
            lastWorld = level;
        }
        TheaterSkylinePayload skyline = CityMassingData.skyline();
        var siege = skyline == null ? null : skyline.fortressSiegeHotspot();
        if (siege == null) {
            if (activeCount > 0) {
                clear();
                MegaSiegeHordeRenderer.releaseGpuResources();
            }
            return;
        }
        int cap = Math.clamp(BattlefieldVisualConfig.MEGA_SIEGE_CAP.get(), 0, MAX_SILHOUETTES);
        int scaledCount = Math.clamp((int) Math.round(cap * Math.clamp(siege.intensity() / 100.0, 0.35, 1.0)), 0, MAX_SILHOUETTES);
        if (scaledCount != builtCap || siege.x() != builtWallX || siege.z() != builtWallZ) {
            populate(scaledCount, siege.x(), siege.z(), siege.intensity());
            builtCap = scaledCount;
        }
        // Step simulation at 5 Hz (every 4 client ticks) so 20,000 silhouettes stay ultra-smooth at negligible CPU cost
        if ((level.getGameTime() % 4L) == 0L) {
            step((level.getGameTime() % 24000L));
        }
    }
}
