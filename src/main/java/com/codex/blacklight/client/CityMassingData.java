package com.codex.blacklight.client;

import com.codex.blacklight.network.TheaterSkylinePayload;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.zip.GZIPInputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

/**
 * Loads ultra-compact offline-baked City Massing LOD tables (Futian ~17 KB, Los Angeles ~9 KB)
 * and stores the latest synced low-frequency TheaterSkylinePayload for client visual layers.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class CityMassingData {
    public static final int MAGIC = 0x424C4D31; // "BLM1"
    public static final int FLAG_BEACON = 0x10;
    public static final int FLAG_COMMERCIAL = 0x20;
    public static final int FLAG_NAVAL = 0x40;

    public record Grid(
            int originX,
            int originZ,
            int cellSize,
            int gridW,
            int gridD,
            int baseY,
            byte[] heights,
            byte[] flags,
            byte[] shades) {
        public int count() { return gridW * gridD; }
        public int heightOffset(int idx) { return Byte.toUnsignedInt(heights[idx]); }
        public int districtId(int idx) { return flags[idx] & 0x0F; }
        public boolean hasBeacon(int idx) { return (flags[idx] & FLAG_BEACON) != 0; }
        public boolean hasCommercialLights(int idx) { return (flags[idx] & FLAG_COMMERCIAL) != 0; }
        public boolean isNaval(int idx) { return (flags[idx] & FLAG_NAVAL) != 0; }
        public int shade(int idx) { return Byte.toUnsignedInt(shades[idx]); }
        public int worldX(int gx) { return originX + gx * cellSize; }
        public int worldZ(int gz) { return originZ + gz * cellSize; }
    }

    private static final String FUTIAN_PATH = "/assets/blacklight/city_lod/futian_massing.bin.gz";
    private static final String LA_PATH = "/assets/blacklight/city_lod/los_angeles_massing.bin.gz";

    private static Grid futian;
    private static Grid losAngeles;
    private static boolean futianFailed, laFailed;
    private static TheaterSkylinePayload latestSkyline;
    private static long skylineReceivedTick;
    private static int skylineRevision;
    private static int districtColorRevision;
    private static int frontHotspotsRevision;
    private static Boolean lastSentVisualSub;

    static {
        com.codex.blacklight.config.BattlefieldVisualConfig.addChangeListener(CityMassingData::syncVisualSubscription);
    }

    private CityMassingData() {}

    public static Grid futian() {
        if (futian == null && !futianFailed) {
            futian = load(FUTIAN_PATH);
            if (futian == null) futianFailed = true;
        }
        return futian;
    }

    public static Grid losAngeles() {
        if (losAngeles == null && !laFailed) {
            losAngeles = load(LA_PATH);
            if (losAngeles == null) laFailed = true;
        }
        return losAngeles;
    }

    public static void acceptSkyline(TheaterSkylinePayload payload) {
        var level = Minecraft.getInstance().level;
        if (payload == null || level == null || !payload.dimension().equals(level.dimension().location())) {
            latestSkyline = null;
            return;
        }
        applySkylineSnapshot(payload, level.getGameTime());
    }

    /** Pure revision-splitting ingestion: identical snapshots refresh timestamp without triggering VBO or crowd rebuilds. */
    public static void applySkylineSnapshot(TheaterSkylinePayload payload, long gameTime) {
        if (payload == null) {
            if (latestSkyline != null) {
                latestSkyline = null;
                districtColorRevision++;
                frontHotspotsRevision++;
                skylineRevision++;
            }
            return;
        }
        var prev = latestSkyline;
        boolean dimChanged = prev == null || !prev.dimension().equals(payload.dimension());
        boolean colorChanged = dimChanged
                || prev.crisisStage() != payload.crisisStage()
                || !java.util.Arrays.equals(prev.districtStates(), payload.districtStates());
        boolean frontsChanged = dimChanged
                || !spatialHotspotsEqual(prev.hotspots(), payload.hotspots());
        latestSkyline = payload;
        skylineReceivedTick = gameTime;
        if (colorChanged) districtColorRevision++;
        if (frontsChanged) frontHotspotsRevision++;
        if (colorChanged || frontsChanged) skylineRevision++;
    }

    private static boolean spatialHotspotsEqual(java.util.List<TheaterSkylinePayload.Hotspot> a,
                                                java.util.List<TheaterSkylinePayload.Hotspot> b) {
        int i = 0, j = 0;
        while (true) {
            while (i < a.size() && a.get(i).kind() == TheaterSkylinePayload.HOTSPOT_HUB_STATE) i++;
            while (j < b.size() && b.get(j).kind() == TheaterSkylinePayload.HOTSPOT_HUB_STATE) j++;
            if (i >= a.size() || j >= b.size()) return i >= a.size() && j >= b.size();
            if (!a.get(i).equals(b.get(j))) return false;
            i++;
            j++;
        }
    }

    public static TheaterSkylinePayload skyline() {
        var level = Minecraft.getInstance().level;
        if (latestSkyline == null || level == null) return null;
        if (!latestSkyline.dimension().equals(level.dimension().location())) return null;
        if (level.getGameTime() - skylineReceivedTick > 400) return null;
        return latestSkyline;
    }

    public static int skylineRevision() { return skylineRevision; }
    public static int districtColorRevision() { return districtColorRevision; }
    public static int frontHotspotsRevision() { return frontHotspotsRevision; }

    public static void clearRuntime() {
        latestSkyline = null;
        skylineReceivedTick = 0;
        lastSentVisualSub = null;
        districtColorRevision++;
        frontHotspotsRevision++;
        skylineRevision++;
    }

    public static void syncVisualSubscription() {
        var mc = Minecraft.getInstance();
        if (mc == null || mc.getConnection() == null) return;
        boolean want = com.codex.blacklight.config.BattlefieldVisualConfig.anyBattlefieldVisualEnabled();
        if (lastSentVisualSub != null && lastSentVisualSub == want) return;
        lastSentVisualSub = want;
        com.codex.blacklight.network.BattlefieldVisualSubPayload.send(want);
    }

    @SubscribeEvent
    public static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        lastSentVisualSub = null;
        var mc = Minecraft.getInstance();
        if (mc != null) mc.execute(CityMassingData::syncVisualSubscription);
    }

    public static void releaseCachedGrids() {
        futian = null;
        losAngeles = null;
        futianFailed = false;
        laFailed = false;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clearRuntime();
        CityMassingRenderer.releaseGpuResources();
        CrisisAtmosphereSystem.releaseGpuResources();
    }

    public static Grid load(String resourcePath) {
        try (var raw = CityMassingData.class.getResourceAsStream(resourcePath)) {
            if (raw == null) return null;
            try (var in = new DataInputStream(new GZIPInputStream(raw))) {
                int magic = in.readInt();
                int version = in.readInt();
                if (magic != MAGIC || version != 1) return null;
                int originX = in.readInt();
                int originZ = in.readInt();
                int cellSize = in.readInt();
                int gridW = in.readInt();
                int gridD = in.readInt();
                int baseY = in.readInt();
                if (cellSize <= 0 || gridW <= 0 || gridD <= 0 || (long) gridW * gridD > 200_000L) return null;
                int n = gridW * gridD;
                byte[] heights = new byte[n];
                byte[] flags = new byte[n];
                byte[] shades = new byte[n];
                for (int i = 0; i < n; i++) {
                    heights[i] = in.readByte();
                    flags[i] = in.readByte();
                    shades[i] = in.readByte();
                }
                return new Grid(originX, originZ, cellSize, gridW, gridD, baseY, heights, flags, shades);
            }
        } catch (IOException ex) {
            return null;
        }
    }

    public static boolean isFutianDimension(ResourceLocation dim) {
        if (dim == null || !"blacklight".equals(dim.getNamespace())) return false;
        String path = dim.getPath();
        return "city".equals(path) || "crisis_sandbox".equals(path) || "crisis_story".equals(path);
    }

    /** Authoritative Futian dimension + geographic bounds check (supports city, crisis_sandbox, crisis_story, and world Futian; rejects foreign namespaces). */
    public static boolean isFutianArea(ResourceLocation dim, int blockX, int blockZ) {
        if (isFutianDimension(dim)) return true;
        if (dim != null && "blacklight".equals(dim.getNamespace()) && "world".equals(dim.getPath())) {
            return blockX >= -256 && blockX < com.codex.blacklight.city.FutianMap.WIDTH + 256
                    && blockZ >= -256 && blockZ < com.codex.blacklight.city.FutianDistricts.SOUTH_LIMIT + 256;
        }
        return false;
    }

    /** Authoritative Los Angeles dimension + geographic bounds check inside blacklight:world. */
    public static boolean isLosAngelesArea(ResourceLocation dim, int blockX, int blockZ) {
        return dim != null && "blacklight".equals(dim.getNamespace()) && "world".equals(dim.getPath())
                && com.codex.blacklight.city.LosAngelesMap.inside(blockX, blockZ);
    }
}
