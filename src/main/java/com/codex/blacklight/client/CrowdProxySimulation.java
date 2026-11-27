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
 * Tier 1 (56-140 blocks) pure client-side multi-echelon dual-faction battlefield simulation.
 * Contrasts disciplined modern military order (barricaded firing-line fireteams, hull-down armor spearheads,
 * twin-file reserve columns, mobile command posts) against emergent swarm chaos & apex intelligence
 * (surging crescent vanguards, inward-curving flank pincers, towering siege Juggernauts, rear Swarm Nodes).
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

    /** Tactical battlefield echelon role driving both formation geometry and motion discipline. */
    public enum Role {
        /** Chaotic surging infected vanguard crashing against the kill zone. */
        VANGUARD,
        /** Agile intelligent flanking packs curving inward around military wings. */
        PINCER_FLANK,
        /** Towering heavy Brute / Spine-Beast siege breakers punching down center axis. */
        JUGGERNAUT,
        /** Rear intelligent Arbiter / Relay command silhouettes coordinating the tide. */
        SWARM_NODE,
        /** Disciplined 1st-echelon military / Blackwatch fireteams holding behind barricades. */
        FIRING_LINE,
        /** 2nd-echelon hull-down Main Battle Tanks & IFVs anchoring the avenue. */
        ARMOR_SPEARHEAD,
        /** 3rd-echelon disciplined twin-file reinforcement columns marching up from the rear. */
        RESERVE_COLUMN,
        /** Stationary tactical field command & radar post behind the lines. */
        COMMAND_POST
    }

    public record FrontSpec(double x, double y, double z, double dirX, double dirZ,
                            int intensity, boolean blackwatchFront, int seed) {}

    public static final class FrontCluster {
        public final FrontSpec spec;
        public final net.minecraft.world.phys.AABB bounds;
        public final List<ProxyAgent> agents;

        public FrontCluster(FrontSpec spec, net.minecraft.world.phys.AABB bounds, List<ProxyAgent> agents) {
            this.spec = spec;
            this.bounds = bounds;
            this.agents = agents;
        }
    }

    public static final class ProxyAgent {
        public final Faction faction;
        public final Role role;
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
            this(faction, defaultRole(faction, armored), armored, baseX, baseY, baseZ,
                    dirX, dirZ, stridePhase, speed, heightScale, seed);
        }

        public ProxyAgent(Faction faction, Role role, boolean armored, double baseX, double baseY, double baseZ,
                          float dirX, float dirZ, float stridePhase, float speed, float heightScale, int seed) {
            this.faction = faction;
            this.role = role == null ? defaultRole(faction, armored) : role;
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

        private static Role defaultRole(Faction faction, boolean armored) {
            if (faction == Faction.INFECTED) return Role.VANGUARD;
            return armored ? Role.ARMOR_SPEARHEAD : Role.FIRING_LINE;
        }
    }

    /** Normalize arbitrary signed 32-bit seeds into [0, 2*PI) so Mth.sin never loses float32 phase precision. */
    public static float normalizedPhase(int seed) {
        return ((seed & 0xFFFF) / 65536.0F) * Mth.TWO_PI;
    }

    private static final List<ProxyAgent> AGENTS = new ArrayList<>();
    private static final List<FrontCluster> CLUSTERS = new ArrayList<>();
    private static int builtFrontsRev = -1;
    private static long builtVistaSeed = Long.MIN_VALUE;
    private static int builtCap = -1;
    private static int rebuildCount;
    private static int lastSkippedFrontCount;
    private static int lastUpdatedAgentCount;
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
    public static List<FrontCluster> clusters() { return CLUSTERS; }
    public static int activeCount() { return AGENTS.size(); }
    public static int rebuildCount() { return rebuildCount; }
    public static int lastSkippedFrontCount() { return lastSkippedFrontCount; }
    public static int lastUpdatedAgentCount() { return lastUpdatedAgentCount; }
    public static void resetMetricsForTest() {
        rebuildCount = 0;
        lastSkippedFrontCount = 0;
        lastUpdatedAgentCount = 0;
    }

    public static void onConfigChanged() {
        if (!isEnabledNow()) {
            clear();
        } else {
            builtCap = -1;
        }
    }

    public static void clear() {
        AGENTS.clear();
        CLUSTERS.clear();
        builtFrontsRev = -1;
        builtVistaSeed = Long.MIN_VALUE;
        builtCap = -1;
        lastSkippedFrontCount = 0;
        lastUpdatedAgentCount = 0;
        lastWorld = null;
    }

    /** Pure rebuild predicate keyed strictly on frontHotspotsRevision (ignores unrelated district color ticks). */
    public static boolean needsPopulationRebuild(int frontsRev, int prevFrontsRev, long vistaSeed, long prevVistaSeed, int cap, int prevCap) {
        return frontsRev != prevFrontsRev || vistaSeed != prevVistaSeed || cap != prevCap;
    }

    /** Pure front AABB active-range check for skipping off-range fronts before per-agent animation updates. */
    public static boolean isClusterWithinUpdateRange(net.minecraft.world.phys.AABB bounds, double px, double py, double pz) {
        if (bounds == null) return false;
        double dx = Math.max(Math.max(bounds.minX - px, 0.0), px - bounds.maxX);
        double dy = Math.max(Math.max(bounds.minY - py, 0.0), py - bounds.maxY);
        double dz = Math.max(Math.max(bounds.minZ - pz, 0.0), pz - bounds.maxZ);
        double maxUpdateDist = TIER1_MAX_DIST + 24.0;
        return dx * dx + dy * dy + dz * dz <= maxUpdateDist * maxUpdateDist;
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
        int frontsRev = CityMassingData.frontHotspotsRevision();
        HordeVistaPayload vista = HordeVista.activeFront();
        long vistaSeed = vista == null ? Long.MIN_VALUE : vista.seed() ^ ((long) vista.approaching() << 16);

        if (needsPopulationRebuild(frontsRev, builtFrontsRev, vistaSeed, builtVistaSeed, cap, builtCap)) {
            rebuildAgents(level, CityMassingData.skyline(), vista, cap);
            builtFrontsRev = frontsRev;
            builtVistaSeed = vistaSeed;
            builtCap = cap;
        }

        if (CLUSTERS.isEmpty()) {
            lastSkippedFrontCount = 0;
            lastUpdatedAgentCount = 0;
            return;
        }
        double px = mc.player.getX(), py = mc.player.getY(), pz = mc.player.getZ();
        float t = (level.getGameTime() % 12000L);
        int skipped = 0;
        int updated = 0;
        for (int c = 0; c < CLUSTERS.size(); c++) {
            var cluster = CLUSTERS.get(c);
            if (!isClusterWithinUpdateRange(cluster.bounds, px, py, pz)) {
                skipped++;
                continue;
            }
            var list = cluster.agents;
            for (int i = 0; i < list.size(); i++) {
                ProxyAgent a = list.get(i);
                float seedAng = normalizedPhase(a.seed);
                switch (a.role) {
                    case FIRING_LINE -> {
                        // Disciplined firing stance behind barricades: crisp subtle recoil brace, zero chaotic drift.
                        float brace = Mth.sin(t * 0.08F + seedAng) * 0.35F;
                        a.x = a.baseX + (double) a.dirX * brace;
                        a.z = a.baseZ + (double) a.dirZ * brace;
                        a.y = a.baseY;
                    }
                    case COMMAND_POST -> {
                        // Anchored field command post behind the reserve line.
                        a.x = a.baseX;
                        a.z = a.baseZ;
                        a.y = a.baseY;
                    }
                    case ARMOR_SPEARHEAD -> {
                        // Hull-down tactical jockeying along the avenue axis.
                        float shift = Mth.sin(t * 0.035F + seedAng) * 1.4F;
                        a.x = a.baseX + (double) a.dirX * shift;
                        a.z = a.baseZ + (double) a.dirZ * shift;
                        a.y = a.baseY;
                    }
                    case RESERVE_COLUMN -> {
                        // Rigid twin-file road reinforcements marching steadily forward with zero lateral drift.
                        float march = ((t * a.speed) + a.stridePhase) % 16.0F;
                        float offset = march - 8.0F;
                        a.x = a.baseX + (double) a.dirX * offset;
                        a.z = a.baseZ + (double) a.dirZ * offset;
                        a.y = a.baseY;
                    }
                    case SWARM_NODE -> {
                        // Hovering synaptic command Arbiter/Relay pulsing behind the horde.
                        float hover = 0.55F + Mth.sin(t * 0.09F + seedAng) * 0.32F;
                        float drift = Mth.cos(t * 0.04F + seedAng) * 0.85F;
                        a.x = a.baseX - (double) a.dirZ * drift;
                        a.z = a.baseZ + (double) a.dirX * drift;
                        a.y = a.baseY + hover;
                    }
                    case JUGGERNAUT -> {
                        // Inexorable heavy siege-breaker advance straight down the breaching wedge.
                        float advance = ((t * a.speed) + a.stridePhase) % 18.0F;
                        float offset = advance - 9.0F;
                        float sway = Mth.sin(t * 0.09F + seedAng) * 0.14F;
                        a.x = a.baseX + (double) a.dirX * offset - (double) a.dirZ * sway;
                        a.z = a.baseZ + (double) a.dirZ * offset + (double) a.dirX * sway;
                        a.y = a.baseY;
                    }
                    case PINCER_FLANK -> {
                        // Agile intelligent flanking packs sweeping diagonally inward around the wings.
                        float surge = ((t * a.speed) + a.stridePhase) % 24.0F;
                        float offset = surge - 12.0F;
                        float weave = Mth.sin(t * 0.24F + seedAng) * 0.72F;
                        a.x = a.baseX + (double) a.dirX * offset - (double) a.dirZ * weave;
                        a.z = a.baseZ + (double) a.dirZ * offset + (double) a.dirX * weave;
                        a.y = a.baseY;
                    }
                    default -> {
                        // Chaotic surging vanguard crashing erratically into the kill zone.
                        float cycle = ((t * a.speed) + a.stridePhase) % 24.0F;
                        float offset = cycle - 12.0F;
                        float chaosSway = Mth.sin(t * 0.22F + seedAng) * 0.65F + Mth.cos(t * 0.37F + seedAng * 2.0F) * 0.25F;
                        a.x = a.baseX + (double) a.dirX * offset - (double) a.dirZ * chaosSway;
                        a.z = a.baseZ + (double) a.dirZ * offset + (double) a.dirX * chaosSway;
                        a.y = a.baseY;
                    }
                }
                updated++;
            }
        }
        lastSkippedFrontCount = skipped;
        lastUpdatedAgentCount = updated;
    }

    private static void rebuildAgents(ClientLevel level, TheaterSkylinePayload skyline, HordeVistaPayload vista, int cap) {
        rebuildCount++;
        var fronts = collectFronts(skyline, vista);
        AGENTS.clear();
        CLUSTERS.clear();
        if (fronts.isEmpty() || cap <= 0) return;
        var builtClusters = buildClustersForFronts(fronts, cap);
        for (var cluster : builtClusters) {
            double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
            for (ProxyAgent a : cluster.agents) {
                int bx = Mth.floor(a.baseX), bz = Mth.floor(a.baseZ);
                if (level != null && level.hasChunk(bx >> 4, bz >> 4)) {
                    int h = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
                    if (h > level.getMinBuildHeight() + 2 && Math.abs(h - a.baseY) <= 18) {
                        a.baseY = h;
                        a.y = h;
                    }
                }
                if (a.baseX < minX) minX = a.baseX;
                if (a.baseX > maxX) maxX = a.baseX;
                if (a.baseY < minY) minY = a.baseY;
                if (a.baseY > maxY) maxY = a.baseY;
                if (a.baseZ < minZ) minZ = a.baseZ;
                if (a.baseZ > maxZ) maxZ = a.baseZ;
                AGENTS.add(a);
            }
            if (!cluster.agents.isEmpty()) {
                var tight = new net.minecraft.world.phys.AABB(
                        minX - 24.0, minY - 2.0, minZ - 24.0,
                        maxX + 24.0, maxY + 8.0, maxZ + 24.0);
                CLUSTERS.add(new FrontCluster(cluster.spec, tight, cluster.agents));
            }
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

    /**
     * Pure deterministic multi-echelon Order-vs-Chaos proxy generator (100% offline unit-testable, exact cap compliance).
     * Shapes each battlefield front into distinct tactical echelons rather than a uniform amorphous crowd blob.
     */
    public static List<FrontCluster> buildClustersForFronts(List<FrontSpec> fronts, int cap) {
        var clusters = new ArrayList<FrontCluster>();
        if (fronts == null || fronts.isEmpty() || cap <= 0) return clusters;
        int activeFronts = Math.min(MAX_ACTIVE_FRONTS, fronts.size());
        int perFrontBudget = Math.max(1, cap / activeFronts);
        int totalPlaced = 0;

        for (int f = 0; f < activeFronts && totalPlaced < cap; f++) {
            FrontSpec front = fronts.get(f);
            int remaining = cap - totalPlaced;
            int count = Math.min(remaining, Math.max(6, perFrontBudget * front.intensity() / 100));
            var list = new ArrayList<ProxyAgent>(count);
            int infectedCount = Math.max(1, (count * 62) / 100);
            int humanCount = Math.max(0, count - infectedCount);
            float dirX = (float) front.dirX();
            float dirZ = (float) front.dirZ();
            float perpX = -dirZ;
            float perpZ = dirX;

            double minX = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;

            // --- INFECTED HORDE: 4-Echelon Chaotic Surge + Intelligent Envelopment ---
            int nodeCount = infectedCount >= 12 ? Math.min(4, Math.max(1, infectedCount / 28)) : 0;
            int juggCount = infectedCount >= 8 ? Math.min(8, Math.max(1, infectedCount / 16)) : 0;
            int pincerCount = infectedCount >= 6 ? Math.max(2, (infectedCount - nodeCount - juggCount) * 28 / 100) : 0;
            int vanguardCount = Math.max(0, infectedCount - nodeCount - juggCount - pincerCount);

            for (int i = 0; i < infectedCount && totalPlaced < cap; i++) {
                int h = mix(front.seed() ^ (i * 0x9E3779B9));
                double u0 = (h & 255) / 255.0;
                double u1 = ((h >>> 8) & 255) / 255.0;
                float phase = ((h >>> 16) & 255) / 255.0F * 24.0F;
                Role role;
                double depth, lateral;
                float moveDirX = dirX, moveDirZ = dirZ;
                float speed, scale;

                if (i < juggCount) {
                    // Heavy siege-breaker Juggernaut wedge striding straight down the central breach!
                    role = Role.JUGGERNAUT;
                    double lane = juggCount == 1 ? 0.0 : ((double) i / (juggCount - 1) - 0.5) * 20.0;
                    lateral = lane + (u0 - 0.5) * 3.5;
                    depth = 14.0 + u1 * 14.0;
                    speed = 0.095F;
                    scale = 2.05F + (((h >>> 24) & 15) / 15.0F) * 0.45F;
                } else if (i < juggCount + nodeCount) {
                    // Rear intelligent Hive-Command Arbiters / Spore Relays overseeing the offensive.
                    role = Role.SWARM_NODE;
                    int ni = i - juggCount;
                    double spread = nodeCount == 1 ? 0.0 : ((double) ni / (nodeCount - 1) - 0.5) * 28.0;
                    lateral = spread + (u0 - 0.5) * 3.0;
                    depth = 38.0 + u1 * 12.0;
                    speed = 0.03F;
                    scale = 1.65F;
                } else if (i < juggCount + nodeCount + pincerCount) {
                    // Intelligent left & right flanking pincer packs curving 38 degrees inward around the human wings!
                    role = Role.PINCER_FLANK;
                    int pi = i - juggCount - nodeCount;
                    double wingSign = (pi & 1) == 0 ? 1.0 : -1.0;
                    lateral = wingSign * (23.0 + u0 * 14.0);
                    depth = -4.0 + u1 * 24.0; // Flanks push past front line to threaten rear!
                    // Rotate attack heading inward toward the military flank/rear
                    float cosA = 0.788F;
                    float sinA = (float) (-wingSign * 0.616F);
                    moveDirX = dirX * cosA + perpX * sinA;
                    moveDirZ = dirZ * cosA + perpZ * sinA;
                    float mLen = Math.max(0.001F, Mth.sqrt(moveDirX * moveDirX + moveDirZ * moveDirZ));
                    moveDirX /= mLen;
                    moveDirZ /= mLen;
                    speed = 0.26F + (((h >>> 24) & 7) / 7.0F) * 0.06F;
                    scale = 0.90F + (((h >>> 24) & 15) / 15.0F) * 0.16F;
                } else {
                    // Chaotic surging vanguard shaped as a crescent wave with jagged density lobes!
                    role = Role.VANGUARD;
                    double normLat = (u0 - 0.5) * 2.0; // [-1, 1]
                    lateral = normLat * 24.0;
                    // Crescent curve: outer shoulders surge slightly forward, multi-wave depth bands create pulsing surges
                    int waveBand = (i - juggCount - nodeCount - pincerCount) % 3;
                    double crescentPull = (1.0 - normLat * normLat) * 5.0;
                    depth = 5.5 + waveBand * 9.5 + crescentPull + (u1 - 0.5) * 6.5;
                    speed = 0.21F + (waveBand == 0 ? 0.05F : 0.0F) + (((h >>> 24) & 7) / 7.0F) * 0.04F;
                    scale = 0.86F + (((h >>> 24) & 15) / 15.0F) * 0.26F;
                }

                double px = front.x() - (double) dirX * depth + (double) perpX * lateral;
                double pz = front.z() - (double) dirZ * depth + (double) perpZ * lateral;
                list.add(new ProxyAgent(Faction.INFECTED, role, false, px, front.y(), pz,
                        moveDirX, moveDirZ, phase, speed, scale, h));
                if (px < minX) minX = px;
                if (px > maxX) maxX = px;
                if (pz < minZ) minZ = pz;
                if (pz > maxZ) maxZ = pz;
                totalPlaced++;
            }

            // --- HUMAN DEFENSE: 4-Echelon Disciplined Modern Military Order ---
            Faction defenderFaction = front.blackwatchFront() ? Faction.BLACKWATCH : Faction.MILITARY;
            int armoredSlots = humanCount >= 8 ? Math.min(5, Math.max(2, humanCount / 12)) : (humanCount >= 4 ? 1 : 0);
            int cmdSlots = humanCount >= 10 ? 1 : 0;
            int infantryBudget = Math.max(0, humanCount - armoredSlots - cmdSlots);
            int firingLineSlots = (infantryBudget * 62 + 99) / 100;
            int reserveSlots = Math.max(0, infantryBudget - firingLineSlots);

            for (int i = 0; i < humanCount && totalPlaced < cap; i++) {
                int h = mix(front.seed() ^ ((i + 512) * 0x85EBCA6B));
                double u0 = (h & 255) / 255.0;
                float phase = ((h >>> 16) & 255) / 255.0F * 16.0F;
                Role role;
                boolean armored = false;
                double depth, lateral;
                float speed;

                if (i < armoredSlots) {
                    // 2nd Echelon: Hull-down Main Battle Tanks & IFVs evenly spaced across the defensive line.
                    role = Role.ARMOR_SPEARHEAD;
                    armored = true;
                    lateral = armoredSlots == 1 ? 0.0 : ((double) i / (armoredSlots - 1) - 0.5) * 28.0;
                    depth = 17.5 + (i % 2) * 4.5;
                    speed = 0.018F;
                } else if (i < armoredSlots + cmdSlots) {
                    // Rear Mobile Command & Tactical Radar Post.
                    role = Role.COMMAND_POST;
                    lateral = 0.0;
                    depth = 34.0;
                    speed = 0.0F;
                } else if (i < armoredSlots + cmdSlots + firingLineSlots) {
                    // 1st Echelon: Crisp disciplined fireteams behind concrete barricades (with deliberate kill-zone gaps).
                    role = Role.FIRING_LINE;
                    int fi = i - armoredSlots - cmdSlots;
                    int fireteams = 4;
                    int team = fi % fireteams;
                    int slotInTeam = fi / fireteams;
                    double teamCenter = (team - (fireteams - 1) * 0.5) * 9.5;
                    int rank = slotInTeam % 2;
                    int col = slotInTeam / 2;
                    lateral = teamCenter + ((col % 4) - 1.5) * 1.35 + (u0 - 0.5) * 0.25;
                    depth = 7.5 + rank * 2.4 + (front.blackwatchFront() ? Math.abs(teamCenter) * 0.14 : 0.0);
                    speed = 0.012F;
                } else {
                    // 3rd Echelon: Disciplined twin-file road reserve columns marching cleanly up from the rear.
                    role = Role.RESERVE_COLUMN;
                    int ri = i - armoredSlots - cmdSlots - firingLineSlots;
                    int file = ri % 4;
                    int step = ri / 4;
                    double columnSide = file < 2 ? -7.5 : 7.5;
                    double subFile = (file % 2 == 0 ? -1.1 : 1.1);
                    lateral = columnSide + subFile;
                    depth = 27.0 + (step % 8) * 2.2;
                    speed = defenderFaction == Faction.BLACKWATCH ? 0.09F : 0.075F;
                }

                double px = front.x() + (double) dirX * depth + (double) perpX * lateral;
                double pz = front.z() + (double) dirZ * depth + (double) perpZ * lateral;
                list.add(new ProxyAgent(defenderFaction, role, armored, px, front.y(), pz,
                        -dirX, -dirZ, phase, speed, 1.0F, h));
                if (px < minX) minX = px;
                if (px > maxX) maxX = px;
                if (pz < minZ) minZ = pz;
                if (pz > maxZ) maxZ = pz;
                totalPlaced++;
            }

            if (!list.isEmpty()) {
                var bounds = new net.minecraft.world.phys.AABB(
                        minX - 24.0, front.y() - 2.0, minZ - 24.0,
                        maxX + 24.0, front.y() + 8.0, maxZ + 24.0);
                clusters.add(new FrontCluster(front, bounds, list));
            }
        }
        return clusters;
    }

    /** Pure deterministic dual-faction proxy generator (100% offline unit-testable, exact cap compliance). */
    public static List<ProxyAgent> buildProxiesForFronts(List<FrontSpec> fronts, int cap) {
        var out = new ArrayList<ProxyAgent>();
        for (var cluster : buildClustersForFronts(fronts, cap)) {
            out.addAll(cluster.agents);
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
