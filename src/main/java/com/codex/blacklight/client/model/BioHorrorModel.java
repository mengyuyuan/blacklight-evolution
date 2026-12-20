package com.codex.blacklight.client.model;

import com.codex.blacklight.client.animation.ConsumeVictimPose;
import com.codex.blacklight.client.animation.NativeGeckoConsume;
import com.codex.blacklight.client.animation.NativeReceiverPose;
import com.codex.blacklight.combat.ConsumeSequence;
import com.codex.blacklight.combat.HeavyConsume;
import com.codex.blacklight.entity.BioHorrorKind;
import com.codex.blacklight.entity.BlacklightBioHorror;
import com.codex.blacklight.entity.BlacklightCocoon;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.model.CoreGeoBone;
import software.bernie.geckolib.core.animation.AnimationState;
import software.bernie.geckolib.model.GeoModel;

import java.util.function.Function;

/**
 * Procedural living-horror motion + glowing sac / core pulse + cocoon calyx peel on top of GeckoLib clips.
 */
public final class BioHorrorModel<T extends LivingEntity & GeoEntity> extends GeoModel<T> {
    private final Function<T, String> asset;
    private final BroodMotion brood = new BroodMotion();

    public BioHorrorModel(Function<T, String> asset) {
        this.asset = asset;
    }

    private ResourceLocation id(String path) {
        return new ResourceLocation("blacklight", path);
    }

    @Override
    public ResourceLocation getModelResource(T entity) {
        return id("geo/" + asset.apply(entity) + "_mc.geo.json");
    }

    @Override
    public ResourceLocation getTextureResource(T entity) {
        return id("textures/entity/" + asset.apply(entity) + "_mc.png");
    }

    @Override
    public ResourceLocation getAnimationResource(T entity) {
        return id("animations/" + asset.apply(entity) + ".animation.json");
    }

    @Override
    public void setCustomAnimations(T entity, long instanceId, AnimationState<T> state) {
        super.setCustomAnimations(entity, instanceId, state);
        try {
            pose(entity, state);
        } finally {
            // GeckoLib clears its channel markers before custom poses run. Our
            // offsets belong only to this draw. Leaving a marker set prevents
            // the NEXT clip from resetting an unkeyed channel (e.g. running
            // head yaw, tendril roll or sac scale) on the shared baked rig.
            finishPose(getAnimationProcessor().getRegisteredBones());
        }
    }

    static void finishPose(Iterable<? extends CoreGeoBone> bones) {
        for (var bone : bones) bone.resetStateChanges();
    }

    private void pose(T entity, AnimationState<T> state) {
        NativeReceiverPose.resetRoot(this);
        float partial = state.getPartialTick();

        if (entity instanceof BlacklightCocoon cocoon) {
            animateCocoon(cocoon, partial);
            return;
        }

        if (NativeReceiverPose.apply(this, entity, partial)) {
            return;
        }

        var visual = ModAttachments.getData(entity, ModAttachments.CONSUME_VISUAL);
        if (!visual.active()) {
            var hit = ModAttachments.getData(entity, ModAttachments.HIT_REACTION);
            float w = hit.weight(entity.level().getGameTime(), partial);
            if (entity instanceof BlacklightBioHorror horror && horror.kind() == BioHorrorKind.BROODMOTHER) {
                brood.pose(this, horror, null, partial, w);
                return;
            }
            if (w > 0.0F) {
                addRot("head", -0.22F * w, 0.0F, 0.08F * w);
                addRot("torso", -0.14F * w, 0.0F, 0.0F);
                addRot("left_upper_arm", -0.35F * w, 0.0F, -0.18F * w);
                addRot("right_upper_arm", -0.35F * w, 0.0F, 0.18F * w);
            }
            if (entity instanceof BlacklightBioHorror horror) {
                animateBioHorror(horror, partial);
            }
            return;
        }

        if (HeavyConsume.brood(entity)
                && ConsumeSequence.mountedStage(visual.stage())) {
            brood.pose(this, (BlacklightBioHorror) entity, visual, partial, 0);
            return;
        }
        if (NativeGeckoConsume.apply(this, entity, partial)) {
            return;
        }
        var reaction = ConsumeVictimPose.reaction(entity, partial);
        addRot("torso", reaction.bend() * 0.45F, reaction.twist(), 0.0F);
        addRot("head", reaction.head(), -reaction.twist(), 0.0F);
    }

    private void animateBioHorror(BlacklightBioHorror horror, float partial) {
        float time = (horror.tickCount + partial);
        float speed = horror.enraged() ? 0.34F : 0.18F;
        float beat = heartbeat(time * speed);

        CoreGeoBone head = getAnimationProcessor().getBone("head");
        if (head != null && !horror.committedAction()) {
            float bodyYaw = Mth.rotLerp(partial, horror.yBodyRotO, horror.yBodyRot);
            float headYaw = Mth.rotLerp(partial, horror.yHeadRotO, horror.yHeadRot);
            float netYaw = Mth.clamp(Mth.wrapDegrees(headYaw - bodyYaw), -42.0F, 42.0F) * Mth.DEG_TO_RAD;
            float pitch = Mth.clamp(horror.getViewXRot(partial), -32.0F, 32.0F) * Mth.DEG_TO_RAD;
            head.setRotY(head.getRotY() - netYaw * 0.65F);
            head.setRotX(head.getRotX() - pitch * 0.55F);
        }

        BioHorrorKind kind = horror.kind();
        switch (kind) {
            case REAVER -> {
                float sacScale = 1.0F + (horror.enraged() ? 0.18F : 0.09F) * beat;
                pulseBone("dorsal_sac_l", sacScale);
                pulseBone("dorsal_sac_r", sacScale);
                if (horror.enraged()) {
                    for (int i = 0; i < 5; i++) {
                        addRot("dorsal_spine_" + i, -0.18F - 0.05F * beat, 0.0F, 0.0F);
                    }
                    addRot("mandible_left", 0.08F, -0.22F, -0.18F);
                    addRot("mandible_right", 0.08F, 0.22F, 0.18F);
                }
            }
            case AMALGAM -> {
                float coreScale = 1.0F + 0.20F * beat;
                pulseBone("viral_core", coreScale);
                CoreGeoBone aux = getAnimationProcessor().getBone("skull_aux");
                if (aux != null) {
                    aux.setRotX(aux.getRotX() + 0.08F * Mth.sin(time * 0.23F));
                    aux.setRotZ(aux.getRotZ() + 0.07F * Mth.cos(time * 0.17F));
                }
                for (int i = 0; i < 4; i++) {
                    String b = switch (i) {
                        case 0 -> "back_arm_l1";
                        case 1 -> "back_arm_l2";
                        case 2 -> "back_arm_r1";
                        default -> "back_arm_r2";
                    };
                    addRot(b, 0.08F * Mth.sin(time * 0.11F + i), 0.0F, (i < 2 ? -1 : 1) * 0.07F * Mth.cos(time * 0.09F + i));
                }
            }
            case SWARMER -> {
                float flutter = Mth.sin(time * 0.65F) * 0.12F;
                addRot("wing_l", flutter * 0.6F, 0.0F, flutter);
                addRot("wing_r", flutter * 0.6F, 0.0F, -flutter);
            }
        }
    }

    private void animateCocoon(BlacklightCocoon cocoon, float partial) {
        float progress = cocoon.progress();
        float time = (cocoon.tickCount + partial) * (progress > 0.70F ? 0.34F : 0.17F);
        float beat = heartbeat(time);

        CoreGeoBone torso = getAnimationProcessor().getBone("torso");
        if (torso != null) {
            float swell = 1.0F + (0.04F + 0.06F * progress) * beat;
            torso.setScaleX(swell);
            torso.setScaleZ(swell);
            torso.setScaleY(1.0F + 0.03F * beat);
        }
        pulseBone("embryo_core", 1.0F + (0.14F + 0.16F * progress) * beat);

        float tilt = 0.06F * beat + 0.76F * progress;
        for (int i = 0; i < 6; i++) {
            CoreGeoBone petal = getAnimationProcessor().getBone("petal_" + i);
            if (petal == null) continue;
            double ang = i * (Math.PI / 3.0D);
            petal.setRotX(petal.getRotX() + (float) (Math.sin(ang) * tilt));
            petal.setRotZ(petal.getRotZ() + (float) (-Math.cos(ang) * tilt));
        }
    }

    private static float heartbeat(float t) {
        double p1 = Math.pow(Math.max(0.0D, Math.sin(t)), 6.0D);
        double p2 = 0.55D * Math.pow(Math.max(0.0D, Math.sin(t - 0.85D)), 8.0D);
        return (float) (p1 + p2);
    }

    private void pulseBone(String name, float s) {
        CoreGeoBone bone = getAnimationProcessor().getBone(name);
        if (bone == null) return;
        bone.setScaleX(bone.getScaleX() * s);
        bone.setScaleY(bone.getScaleY() * s);
        bone.setScaleZ(bone.getScaleZ() * s);
    }

    private void addRot(String name, float rx, float ry, float rz) {
        CoreGeoBone bone = getAnimationProcessor().getBone(name);
        if (bone == null) return;
        bone.setRotX(bone.getRotX() + rx);
        bone.setRotY(bone.getRotY() + ry);
        bone.setRotZ(bone.getRotZ() + rz);
    }
}
