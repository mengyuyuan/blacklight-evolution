package com.codex.blacklight.client;

import com.codex.blacklight.network.SwarmStatePayload;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.Vec3;

/** A north-up map centred on the player. One cache belongs to one command screen. */
final class SwarmTacticalMap {
    private static final int WORLD_SPAN = 104, STEP = 3, SAMPLES = 39;
    private static final int CHUNK_SPAN = (SAMPLES * STEP + 30) / 16;
    private static final int UNKNOWN = 0xFF25282D;
    private static final ResourceLocation TERRAIN = ResourceLocation.fromNamespaceAndPath("blacklight", "dynamic/swarm_terrain");
    private final int[][] colors = new int[SAMPLES][SAMPLES];
    private final boolean[][] visibleChunks = new boolean[CHUNK_SPAN][CHUNK_SPAN];
    private final Set<BlockPos> destinations = new HashSet<>();
    private DynamicTexture texture;
    private ClientLevel cachedLevel;
    private int anchorX, anchorZ, firstX, firstZ;
    private long sampledAt;

    Vec3 offset(double mouseX, double mouseY, ScreenRectangle rect) {
        return offset(mouseX, mouseY, rect, WORLD_SPAN);
    }

    Vec3 offset(double mouseX, double mouseY, ScreenRectangle rect, int worldSpan) {
        double scale = pixelsPerBlock(rect, worldSpan);
        return new Vec3((mouseX - centerX(rect)) / scale, 0, (mouseY - centerY(rect)) / scale);
    }

    void render(GuiGraphics g, Minecraft minecraft, SwarmStatePayload state, Vec3 pan, ScreenRectangle rect) {
        render(g, minecraft, state, pan, rect, member -> false, WORLD_SPAN, Float.NaN);
    }

    void render(GuiGraphics g, Minecraft minecraft, SwarmStatePayload state, Vec3 pan, ScreenRectangle rect,
                Predicate<SwarmStatePayload.Member> selected) {
        render(g, minecraft, state, pan, rect, selected, WORLD_SPAN, Float.NaN);
    }

    void render(GuiGraphics g, Minecraft minecraft, SwarmStatePayload state, Vec3 pan, ScreenRectangle rect,
                Predicate<SwarmStatePayload.Member> selected, int worldSpan, float cameraYaw) {
        if (minecraft.level == null || minecraft.player == null || rect.width() < 4 || rect.height() < 4) return;
        var level = minecraft.level;
        Vec3 player = minecraft.player.position();
        long tick = level.getGameTime();
        boolean dirty = level != cachedLevel || tick < sampledAt || tick - sampledAt >= 20
                || Math.abs(player.x - anchorX) > 6 || Math.abs(player.z - anchorZ) > 6;
        if (dirty) {
            sample(level, Mth.floor(player.x), Mth.floor(player.z), tick);
        }
        // Chunks may have left the client between terrain samples.
        for (int z = 0; z < CHUNK_SPAN; z++) {
            for (int x = 0; x < CHUNK_SPAN; x++) {
                boolean loaded = level.getChunkSource().getChunkNow((firstX >> 4) + x, (firstZ >> 4) + z) != null;
                if (loaded != visibleChunks[z][x]) {
                    visibleChunks[z][x] = loaded;
                    dirty = true;
                }
            }
        }
        var textures = minecraft.getTextureManager();
        if (texture == null || textures.getTexture(TERRAIN, null) != texture) {
            texture = new DynamicTexture(SAMPLES, SAMPLES, false);
            // The manager disposes the previous screen's texture when this fixed slot is replaced.
            textures.register(TERRAIN, texture);
            dirty = true;
        }
        if (dirty) uploadTerrain();

        double scale = pixelsPerBlock(rect, worldSpan), cx = centerX(rect), cy = centerY(rect);
        g.fill(rect.left(), rect.top(), rect.right(), rect.bottom(), UNKNOWN);
        g.enableScissor(rect.left() + 1, rect.top() + 1, rect.right() - 1, rect.bottom() - 1);
        try {
            int left = pixel(cx + (firstX - 1 - player.x) * scale);
            int top = pixel(cy + (firstZ - 1 - player.z) * scale);
            int right = pixel(cx + (firstX - 1 + SAMPLES * STEP - player.x) * scale);
            int bottom = pixel(cy + (firstZ - 1 + SAMPLES * STEP - player.z) * scale);
            g.blit(TERRAIN, left, top, right - left, bottom - top, 0F, 0F, SAMPLES, SAMPLES, SAMPLES, SAMPLES);
            g.drawManaged(() -> {
                destinations.clear();
                if (state != null) {
                    for (var member : state.members()) {
                        if (member.destination() != null && ("move".equals(member.order()) || "hold".equals(member.order()))
                                && selected.test(member)) destinations.add(member.destination());
                        var unit = level.getEntity(member.entityId());
                        if (unit == null || !unit.isAlive()) continue;
                        int x = pixel(cx + (unit.getX() - player.x) * scale);
                        int y = pixel(cy + (unit.getZ() - player.z) * scale);
                        g.fill(x - 2, y - 2, x + 2, y + 2, 0xFF242029);
                        g.fill(x - 1, y - 1, x + 1, y + 1, SwarmHudVisuals.groupColor(member.group()));
                    }
                }
                for (var pos : destinations) {
                    if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) continue;
                    int x = pixel(cx + (pos.getX() + .5 - player.x) * scale);
                    int y = pixel(cy + (pos.getZ() + .5 - player.z) * scale);
                    // Hollow 5x5 diamond leaves a stationed squad member visible in its centre.
                    int ink = 0xFFC4FFE3;
                    g.fill(x, y - 2, x + 1, y - 1, ink);
                    g.fill(x - 1, y - 1, x, y, ink);
                    g.fill(x + 1, y - 1, x + 2, y, ink);
                    g.fill(x - 2, y, x - 1, y + 1, ink);
                    g.fill(x + 2, y, x + 3, y + 1, ink);
                    g.fill(x - 1, y + 1, x, y + 2, ink);
                    g.fill(x + 1, y + 1, x + 2, y + 2, ink);
                    g.fill(x, y + 2, x + 1, y + 3, ink);
                }
                int px = pixel(cx), py = pixel(cy);
                g.fill(px - 2, py - 1, px + 3, py + 2, 0xFF261E24);
                g.fill(px - 1, py - 2, px + 2, py + 3, 0xFF261E24);
                g.fill(px - 1, py, px + 2, py + 1, 0xFFFFF4DF);
                g.fill(px, py - 1, px + 1, py + 2, 0xFFFFF4DF);
                int fx = Mth.clamp(pixel(cx + pan.x * scale), rect.left() + 5, rect.right() - 6);
                int fy = Mth.clamp(pixel(cy + pan.z * scale), rect.top() + 5, rect.bottom() - 6);
                if (Float.isFinite(cameraYaw)) {
                    double rad = Math.toRadians(cameraYaw);
                    double dx = -Math.sin(rad), dz = Math.cos(rad);
                    for (int step = 2; step <= 10; step += 2) {
                        int hx = Mth.clamp(fx + (int) Math.round(dx * step), rect.left() + 2, rect.right() - 3);
                        int hy = Mth.clamp(fy + (int) Math.round(dz * step), rect.top() + 2, rect.bottom() - 3);
                        g.fill(hx, hy, hx + 1, hy + 1, 0xCCFF9684);
                    }
                }
                g.renderOutline(fx - 4, fy - 4, 9, 9, 0xFFFFD594);
            });
            if (rect.width() >= 44 && rect.height() >= 34)
                g.drawString(minecraft.font, "N", rect.right() - 8, rect.top() + 2, 0xFFFFF4DF, true);
        } finally {
            g.disableScissor();
        }
        g.renderOutline(rect.left(), rect.top(), rect.width(), rect.height(), 0xFF806E70);
    }

    private void uploadTerrain() {
        var image = texture.getPixels();
        for (int z = 0; z < SAMPLES; z++) {
            int chunkZ = ((firstZ + z * STEP) >> 4) - (firstZ >> 4);
            for (int x = 0; x < SAMPLES; x++) {
                int chunkX = ((firstX + x * STEP) >> 4) - (firstX >> 4);
                int color = visibleChunks[chunkZ][chunkX] ? colors[z][x] : UNKNOWN;
                image.setPixelRGBA(x, z, FastColor.ABGR32.fromArgb32(color));
            }
        }
        texture.upload();
    }

    private void sample(ClientLevel level, int x, int z, long tick) {
        cachedLevel = level;
        sampledAt = tick;
        anchorX = x;
        anchorZ = z;
        firstX = Math.floorDiv(x, STEP) * STEP - (SAMPLES / 2) * STEP;
        firstZ = Math.floorDiv(z, STEP) * STEP - (SAMPLES / 2) * STEP;
        var pos = new BlockPos.MutableBlockPos();
        int[] north = new int[SAMPLES];
        int minY = level.getMinBuildHeight();
        for (int row = 0; row < SAMPLES; row++) {
            int worldZ = firstZ + row * STEP;
            for (int col = 0; col < SAMPLES; col++) {
                int worldX = firstX + col * STEP;
                var chunk = level.getChunkSource().getChunkNow(worldX >> 4, worldZ >> 4);
                colors[row][col] = UNKNOWN;
                int surfaceY = minY - 1;
                if (chunk != null) {
                    surfaceY = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, worldX, worldZ);
                    for (; surfaceY >= minY; surfaceY--) {
                        pos.set(worldX, surfaceY, worldZ);
                        var color = chunk.getBlockState(pos).getMapColor(chunk, pos);
                        if (color == MapColor.NONE) continue;
                        int slope = row > 0 && north[col] >= minY ? Integer.compare(surfaceY, north[col]) : 0;
                        colors[row][col] = shade(color.col, 154 + 24 * slope);
                        break;
                    }
                }
                north[col] = surfaceY;
            }
        }
    }

    private static int shade(int rgb, int light) {
        int r = (rgb >> 16 & 255) * light / 255;
        int g = (rgb >> 8 & 255) * light / 255;
        int b = (rgb & 255) * light / 255;
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    private static double pixelsPerBlock(ScreenRectangle rect, int worldSpan) {
        return Math.max(1, Math.max(rect.width(), rect.height()) - 2) / (double) Math.max(WORLD_SPAN, worldSpan);
    }

    private static double centerX(ScreenRectangle rect) { return rect.left() + rect.width() / 2.0; }
    private static double centerY(ScreenRectangle rect) { return rect.top() + rect.height() / 2.0; }
    private static int pixel(double value) { return (int) Math.round(value); }
}
