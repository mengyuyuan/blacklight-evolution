package com.codex.blacklight.client;

import com.codex.blacklight.config.BattlefieldVisualConfig;
import com.codex.blacklight.entity.ChoirMind;
import com.codex.blacklight.entity.CivilianVehicle;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.entity.RelayHost;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.military.MilitaryRole;
import com.codex.blacklight.military.vehicle.FieldEquipment;
import com.codex.blacklight.registry.MilitaryFacilityBlocks;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

/**
 * Close-range (<56m) embodied tactical visual bridge unifying R7 macro iconography with live entities:
 * 1) Swarm Command Nodes (ChoirMind / RelayHost) pulsing crimson-violet synaptic ground ring & crown halo,
 * 2) Military vehicles emergency strobes (medical/convoy) + armored turret beacons & dusk/night headlights,
 * 3) Officers & active RTOs subtle diegetic command chevrons and radio-call beacon rings,
 * 4) Cached street barricade hazard strobes & military searchlight cones (0 per-frame block scan cost).
 * Strictly honors OFF preset (zero CPU/GPU work), ShaderPackCompat.isShadowPass(), and Iris/Sodium G-buffer safety.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class EmbodiedBattlefieldOverlayRenderer {
    private static final int MAX_BEACONS = 24;
    private static final int MAX_BEACON_RADIUS = 18;
    private static final int RINGS_PER_TICK = 3;
    private static final double ENTITY_RANGE = 60.0;
    private static final double ENTITY_RANGE_SQ = ENTITY_RANGE * ENTITY_RANGE;

    private record BeaconPos(double x, double y, double z, boolean searchlight) {}

    private static final List<BeaconPos> CACHED_BEACONS = new ArrayList<>(MAX_BEACONS);
    private static final List<BeaconPos> STAGING_BEACONS = new ArrayList<>(MAX_BEACONS);
    private static final List<MilitaryVehicle> CACHED_VEHICLES = new ArrayList<>(16);
    private static final List<CivilianVehicle> CACHED_CIV_VEHICLES = new ArrayList<>(16);
    private static final List<MilitarySoldier> CACHED_OFFICERS = new ArrayList<>(24);
    private static final List<ChoirMind> CACHED_ARBITERS = new ArrayList<>(8);
    private static final List<RelayHost> CACHED_RELAYS = new ArrayList<>(8);
    private static ClientLevel lastLevel;
    private static long lastScanTick = Long.MIN_VALUE;
    private static long lastEntityCacheTick = Long.MIN_VALUE;
    private static int lastScanX = Integer.MIN_VALUE, lastScanY = Integer.MIN_VALUE, lastScanZ = Integer.MIN_VALUE;
    private static int sweepOriginX, sweepOriginY, sweepOriginZ;
    private static int sweepRing = MAX_BEACON_RADIUS + 1;

    static {
        BattlefieldVisualConfig.addChangeListener(() -> {
            if (!isActiveNow()) {
                clearCaches();
            }
        });
    }

    private static void clearCaches() {
        CACHED_BEACONS.clear();
        STAGING_BEACONS.clear();
        CACHED_VEHICLES.clear();
        CACHED_CIV_VEHICLES.clear();
        CACHED_OFFICERS.clear();
        CACHED_ARBITERS.clear();
        CACHED_RELAYS.clear();
        lastScanTick = Long.MIN_VALUE;
        lastEntityCacheTick = Long.MIN_VALUE;
        sweepRing = MAX_BEACON_RADIUS + 1;
    }

    private EmbodiedBattlefieldOverlayRenderer() {}

    public static boolean isActiveNow() {
        return BattlefieldVisualConfig.tracersAndLightsActive();
    }

    /** Pure pulsing synaptic wave factor in [0, 1] for offline unit tests and live command-node rendering. */
    public static float synapticPulse(float time, int seed) {
        return 0.5F + 0.5F * Mth.sin(time * 0.20F + (seed & 255) * 0.17F);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clearCaches();
        lastLevel = null;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !isActiveNow()) {
            if (!CACHED_BEACONS.isEmpty() || !CACHED_VEHICLES.isEmpty() || !CACHED_CIV_VEHICLES.isEmpty()
                    || !CACHED_OFFICERS.isEmpty() || !CACHED_ARBITERS.isEmpty() || !CACHED_RELAYS.isEmpty()) {
                clearCaches();
            }
            return;
        }
        if (mc.level != lastLevel) {
            clearCaches();
            lastLevel = mc.level;
        }
        long now = mc.level.getGameTime();
        // 1) Refresh all 4 entity lists in ONE single entitiesForRendering() pass at 5 Hz instead of 4 AABB queries every render frame!
        if (lastEntityCacheTick == Long.MIN_VALUE || now - lastEntityCacheTick >= 4L) {
            lastEntityCacheTick = now;
            CACHED_VEHICLES.clear();
            CACHED_CIV_VEHICLES.clear();
            CACHED_OFFICERS.clear();
            CACHED_ARBITERS.clear();
            CACHED_RELAYS.clear();
            double pxD = mc.player.getX(), pyD = mc.player.getY(), pzD = mc.player.getZ();
            for (var e : mc.level.entitiesForRendering()) {
                if (!e.isAlive() || e.isRemoved()) continue;
                double dx = e.getX() - pxD, dy = e.getY() - pyD, dz = e.getZ() - pzD;
                if (dx * dx + dz * dz > ENTITY_RANGE_SQ || dy < -28.0 || dy > 36.0) continue;
                if (e instanceof MilitaryVehicle v && v.health() > 0) {
                    CACHED_VEHICLES.add(v);
                } else if (e instanceof CivilianVehicle cv && !cv.isWrecked()) {
                    CACHED_CIV_VEHICLES.add(cv);
                } else if (e instanceof MilitarySoldier s
                        && (s.radioStarted() >= 0 || s.commandRole() == MilitaryRole.OFFICER || s.commandRole() == MilitaryRole.COMMANDER)) {
                    CACHED_OFFICERS.add(s);
                } else if (e instanceof ChoirMind mind) {
                    CACHED_ARBITERS.add(mind);
                } else if (e instanceof RelayHost relay) {
                    CACHED_RELAYS.add(relay);
                }
            }
        }

        // 2) Time-sliced concentric beacon sweep (3 rings/tick instead of 36,015 block lookups in 1 tick!).
        int px = mc.player.getBlockX(), py = mc.player.getBlockY(), pz = mc.player.getBlockZ();
        boolean movedFar = Math.abs(px - lastScanX) > 8 || Math.abs(py - lastScanY) > 5 || Math.abs(pz - lastScanZ) > 8;
        if (sweepRing > MAX_BEACON_RADIUS && (movedFar || lastScanTick == Long.MIN_VALUE || now - lastScanTick >= 100L)) {
            lastScanTick = now;
            lastScanX = px;
            lastScanY = py;
            lastScanZ = pz;
            sweepOriginX = px;
            sweepOriginY = py;
            sweepOriginZ = pz;
            sweepRing = 0;
            STAGING_BEACONS.clear();
        }
        if (sweepRing <= MAX_BEACON_RADIUS) {
            var barrierBlock = MilitaryFacilityBlocks.FIELD_BARRIER.get();
            var searchlightBlock = MilitaryFacilityBlocks.MILITARY_SEARCHLIGHT.get();
            var cursor = new BlockPos.MutableBlockPos();
            int endRing = Math.min(MAX_BEACON_RADIUS, sweepRing + RINGS_PER_TICK - 1);
            for (; sweepRing <= endRing && STAGING_BEACONS.size() < MAX_BEACONS; sweepRing++) {
                int r = sweepRing;
                for (int dx = -r; dx <= r && STAGING_BEACONS.size() < MAX_BEACONS; dx++) {
                    int dzStep = (Math.abs(dx) == r) ? 1 : (r == 0 ? 1 : r * 2);
                    for (int dz = -r; dz <= r && STAGING_BEACONS.size() < MAX_BEACONS; dz += dzStep) {
                        int wx = sweepOriginX + dx, wz = sweepOriginZ + dz;
                        if (!mc.level.hasChunk(wx >> 4, wz >> 4)) continue;
                        for (int dy = -4; dy <= 5; dy++) {
                            cursor.set(wx, sweepOriginY + dy, wz);
                            var st = mc.level.getBlockState(cursor);
                            if (st.is(searchlightBlock)) {
                                STAGING_BEACONS.add(new BeaconPos(wx + 0.5, sweepOriginY + dy + 0.95, wz + 0.5, true));
                                break;
                            } else if (st.is(barrierBlock)) {
                                STAGING_BEACONS.add(new BeaconPos(wx + 0.5, sweepOriginY + dy + 1.08, wz + 0.5, false));
                                break;
                            }
                        }
                    }
                }
            }
            if (sweepRing > MAX_BEACON_RADIUS || STAGING_BEACONS.size() >= MAX_BEACONS) {
                CACHED_BEACONS.clear();
                CACHED_BEACONS.addAll(STAGING_BEACONS);
                STAGING_BEACONS.clear();
                sweepRing = MAX_BEACON_RADIUS + 1;
            }
        }
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != ShaderPackCompat.effectStage()) return;
        if (ShaderPackCompat.isShadowPass()) return;
        if (!isActiveNow()) return;

        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        if (mc.level != lastLevel) {
            clearCaches();
            lastLevel = mc.level;
            return;
        }

        var vehicles = CACHED_VEHICLES;
        var civVehicles = CACHED_CIV_VEHICLES;
        var soldiers = CACHED_OFFICERS;
        var arbiters = CACHED_ARBITERS;
        var relays = CACHED_RELAYS;

        if (vehicles.isEmpty() && civVehicles.isEmpty() && soldiers.isEmpty() && arbiters.isEmpty() && relays.isEmpty() && CACHED_BEACONS.isEmpty()) {
            return;
        }

        var cam = event.getCamera().getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        float time = (mc.level.getGameTime() % 24000L) + partial;
        float yawRad = event.getCamera().getYRot() * Mth.DEG_TO_RAD;
        float rightX = Mth.cos(yawRad), rightZ = Mth.sin(yawRad);
        var frustum = event.getFrustum();
        boolean lowLight = mc.level.getSkyDarken(partial) < 0.62F || mc.level.isThundering();

        boolean wasDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean wasBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean wasCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean wasDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int prevDepthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        int prevBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int prevBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int prevBlendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int prevBlendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        var prevShader = RenderSystem.getShader();
        float[] prevShaderColor = RenderSystem.getShaderColor().clone();

        try {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

            var buf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            int emitted = 0;

            // 1) Embodied Swarm Command Nodes (ChoirMind / RelayHost) — synaptic ring + hovering crimson-violet halo
            for (var mind : arbiters) {
                if (!mind.isAlive() || mind.isRemoved() || !frustum.isVisible(mind.getBoundingBox().inflate(2.5))) continue;
                float rx = (float) (Mth.lerp(partial, mind.xo, mind.getX()) - cam.x);
                float ry = (float) (Mth.lerp(partial, mind.yo, mind.getY()) - cam.y);
                float rz = (float) (Mth.lerp(partial, mind.zo, mind.getZ()) - cam.z);
                emitted += emitSynapticNodeOverlay(buf, rx, ry, rz, mind.getBbHeight(), rightX, rightZ, time, mind.getId(), mind.arbiter());
            }
            for (var relay : relays) {
                if (!relay.isAlive() || relay.isRemoved() || !frustum.isVisible(relay.getBoundingBox().inflate(2.2))) continue;
                float rx = (float) (Mth.lerp(partial, relay.xo, relay.getX()) - cam.x);
                float ry = (float) (Mth.lerp(partial, relay.yo, relay.getY()) - cam.y);
                float rz = (float) (Mth.lerp(partial, relay.zo, relay.getZ()) - cam.z);
                emitted += emitSynapticNodeOverlay(buf, rx, ry, rz, relay.getBbHeight(), rightX, rightZ, time, relay.getId(), false);
            }

            // 2) Military Vehicles — emergency lightbars (Medical/Convoy), tactical beacons & dusk/night headlights
            for (var v : vehicles) {
                if (!v.isAlive() || v.isRemoved() || v.health() <= 0) continue;
                boolean emitHeadlight = lowLight && !v.emplacement() && !v.getPassengers().isEmpty();
                if (!frustum.isVisible(v.getBoundingBox().inflate(emitHeadlight ? 12.0 : 3.5))) continue;
                float rx = (float) (Mth.lerp(partial, v.xo, v.getX()) - cam.x);
                float ry = (float) (Mth.lerp(partial, v.yo, v.getY()) - cam.y);
                float rz = (float) (Mth.lerp(partial, v.zo, v.getZ()) - cam.z);
                float ds = com.codex.blacklight.military.vehicle.VehicleDisplayScale.militaryChassis(v.chassisId());
                float topY = ry + v.getBbHeight() * ds + 0.25F;
                var equip = v.fieldEquipment();
                boolean flashA = ((int) (time * 0.45F + v.getId()) % 6) < 3;
                if (equip == FieldEquipment.MEDICAL) {
                    int cL = flashA ? argb(0.92F, 0.24F, 0.90F, 1.0F) : argb(0.40F, 0.95F, 0.98F, 1.0F);
                    int cR = flashA ? argb(0.40F, 0.95F, 0.98F, 1.0F) : argb(0.92F, 0.24F, 0.90F, 1.0F);
                    diamond(buf, rx - rightX * 0.45F, topY, rz - rightZ * 0.45F, rightX, rightZ, 0.32F, 0.32F, cL);
                    diamond(buf, rx + rightX * 0.45F, topY, rz + rightZ * 0.45F, rightX, rightZ, 0.32F, 0.32F, cR);
                    emitted += 2;
                } else if (equip == FieldEquipment.WORKSHOP || equip == FieldEquipment.KITCHEN || "truck".equals(v.chassisId())) {
                    if (flashA) {
                        diamond(buf, rx, topY, rz, rightX, rightZ, 0.38F, 0.34F, argb(0.88F, 1.0F, 0.74F, 0.18F));
                        diamond(buf, rx, topY, rz, rightX, rightZ, 0.78F, 0.56F, argb(0.24F, 1.0F, 0.68F, 0.16F));
                        emitted += 2;
                    }
                } else {
                    // Armed tank/APC tactical IFF turret beacon
                    boolean bw = v.faction() == MilitaryFaction.BLACKWATCH;
                    float pulse = 0.45F + 0.45F * Mth.sin(time * 0.25F + v.getId());
                    int col = bw ? argb(0.75F * pulse, 1.0F, 0.26F, 0.22F) : argb(0.70F * pulse, 0.38F, 0.96F, 0.72F);
                    diamond(buf, rx, topY + 0.15F, rz, rightX, rightZ, 0.28F, 0.28F, col);
                    emitted++;
                }
                if (emitHeadlight) {
                    // MilitaryVehicle chassis convention: yaw 0 = +Z, yaw +90 = +X => forward = (+sin(yaw), +cos(yaw)), rotLerp avoids 180-deg wrap snap.
                    float yaw = Mth.rotLerp(partial, v.yRotO, v.getYRot()) * Mth.DEG_TO_RAD;
                    float fx = Mth.sin(yaw), fz = Mth.cos(yaw);
                    float perpX = -fz, perpZ = fx;
                    float sx = (float) (rx + fx * (v.definition().length() * ds * 0.48));
                    float sz = (float) (rz + fz * (v.definition().length() * ds * 0.48));
                    float beamY = ry + 1.48F * ds;
                    float ex = sx + fx * 11.5F;
                    float ez = sz + fz * 11.5F;
                    int beamCol = argb(0.20F, 1.0F, 0.94F, 0.74F);
                    // Horizontal spread along vehicle perpendicular + vertical cross plane so beam stays volumetric from every viewing angle!
                    cone(buf, sx, beamY, sz, ex, ry + 0.35F, ez, perpX, perpZ, 0.56F, 2.8F, beamCol);
                    verticalCone(buf, sx, beamY, sz, ex, ry + 0.62F, ez, 0.32F, 1.45F, argb(0.14F, 1.0F, 0.94F, 0.74F));
                    emitted += 2;
                }
            }

            // 2b) Civilian & Emergency Vehicles — volumetric dusk/night twin headlight beams & emergency strobe lightbar halos
            for (var cv : civVehicles) {
                if (!cv.isAlive() || cv.isRemoved() || cv.isWrecked()) continue;
                boolean localFirstPerson = mc.options.getCameraType().isFirstPerson() && mc.player.getVehicle() == cv;
                boolean emitHeadlight = lowLight && !cv.getPassengers().isEmpty();
                boolean emitSiren = !localFirstPerson && (cv.sirenOn() || (cv.variant().emergency && cv.hazardState() >= CivilianVehicle.HAZARD_PANIC));
                if (!emitHeadlight && !emitSiren) continue;
                if (!frustum.isVisible(cv.getBoundingBox().inflate(emitHeadlight ? 14.0 : 4.0))) continue;
                float rx = (float) (Mth.lerp(partial, cv.xo, cv.getX()) - cam.x);
                float ry = (float) (Mth.lerp(partial, cv.yo, cv.getY()) - cam.y);
                float rz = (float) (Mth.lerp(partial, cv.zo, cv.getZ()) - cam.z);
                float ds = cv.displayScale();
                float yaw = Mth.rotLerp(partial, cv.yRotO, cv.getYRot()) * Mth.DEG_TO_RAD;
                float fx = -Mth.sin(yaw), fz = Mth.cos(yaw);
                float sideX = -fz, sideZ = fx;
                if (emitSiren) {
                    var variant = cv.variant();
                    float barY = variant == CivilianVehicle.Variant.POLICE ? 1.86F
                            : variant == CivilianVehicle.Variant.AMBULANCE ? 2.22F : 2.68F;
                    float barZ = variant == CivilianVehicle.Variant.FIRE_TRUCK ? variant.bodyLength * 0.5F - 0.85F
                            : variant == CivilianVehicle.Variant.AMBULANCE ? 1.15F : 0.02F;
                    float topY = ry + barY * ds + 0.14F;
                    float bx = rx + fx * barZ * ds;
                    float bz = rz + fz * barZ * ds;
                    boolean flashA = ((int) (time * 0.55F + cv.getId()) % 6) < 3;
                    boolean police = variant == CivilianVehicle.Variant.POLICE;
                    int cL = police
                            ? (flashA ? argb(0.76F, 1.0F, 0.18F, 0.16F) : argb(0.76F, 0.18F, 0.56F, 1.0F))
                            : (flashA ? argb(0.74F, 1.0F, 0.20F, 0.18F) : argb(0.60F, 1.0F, 0.92F, 0.78F));
                    int cR = police
                            ? (flashA ? argb(0.76F, 0.18F, 0.56F, 1.0F) : argb(0.76F, 1.0F, 0.18F, 0.16F))
                            : (flashA ? argb(0.60F, 1.0F, 0.92F, 0.78F) : argb(0.74F, 1.0F, 0.20F, 0.18F));
                    float barOff = 0.42F * ds;
                    diamond(buf, bx - rightX * barOff, topY, bz - rightZ * barOff, rightX, rightZ, 0.62F, 0.48F, cL);
                    diamond(buf, bx + rightX * barOff, topY, bz + rightZ * barOff, rightX, rightZ, 0.62F, 0.48F, cR);
                    emitted += 2;
                }
                if (emitHeadlight) {
                    float halfL = cv.variant().bodyLength * 0.5F * ds;
                    float lampSpread = cv.variant().bodyWidth * 0.34F * ds;
                    float lampY = ry + (cv.variant() == CivilianVehicle.Variant.EVAC_BUS ? 0.92F : 0.72F) * ds;
                    float beamLen = 12.5F;
                    for (int s : new int[]{-1, 1}) {
                        float sx = rx + fx * halfL + sideX * (lampSpread * s);
                        float sz = rz + fz * halfL + sideZ * (lampSpread * s);
                        float ex = sx + fx * beamLen + sideX * (0.45F * s);
                        float ez = sz + fz * beamLen + sideZ * (0.45F * s);
                        cone(buf, sx, lampY, sz, ex, ry + 0.16F, ez, sideX, sideZ, 0.28F, 1.95F, argb(0.26F, 1.0F, 0.95F, 0.78F));
                        verticalCone(buf, sx, lampY, sz, ex, ry + 0.42F, ez, 0.22F, 1.05F, argb(0.16F, 1.0F, 0.95F, 0.78F));
                        emitted += 2;
                    }
                }
            }

            // 3) Military Officers & Active RTOs — crisp diegetic hierarchy chevron / comms beacon
            for (var s : soldiers) {
                if (!s.isAlive() || s.isRemoved() || !frustum.isVisible(s.getBoundingBox().inflate(1.2))) continue;
                float rx = (float) (Mth.lerp(partial, s.xo, s.getX()) - cam.x);
                float ry = (float) (Mth.lerp(partial, s.yo, s.getY()) - cam.y);
                float rz = (float) (Mth.lerp(partial, s.zo, s.getZ()) - cam.z);
                boolean bw = s.faction() == MilitaryFaction.BLACKWATCH;
                if (s.radioStarted() >= 0) {
                    float p = 0.5F + 0.5F * Mth.sin(time * 0.55F + s.getId());
                    float rRing = 0.65F + p * 0.75F;
                    emitted += horizontalRing(buf, rx, ry + 0.12F, rz, rRing, 0.10F,
                            argb(0.65F * (1.0F - p * 0.5F), 1.0F, 0.76F, 0.24F));
                    diamond(buf, rx, ry + s.getBbHeight() + 0.62F, rz, rightX, rightZ, 0.24F, 0.24F,
                            argb(0.95F, 1.0F, 0.85F, 0.35F));
                    emitted++;
                } else {
                    int col = bw ? argb(0.82F, 1.0F, 0.32F, 0.26F) : argb(0.82F, 0.42F, 0.94F, 0.70F);
                    diamond(buf, rx, ry + s.getBbHeight() + 0.45F, rz, rightX, rightZ, 0.17F, 0.17F, col);
                    emitted++;
                }
            }

            // 4) Cached street barricade hazard strobes & military searchlight cones (guarded against stale dimension cache)
            if (mc.level == lastLevel) {
                for (int i = 0; i < CACHED_BEACONS.size(); i++) {
                    var bp = CACHED_BEACONS.get(i);
                    float rx = (float) (bp.x() - cam.x);
                    float ry = (float) (bp.y() - cam.y);
                    float rz = (float) (bp.z() - cam.z);
                    if (rx * rx + ry * ry + rz * rz > 44.0F * 44.0F) continue;
                    if (bp.searchlight()) {
                        float sweep = time * 0.035F + i * 1.3F;
                        float bx = rx + Mth.cos(sweep) * 14.0F;
                        float bz = rz + Mth.sin(sweep) * 14.0F;
                        cone(buf, rx, ry, rz, bx, ry + 11.0F, bz, rightX, rightZ, 0.35F, 3.8F,
                                argb(lowLight ? 0.24F : 0.11F, 0.94F, 0.96F, 0.86F));
                        emitted++;
                    } else if (((int) (time * 0.28F + i) % 4) < 2) {
                        diamond(buf, rx, ry, rz, rightX, rightZ, 0.18F, 0.18F, argb(0.88F, 1.0F, 0.74F, 0.22F));
                        diamond(buf, rx, ry, rz, rightX, rightZ, 0.42F, 0.36F, argb(0.22F, 1.0F, 0.62F, 0.16F));
                        emitted += 2;
                    }
                }
            }

            if (emitted > 0) {
                var built = buf.build();
                if (built != null) BufferUploader.drawWithShader(built);
            } else {
                var empty = buf.build();
                if (empty != null) empty.close();
            }
        } finally {
            RenderSystem.depthFunc(prevDepthFunc);
            RenderSystem.depthMask(wasDepthMask);
            if (wasCull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            RenderSystem.blendFuncSeparate(prevBlendSrcRgb, prevBlendDstRgb, prevBlendSrcAlpha, prevBlendDstAlpha);
            if (wasDepth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            if (wasBlend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (prevShader != null) RenderSystem.setShader(() -> prevShader);
            RenderSystem.setShaderColor(prevShaderColor[0], prevShaderColor[1], prevShaderColor[2], prevShaderColor[3]);
        }
    }

    private static int emitSynapticNodeOverlay(BufferBuilder buf, float rx, float ry, float rz, float height,
                                               float rightX, float rightZ, float time, int seed, boolean arbiter) {
        int count = 0;
        float pulse = synapticPulse(time, seed);
        float wave = ((time * 0.028F) + (seed & 31) * 0.11F) % 1.0F;
        float baseR = arbiter ? 1.85F : 1.35F;
        // Static pulsing synaptic perimeter + expanding directive pulse ring
        count += horizontalRing(buf, rx, ry + 0.10F, rz, baseR, 0.14F,
                argb(0.45F + 0.25F * pulse, 0.88F, 0.14F, 0.38F));
        count += horizontalRing(buf, rx, ry + 0.14F, rz, baseR + wave * (arbiter ? 4.2F : 2.8F), 0.12F,
                argb(0.55F * (1.0F - wave), 0.96F, 0.22F, 0.48F));
        // Hovering synaptic command crown matching R7's SWARM_NODE orb grammar
        float crownY = ry + height + 0.55F + 0.14F * pulse;
        float rCore = arbiter ? 0.34F : 0.24F;
        diamond(buf, rx, crownY, rz, rightX, rightZ, rCore * 1.9F, rCore * 1.9F, argb(0.28F, 0.90F, 0.15F, 0.42F));
        diamond(buf, rx, crownY, rz, rightX, rightZ, rCore, rCore, argb(0.92F, 1.0F, 0.28F, 0.54F));
        return count + 2;
    }

    private static int horizontalRing(BufferBuilder b, float cx, float cy, float cz, float radius, float thickness, int argb) {
        int segs = 12;
        float r0 = Math.max(0.05F, radius - thickness * 0.5F);
        float r1 = radius + thickness * 0.5F;
        for (int i = 0; i < segs; i++) {
            float a0 = (i * Mth.TWO_PI) / segs;
            float a1 = ((i + 1) * Mth.TWO_PI) / segs;
            float c0 = Mth.cos(a0), s0 = Mth.sin(a0);
            float c1 = Mth.cos(a1), s1 = Mth.sin(a1);
            b.addVertex(cx + c0 * r0, cy, cz + s0 * r0).setColor(argb);
            b.addVertex(cx + c0 * r1, cy, cz + s0 * r1).setColor(argb);
            b.addVertex(cx + c1 * r1, cy, cz + s1 * r1).setColor(argb);
            b.addVertex(cx + c1 * r0, cy, cz + s1 * r0).setColor(argb);
        }
        return segs;
    }

    private static void diamond(BufferBuilder b, float cx, float cy, float cz,
                                float rx, float rz, float hw, float hh, int argb) {
        b.addVertex(cx, cy - hh, cz).setColor(argb);
        b.addVertex(cx + rx * hw, cy, cz + rz * hw).setColor(argb);
        b.addVertex(cx, cy + hh, cz).setColor(argb);
        b.addVertex(cx - rx * hw, cy, cz - rz * hw).setColor(argb);
    }

    private static void cone(BufferBuilder b, float tx, float ty, float tz,
                             float bx, float by, float bz, float rx, float rz,
                             float topHalf, float bottomHalf, int argb) {
        b.addVertex(bx - rx * bottomHalf, by, bz - rz * bottomHalf).setColor(argb & 0x00FFFFFF);
        b.addVertex(bx + rx * bottomHalf, by, bz + rz * bottomHalf).setColor(argb & 0x00FFFFFF);
        b.addVertex(tx + rx * topHalf, ty, tz + rz * topHalf).setColor(argb);
        b.addVertex(tx - rx * topHalf, ty, tz - rz * topHalf).setColor(argb);
    }

    private static void verticalCone(BufferBuilder b, float tx, float ty, float tz,
                                     float bx, float by, float bz,
                                     float topHalfY, float bottomHalfY, int argb) {
        b.addVertex(bx, by - bottomHalfY, bz).setColor(argb & 0x00FFFFFF);
        b.addVertex(bx, by + bottomHalfY, bz).setColor(argb & 0x00FFFFFF);
        b.addVertex(tx, ty + topHalfY, tz).setColor(argb);
        b.addVertex(tx, ty - topHalfY, tz).setColor(argb);
    }

    private static int argb(float a, float r, float g, float b) {
        int ia = Math.clamp(Math.round(a * 255.0F), 0, 255);
        int ir = Math.clamp(Math.round(r * 255.0F), 0, 255);
        int ig = Math.clamp(Math.round(g * 255.0F), 0, 255);
        int ib = Math.clamp(Math.round(b * 255.0F), 0, 255);
        return (ia << 24) | (ir << 16) | (ig << 8) | ib;
    }
}
