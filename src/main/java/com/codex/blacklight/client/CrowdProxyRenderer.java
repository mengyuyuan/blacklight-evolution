package com.codex.blacklight.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

/**
 * Tier 1 (56-140 blocks) single-draw-call batched low-poly 3D crowd renderer.
 * Draws animated 6-part humanoid silhouettes (infected surge waves vs Regular Army / Blackwatch firing lines),
 * armored vehicle hulls, and pulsing muzzle flashes — 100% compatible with Vanilla, Sodium, and Iris.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class CrowdProxyRenderer {
    private static int lastRenderedCount;
    private static int lastCulledFrontCount;
    private static int lastCheckedAgentCount;

    private CrowdProxyRenderer() {}

    public static int lastRenderedCount() { return lastRenderedCount; }
    public static int lastCulledFrontCount() { return lastCulledFrontCount; }
    public static int lastCheckedAgentCount() { return lastCheckedAgentCount; }

    /** Pure float-precision verification helper: camera subtraction happens in double before float vertex emission. */
    public static float torsoWidthAtWorldX(double agentX, double camX) {
        float rx = (float) (agentX - camX);
        return (rx + 0.22F) - (rx - 0.22F);
    }

    /** Pure stride phase helper using normalized seed phase so large signed seeds never freeze. */
    public static float computeStride(float time, CrowdProxySimulation.Faction faction, int seed) {
        float rate = faction == CrowdProxySimulation.Faction.INFECTED ? 0.55F : 0.34F;
        return Mth.sin(time * rate + CrowdProxySimulation.normalizedPhase(seed));
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        if (ShaderPackCompat.isShadowPass()) return;
        lastRenderedCount = 0;
        lastCulledFrontCount = 0;
        lastCheckedAgentCount = 0;
        if (!CrowdProxySimulation.isEnabledNow()) return;
        var clusters = CrowdProxySimulation.clusters();
        if (clusters.isEmpty()) return;

        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;

        var cam = event.getCamera().getPosition();
        float time = (mc.level.getGameTime() % 12000L) + event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var frustum = event.getFrustum();

        // Subtract camera position in double precision before emitting camera-relative float32 vertices
        // so high-coordinate maps (e.g., Los Angeles X = 13,129,400) preserve full sub-centimeter silhouette width.
        Matrix4f mv = new Matrix4f();

        boolean wasDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean wasBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        float[] prevShaderColor = RenderSystem.getShaderColor().clone();

        try {
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            RenderSystem.enableCull();
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

            var buf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            int drawn = 0;
            int culledFronts = 0;
            int checkedAgents = 0;

            for (int c = 0; c < clusters.size(); c++) {
                var cluster = clusters.get(c);
                // Front-level AABB distance & frustum culling before touching individual agents.
                if (cluster.bounds.distanceToSqr(cam) > CrowdProxySimulation.TIER1_MAX_DIST_SQ
                        || !frustum.isVisible(cluster.bounds)) {
                    culledFronts++;
                    continue;
                }
                var list = cluster.agents;
                for (int i = 0; i < list.size(); i++) {
                    checkedAgents++;
                    var a = list.get(i);
                    double dx = a.x - cam.x, dy = a.y - cam.y, dz = a.z - cam.z;
                    double distSq = dx * dx + dy * dy + dz * dz;
                    if (!CrowdProxySimulation.isInTier1Band(distSq)) continue;
                    float halfExt = a.armored ? 2.4F : 0.8F;
                    if (!frustum.isVisible(new AABB(a.x - halfExt, a.y, a.z - halfExt, a.x + halfExt, a.y + 2.6, a.z + halfExt))) continue;

                    float rx = (float) dx, ry = (float) dy, rz = (float) dz;
                    if (a.armored) {
                        emitArmoredBox(buf, mv, a, rx, ry, rz, time);
                    } else {
                        emitHumanoidSixBox(buf, mv, a, rx, ry, rz, time);
                    }
                    drawn++;
                }
            }

            var mesh = buf.build();
            if (mesh != null) {
                BufferUploader.drawWithShader(mesh);
            }
            lastRenderedCount = drawn;
            lastCulledFrontCount = culledFronts;
            lastCheckedAgentCount = checkedAgents;
        } finally {
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            if (wasBlend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (wasDepth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            RenderSystem.setShaderColor(prevShaderColor[0], prevShaderColor[1], prevShaderColor[2], prevShaderColor[3]);
        }
    }

    private static void emitHumanoidSixBox(BufferBuilder buf, Matrix4f mv, CrowdProxySimulation.ProxyAgent a,
                                           float rx, float ry, float rz, float time) {
        float s = a.heightScale;
        float stride = computeStride(time, a.faction, a.seed);
        float bob = Math.abs(stride) * 0.08F;

        int torsoCol, headCol, limbCol;
        if (a.faction == CrowdProxySimulation.Faction.INFECTED) {
            torsoCol = 0xFF421C1E;
            headCol = 0xFF5D2628;
            limbCol = 0xFF321618;
        } else if (a.faction == CrowdProxySimulation.Faction.BLACKWATCH) {
            torsoCol = 0xFF1E2228;
            headCol = 0xFF282022;
            limbCol = 0xFF171A1F;
        } else {
            torsoCol = 0xFF4A5942;
            headCol = 0xFF3D4A36;
            limbCol = 0xFF394433;
        }

        float x = rx, y = ry + bob, z = rz;
        // 1) Torso
        addBox(buf, mv, x - 0.22F, y + 0.72F * s, z - 0.14F, x + 0.22F, y + 1.40F * s, z + 0.14F, torsoCol);
        // 2) Head (slight hunch forward for infected)
        float hunch = a.faction == CrowdProxySimulation.Faction.INFECTED ? 0.10F : 0.0F;
        addBox(buf, mv, x - 0.16F + a.dirX * hunch, y + 1.42F * s, z - 0.16F + a.dirZ * hunch,
                x + 0.16F + a.dirX * hunch, y + 1.78F * s, z + 0.16F + a.dirZ * hunch, headCol);
        // 3-4) Swinging legs
        float legSwing = stride * 0.24F;
        addBox(buf, mv, x - 0.20F + a.dirX * legSwing, y, z - 0.10F + a.dirZ * legSwing,
                x - 0.02F + a.dirX * legSwing, y + 0.72F * s, z + 0.10F + a.dirZ * legSwing, limbCol);
        addBox(buf, mv, x + 0.02F - a.dirX * legSwing, y, z - 0.10F - a.dirZ * legSwing,
                x + 0.20F - a.dirX * legSwing, y + 0.72F * s, z + 0.10F - a.dirZ * legSwing, limbCol);
        // 5-6) Swinging arms (raised lunge for infected, braced forward for soldiers)
        float armFwd = a.faction == CrowdProxySimulation.Faction.INFECTED ? 0.26F : 0.20F;
        addBox(buf, mv, x - 0.34F + a.dirX * armFwd, y + 0.85F * s, z - 0.09F + a.dirZ * armFwd,
                x - 0.22F + a.dirX * armFwd, y + 1.36F * s, z + 0.09F + a.dirZ * armFwd, limbCol);
        addBox(buf, mv, x + 0.22F + a.dirX * armFwd, y + 0.85F * s, z - 0.09F + a.dirZ * armFwd,
                x + 0.34F + a.dirX * armFwd, y + 1.36F * s, z + 0.09F + a.dirZ * armFwd, limbCol);

        // Periodic muzzle flash spark on Military / Blackwatch firing line
        if (a.faction != CrowdProxySimulation.Faction.INFECTED && (((int) (time * 0.6F) + (a.seed & 31)) & 15) == 0) {
            float fx = x + a.dirX * 0.65F;
            float fy = y + 1.24F * s;
            float fz = z + a.dirZ * 0.65F;
            addBox(buf, mv, fx - 0.12F, fy - 0.12F, fz - 0.12F, fx + 0.12F, fy + 0.12F, fz + 0.12F, 0xFFFFCA5A);
        }
    }

    private static void emitArmoredBox(BufferBuilder buf, Matrix4f mv, CrowdProxySimulation.ProxyAgent a,
                                       float rx, float ry, float rz, float time) {
        int hullCol = a.faction == CrowdProxySimulation.Faction.BLACKWATCH ? 0xFF252A30 : 0xFF4F5D46;
        int turretCol = a.faction == CrowdProxySimulation.Faction.BLACKWATCH ? 0xFF1A1E24 : 0xFF3E4B37;
        float x = rx, y = ry, z = rz;
        // Hull + Turret low-poly armored silhouette
        addBox(buf, mv, x - 1.55F, y + 0.2F, z - 1.55F, x + 1.55F, y + 1.45F, z + 1.55F, hullCol);
        addBox(buf, mv, x - 0.85F, y + 1.45F, z - 0.85F, x + 0.85F, y + 2.20F, z + 0.85F, turretCol);
        if ((((int) (time * 0.35F) + (a.seed & 31)) & 23) == 0) {
            float fx = x + a.dirX * 2.1F;
            float fy = y + 1.85F;
            float fz = z + a.dirZ * 2.1F;
            addBox(buf, mv, fx - 0.32F, fy - 0.32F, fz - 0.32F, fx + 0.32F, fy + 0.32F, fz + 0.32F, 0xFFFFB240);
        }
    }

    private static void addBox(BufferBuilder buf, Matrix4f mv,
                               float x0, float y0, float z0, float x1, float y1, float z1, int argb) {
        int a = (argb >>> 24) & 255;
        int r = (argb >>> 16) & 255;
        int g = (argb >>> 8) & 255;
        int b = argb & 255;
        int rSide = (int) (r * 0.84F), gSide = (int) (g * 0.84F), bSide = (int) (b * 0.84F);
        int rDark = (int) (r * 0.72F), gDark = (int) (g * 0.72F), bDark = (int) (b * 0.72F);

        // Top
        quad(buf, mv, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, r, g, b, a);
        // North
        quad(buf, mv, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, rSide, gSide, bSide, a);
        // South
        quad(buf, mv, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, rSide, gSide, bSide, a);
        // West
        quad(buf, mv, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, rDark, gDark, bDark, a);
        // East
        quad(buf, mv, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, rDark, gDark, bDark, a);
    }

    private static void quad(BufferBuilder buf, Matrix4f mv,
                             float x0, float y0, float z0, float x1, float y1, float z1,
                             float x2, float y2, float z2, float x3, float y3, float z3,
                             int r, int g, int b, int a) {
        buf.addVertex(mv, x0, y0, z0).setColor(r, g, b, a);
        buf.addVertex(mv, x1, y1, z1).setColor(r, g, b, a);
        buf.addVertex(mv, x2, y2, z2).setColor(r, g, b, a);
        buf.addVertex(mv, x3, y3, z3).setColor(r, g, b, a);
    }
}
