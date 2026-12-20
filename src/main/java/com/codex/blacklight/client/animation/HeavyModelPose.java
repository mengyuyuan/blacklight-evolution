package com.codex.blacklight.client.animation;

import com.codex.blacklight.combat.ConsumeVisual;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.IronGolemModel;
import net.minecraft.client.model.RavagerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Articulate the receiver after vanilla has selected its model. The caller
 * saves and restores the complete model. Never change the live mob's facing.
 */
final class HeavyModelPose {
    private final HeavyReceiverMotion r;
    private ConsumePairTrack.Arms arms;
    private float armWeight;
    private final float front, side, catchUp;
    private final Matrix4f chain = new Matrix4f();
    private final Quaternionf spine = new Quaternionf();
    private final Quaternionf rotation = new Quaternionf();
    private final Vector3f hinge = new Vector3f(), drift = new Vector3f();
    private final Vector3f socket = new Vector3f(), temp = new Vector3f();

    HeavyModelPose(HeavyReceiverMotion motion, float relativeYaw) {
        this(motion, relativeYaw, 0);
    }

    private HeavyModelPose(HeavyReceiverMotion motion, float relativeYaw, float brace) {
        r = motion;
        // Vanilla's X and Y are mirrored by LivingEntityRenderer.
        front = -Mth.cos(relativeYaw * Mth.DEG_TO_RAD);
        side = -Mth.sin(relativeYaw * Mth.DEG_TO_RAD);
        catchUp = brace * Math.max(0, front);
    }

    static boolean apply(EntityModel<?> model, LivingEntity victim, ConsumeVisual visual, float partial) {
        float yaw = Mth.rotLerp(partial, victim.yBodyRotO, victim.yBodyRot);
        var motion = HeavyReceiverMotion.sample(visual, victim.level().getGameTime(), partial);
        float time = visual.elapsed(victim.level().getGameTime(), partial);
        float brace = switch (visual.heavyMove()) {
            case KNEE -> model instanceof IronGolemModel<?> ? 1 : 0;
            case CRUSH -> model instanceof RavagerModel ? 1 : 0;
            default -> 0;
        };
        float catchWeight = HeavyAction.ease(time, 5, 12) * (1 - HeavyAction.ease(time, 13.6F, 16.6F))
                + HeavyAction.ease(time, 23, 29) * (1 - HeavyAction.ease(time, 30, 32.7F));
        var pose = new HeavyModelPose(motion, yaw - visual.facing(), brace*catchWeight);
        var track = LocalConsumeTracks.get(visual.heavyMove());
        if (track != null) {
            pose.arms = track.arms(time);
            pose.armWeight = HeavyAction.ease(time, 0, 5) * (1 - HeavyAction.ease(time, 38, 47));
        }
        if (model instanceof HumanoidModel<?> h) {
            pose.upright(h.body, h.head, h.leftArm, h.rightArm, h.leftLeg, h.rightLeg, false, false);
            h.hat.copyFrom(h.head);
            return true;
        }
        var root = ReceiverModelPose.root(model);
        if (root == null) return false;
        return pose.articulate(root, model instanceof IronGolemModel<?>, model instanceof RavagerModel);
    }

    private static ModelPart child(ModelPart p, String key) {
        return p != null && p.hasChild(key) ? p.getChild(key) : null;
    }

    boolean articulate(ModelPart root, boolean golem, boolean ravager) {
        // The warden's shoulders and head are children of its chest. A
        // golem's corresponding parts are all siblings of the torso.
        var base = child(root, "bone");
        if (base == null || !base.hasChild("body")) base = root;
        var body = child(base, "body");
        if (body == null) return false;
        var upper = body.hasChild("left_arm") ? body : base;
        var head = child(upper, "head");
        if (head != null && upper.hasChild("right_arm") && upper.hasChild("left_arm")
                && base.hasChild("right_leg") && base.hasChild("left_leg")) {
            upright(body, head, upper.getChild("left_arm"), upper.getChild("right_arm"),
                    base.getChild("left_leg"), base.getChild("right_leg"), golem, upper == body);
            return true;
        }
        if (base.hasChild("right_hind_leg") && base.hasChild("left_hind_leg")
                && base.hasChild("right_front_leg") && base.hasChild("left_front_leg")) {
            quadruped(base, body, ravager);
            return true;
        }
        return false;
    }

    private void upright(ModelPart body, ModelPart head, ModelPart leftArm, ModelPart rightArm,
                         ModelPart leftLeg, ModelPart rightLeg, boolean golem, boolean nested) {
        float length = Mth.clamp(leftLeg.y - body.y, 6, 23);
        float sink = Math.max(0, -r.rise());
        float close = golem ? .96F*catchUp : 0;
        float pitch = .14F*close + .54F*front*r.fold() + .45F*side*r.bank() + .14F*r.collapse();
        float roll = .50F*side*r.fold() - .46F*front*r.bank();
        float lean = .37F*r.turn() + .09F*r.trail();
        float stride = .16F*r.drive() + .10F*r.bank();
        float crouch = .41F*sink + .19F*r.collapse();
        float lengthY = Math.max(4, nested ? -leftLeg.y : 24 - leftLeg.y);
        float kneel = lengthY * (1 - Mth.cos(crouch));
        hinge.set(0, leftLeg.y - (golem ? 2 : 0), leftLeg.z);
        drift.set(-side*length*stride, kneel - .58F*Math.max(0, r.rise()), front*length*stride - 1.43F*close);
        spine.rotationZYX(roll, lean, pitch);
        attach(body, 0, 0, 0, 0, false);
        attach(head, .47F*r.look() - .23F*pitch, -.22F*side + .43F*r.trail(),
                -.31F*roll + .14F*r.trail(), 0, nested);
        arm(body, leftArm, 1, golem, nested, pitch, roll);
        arm(body, rightArm, -1, golem, nested, pitch, roll);
        stand(leftLeg, 1, lengthY, crouch);
        stand(rightLeg, -1, lengthY, crouch);
    }

    private void arm(ModelPart body, ModelPart arm, int sign, boolean golem, boolean nested, float pitch, float roll) {
        float toward = .5F + sign*side*.5F;
        float lead = sign * (.40F*r.step() + .34F*r.trail());
        float raise = .26F + r.reach()*(.64F + .48F*toward) + lead;
        float sweep = Mth.clamp(.16F + .89F*r.spread() + .15F*r.reach()
                + .20F*sign*r.bank() + .19F*r.collapse(), -.29F, 1.32F);
        if (arms != null) {
            // A vanilla arm is one rigid segment. Drive it with the recorded
            // shoulder-to-wrist direction in the receiver's own chest frame.
            float pitchKey = sign > 0 ? arms.left() : arms.right();
            float rollKey = sign > 0 ? arms.spreadLeft() : arms.spreadRight();
            raise = Mth.lerp(armWeight, raise, pitchKey);
            sweep = Mth.lerp(armWeight, sweep, rollKey);
        }
        // The iron golem has both arm pivots at X=0, ten pixels away from
        // the shoulder surface. Reconstruct that socket before rotating it.
        float x = -raise*front - .57F*pitch + .44F*sign*side*r.step();
        float z = -.60F*roll - sign*sweep - side*raise*.59F;
        if (nested && arms != null) {
            // Long arms on a child joint inherit the full lean of the torso.
            // Probe actual cuboid corners, then keep the first roll that clears
            // the ground. Translating the hand would detach it from the shoulder.
            float y = sign*(-.30F*r.reach() + .18F*r.spread());
            if (groundedArm(body, arm, x, y, z)) return;
            float blocked = z;
            for (int step = 1; step <= 8; step++) {
                float clear = z - sign * .32F * step;
                if (!groundedArm(body, arm, x, y, clear)) {
                    blocked = clear;
                    continue;
                }
                for (int i = 0; i < 5; i++) {
                    float mid = (blocked + clear) * .5F;
                    if (groundedArm(body, arm, x, y, mid)) clear = mid;
                    else blocked = mid;
                }
                groundedArm(body, arm, x, y, clear);
                return;
            }
            return;
        }
        for (int pass = 0; pass < 3; pass++) {
            if (pass != 0) arm.loadPose(arm.getInitialPose());
            attach(arm, x, sign*(-.30F*r.reach() + .18F*r.spread()), z, golem ? sign*11F : 0, nested);
            chain.identity();
            if (nested) append(body);
            float depth = bottom(arm) - (nested ? 0 : 24);
            if (depth <= .08F) break;
            z -= sign*Math.min(.56F, .13F + depth*.074F);
        }
    }

    private boolean groundedArm(ModelPart body, ModelPart arm, float x, float y, float z) {
        arm.loadPose(arm.getInitialPose());
        attach(arm, x, y, z, 0, true);
        chain.identity();
        append(body);
        return bottom(arm) <= .08F;
    }

    private void stand(ModelPart leg, int sign, float length, float crouch) {
        float lift = Math.max(0, sign*r.step());
        float pitch = -drift.z / length + sign*(crouch + .56F*lift + .06F*r.reach());
        float roll = drift.x / length - sign*(.13F*r.spread() + .19F*lift);
        foot(leg, pitch, roll, length, lift, drift.x, drift.y, drift.z);
    }

    private void quadruped(ModelPart root, ModelPart body, boolean ravager) {
        var neck = child(root, "neck");
        if (neck == null) neck = child(root, "head_parts");
        var head = neck == null ? child(root, "head") : child(neck, "head");
        boolean attached = head == null && body.hasChild("head");
        if (attached) head = body.getChild("head");
        float size = ravager ? 1 : .67F;
        float nod = front*r.fold() + side*r.bank();
        float bank = side*r.fold() - front*r.bank();
        float roll = .24F*bank, pitch = .21F*nod;
        hinge.set(0, body.y, body.z);
        drift.set(size*(-2.14F*side*r.drive() - 1.79F*front*r.bank()),
                size*(-2.64F*r.rise() + 1.14F*r.collapse()),
                size*(2.64F*front*r.drive() - 1.79F*side*r.bank()));
        spine.rotationZYX(roll, .19F*r.turn(), pitch);
        attach(body, 0, 0, 0, 0, false);
        if (neck != null) {
            if (ravager) neck.z -= 2.60F*catchUp;
            attach(neck, .15F*r.look() + .10F*nod, .15F*r.trail(), -.15F*roll, 0, false);
        }
        if (head != null) {
            attach(head, .39F*r.look() + .11F*r.fold(), .27F*r.trail() - .16F*side,
                    .16F*r.bank(), 0, neck != null || attached);
            var mouth = child(head, "mouth");
            if (mouth != null) mouth.xRot += .04F + .76F*r.gasp() + .16F*r.reach();
            if (ravager && neck != null && mouth != null) {
                // A lowered neck also lowers the mouth hinge. Let the jaw
                // close against the ground instead of tunnelling through it.
                for (int pass = 0; pass < 3; pass++) {
                    chain.identity();
                    append(neck);
                    append(head);
                    float depth = bottom(mouth) - 24;
                    if (depth <= .03F) break;
                    neck.xRot -= .034F*depth;
                    mouth.xRot = Math.max(.04F, mouth.xRot - .023F*depth);
                }
            }
        }
        hoof(root.getChild("left_front_leg"), 1, 1);
        hoof(root.getChild("right_front_leg"), -1, 1);
        hoof(root.getChild("left_hind_leg"), 1, -1);
        hoof(root.getChild("right_hind_leg"), -1, -1);
    }

    private void hoof(ModelPart leg, int sign, int end) {
        float length = Math.max(4, 24 - leg.y);
        float near = .5F + .42F*(end*front + sign*side);
        float lift = Math.max(0, sign*end*r.step()) * (.69F + .31F*near);
        float drop = Math.max(0, -r.rise());
        // Ravager legs are 37 pixels long. Swinging fore and hind feet
        // together can cross them. The hind pair instead drives backwards.
        float pitch = .08F*end*r.reach() + .38F*lift + .24F*drop + .13F*r.collapse()
                - .65F*drift.z/length;
        float roll = .52F*drift.x/length - sign*(.14F*r.spread() + .18F*lift + .10F*drop);
        foot(leg, pitch, roll, length, lift, drift.x*.52F, drift.y*.57F, drift.z*.65F);
    }

    private void foot(ModelPart leg, float pitch, float roll, float length, float lift,
                             float dx, float dy, float dz) {
        float shorten = length*(1 - Mth.cos(pitch)*Mth.cos(roll));
        // A rigid Minecraft leg has no knee. Let it rotate at the hip,
        // compensating the lost vertical length only on the supporting side.
        float contact = Mth.clamp(1 - lift*2, 0, 1);
        float offset = Math.min(shorten, dy - 1.36F*lift);
        leg.x += dx;
        leg.y += Mth.lerp(contact, offset, Math.min(shorten, offset + length*.115F));
        leg.z += dz;
        leg.xRot += pitch;
        leg.zRot += roll;
        chain.identity();
        float floor = leg.getInitialPose().y + length;
        leg.y -= Mth.clamp(bottom(leg) - floor, 0, 1.85F);
    }

    private void append(ModelPart part) {
        chain.translate(part.x, part.y, part.z).rotateZYX(part.zRot, part.yRot, part.xRot);
    }

    /** Furthest corner along the vertical axis of each oriented cuboid.
     * Cuboids are immutable. There is no need to visit their triangles. */
    private float bottom(ModelPart part) {
        if (!((Object)part instanceof com.codex.blacklight.mixin.client.ModelPartChildrenAccessor access))
            return Float.NEGATIVE_INFINITY;
        append(part);
        float x = chain.m01(), y = chain.m11(), z = chain.m21();
        float low = Float.NEGATIVE_INFINITY;
        for (var box : access.blacklight$cubes()) {
            low = Math.max(low, chain.m31() + x*(x < 0 ? box.minX : box.maxX)
                    + y*(y < 0 ? box.minY : box.maxY) + z*(z < 0 ? box.minZ : box.maxZ));
        }
        return low;
    }

    // Apply the chest rotation once, including the position of each socket.
    // A nested child already inherits both transforms from its parent.
    private void attach(ModelPart part, float pitch, float yaw, float roll, float lateral, boolean nested) {
        rotation.rotationZYX(roll, yaw, pitch);
        socket.set(part.x + lateral, part.y, part.z);
        if (!nested) {
            socket.sub(hinge).rotate(spine).add(hinge).add(drift);
            rotation.premul(spine);
        }
        if (lateral != 0) socket.sub(temp.set(lateral, 0, 0).rotate(rotation));
        part.setPos(socket.x, socket.y, socket.z);
        rotation.rotateZYX(part.zRot, part.yRot, part.xRot).getEulerAnglesZYX(temp);
        part.setRotation(temp.x, temp.y, temp.z);
    }
}
