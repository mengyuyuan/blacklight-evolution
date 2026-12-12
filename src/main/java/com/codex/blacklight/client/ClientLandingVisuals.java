package com.codex.blacklight.client;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.movement.LandingImpact;
import com.codex.blacklight.network.LandingVisualPayload;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import com.codex.blacklight.client.renderer.ImpactSprayMaterial;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.List;

/** Synchronized ground-hugging fracture fields that grow and then fade naturally. */
@EventBusSubscriber(modid = BlacklightNeoMod.MOD_ID, value = Dist.CLIENT)
public final class ClientLandingVisuals {
    private static final DustParticleOptions SPARK =
            new DustParticleOptions(new Vector3f(.64F, .016F, .006F), .47F);
    private static final ArrayDeque<Field> ACTIVE = new ArrayDeque<>();
    private static ClientLevel lastLevel;
    private static long lastTick = Long.MIN_VALUE;

    private record Field(Vec3 center, List<LandingFracture.Segment> segments, long born,
                         int life, double speed, boolean hot) {}

    private ClientLandingVisuals() {}

    public static void clearClientState() {
        ACTIVE.clear();
        lastLevel = null;
        lastTick = Long.MIN_VALUE;
    }

    private static void world(ClientLevel next) {
        if (next != lastLevel) {
            clearClientState();
            lastLevel = next;
        }
    }

    public static void accept(LandingVisualPayload payload) {
        var mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || payload.strength() == LandingImpact.Strength.NONE) return;
        PrototypeAnimationController.acceptLanding(payload.entityId(), payload.strength());
        world(level);
        if (mc.player == null || !Float.isFinite(payload.radius())) return;

        // The entity may already have moved on by the time a remote landing arrives.
        BlockPos block = payload.surfacePos();
        Entity source = level.getEntity(payload.entityId());
        boolean sameColumn = source != null && source.getBlockX() == block.getX()
                && source.getBlockZ() == block.getZ();
        double x = sameColumn ? source.getX() : block.getX() + .5;
        double z = sameColumn ? source.getZ() : block.getZ() + .5;
        double range = mc.player.distanceToSqr(x, block.getY() + 1, z);
        if (range > 48 * 48) return;
        com.codex.blacklight.client.renderer.CityImpactVisuals.landing(payload);
        if (payload.strength() != LandingImpact.Strength.LIGHT)
            com.codex.blacklight.client.audio.MovementAudio.ground(x, block.getY() + 1, z, payload.radius());
        if (PresentationSettings.effects() <= 0) return;
        // surfacePos is blockPosition().below(), including when standing on a lower slab.
        double y = surface(mc, level, x, block.getY() + 1.99, block.getY() + .90, z);
        if (!Double.isFinite(y)) return;

        boolean heavy = payload.strength() != LandingImpact.Strength.LIGHT;
        boolean massive = payload.strength() == LandingImpact.Strength.DEVASTATING;
        boolean close = range < 22 * 22;
        int rays = massive ? 14 : heavy ? 10 : 6;
        double radius = Math.max(1.1, Math.min(7, payload.radius()));
        var segments = LandingFracture.trace(x, z, radius, close ? rays : rays / 2,
                massive ? .049 : heavy ? .035 : .021, close, payload.seed(),
                (sx, sz) -> Math.abs(surface(mc, level, sx, y + .08, y - .08, sz) - y) < .003);
        if (segments.isEmpty()) return;
        while (ACTIVE.size() >= 8) ACTIVE.removeFirst();
        ACTIVE.addLast(new Field(new Vec3(x, y, z), segments, level.getGameTime(),
                massive ? 94 : heavy ? 60 : 30, massive ? .95 : heavy ? .76 : .58, heavy));
    }

    private static double surface(Minecraft mc, ClientLevel level, double x, double top, double bottom, double z) {
        if (!level.hasChunkAt(BlockPos.containing(x, top, z))) return Double.NaN;
        var hit = level.clip(new ClipContext(new Vec3(x, top, z), new Vec3(x, bottom, z),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, mc.player));
        if (hit.getType() != HitResult.Type.BLOCK || hit.isInside() || hit.getDirection() != Direction.UP
                || !level.getFluidState(hit.getBlockPos()).isEmpty()) return Double.NaN;
        return hit.getLocation().y;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var mc = Minecraft.getInstance();
        world(mc.level);
        if (mc.level == null || mc.isPaused() || mc.player == null) return;
        long now = mc.level.getGameTime();
        if (now == lastTick) return;
        lastTick = now;
        ACTIVE.removeIf(f -> now < f.born || now - f.born >= f.life);
        // Server dust already covers initial contact. Lift embers only at the advancing front.
        int remaining = switch (mc.options.particles().get()) {
            case MINIMAL -> 0;
            case DECREASED -> 3;
            default -> 8;
        };
        for (var f : ACTIVE) {
            if (remaining == 0) break;
            long age = now - f.born;
            if (!f.hot || age > 10 || mc.player.distanceToSqr(f.center) > 18 * 18) continue;
            double front = age * f.speed;
            for (var s : f.segments) {
                if (!s.ember() || s.end() > front || s.end() <= front - f.speed) continue;
                mc.level.addParticle(SPARK, s.x() + s.dx(), f.center.y + .03, s.z() + s.dz(),
                        s.dx() * .062, .023, s.dz() * .062);
                if (--remaining == 0) break;
            }
        }
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (ACTIVE.isEmpty() || event.getStage() != ShaderPackCompat.effectStage()
                || ShaderPackCompat.shadowPass()) return;
        var level = Minecraft.getInstance().level;
        if (level == null || level != lastLevel) return;
        float partial = event.getPartialTick();
        Vec3 camera = event.getCamera().getPosition();
        var buffers = ShaderPackCompat.buffers();
        VertexConsumer out = null;
        for (var f : ACTIVE) {
            double range = camera.distanceTo(f.center);
            double age = (level.getGameTime() - f.born) + partial;
            if (range >= 48 || age < 0 || age >= f.life) continue;
            int alpha = (int)(238 * PresentationSettings.effects() * LandingFracture.fade(age, f.life) * Math.min(1, (48 - range) / 12));
            if (alpha < 2) continue;
            if (out == null) out = buffers.getBuffer(ImpactSprayMaterial.type());
            double front = age * f.speed;
            float y = (float)(f.center.y + .008 - camera.y);
            var pose = event.getPoseStack().last();
            for (var s : f.segments) {
                if (front <= s.start()) continue;
                double t = s.visible(front);
                double x = s.x() - camera.x, z = s.z() - camera.z;
                double tx = x + s.dx() * t, tz = z + s.dz() * t;
                double w = s.width(), tip = w + (s.tip() - w) * t;
                int base = tint(alpha, f.hot, (front - s.start()) / f.speed);
                int end = tint(alpha, f.hot, Math.max(0, (front - s.end()) / f.speed));
                vertex(out, pose, x - s.nx()*w, y, z - s.nz()*w, base);
                vertex(out, pose, x + s.nx()*w, y, z + s.nz()*w, base);
                vertex(out, pose, tx + s.nx()*tip, y, tz + s.nz()*tip, end);
                vertex(out, pose, tx - s.nx()*tip, y, tz - s.nz()*tip, end);
            }
        }
        if (out != null) buffers.endBatch(ImpactSprayMaterial.type());
    }

    private static int tint(int alpha, boolean hot, double elapsed) {
        double heat = hot ? LandingFracture.heat(elapsed) : 0;
        return (alpha << 24) | ((int)(12 + 235 * heat) << 16) | ((int)(3 + 42 * heat * heat) << 8) | 5;
    }

    private static void vertex(VertexConsumer out, PoseStack.Pose pose, double x, float y, double z, int color) {
        out.vertex(pose.pose(), (float)x, y, (float)z).color(color).uv(.5F, .5F)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(0xf000f0).normal(pose.normal(), 0, 1, 0).endVertex();
    }
}
