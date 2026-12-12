package com.codex.blacklight.client.renderer;

import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.client.ShaderPackCompat;
import com.codex.blacklight.client.animation.BlacklightRenderPose;
import com.codex.blacklight.movement.WallPoseState;
import com.codex.blacklight.movement.WallTraversal;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Refined Prototype streamline renderer for wall running and supersonic sprinting:
 * - Twin sculpted shoulder hero ribbons with low-pass stride damping and seamless miter-averaged normals
 * - Short razor-thin wrist accent wisps that follow arm swings cleanly without tangling
 * - Two sleek laminar wind-tunnel crimson needles along the outer shoulders
 * - Tail-cooling obsidian-crimson palette (hot scarlet core -> velvet crimson -> dark ink wake)
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class WallRunStreamlineRenderer {
    private static final int ANCHOR_COUNT = 4;
    private static final String[] ANCHOR_JOINTS = {
            "Arm_R", "Arm_L", "Hand_R", "Hand_L"
    };
    private static final float[][] ANCHOR_OFFSETS = {
            {-0.11F, 0.04F, 0.06F },
            { 0.11F, 0.04F, 0.06F },
            { 0.00F, 0.22F, 0.00F },
            { 0.00F, 0.22F, 0.00F }
    };
    private static final boolean[] IS_HERO = { true, true, false, false };
    private static final float[] WIDTH_SCALES = { 1.00F, 1.00F, 0.48F, 0.48F };
    private static final float[] LIFE_SCALES = { 1.00F, 1.00F, 0.42F, 0.42F };
    private static final int MAX_TRACKED_PLAYERS = 16;
    // The render thread emits one ribbon at a time, so all players share scratch space.
    private static final int MAX_VERTICES = (TrailSampling.CAPACITY + 1) * 2;
    private static final Vec3[] POSITIONS = new Vec3[MAX_VERTICES], SIDES = new Vec3[MAX_VERTICES];
    private static final float[] TAIL = new float[MAX_VERTICES], WIDTH = new float[MAX_VERTICES], ALPHA = new float[MAX_VERTICES];

    private static final class Track {
        final Vec3[] capturedAnchors = new Vec3[ANCHOR_COUNT];
        Vec3 capturedChest;
        double capturedAt = -100;
        final TrailSampling[] trails = new TrailSampling[ANCHOR_COUNT];
        Vec3 direction;
        WallPoseState.Surface wall;
        float flow;
        Track() {
            for (int i = 0; i < ANCHOR_COUNT; i++) trails[i] = new TrailSampling();
        }
        boolean expired(double now) {
            boolean empty = true;
            for (var q : trails) {
                q.trim(now);
                if (q.size()!=0) empty = false;
            }
            return empty && capturedAt != now;
        }
    }

    private static boolean running(WallPoseState.Surface wall) {
        return wall != null && !wall.retiring()
                && (wall.mode() == WallTraversal.Mode.RUN || wall.mode() == WallTraversal.Mode.LEAP);
    }

    private static float intensity(Player player, WallPoseState.Surface wall, double speed) {
        if (running(wall)) {
            float flow = (float) Mth.clamp((speed - .16) / .80, 0, 1);
            return wall.mode() == WallTraversal.Mode.LEAP && speed > .25 ? Math.max(flow, .85F) : flow;
        }
        return player.onGround() && player.isSprinting()
                ? (float) Mth.clamp((speed - .56) / .48, 0, 1) * .80F : 0;
    }

    private static Vec3 velocity(Player p) {
        return p.isControlledByLocalInstance() ? p.getDeltaMovement() : p.position().subtract(p.xo,p.yo,p.zo);
    }

    private static final Map<Player, Track> TRACKS = new WeakHashMap<>();
    private static Object currentLevel;

    private WallRunStreamlineRenderer() {}

    public static void clearClientState() {
        TRACKS.clear();
        currentLevel = null;
    }

    private static void syncWorld(Minecraft mc) {
        if (currentLevel != mc.level) {
            TRACKS.clear();
            currentLevel = mc.level;
        }
    }

    private static boolean isActivePrototype(Player player) {
        if (player == null || !player.isAlive() || player.isSpectator()
                || player.isPassenger() || player.isInWater()) {
            return false;
        }
        var state = ModAttachments.peekData(player, ModAttachments.PLAYER_STATE);
        return state!=null && state.isInfected() && state.isPrototypeMode();
    }

    /** Captures real posed skeletal joints directly during third-person player rendering. */
    public static void captureBody(Player player, PoseStack stack, Matrix4f[] poses, float partial) {
        var mc = Minecraft.getInstance();
        syncWorld(mc);
        if (mc.level == null || player == null || poses == null || player.isInvisible()
                || ShaderPackCompat.shadowPass() || VisionPowerRenderer.drawingSilhouettes()) {
            return;
        }
        var camera = mc.gameRenderer.getMainCamera().getPosition();
        if (player.distanceToSqr(camera) > 64.0 * 64.0 || !isActivePrototype(player)) {
            return;
        }
        if (player.level()!=mc.level || intensity(player,WallPoseState.get(player),velocity(player).length())<=.05F) return;
        if (!TRACKS.containsKey(player) && TRACKS.size() >= MAX_TRACKED_PLAYERS) {
            return;
        }
        var skeleton = BlacklightSkeleton.get();
        var track = TRACKS.computeIfAbsent(player, ignored -> new Track());
        for (int i = 0; i < ANCHOR_COUNT; i++) {
            track.capturedAnchors[i] = transformCapturedBone(skeleton, poses, stack, camera,
                    ANCHOR_JOINTS[i], ANCHOR_OFFSETS[i][0], ANCHOR_OFFSETS[i][1], ANCHOR_OFFSETS[i][2]);
        }
        track.capturedChest = transformCapturedBone(skeleton, poses, stack, camera, "Chest", 0.0F, 0.16F, 0.0F);
        track.capturedAt = TrailSampling.time(player.level().getGameTime(),partial);
    }

    private static Vec3 transformCapturedBone(BlacklightSkeleton skeleton, Matrix4f[] poses, PoseStack stack, Vec3 fallback,
                                              String jointName, float ox, float oy, float oz) {
        var bone = skeleton.searchJointByName(jointName);
        if (bone == null || bone.getId() < 0 || bone.getId() >= poses.length) {
            return fallback;
        }
        var point = poses[bone.getId()].transformPosition(new Vector3f(ox, oy, oz));
        return BlacklightBoneRendering.worldPoint(stack, point);
    }

    private static Vec3 transformBone(BlacklightSkeleton skeleton, Matrix4f[] poses, Matrix4f frame, Vec3 offset,
                                      String jointName, float ox, float oy, float oz) {
        var bone = skeleton.searchJointByName(jointName);
        if (bone == null || bone.getId() < 0 || bone.getId() >= poses.length) {
            return offset;
        }
        var point = poses[bone.getId()].transformPosition(new Vector3f(ox, oy, oz));
        frame.transformPosition(point);
        return offset.add(point.x, point.y, point.z);
    }

    private static void evaluateFallbackBody(Player player, Track track, float partial, double now) {
        var skeleton = BlacklightSkeleton.get();
        var poses = skeleton.getPoseMatrices(BlacklightRenderPose.sample(player, partial));
        var frame = new Matrix4f()
                .rotationY((float) Math.toRadians(180.0F - BlacklightRenderPose.facing(player, partial)))
                .scale(0.9375F * player.getScale());
        var origin = player.getPosition(partial);
        for (int i = 0; i < ANCHOR_COUNT; i++) {
            track.capturedAnchors[i] = transformBone(skeleton, poses, frame, origin,
                    ANCHOR_JOINTS[i], ANCHOR_OFFSETS[i][0], ANCHOR_OFFSETS[i][1], ANCHOR_OFFSETS[i][2]);
        }
        track.capturedChest = transformBone(skeleton, poses, frame, origin, "Chest", 0.0F, 0.16F, 0.0F);
        track.capturedAt = now;
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || ShaderPackCompat.shadowPass() || VisionPowerRenderer.drawingSilhouettes()) {
            return;
        }
        var mc = Minecraft.getInstance();
        syncWorld(mc);
        if (mc.level == null) return;

        float partial = event.getPartialTick();
        double now = TrailSampling.time(mc.level.getGameTime(),partial);
        var camera = event.getCamera().getPosition();
        TRACKS.entrySet().removeIf(entry -> {
            var p=entry.getKey();
            entry.getValue().flow=0;
            return p.isRemoved() || p.level()!=mc.level || p.isInvisible() || !p.isAlive() || p.isSpectator()
                    || p.distanceToSqr(camera)>64*64 || entry.getValue().expired(now);
        });
        for (var player : mc.level.players()) {
            double distanceSq=player.distanceToSqr(camera);
            if (player.isInvisible() || distanceSq > 64*64 || !isActivePrototype(player)) continue;
            var wall = WallPoseState.get(player);
            Vec3 vel = velocity(player);
            float flow=intensity(player,wall,vel.length());
            if (flow<=.05F) continue;
            float life=running(wall)?(wall.mode()==WallTraversal.Mode.LEAP?6.4F:5.4F):3.8F;
            if (!TRACKS.containsKey(player) && TRACKS.size()>=MAX_TRACKED_PLAYERS) continue;
            var track=TRACKS.computeIfAbsent(player, ignored -> new Track());
            if (track.capturedAt!=now) evaluateFallbackBody(player,track,partial,now);
            track.flow=flow;
            track.wall=running(wall)?wall:null;
            track.direction=vel.normalize();
            for (int i=0;i<ANCHOR_COUNT;i++) {
                Vec3 raw=track.capturedAnchors[i];
                if(raw==null || (!IS_HERO[i] && distanceSq>=44*44))continue;
                track.trails[i].sample(now,raw.x,raw.y,raw.z,0,0,flow,life*LIFE_SCALES[i],IS_HERO[i],distanceSq>32*32);
            }
        }

        if (TRACKS.isEmpty()) return;

        var stack = event.getPoseStack();
        var type = RenderType.entityTranslucent(ConsumedMobVisuals.WHITE);
        var buffers = mc.renderBuffers().bufferSource();
        VertexConsumer out = null;
        boolean localFirstPerson = mc.options.getCameraType().isFirstPerson();

        stack.pushPose();
        try {
            for (var entry : TRACKS.entrySet()) {
                var player = entry.getKey();
                var track = entry.getValue();
                boolean hideBodyLocal = localFirstPerson && player == mc.player;

                float detail=(float)TrailSampling.detail(player.distanceToSqr(camera));
                for (int i = 0; i < ANCHOR_COUNT; i++) {
                    if (hideBodyLocal && IS_HERO[i]) continue;
                    var q = track.trails[i];
                    if (q.size()<2 || (!IS_HERO[i] && detail<=.01F))continue;
                    if (out == null) out = buffers.getBuffer(type);
                    drawSplineRibbon(out,stack,q,IS_HERO[i],WIDTH_SCALES[i],now,camera,detail);
                }
                if (!hideBodyLocal && track.flow*detail>.25F && track.capturedChest!=null) {
                    if (out == null) out = buffers.getBuffer(type);
                    drawLaminarNeedles(out,stack,track.capturedChest.subtract(camera),track.direction,
                            track.wall,track.flow*detail,Vec3.ZERO);
                }
            }
        } finally {
            stack.popPose();
            if (out != null) {
                buffers.endBatch(type);
            }
        }
    }

    private static Vec3 local(TrailSampling.Node p,Vec3 camera) {
        return new Vec3(p.x-camera.x,p.y-camera.y,p.z-camera.z);
    }

    private static void drawSplineRibbon(VertexConsumer out, PoseStack stack, TrailSampling pts,
                                         boolean hero, float widthScale, double now, Vec3 camera,float detail) {
        int n = pts.size();
        final int subSteps = detail>.4F?2:1;
        int m = (n-1)*subSteps+1;
        Vec3[] pos = POSITIONS;
        float[] tail = TAIL, wEnv = WIDTH, aEnv = ALPHA;
        for(int i=0;i<n;i++)pos[i*subSteps]=local(pts.get(i),camera);

        int k = 0;
        for (int idx = 0; idx < n - 1; idx++) {
            var s1 = pts.get(idx);
            var s2 = pts.get(idx + 1);

            for (int step = (idx == 0 ? 0 : 1); step <= subSteps; step++) {
                float u = step / (float) subSteps;
                if(step>0 && step<subSteps) {
                    Vec3 a=pos[k-1], b=pos[k+1];
                    // The leading edge is updated between fixed knots. Do not let a
                    // very short final step pull the spline back over itself.
                    pos[k]=s2.time-s1.time<.12 ? a.lerp(b,u) :
                            catmullRom(pos[Math.max(0,k-3)],a,b,pos[Math.min(m-1,k+3)],u);
                }
                double sampleTime = Mth.lerp(u, s1.time, s2.time);
                float intensity = Mth.lerp(u, s1.intensity, s2.intensity)*(hero?1:detail);
                float life = Mth.lerp(u, s1.life, s2.life);
                float age = (float) Math.max(0.0, now - sampleTime);
                float t = (float) Mth.clamp(1.0 - age / Math.max(0.1F, life), 0.0, 1.0);
                float head = (float) Mth.clamp(age / 0.28, 0.25, 1.0);
                tail[k] = t;
                wEnv[k] = (float) Math.pow(t, 0.72) * head * intensity * widthScale;
                aEnv[k] = t * t * head * intensity;
                k++;
            }
        }

        // Miter-averaged billboard side vectors keep consecutive segments 100% seamless.
        Vec3[] sides = SIDES;
        for (int i = 0; i < m; i++) {
            Vec3 tan = (i == 0) ? pos[1].subtract(pos[0])
                    : (i == m - 1) ? pos[m - 1].subtract(pos[m - 2])
                    : pos[i + 1].subtract(pos[i - 1]);
            Vec3 s = pos[i].cross(tan);
            double lenSq = s.lengthSqr();
            if (lenSq > 1.0e-8) {
                s = s.scale(1.0 / Math.sqrt(lenSq));
            } else {
                s = i > 0 ? sides[i - 1] : null;
            }
            if (s != null && i > 0 && sides[i - 1] != null && s.dot(sides[i - 1]) < 0.0) {
                s = s.scale(-1.0);
            }
            sides[i] = s;
        }

        for (int i = 1; i < m; i++) {
            Vec3 a = pos[i - 1], b = pos[i];
            Vec3 sideA = sides[i - 1], sideB = sides[i];
            if (sideA == null || sideB == null || b.distanceToSqr(a) < 1.0e-6) continue;

            float tA = tail[i - 1], tB = tail[i];
            float wA = wEnv[i - 1], wB = wEnv[i];
            float alA = aEnv[i - 1], alB = aEnv[i];

            if (hero) {
                featheredStrip(out, stack, a, b, sideA, sideB,
                        0.056 * wA, 0.056 * wB,
                        (int) (88 * alA), (int) (88 * alB),
                        lerpRgb(0x120205, 0x26050B, tA), lerpRgb(0x120205, 0x26050B, tB));
                int midA = tA > 0.45F ? lerpRgb(0x8C0B19, 0xE82432, (tA - 0.45F) / 0.55F) : lerpRgb(0x200409, 0x8C0B19, tA / 0.45F);
                int midB = tB > 0.45F ? lerpRgb(0x8C0B19, 0xE82432, (tB - 0.45F) / 0.55F) : lerpRgb(0x200409, 0x8C0B19, tB / 0.45F);
                featheredStrip(out, stack, a, b, sideA, sideB,
                        0.027 * wA, 0.027 * wB,
                        (int) (158 * alA), (int) (158 * alB),
                        midA, midB);
                featheredStrip(out, stack, a, b, sideA, sideB,
                        0.008 * wA, 0.008 * wB,
                        (int) (195 * alA * tA), (int) (195 * alB * tB),
                        lerpRgb(0xE02230, 0xFF8C7A, tA * tA), lerpRgb(0xE02230, 0xFF8C7A, tB * tB));
            } else {
                featheredStrip(out, stack, a, b, sideA, sideB,
                        0.017 * wA, 0.017 * wB,
                        (int) (128 * alA), (int) (128 * alB),
                        lerpRgb(0x5A0712, 0xE62232, tA), lerpRgb(0x5A0712, 0xE62232, tB));
                featheredStrip(out, stack, a, b, sideA, sideB,
                        0.0055 * wA, 0.0055 * wB,
                        (int) (175 * alA * tA), (int) (175 * alB * tB),
                        lerpRgb(0xE62232, 0xFF9482, tA), lerpRgb(0xE62232, 0xFF9482, tB));
            }
        }
    }

    private static void drawLaminarNeedles(VertexConsumer out, PoseStack stack, Vec3 chest, Vec3 forward,
                                           WallPoseState.Surface wall, float flow, Vec3 camera) {
        Vec3 wallNormal = wall != null ? new Vec3(wall.normalX(), 0.0, wall.normalZ()).normalize() : null;
        Vec3 lateral;
        Vec3 baseAnchor = chest;
        if (wallNormal != null) {
            Vec3 tangent = forward.cross(wallNormal);
            double lenSq = tangent.lengthSqr();
            if (lenSq < 1.0e-5) return;
            lateral = tangent.scale(1.0 / Math.sqrt(lenSq));
            baseAnchor = chest.add(wallNormal.scale(0.26));
        } else {
            Vec3 ref = Math.abs(forward.y) > 0.9 ? new Vec3(1.0, 0.0, 0.0) : new Vec3(0.0, 1.0, 0.0);
            lateral = forward.cross(ref).normalize();
        }

        double totalLength = 1.65 + flow * 1.35;
        final int segments = 6;
        Vec3[] linePts = POSITIONS;
        float[] segFade = TAIL;
        Vec3[] sideVecs = SIDES;

        for (int sign=-1;sign<=1;sign+=2) {
            for (int s = 0; s <= segments; s++) {
                float frac = s / (float) segments;
                double axial = 0.18 - frac * totalLength;
                double spread = sign * (0.44 + 0.08 * frac);
                linePts[s] = baseAnchor.add(forward.scale(axial)).add(lateral.scale(spread));
                segFade[s] = (float) Math.sin(Math.PI * frac) * flow;
                Vec3 sv = forward.cross(camera.subtract(linePts[s]));
                double lenSq = sv.lengthSqr();
                sideVecs[s] = lenSq > 1.0e-8 ? sv.scale(1.0 / Math.sqrt(lenSq)) : (s > 0 ? sideVecs[s - 1] : null);
                if (sideVecs[s] != null && s > 0 && sideVecs[s - 1] != null && sideVecs[s].dot(sideVecs[s - 1]) < 0.0) {
                    sideVecs[s] = sideVecs[s].scale(-1.0);
                }
            }
            for (int s = 1; s <= segments; s++) {
                if (sideVecs[s - 1] == null || sideVecs[s] == null) continue;
                float fA = segFade[s - 1], fB = segFade[s];
                float tA = 1.0F - (s - 1) / (float) segments;
                float tB = 1.0F - s / (float) segments;
                featheredStrip(out, stack, linePts[s - 1], linePts[s], sideVecs[s - 1], sideVecs[s],
                        0.014 * flow, 0.014 * flow,
                        (int) (65 * fA), (int) (65 * fB),
                        0x8A0D1C, 0x8A0D1C);
                featheredStrip(out, stack, linePts[s - 1], linePts[s], sideVecs[s - 1], sideVecs[s],
                        0.0045 * flow, 0.0045 * flow,
                        (int) (165 * fA), (int) (165 * fB),
                        lerpRgb(0xD81B2C, 0xFF7078, tA), lerpRgb(0xD81B2C, 0xFF7078, tB));
            }
        }
    }

    private static int lerpRgb(int c0, int c1, float t) {
        float u = Mth.clamp(t, 0.0F, 1.0F);
        int r0 = (c0 >> 16) & 0xFF, g0 = (c0 >> 8) & 0xFF, b0 = c0 & 0xFF;
        int r1 = (c1 >> 16) & 0xFF, g1 = (c1 >> 8) & 0xFF, b1 = c1 & 0xFF;
        int r = Math.round(r0 + (r1 - r0) * u);
        int g = Math.round(g0 + (g1 - g0) * u);
        int b = Math.round(b0 + (b1 - b0) * u);
        return (r << 16) | (g << 8) | b;
    }

    private static Vec3 catmullRom(Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, float t) {
        double t2 = t * t;
        double t3 = t2 * t;
        double x = 0.5 * ((2.0 * p1.x) + (-p0.x + p2.x) * t
                + (2.0 * p0.x - 5.0 * p1.x + 4.0 * p2.x - p3.x) * t2
                + (-p0.x + 3.0 * p1.x - 3.0 * p2.x + p3.x) * t3);
        double y = 0.5 * ((2.0 * p1.y) + (-p0.y + p2.y) * t
                + (2.0 * p0.y - 5.0 * p1.y + 4.0 * p2.y - p3.y) * t2
                + (-p0.y + 3.0 * p1.y - 3.0 * p2.y + p3.y) * t3);
        double z = 0.5 * ((2.0 * p1.z) + (-p0.z + p2.z) * t
                + (2.0 * p0.z - 5.0 * p1.z + 4.0 * p2.z - p3.z) * t2
                + (-p0.z + 3.0 * p1.z - 3.0 * p2.z + p3.z) * t3);
        return new Vec3(x, y, z);
    }

    private static void featheredStrip(VertexConsumer out, PoseStack stack, Vec3 a, Vec3 b,
                                       Vec3 sideA, Vec3 sideB, double hwA, double hwB,
                                       int alphaA, int alphaB, int rgbA, int rgbB) {
        if ((alphaA <= 1 && alphaB <= 1) || (hwA <= 1.0e-4 && hwB <= 1.0e-4)) return;
        int ca = (Mth.clamp(alphaA, 0, 255) << 24) | (rgbA & 0x00FFFFFF);
        int cb = (Mth.clamp(alphaB, 0, 255) << 24) | (rgbB & 0x00FFFFFF);
        int edgeA = rgbA & 0x00FFFFFF;
        int edgeB = rgbB & 0x00FFFFFF;

        // Left feathered edge -> core
        vertex(out, stack, a, sideA, -hwA, edgeA);
        vertex(out, stack, a, sideA, 0, ca);
        vertex(out, stack, b, sideB, 0, cb);
        vertex(out, stack, b, sideB, -hwB, edgeB);

        // Core -> right feathered edge
        vertex(out, stack, a, sideA, 0, ca);
        vertex(out, stack, a, sideA, hwA, edgeA);
        vertex(out, stack, b, sideB, hwB, edgeB);
        vertex(out, stack, b, sideB, 0, cb);
    }

    private static void vertex(VertexConsumer out, PoseStack stack, Vec3 p, Vec3 side, double w, int color) {
        out.vertex(stack.last().pose(), (float)(p.x+side.x*w), (float)(p.y+side.y*w), (float)(p.z+side.z*w))
                .color(color)
                .uv(0.5F, 0.5F)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(0xF000F0)
                .normal(stack.last().normal(), 0.0F, 1.0F, 0.0F)
                .endVertex();
    }
}
