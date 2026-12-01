package com.codex.blacklight.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

/**
 * Tier 1 (56-140 blocks) persistent-VBO single-draw-call batched low-poly 3D echelon battlefield renderer.
 * Rebuilds its GPU VertexBuffer at ~5 Hz (or on >4m camera shift) instead of immediate-mode re-tessellation every frame!
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class CrowdProxyRenderer {
    private static VertexBuffer cachedBuffer;
    private static Object lastLevel;
    private static long uploadedTick = Long.MIN_VALUE;
    private static double uploadedCamX = Double.NaN, uploadedCamY = Double.NaN, uploadedCamZ = Double.NaN;
    private static int uploadedClusterCount = -1;
    private static int lastRenderedCount;
    private static int lastCulledFrontCount;
    private static int lastCheckedAgentCount;

    static {
        com.codex.blacklight.config.BattlefieldVisualConfig.addChangeListener(() -> {
            if (!CrowdProxySimulation.isEnabledNow()) {
                var mc = Minecraft.getInstance();
                if (mc != null) mc.execute(CrowdProxyRenderer::releaseGpuResources);
                else releaseGpuResources();
            }
        });
    }

    private CrowdProxyRenderer() {}

    public static void releaseGpuResources() {
        if (cachedBuffer != null) {
            try { cachedBuffer.close(); } catch (Throwable ignored) {}
            cachedBuffer = null;
        }
        uploadedTick = Long.MIN_VALUE;
        uploadedCamX = uploadedCamY = uploadedCamZ = Double.NaN;
        uploadedClusterCount = -1;
        lastRenderedCount = 0;
        lastCulledFrontCount = 0;
        lastCheckedAgentCount = 0;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        releaseGpuResources();
        lastLevel = null;
    }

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

    /** Smooth vertical transition scale at Tier 1 band edges [56..62]m and [134..140]m preventing abrupt 1-frame pop-in. */
    public static float tier1EdgeScale(double dist) {
        if (dist < CrowdProxySimulation.TIER1_MIN_DIST || dist > CrowdProxySimulation.TIER1_MAX_DIST) return 0.0F;
        if (dist < CrowdProxySimulation.TIER1_MIN_DIST + 6.0) {
            float t = (float) ((dist - CrowdProxySimulation.TIER1_MIN_DIST) / 6.0);
            return 0.35F + 0.65F * t;
        }
        if (dist > CrowdProxySimulation.TIER1_MAX_DIST - 6.0) {
            float t = (float) ((CrowdProxySimulation.TIER1_MAX_DIST - dist) / 6.0);
            return 0.35F + 0.65F * t;
        }
        return 1.0F;
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        if (ShaderPackCompat.isShadowPass()) return;
        if (!CrowdProxySimulation.isEnabledNow()) {
            if (cachedBuffer != null || lastRenderedCount != 0) releaseGpuResources();
            return;
        }
        var clusters = CrowdProxySimulation.clusters();
        if (clusters.isEmpty()) {
            if (cachedBuffer != null || lastRenderedCount != 0) releaseGpuResources();
            return;
        }

        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            if (cachedBuffer != null || lastRenderedCount != 0) releaseGpuResources();
            lastLevel = null;
            return;
        }
        if (mc.level != lastLevel) {
            releaseGpuResources();
            lastLevel = mc.level;
        }

        var cam = event.getCamera().getPosition();
        long nowTick = mc.level.getGameTime();
        boolean camMoved = Double.isNaN(uploadedCamX)
                || (cam.x - uploadedCamX) * (cam.x - uploadedCamX)
                + (cam.y - uploadedCamY) * (cam.y - uploadedCamY)
                + (cam.z - uploadedCamZ) * (cam.z - uploadedCamZ) > 16.0;
        boolean needsRebuild = cachedBuffer == null
                || uploadedTick == Long.MIN_VALUE
                || nowTick - uploadedTick >= 4L
                || nowTick < uploadedTick
                || uploadedClusterCount != clusters.size()
                || camMoved;

        if (needsRebuild) {
            float time = (nowTick % 12000L);
            Matrix4f idMv = new Matrix4f();
            var buf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            int drawn = 0;
            int culledFronts = 0;
            int checkedAgents = 0;

            for (int c = 0; c < clusters.size(); c++) {
                var cluster = clusters.get(c);
                if (cluster.bounds.distanceToSqr(cam) > CrowdProxySimulation.TIER1_MAX_DIST_SQ) {
                    culledFronts++;
                    continue;
                }
                emitFrontBarricadeLine(buf, idMv, mc.level, cluster.spec, cam.x, cam.y, cam.z, time, null);

                var list = cluster.agents;
                for (int i = 0; i < list.size(); i++) {
                    checkedAgents++;
                    var a = list.get(i);
                    double dx = a.x - cam.x, dy = a.y - cam.y, dz = a.z - cam.z;
                    double distSq = dx * dx + dy * dy + dz * dz;
                    if (!CrowdProxySimulation.isInTier1Band(distSq)) continue;

                    float rx = (float) dx, ry = (float) dy, rz = (float) dz;
                    float edge = tier1EdgeScale(Math.sqrt(distSq));
                    switch (a.role) {
                        case ARMOR_SPEARHEAD -> emitDetailedTank(buf, idMv, a, rx, ry, rz, time, edge);
                        case COMMAND_POST -> emitCommandPost(buf, idMv, a, rx, ry, rz, time, edge);
                        case JUGGERNAUT -> emitJuggernautHulk(buf, idMv, a, rx, ry, rz, time, edge);
                        case SWARM_NODE -> emitSwarmCommandNode(buf, idMv, a, rx, ry, rz, time, edge);
                        default -> emitHumanoidSixBox(buf, idMv, a, rx, ry, rz, time, edge);
                    }
                    drawn++;
                }
            }
            MeshData mesh = buf.build();
            if (mesh != null) {
                if (cachedBuffer == null) cachedBuffer = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
                cachedBuffer.bind();
                try {
                    cachedBuffer.upload(mesh);
                } finally {
                    VertexBuffer.unbind();
                }
            } else if (cachedBuffer != null) {
                try { cachedBuffer.close(); } catch (Throwable ignored) {}
                cachedBuffer = null;
            }
            uploadedTick = nowTick;
            uploadedCamX = cam.x;
            uploadedCamY = cam.y;
            uploadedCamZ = cam.z;
            uploadedClusterCount = clusters.size();
            lastRenderedCount = drawn;
            lastCulledFrontCount = culledFronts;
            lastCheckedAgentCount = checkedAgents;
        }

        if (cachedBuffer == null) return;

        boolean wasDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean wasBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean wasCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean wasDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int prevDepthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        var prevShader = RenderSystem.getShader();
        float[] prevShaderColor = RenderSystem.getShaderColor().clone();

        try {
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            RenderSystem.enableCull();
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

            Matrix4f drawMv = new Matrix4f(event.getModelViewMatrix());
            drawMv.translate((float) (uploadedCamX - cam.x), (float) (uploadedCamY - cam.y), (float) (uploadedCamZ - cam.z));
            cachedBuffer.bind();
            try {
                cachedBuffer.drawWithShader(drawMv, event.getProjectionMatrix(), GameRenderer.getPositionColorShader());
            } finally {
                VertexBuffer.unbind();
            }
        } finally {
            RenderSystem.depthFunc(prevDepthFunc);
            RenderSystem.depthMask(wasDepthMask);
            if (wasCull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            if (wasBlend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (wasDepth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            if (prevShader != null) RenderSystem.setShader(() -> prevShader);
            RenderSystem.setShaderColor(prevShaderColor[0], prevShaderColor[1], prevShaderColor[2], prevShaderColor[3]);
        }
    }

    /** Segmented concrete defensive roadblocks & hazard beacons snapped cleanly to real street heightmap. */
    private static void emitFrontBarricadeLine(BufferBuilder buf, Matrix4f mv,
                                               net.minecraft.client.multiplayer.ClientLevel level,
                                               CrowdProxySimulation.FrontSpec front,
                                               double camX, double camY, double camZ, float time,
                                               net.minecraft.client.renderer.culling.Frustum frustum) {
        float dirX = (float) front.dirX(), dirZ = (float) front.dirZ();
        float perpX = -dirZ, perpZ = dirX;
        int concrete = front.blackwatchFront() ? 0xFF3E444D : 0xFF8C8E89;
        int baseCol = 0xFF4F5250;
        int stripeCol = front.blackwatchFront() ? 0xFFD94A38 : 0xFFE6B43C;
        boolean strobeOn = ((int) (time * 0.25F) % 4) < 2;

        for (int b = 0; b < 4; b++) {
            double lat = (b - 1.5) * 9.5;
            double wx = front.x() + dirX * 5.6 + perpX * lat;
            double wz = front.z() + dirZ * 5.6 + perpZ * lat;
            double wy = front.y();
            int bx = Mth.floor(wx), bz = Mth.floor(wz);
            if (level != null && level.hasChunk(bx >> 4, bz >> 4)) {
                int h = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
                if (h > level.getMinBuildHeight() + 2 && Math.abs(h - wy) <= 18) {
                    wy = h;
                }
            }
            double dx = wx - camX, dy = wy - camY, dz = wz - camZ;
            double distSq = dx * dx + dy * dy + dz * dz;
            if (!CrowdProxySimulation.isInTier1Band(distSq)) continue;

            float rx = (float) dx, ry = (float) dy, rz = (float) dz;
            float e = tier1EdgeScale(Math.sqrt(distSq));
            addOrientedBox(buf, mv, rx, ry, rz, dirX, dirZ, 0.55F, 2.75F, 0.0F, 0.55F * e, baseCol);
            addOrientedBox(buf, mv, rx, ry, rz, dirX, dirZ, 0.36F, 2.65F, 0.55F * e, 1.30F * e, concrete);
            addOrientedBox(buf, mv, rx, ry, rz, dirX, dirZ, 0.40F, 2.45F, 0.96F * e, 1.14F * e, stripeCol);
            if (strobeOn && (b == 0 || b == 3)) {
                addBox(buf, mv, rx - 0.16F, ry + 1.32F * e, rz - 0.16F, rx + 0.16F, ry + 1.62F * e, rz + 0.16F,
                        front.blackwatchFront() ? 0xFFFF3830 : 0xFFFFC848);
            }
        }
    }

    private static void emitHumanoidSixBox(BufferBuilder buf, Matrix4f mv, CrowdProxySimulation.ProxyAgent a,
                                           float rx, float ry, float rz, float time, float edgeScale) {
        float s = a.heightScale * edgeScale;
        boolean stationary = a.role == CrowdProxySimulation.Role.FIRING_LINE;
        float stride = stationary ? 0.0F : computeStride(time, a.faction, a.seed);
        float bob = Math.abs(stride) * 0.08F;

        int torsoCol, headCol, limbCol;
        if (a.faction == CrowdProxySimulation.Faction.INFECTED) {
            boolean pincer = a.role == CrowdProxySimulation.Role.PINCER_FLANK;
            torsoCol = pincer ? 0xFF332934 : MegaSiegeHordeRenderer.civilianTorsoColor(a.seed);
            headCol = pincer ? 0xFF707572 : 0xFF7F8678;
            limbCol = pincer ? 0xFF231F26 : 0xFF282C32;
        } else if (a.faction == CrowdProxySimulation.Faction.BLACKWATCH) {
            torsoCol = 0xFF1C2027;
            headCol = 0xFF282024;
            limbCol = 0xFF14181E;
        } else {
            torsoCol = 0xFF4B5C43;
            headCol = 0xFF6B7356;
            limbCol = 0xFF364230;
        }

        float x = rx, y = ry + bob, z = rz;
        // 1) Torso
        addBox(buf, mv, x - 0.22F, y + 0.72F * s, z - 0.14F, x + 0.22F, y + 1.40F * s, z + 0.14F, torsoCol);
        // 2) Head (predatory forward hunch for infected & pincers)
        float hunch = a.faction == CrowdProxySimulation.Faction.INFECTED
                ? (a.role == CrowdProxySimulation.Role.PINCER_FLANK ? 0.20F : 0.10F) : 0.0F;
        addBox(buf, mv, x - 0.16F + a.dirX * hunch, y + 1.42F * s, z - 0.16F + a.dirZ * hunch,
                x + 0.16F + a.dirX * hunch, y + 1.78F * s, z + 0.16F + a.dirZ * hunch, headCol);
        // 3-4) Legs
        float legSwing = stride * 0.26F;
        addBox(buf, mv, x - 0.20F + a.dirX * legSwing, y, z - 0.10F + a.dirZ * legSwing,
                x - 0.02F + a.dirX * legSwing, y + 0.72F * s, z + 0.10F + a.dirZ * legSwing, limbCol);
        addBox(buf, mv, x + 0.02F - a.dirX * legSwing, y, z - 0.10F - a.dirZ * legSwing,
                x + 0.20F - a.dirX * legSwing, y + 0.72F * s, z + 0.10F - a.dirZ * legSwing, limbCol);
        // 5-6) Arms (claw lunge for infected, braced rifle forward for military)
        float armFwd = a.faction == CrowdProxySimulation.Faction.INFECTED ? 0.28F : 0.24F;
        addBox(buf, mv, x - 0.34F + a.dirX * armFwd, y + 0.85F * s, z - 0.09F + a.dirZ * armFwd,
                x - 0.22F + a.dirX * armFwd, y + 1.36F * s, z + 0.09F + a.dirZ * armFwd, limbCol);
        addBox(buf, mv, x + 0.22F + a.dirX * armFwd, y + 0.85F * s, z - 0.09F + a.dirZ * armFwd,
                x + 0.34F + a.dirX * armFwd, y + 1.36F * s, z + 0.09F + a.dirZ * armFwd, limbCol);

        // Synchronized disciplined rifle volley flashes & golden horizontal tracers from the firing line!
        if (a.role == CrowdProxySimulation.Role.FIRING_LINE) {
            int volleyPhase = ((int) (time * 0.75F) + (a.seed & 31)) & 15;
            if (volleyPhase < 2) {
                float fx = x + a.dirX * 0.65F;
                float fy = y + 1.24F * s;
                float fz = z + a.dirZ * 0.65F;
                int flashCol = a.faction == CrowdProxySimulation.Faction.BLACKWATCH ? 0xFFFF8866 : 0xFFFFD866;
                addBox(buf, mv, fx - 0.14F, fy - 0.14F, fz - 0.14F, fx + 0.14F, fy + 0.14F, fz + 0.14F, flashCol);
                // Crisp glowing horizontal rifle/MG tracer streak slicing into the no-man's-land kill zone!
                if ((a.seed & 3) == 0) {
                    float travel = 2.0F + volleyPhase * 6.5F + ((a.seed >>> 4) & 7) * 0.7F;
                    float segLen = 5.5F;
                    float tx0 = fx + a.dirX * travel, tz0 = fz + a.dirZ * travel;
                    float tx1 = fx + a.dirX * (travel + segLen), tz1 = fz + a.dirZ * (travel + segLen);
                    emitTracerBeam(buf, mv, tx0, fy, tz0, tx1, fy - 0.15F, tz1, 0.09F, flashCol);
                }
            }
        } else if (a.role == CrowdProxySimulation.Role.VANGUARD && (a.seed & 15) == 0) {
            // Occasional toxic green Spitter acid volley lobbed from infected vanguard toward barricade
            int spitCycle = ((int) (time * 0.40F) + (a.seed & 31)) % 36;
            if (spitCycle < 8) {
                float frac = spitCycle / 8.0F;
                float dist = 1.5F + frac * 14.0F;
                float arcY = y + 1.5F + 3.2F * frac * (1.0F - frac);
                float sx = x + a.dirX * dist, sz = z + a.dirZ * dist;
                addBox(buf, mv, sx - 0.18F, arcY - 0.18F, sz - 0.18F, sx + 0.18F, arcY + 0.18F, sz + 0.18F, 0xFF74F042);
            }
        }
    }

    /** Multi-part 3D Main Battle Tank / IFV silhouette with oriented sloped hull, tracks, turret, and 120mm gun barrel. */
    private static void emitDetailedTank(BufferBuilder buf, Matrix4f mv, CrowdProxySimulation.ProxyAgent a,
                                         float rx, float ry, float rz, float time, float e) {
        boolean bw = a.faction == CrowdProxySimulation.Faction.BLACKWATCH;
        int trackCol = 0xFF1A1E1E;
        int hullCol = bw ? 0xFF282F38 : 0xFF536349;
        int turretCol = bw ? 0xFF1E242C : 0xFF42503A;
        int barrelCol = bw ? 0xFF14181F : 0xFF2E372A;
        float fx = a.dirX, fz = a.dirZ;
        float px = -fz, pz = fx;

        // Twin armored track sponsons
        addOrientedBox(buf, mv, rx + px * 1.38F, ry, rz + pz * 1.38F, fx, fz, 2.35F, 0.42F, 0.0F, 0.85F * e, trackCol);
        addOrientedBox(buf, mv, rx - px * 1.38F, ry, rz - pz * 1.38F, fx, fz, 2.35F, 0.42F, 0.0F, 0.85F * e, trackCol);
        // Main armored lower & upper hull
        addOrientedBox(buf, mv, rx, ry, rz, fx, fz, 2.45F, 1.35F, 0.35F * e, 1.45F * e, hullCol);
        // Armored turret + commander cupola
        addOrientedBox(buf, mv, rx - fx * 0.20F, ry, rz - fz * 0.20F, fx, fz, 1.35F, 1.05F, 1.45F * e, 2.22F * e, turretCol);
        addOrientedBox(buf, mv, rx - fx * 0.65F + px * 0.35F, ry, rz - fz * 0.65F + pz * 0.35F, fx, fz, 0.35F, 0.35F, 2.22F * e, 2.55F * e, hullCol);
        // Extended 120mm main gun barrel aimed straight downrange!
        addOrientedBox(buf, mv, rx + fx * 2.25F, ry, rz + fz * 2.25F, fx, fz, 1.65F, 0.16F, 1.72F * e, 1.98F * e, barrelCol);

        // Periodic high-velocity 120mm cannon fire flash + blazing shell tracer bolt!
        int fireTick = ((int) (time * 0.32F) + (a.seed & 31)) % 28;
        if (fireTick < 3 && e >= 0.7F) {
            float mx = rx + fx * 4.05F, my = ry + 1.85F * e, mz = rz + fz * 4.05F;
            float blastR = fireTick == 0 ? 0.62F : 0.38F;
            addBox(buf, mv, mx - blastR, my - blastR, mz - blastR, mx + blastR, my + blastR, mz + blastR, 0xFFFFC448);
            float d0 = 4.2F + fireTick * 10.5F;
            float d1 = d0 + 9.0F;
            emitTracerBeam(buf, mv, rx + fx * d0, my, rz + fz * d0, rx + fx * d1, my - 0.35F, rz + fz * d1, 0.24F, 0xFFFF9A2E);
        }
    }

    /** Stationary rear field command shelter & pulsing tactical radar mast. */
    private static void emitCommandPost(BufferBuilder buf, Matrix4f mv, CrowdProxySimulation.ProxyAgent a,
                                        float rx, float ry, float rz, float time, float e) {
        boolean bw = a.faction == CrowdProxySimulation.Faction.BLACKWATCH;
        int bodyCol = bw ? 0xFF232830 : 0xFF495641;
        int roofCol = bw ? 0xFF333B46 : 0xFF637059;
        addOrientedBox(buf, mv, rx, ry, rz, a.dirX, a.dirZ, 1.8F, 2.2F, 0.0F, 2.4F * e, bodyCol);
        addOrientedBox(buf, mv, rx, ry, rz, a.dirX, a.dirZ, 1.9F, 2.3F, 2.4F * e, 2.7F * e, roofCol);
        // Tactical comms antenna mast + pulsing command beacon
        addBox(buf, mv, rx - 0.14F, ry + 2.7F * e, rz - 0.14F, rx + 0.14F, ry + 5.8F * e, rz + 0.14F, 0xFF7B858C);
        float spin = time * 0.18F;
        float dx = Mth.cos(spin) * 0.85F, dz = Mth.sin(spin) * 0.85F;
        addOrientedBox(buf, mv, rx, ry, rz, dx, dz, 0.12F, 0.95F, 5.1F * e, 5.55F * e, 0xFFB0BEC5);
        int beacon = ((int) (time * 0.3F) % 6) < 3 ? (bw ? 0xFFFF4238 : 0xFF48E5B8) : 0xFF2B6B5C;
        addBox(buf, mv, rx - 0.24F, ry + 5.8F * e, rz - 0.24F, rx + 0.24F, ry + 6.28F * e, rz + 0.24F, beacon);
    }

    /** Towering 2.2x+ Brute / Spine-Beast Juggernaut siege-breaker punching down the central axis. */
    private static void emitJuggernautHulk(BufferBuilder buf, Matrix4f mv, CrowdProxySimulation.ProxyAgent a,
                                           float rx, float ry, float rz, float time, float edgeScale) {
        float h = a.heightScale;
        float s = h * edgeScale;
        float stride = Mth.sin(time * 0.26F + CrowdProxySimulation.normalizedPhase(a.seed));
        float bob = Math.abs(stride) * 0.12F;
        int armorDark = 0xFF2B1014;
        int fleshMid = 0xFF5A161E;
        int bioGlow = 0xFFE6283B;
        float x = rx, y = ry + bob, z = rz;
        float fx = a.dirX, fz = a.dirZ;
        float px = -fz, pz = fx;

        // Keep horizontal torso/core width on unscaled h so arms never detach at Tier-1 edges; scale only Y by edgeScale.
        addOrientedBox(buf, mv, x, y, z, fx, fz, 0.30F * h, 0.36F * h, 0.72F * s, 1.56F * s, armorDark);
        addOrientedBox(buf, mv, x + fx * 0.29F * h, y, z + fz * 0.29F * h, fx, fz, 0.06F * h, 0.16F * h, 0.96F * s, 1.40F * s, bioGlow);
        // Hunched horned head
        addBox(buf, mv, x - 0.26F + fx * 0.32F, y + 1.48F * s, z - 0.26F + fz * 0.32F,
                x + 0.26F + fx * 0.32F, y + 1.92F * s, z + 0.26F + fz * 0.32F, fleshMid);
        // Oversized spiked siege-hammer arms
        float armSwing = stride * 0.35F;
        addBox(buf, mv, x + px * 0.78F - 0.34F + fx * (0.25F + armSwing), y + 0.52F * s, z + pz * 0.78F - 0.34F + fz * (0.25F + armSwing),
                x + px * 0.78F + 0.34F + fx * (0.25F + armSwing), y + 1.52F * s, z + pz * 0.78F + 0.34F + fz * (0.25F + armSwing), fleshMid);
        addBox(buf, mv, x - px * 0.78F - 0.34F + fx * (0.25F - armSwing), y + 0.52F * s, z - pz * 0.78F - 0.34F + fz * (0.25F - armSwing),
                x - px * 0.78F + 0.34F + fx * (0.25F - armSwing), y + 1.52F * s, z - pz * 0.78F + 0.34F + fz * (0.25F - armSwing), fleshMid);
        // Heavy pillar legs
        addBox(buf, mv, x + px * 0.32F - 0.24F + fx * armSwing, y, z + pz * 0.32F - 0.24F + fz * armSwing,
                x + px * 0.32F + 0.24F + fx * armSwing, y + 0.74F * s, z + pz * 0.32F + 0.24F + fz * armSwing, armorDark);
        addBox(buf, mv, x - px * 0.32F - 0.24F - fx * armSwing, y, z - pz * 0.32F - 0.24F - fz * armSwing,
                x - px * 0.32F + 0.24F - fx * armSwing, y + 0.74F * s, z - pz * 0.32F + 0.24F - fz * armSwing, armorDark);
    }

    /** Eerie levitating Swarm Command Arbiter / Relay Host with pulsing crimson-violet synaptic spire. */
    private static void emitSwarmCommandNode(BufferBuilder buf, Matrix4f mv, CrowdProxySimulation.ProxyAgent a,
                                             float rx, float ry, float rz, float time, float e) {
        float pulse = 0.5F + 0.5F * Mth.sin(time * 0.22F + CrowdProxySimulation.normalizedPhase(a.seed));
        int shellCol = 0xFF281022;
        int coreCol = pulse > 0.45F ? 0xFFF03268 : 0xFFB01E4C;
        // Tall slender floating dark chitin spire
        addBox(buf, mv, rx - 0.36F, ry + 0.4F * e, rz - 0.36F, rx + 0.36F, ry + 3.4F * e, rz + 0.36F, shellCol);
        // Glowing pulsing synaptic core orb
        float rOrb = (0.42F + pulse * 0.16F) * e;
        addBox(buf, mv, rx - rOrb, ry + 3.55F * e, rz - rOrb, rx + rOrb, ry + 3.55F * e + rOrb * 2.0F, rz + rOrb, coreCol);
        // Orbiting neural tendrils
        float ang = time * 0.14F + CrowdProxySimulation.normalizedPhase(a.seed);
        for (int k = 0; k < 2; k++) {
            float ox = Mth.cos(ang + k * Mth.PI) * 1.15F;
            float oz = Mth.sin(ang + k * Mth.PI) * 1.15F;
            addBox(buf, mv, rx + ox - 0.16F, ry + 2.2F * e, rz + oz - 0.16F, rx + ox + 0.16F, ry + 3.6F * e, rz + oz + 0.16F, 0xFF8C1D42);
        }
    }

    /** Thin glowing 3D beam box aligned along arbitrary horizontal tracer vector (x0,y0,z0) -> (x1,y1,z1). */
    private static void emitTracerBeam(BufferBuilder buf, Matrix4f mv,
                                       float x0, float y0, float z0, float x1, float y1, float z1,
                                       float halfThick, int argb) {
        float dx = x1 - x0, dz = z1 - z0;
        float len = Mth.sqrt(dx * dx + dz * dz);
        if (len < 0.05F) return;
        float px = (-dz / len) * halfThick;
        float pz = (dx / len) * halfThick;
        int a = (argb >>> 24) & 255, r = (argb >>> 16) & 255, g = (argb >>> 8) & 255, b = argb & 255;
        // Top ribbon face (visible from elevated aerial cameras) + two vertical side faces (visible from horizon)
        quad(buf, mv, x0 - px, y0 + halfThick, z0 - pz, x0 + px, y0 + halfThick, z0 + pz,
                x1 + px, y1 + halfThick, z1 + pz, x1 - px, y1 + halfThick, z1 - pz, r, g, b, a);
        // Two side faces (visible from low horizon cameras!)
        quad(buf, mv, x0 + px, y0 - halfThick, z0 + pz, x1 + px, y1 - halfThick, z1 + pz,
                x1 + px, y1 + halfThick, z1 + pz, x0 + px, y0 + halfThick, z0 + pz, r, g, b, a);
        quad(buf, mv, x1 - px, y1 - halfThick, z1 - pz, x0 - px, y0 - halfThick, z0 - pz,
                x0 - px, y0 + halfThick, z0 - pz, x1 - px, y1 + halfThick, z1 - pz, r, g, b, a);
    }

    /** Axis-rotated solid prism aligned with horizontal forward vector (fx, fz). */
    private static void addOrientedBox(BufferBuilder buf, Matrix4f mv,
                                       float cx, float cy, float cz, float fx, float fz,
                                       float halfFwd, float halfSide, float y0, float y1, int argb) {
        float len = Mth.sqrt(fx * fx + fz * fz);
        float ux = len > 1e-4F ? fx / len : 1.0F;
        float uz = len > 1e-4F ? fz / len : 0.0F;
        float sx = -uz, sz = ux;

        float flx = cx + ux * halfFwd + sx * halfSide, flz = cz + uz * halfFwd + sz * halfSide;
        float frx = cx + ux * halfFwd - sx * halfSide, frz = cz + uz * halfFwd - sz * halfSide;
        float blx = cx - ux * halfFwd + sx * halfSide, blz = cz - uz * halfFwd + sz * halfSide;
        float brx = cx - ux * halfFwd - sx * halfSide, brz = cz - uz * halfFwd - sz * halfSide;
        float bot = cy + y0, top = cy + y1;

        int a = (argb >>> 24) & 255;
        int r = (argb >>> 16) & 255;
        int g = (argb >>> 8) & 255;
        int b = argb & 255;
        int rS = (int) (r * 0.85F), gS = (int) (g * 0.85F), bS = (int) (b * 0.85F);
        int rD = (int) (r * 0.72F), gD = (int) (g * 0.72F), bD = (int) (b * 0.72F);

        // Top
        quad(buf, mv, blx, top, blz, flx, top, flz, frx, top, frz, brx, top, brz, r, g, b, a);
        // Front
        quad(buf, mv, flx, bot, flz, frx, bot, frz, frx, top, frz, flx, top, flz, rS, gS, bS, a);
        // Back
        quad(buf, mv, brx, bot, brz, blx, bot, blz, blx, top, blz, brx, top, brz, rS, gS, bS, a);
        // Left
        quad(buf, mv, blx, bot, blz, flx, bot, flz, flx, top, flz, blx, top, blz, rD, gD, bD, a);
        // Right
        quad(buf, mv, frx, bot, frz, brx, bot, brz, brx, top, brz, frx, top, frz, rD, gD, bD, a);
    }

    private static void addBox(BufferBuilder buf, Matrix4f mv,
                               float x0, float y0, float z0, float x1, float y1, float z1, int argb) {
        int a = (argb >>> 24) & 255;
        int r = (argb >>> 16) & 255;
        int g = (argb >>> 8) & 255;
        int b = argb & 255;
        int rSide = (int) (r * 0.84F), gSide = (int) (g * 0.84F), bSide = (int) (b * 0.84F);
        int rDark = (int) (r * 0.72F), gDark = (int) (g * 0.72F), bDark = (int) (b * 0.72F);

        quad(buf, mv, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, r, g, b, a);
        quad(buf, mv, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, rSide, gSide, bSide, a);
        quad(buf, mv, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, rSide, gSide, bSide, a);
        quad(buf, mv, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, rDark, gDark, bDark, a);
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
