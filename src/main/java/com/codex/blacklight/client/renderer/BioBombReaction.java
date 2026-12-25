package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.animation.ImpactRagdoll;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.mixin.client.AgeableModelAccessor;
import com.codex.blacklight.power.HellerWeaponRules;
import com.codex.blacklight.registry.ModAttachments;
import java.util.IdentityHashMap;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.QuadrupedModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;

/** Additive host reaction. The synchronized stage clock also drives copied skin layers. */
public final class BioBombReaction {
    private BioBombReaction() {}
    private static final IdentityHashMap<EntityModel<?>, BioBombReaction> ACTIVE = new IdentityHashMap<>();
    private final IdentityHashMap<ModelPart, PartPose> saved = new IdentityHashMap<>();
    record Pose(float chest, float head, float lift, float spread, float twist) {}
    static final Pose REST = new Pose(0,0,0,0,0);

    private static float smooth(float x) {
        x=Math.max(0,Math.min(1,x));
        return x*x*(3-2*x);
    }

    private static float pulse(float time,float peak,float radius) {
        return smooth(1-Math.abs(time-peak)/radius);
    }

    static Pose sample(long host,long now,float partial,float weight) {
        int stage=HellerWeaponRules.bioBombHostStage(host);
        int fuse=HellerWeaponRules.bioBombHostFuse(host);
        float elapsed=now-HellerWeaponRules.bioBombHostStart(host)+partial;
        if (!Float.isFinite(elapsed) || elapsed<0 || elapsed>=fuse || !(weight>0)) return REST;
        float t=elapsed/fuse;
        float bend,head,lift,spread,twist;
        if (stage==HellerWeaponRules.BIO_BOMB_STAGE_ARMED) {
            float age=now-HellerWeaponRules.bioBombImplantedAt(host)+partial;
            float onset=pulse(age,2.8F,2.8F);
            float beat=(float)Math.sin(age*.38F + t*t*4F);
            float tension=smooth(age/5F)*(.46F+.54F*t);
            float flinch=onset*.8F+tension*(.64F+.36F*beat);
            bend=.18F*flinch;
            head=.22F*flinch-.06F*tension;
            lift=.38F*flinch+.08F*tension;
            spread=.09F*flinch;
            twist=.05F*onset+.045F*tension*beat;
        } else if (stage==HellerWeaponRules.BIO_BOMB_STAGE_CONVULSE) {
            float fold=pulse(t,.19F,.19F)+.90F*pulse(t,.66F,.20F);
            float arch=.84F*pulse(t,.40F,.20F)+1.13F*smooth((t-.74F)/.20F);
            float snap=pulse(t,.28F,.13F)-pulse(t,.56F,.14F);
            bend=.10F+.24F*fold-.34F*arch;
            head=.11F+.27F*fold-.48F*arch;
            lift=.30F+.54F*fold+.19F*arch;
            spread=.07F+.13F*fold+.54F*arch;
            twist=.11F*snap;
        } else return REST;
        float scale=Math.min(1,weight);
        return new Pose(bend*scale,head*scale,lift*scale,spread*scale,twist*scale);
    }

    public static void apply(EntityModel<?> model,LivingEntity entity,float partial) {
        long host=ModAttachments.peekData(entity,ModAttachments.BIO_BOMB_HOST,0L);
        if (host==0 && model instanceof com.codex.blacklight.client.model.BlacklightPlayerModel) return;
        if (host==0 && entity instanceof net.minecraft.world.entity.player.Player player
                && model instanceof HumanoidModel<?> human && !ACTIVE.containsKey(model)) {
            var cast=BioBombContact.read(player,partial);
            if (cast!=null && cast.weight()>.001F && !ImpactRagdoll.active(entity) && !AdaptiveRagdoll.active(entity)) {
                var reaction=new BioBombReaction();
                ACTIVE.put(model,reaction);
                float side=cast.left()?-1:1;
                float w=cast.weight();
                if(!cast.paired()){
                    reaction.rotate(human.body,w*.14F,side*cast.yaw()*w,0);
                    reaction.rotate(human.head,-w*.09F,-side*cast.yaw()*w,0);
                }
                var arm=cast.left()?human.leftArm:human.rightArm;
                float x=(-1.54F-cast.pitch()-arm.xRot)*w;
                float y=(-side*cast.yaw()-arm.yRot)*w;
                reaction.rotate(arm,x,y,-arm.zRot*w);
                if (human instanceof PlayerModel<?> skin) {
                    if(!cast.paired())reaction.rotate(skin.jacket,w*.14F,side*cast.yaw()*w,0);
                    var sleeve=cast.left()?skin.leftSleeve:skin.rightSleeve;
                    reaction.rotate(sleeve,x,y,-sleeve.zRot*w);
                }
            }
            return;
        }
        if (host==0 || !entity.isAlive() || entity.isSleeping() || entity instanceof ArmorStand
                || ImpactRagdoll.active(entity) || AdaptiveRagdoll.active(entity)) return;
        var visual=ModAttachments.peekData(entity,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY);
        int phase=visual.stage();
        boolean held=ConsumeVisual.holding(phase);
        boolean flight=phase==ConsumeVisual.THROW || phase==ConsumeVisual.AIR_THROW || phase==ConsumeVisual.FLIGHT;
        if (visual.active()&&!held&&!flight) return;
        // Contact and flight retain their authored root, hands and feet.
        float weight=held?.35F:flight?.52F:entity.isPassenger()?.4F:1F;
        Pose p=sample(host,entity.level().getGameTime(),partial,weight);
        if (p==REST || ACTIVE.containsKey(model)) return;
        var reaction=new BioBombReaction();
        ACTIVE.put(model,reaction);
        if (model instanceof HumanoidModel<?> h) {
            reaction.rotate(h.body,p.chest,p.twist,0);
            reaction.rotate(h.head,p.head,-p.twist,p.twist*.55F);
            reaction.rotate(h.hat,p.head,-p.twist,p.twist*.55F);
            reaction.arm(h.rightArm,p,1);
            reaction.arm(h.leftArm,p,-1);
            if (h instanceof PlayerModel<?> player) {
                reaction.rotate(player.jacket,p.chest,p.twist,0);
                reaction.arm(player.rightSleeve,p,1);
                reaction.arm(player.leftSleeve,p,-1);
            }
        } else if (model instanceof HierarchicalModel<?> hierarchy) {
            var root=hierarchy.root();
            if (root.hasChild("head")) reaction.rotate(root.getChild("head"),p.head,-p.twist,0);
            if (root.hasChild("body")) reaction.rotate(root.getChild("body"),p.chest*.55F,p.twist,0);
            if (root.hasChild("right_arm")) reaction.arm(root.getChild("right_arm"),p,1);
            if (root.hasChild("left_arm")) reaction.arm(root.getChild("left_arm"),p,-1);
            if (root.hasChild("arms")) reaction.rotate(root.getChild("arms"),-p.lift*.35F,0,p.twist);
        } else if (model instanceof QuadrupedModel<?> && model instanceof AgeableModelAccessor animal) {
            for (var head:animal.blacklight$heads()) reaction.rotate(head,p.head,-p.twist,p.twist);
            for (var body:animal.blacklight$body()) {
                reaction.rotate(body,p.chest*.38F,0,p.twist*.5F);
                break;
            }
        }
    }

    private void arm(ModelPart part,Pose p,float side) {
        rotate(part,-p.lift+side*p.twist,side*p.lift*.26F,side*p.spread);
    }

    private void rotate(ModelPart part,float x,float y,float z) {
        if (part==null || saved.containsKey(part)) return;
        saved.put(part,part.storePose());
        part.xRot+=x;part.yRot+=y;part.zRot+=z;
    }

    public static void restore(EntityModel<?> model) {
        var reaction=ACTIVE.remove(model);
        if (reaction!=null) reaction.saved.forEach(ModelPart::loadPose);
    }
}
