package com.codex.blacklight.client;

import com.codex.blacklight.config.BattlefieldVisualConfig;
import com.codex.blacklight.network.HordeVistaPayload;
import com.codex.blacklight.network.TheaterSkylinePayload;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Tier 1 (56-140 blocks) pure client-side dual-faction marching crowd proxy simulation.
 * Generates up to 4 active battlefield fronts (Infected surge waves vs Regular Army / Blackwatch firing lines
 * + armored box silhouettes) directly from low-frequency TheaterSkylinePayload & HordeVistaPayload summaries.
 * - Zero server TPS cost and zero extra network bandwidth.
 * - Strictly masks < 56 blocks so proxies never overlap real embodied entities.
 * - Stops ticking and clears all state immediately when CROWD_PROXY_ENABLED is false or PRESET == OFF.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class CrowdProxySimulation {
    public static final double TIER1_MIN_DIST = 56.0;
    public static final double TIER1_MAX_DIST = 140.0;
    public static final double TIER1_MIN_DIST_SQ = TIER1_MIN_DIST * TIER1_MIN_DIST;
    public static final double TIER1_MAX_DIST_SQ = TIER1_MAX_DIST * TIER1_MAX_DIST;
    public static final int MAX_ACTIVE_FRONTS = 4;

    public enum Faction { INFECTED, MILITARY, BLACKWATCH }

    public record FrontSpec(double x, double y, double z, double dirX, double dirZ,
                            int intensity, boolean blackwatchFront, int seed) {}

    public static final class ProxyAgent {
        public final Faction faction;
        public final boolean armored;
        public final double baseX, baseZ;
        public double baseY;
        public final float dirX, dirZ;
        public final float stridePhase;
        public final float speed;
        public final float heightScale;
        public final int seed;
        public double x, y, z;

        public ProxyAgent(Faction faction, boolean armored, double baseX, double baseY, double baseZ,
                          float dirX, float dirZ, float stridePhase, float speed, float heightScale, int seed) {
            this.faction = faction;
            this.armored = armored;
            this.baseX = this.x = baseX;
            this.baseY = this.y = baseY;
            this.baseZ = this.z = baseZ;
            this.dirX = dirX;
            this.dirZ = dirZ;
            this.stridePhase = stridePhase;
            this.speed = speed;
            this.heightScale = heightScale;
            this.seed = seed;
        }
    }

    /** Normalize arbitrary signed 32-bit seeds into [0, 2*PI) so Mth.sin never loses float32 phase precision. */
    public static float normalizedPhase(int seed) {
        return ((seed & 0xFFFF) / 65536.0F) * Mth.TWO_PI;
    }

    private static final List<ProxyAgent> AGENTS = new ArrayList<>();
    private static int builtSkylineRev = -1;
    private static long builtVistaSeed = Long.MIN_VALUE;
    private static int builtCap = -1;
    private static ClientLevel lastWorld;

    static {
        BattlefieldVisualConfig.addChangeListener(CrowdProxySimulation::onConfigChanged);
    }

    private CrowdProxySimulation() {}

    public static boolean isInTier1Band(double distSq) {
        return distSq >= TIER1_MIN_DIST_SQ && distSq <= TIER1_MAX_DIST_SQ;
    }

    public static boolean isEnabledNow() {
        if (!BattlefieldVisualConfig.isLoaded()) return false;
        if (BattlefieldVisualConfig.PRESET.get() == BattlefieldVisualConfig.QualityPreset.OFF) return false;
        return BattlefieldVisualConfig.CROWD_PROXY_ENABLED.get() && BattlefieldVisualConfig.CROWD_PROXY_CAP.get() > 0;
    }

    public static List<ProxyAgent> agents() { return AGENTS; }
    public static int activeCount() { return AGENTS.size(); }

    public static void onConfigChanged() {
        if (!isEnabledNow()) {
            clear();
        } else {
            builtCap = -1; // Force clean rebuild at updated cap
        }
    }

    public static void clear() {
        AGENTS.clear();
        builtSkylineRev = -1;
        builtVistaSeed = Long.MIN_VALUE;
        builtCap = -1;
        lastWorld = null;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null || !isEnabledNow()) {
            if (!AGENTS.isEmpty()) clear();
            return;
        }
        if (level != lastWorld) {
            clear();
            lastWorld = level;
        }
        int cap = Math.clamp(BattlefieldVisualConfig.CROWD_PROXY_CAP.get(), 0, 2500);
        int skylineRev = CityMassingData.skylineRevision();
        HordeVistaPayload vista = HordeVista.activeFront();
        long vistaSeed = vista == null ? Long.MIN_VALUE : vista.seed() ^ ((long) vista.approaching() << 16);

        if (skylineRev != builtSkylineRev || vistaSeed != builtVistaSeed || cap != builtCap) {
            rebuildAgents(level, CityMassingData.skyline(), vista, cap);
            builtSkylineRev = skylineRev;
            builtVistaSeed = vistaSeed;
            builtCap = cap;
        }

        if (AGENTS.isEmpty()) return;
        float t = (level.getGameTime() % 12000L);
        for (int i = 0; i < AGENTS.size(); i++) {
            ProxyAgent a = AGENTS.get(i);
            float cycle = ((t * a.speed) + a.stridePhase) % 28.0F;
            float offset = cycle - 14.0F;
            float sway = a.armored ? 0.0F : Mth.sin(t * 0.14F + normalizedPhase(a.seed)) * 0.28F;
            a.x = a.baseX + (double) a.dirX * offset - (double) a.dirZ * sway;
            a.z = a.baseZ + (double) a.dirZ * offset + (double) a.dirX * sway;
            a.y = a.baseY;
        }
    }

    private static void rebuildAgents(ClientLevel level, TheaterSkylinePayload skyline, HordeVistaPayload vista, int cap) {
        var fronts = collectFronts(skyline, vista);
        AGENTS.clear();
        if (fronts.isEmpty() || cap <= 0) return;
        var built = buildProxiesForFronts(fronts, cap);
        // Snap Y onto loaded terrain surface if available, otherwise keep front base Y
        for (ProxyAgent a : built) {
            int bx = Mth.floor(a.baseX), bz = Mth.floor(a.baseZ);
            if (level != null && level.hasChunk(bx >> 4, bz >> 4)) {
                int h = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
                if (h > level.getMinBuildHeight() + 2 && Math.abs(h - a.baseY) <= 18) {
                    a.baseY = h;
                    a.y = h;
                }
            }
            AGENTS.add(a);
        }
    }

    public static List<FrontSpec> collectFronts(TheaterSkylinePayload skyline, HordeVistaPayload vista) {
        var fronts = new ArrayList<FrontSpec>(MAX_ACTIVE_FRONTS);
        if (vista != null && vista.approaching() >= 32) {
            int intensity = Math.clamp(35 + vista.approaching() / 20, 35, 100);
            fronts.add(new FrontSpec(vista.center().getX() + 0.5, vista.center().getY(), vista.center().getZ() + 0.5,
                    0.0, -1.0, intensity, false, (int) (vista.seed() & 0x7FFFFFFF)));
        }
        if (skyline != null) {
            for (int i = 0; i < skyline.hotspots().size() && fronts.size() < MAX_ACTIVE_FRONTS; i++) {
                var spot = skyline.hotspots().get(i);
                if (spot.kind() != TheaterSkylinePayload.HOTSPOT_BATTLE_SMOKE
                        && spot.kind() != TheaterSkylinePayload.HOTSPOT_HELI_PATROL
                        && spot.kind() != TheaterSkylinePayload.HOTSPOT_RED_SPORE) continue;
                boolean duplicate = false;
                for (var existing : fronts) {
                    double dx = existing.x() - spot.x(), dz = existing.z() - spot.z();
                    if (dx * dx + dz * dz < 48.0 * 48.0) { duplicate = true; break; }
                }
                if (duplicate) continue;
                double dx = spot.originX() != 0 ? (spot.x() - spot.originX()) : 1.0;
                double dz = spot.originZ() != 0 ? (spot.z() - spot.originZ()) : 0.4;
                double len = Math.max(1.0, Math.hypot(dx, dz));
                boolean bw = spot.kind() == TheaterSkylinePayload.HOTSPOT_HELI_PATROL;
                fronts.add(new FrontSpec(spot.x(), Math.max(64.0, spot.y() - 16.0), spot.z(),
                        dx / len, dz / len, Math.clamp(spot.intensity(), 25, 100), bw, 31 * i + spot.x() * 7 + spot.z()));
            }
        }
        return fronts;
    }

    /** Pure deterministic dual-faction proxy generator (100% offline unit-testable, exact cap compliance). */
    public static List<ProxyAgent> buildProxiesForFronts(List<FrontSpec> fronts, int cap) {
        var out = new ArrayList<ProxyAgent>();
        if (fronts == null || fronts.isEmpty() || cap <= 0) return out;
        int activeFronts = Math.min(MAX_ACTIVE_FRONTS, fronts.size());
        int perFrontBudget = Math.max(1, cap / activeFronts);

        for (int f = 0; f < activeFronts && out.size() < cap; f++) {
            FrontSpec front = fronts.get(f);
            int remaining = cap - out.size();
            int count = Math.min(remaining, Math.max(6, perFrontBudget * front.intensity() / 100));
            // 65% surging Infected wave, 35% disciplined Military / Blackwatch defense column + armored vehicles
            int infectedCount = Math.max(1, (count * 65) / 100);
            int humanCount = Math.max(0, count - infectedCount);
            float dirX = (float) front.dirX();
            float dirZ = (float) front.dirZ();
            float perpX = -dirZ;
            float perpZ = dirX;

            for (int i = 0; i < infectedCount && out.size() < cap; i++) {
                int h = mix(front.seed() ^ (i * 0x9E3779B9));
                double lateral = (((h & 255) / 255.0) - 0.5) * 44.0;
                double depth = 12.0 + (((h >>> 8) & 255) / 255.0) * 52.0;
                double px = front.x() - (double) dirX * depth + (double) perpX * lateral;
                double pz = front.z() - (double) dirZ * depth + (double) perpZ * lateral;
                float phase = ((h >>> 16) & 255) / 255.0F * 28.0F;
                float scale = 0.88F + (((h >>> 24) & 15) / 15.0F) * 0.24F;
                out.add(new ProxyAgent(Faction.INFECTED, false, px, front.y(), pz,
                        dirX, dirZ, phase, 0.19F, scale, h));
            }

            Faction defenderFaction = front.blackwatchFront() ? Faction.BLACKWATCH : Faction.MILITARY;
            int armoredSlots = humanCount >= 10 ? Math.min(3, humanCount / 14) : 0;
            for (int i = 0; i < humanCount && out.size() < cap; i++) {
                int h = mix(front.seed() ^ ((i + 512) * 0x85EBCA6B));
                boolean armored = i < armoredSlots;
                double rank = (i % 3) * 4.5 + (armored ? 8.0 : 0.0);
                double lateral = (((h & 255) / 255.0) - 0.5) * 34.0;
                double px = front.x() + (double) dirX * (8.0 + rank) + (double) perpX * lateral;
                double pz = front.z() + (double) dirZ * (8.0 + rank) + (double) perpZ * lateral;
                float phase = ((h >>> 16) & 255) / 255.0F * 28.0F;
                float speed = armored ? 0.04F : (defenderFaction == Faction.BLACKWATCH ? 0.10F : 0.08F);
                out.add(new ProxyAgent(defenderFaction, armored, px, front.y(), pz,
                        -dirX, -dirZ, phase, speed, 1.0F, h));
            }
        }
        return out;
    }

    private static int mix(int x) {
        x ^= (x >>> 16);
        x *= 0x7feb352d;
        x ^= (x >>> 15);
        x *= 0x846ca68b;
        x ^= (x >>> 16);
        return x;
    }
}
