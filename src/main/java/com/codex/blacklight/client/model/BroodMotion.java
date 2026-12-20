package com.codex.blacklight.client.model;

import com.codex.blacklight.client.ClientMorphState;
import com.codex.blacklight.client.animation.HeavyReceiverMotion;
import com.codex.blacklight.combat.ConsumeSequence;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.combat.HeavyConsume;
import com.codex.blacklight.entity.BioHorrorRules;
import com.codex.blacklight.entity.BlacklightBioHorror;
import com.codex.blacklight.power.PowerForm;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import software.bernie.geckolib.model.GeoModel;

import java.util.WeakHashMap;

/** Absolute local pose on the broodmother rig. Never integrates a previous draw's bone values. */
final class BroodMotion {
    private static final String[] SACS = {"sac_center", "sac_fl", "sac_fr", "sac_ml", "sac_mr", "sac_bl", "sac_br"};
    private static final String[] TENDRILS = {"belly_tendril_0", "belly_tendril_1", "belly_tendril_2", "belly_tendril_3"};
    private static final PowerForm[] FORMS = PowerForm.values();

    private final WeakHashMap<BlacklightBioHorror, Motion> motions = new WeakHashMap<>();

    static final class Motion {
        final BroodGait gait = new BroodGait();
        private int previous;
        private long began;
        private float first;

        // The server may already be several ticks ahead when the client
        // first draws this attack. Show the release once, then catch up by
        // the end of the recoil. Never replay a stale cast after culling.
        float castAge(int action, long start, float age, boolean player) {
            if (!player || (action != BioHorrorRules.ACTION_PRIMARY && action != BioHorrorRules.ACTION_SPECIAL)) {
                previous = 0;
                return age;
            }
            if (previous != action || began != start) {
                previous = action;
                began = start;
                first = age;
            }
            if (first <= .55f || first > 6 || age >= 10.5f) return age;
            float catchUp = ease(age, first, 10.5f);
            return Math.max(0, age - (first - .55f)*(1 - catchUp));
        }
    }
    private final BroodLeg.Solver solver = new BroodLeg.Solver();
    private final Quaternionf inverse = new Quaternionf();
    private final Vector3f offset = new Vector3f(), target = new Vector3f();

    static float ease(float t, float a, float b) {
        float u = Mth.clamp((t - a)/(b - a), 0, 1);
        return u*u*(3 - 2*u);
    }

    static float pulse(float t, float start, float peak, float end) {
        return ease(t, start, peak) * (1 - ease(t, peak, end));
    }

    // Wild pods launch on tick 13 and mist on tick 14. A morphed player
    // casts on the input tick. Do not replay an AI wind-up after that cast.
    static float castTime(int action, float age, boolean player) {
        if (action == BioHorrorRules.ACTION_ROAR) return age - 7;
        return age - (player ? 0 : action == BioHorrorRules.ACTION_SPECIAL ? 14 : 13);
    }

    // Vanilla swing progress is already synchronized to the owner's body.
    // Casts also swing the hand. Suppress the bite during the cast impulse.
    static float bite(float swing, boolean morphed, boolean casting, float age, boolean roaring) {
        if (!morphed || roaring || casting && age < 12) return 0;
        return Mth.clamp(swing, 0, 1);
    }

    void pose(GeoModel<?> model, BlacklightBioHorror body, ConsumeVisual visual, float p, float hurt) {
        long now = body.level().getGameTime();
        float time = body.tickCount + p;
        float yaw = Mth.rotLerp(p, body.yBodyRotO, body.yBodyRot);
        float size = Math.max(.1f, body.getScale());
        Motion motion = motions.computeIfAbsent(body, e -> new Motion());
        BroodGait gait = motion.gait;
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        boolean nearby = camera.isInitialized() && camera.getPosition().distanceToSqr(body.position()) < 36*36;
        gait.tick(now, body.getX(), body.getY(), body.getZ(), body.yBodyRot, size,
                body.onGround() || visual != null, nearby ? (x, y, z) -> floor(body, x, y, z, size) : null);

        float breathe = Mth.sin(time * (body.enraged() ? .225f : .123f));
        float stride = gait.weight(p), step = gait.bounce(p), sway = gait.sway(p);
        float turn = gait.turn(p), lean = gait.lean(p), air = gait.air(p), land = gait.landing(p);
        float x = .78f*sway - .9f*turn;
        float y = .31f*breathe + 1.45f*step - .72f*stride - 2.65f*land - 1.15f*hurt;
        float z = .92f*lean;
        float pitch = -.055f*lean - .05f*land + .08f*air - .13f*hurt;
        float twist = .042f*sway - .053f*turn;
        float roll = .043f*sway - .09f*turn + .05f*hurt;
        float abdomen = .037f*breathe + .055f*(stride - step) + .08f*lean + .05f*land;
        float tail = -.067f*sway + .15f*turn;
        float head = -.5f*pitch - .018f*breathe - .155f*hurt;
        float gaze = -.55f*twist;
        float jaws = .04f + .035f*Mth.sin(time*.192f) + .11f*hurt;
        float curl = .042f*breathe + .057f*step;
        float sacs = 0, wave = 0, vent = 0, lash = 0;
        float pulseTime = time * (body.enraged() ? .34f : .18f);
        float beat = .12f + .22f*body.sacFlashWeight(p);

        HeavyReceiverMotion struggle = null;
        float leftLunge = 0, rightLunge = 0;
        if (visual != null && visual.stage() == ConsumeVisual.HUNTER_CONSUME) {
            struggle = HeavyReceiverMotion.sample(visual, now, p);
            var r = struggle;
            float angle = (yaw - visual.facing()) * Mth.DEG_TO_RAD;
            float side = Mth.sin(angle), back = Mth.cos(angle);
            float hold = ease(visual.elapsed(now, p), 0, 7) * (1 - r.gather());
            float push = -.72F*hold - 3.85F*r.drive();
            float arc = 2.95F*r.bank() + 1.47F*r.turn();
            x += side*push + back*arc;
            z += back*push - side*arc;
            // Gecko Y points up. The mandibles and abdomen sit on opposite
            // sides of the pivot, so rotate into the actual side of the grab.
            y += (3.80F - .82F*Math.max(0, -back))*hold + 6.65F*r.rise();
            float rock = -.12F*hold + .30F*r.fold();
            pitch += back*rock + .215F*side*r.bank();
            roll += -side*rock + .33F*back*r.bank();
            twist += .31F*r.turn() + .07F*r.trail();
            // Neck, jaws and egg sacs follow one beat behind the carapace.
            float clearance = ease(15 + y, 9, 18);
            head += -.38F*pitch - .26F*r.look() + .11F*r.reach();
            head = Math.max(head, -.19F - .28F*clearance - pitch*.93F);
            gaze += .33F*r.trail() - .18F*r.turn();
            abdomen += -.57F*pitch + .21F*r.look() - .16F*r.gasp();
            abdomen = Math.min(abdomen, .16F + .20F*clearance - pitch);
            tail += -.35F*r.trail() + .14F*r.bank();
            jaws += .064F*hold + .42F*r.gasp() + .26F*r.spread() + .16F*r.reach();
            jaws = Mth.clamp(jaws, -.12F, .88F);
            curl += .44F*r.rise() + .48F*r.reach() + .11F*r.gasp();
            curl = Mth.clamp(curl, -.15F - .29F*clearance, .98F);
            leftLunge = .25F*r.step() - .21F*r.trail();
            rightLunge = -.35F*r.step() + .19F*r.trail();
            lash = .41F*r.gasp() + .16F*r.turn();
            sacs = .055F*r.gasp() - .075F*r.fold() - .20F*r.gather();
            wave = visual.elapsed(now, p) - (visual.elapsed(now, p) < 27 ? 14 : 31);
            vent = .29F*r.gasp();
            beat *= 1 - r.collapse();
        } else if (visual != null) {
            var form = FORMS[visual.form()];
            float t = visual.consuming() ? visual.motionProgress(now, p) : 0;
            var stroke = HeavyConsume.stroke(form, t);
            float hit = visual.consuming() ? ConsumeSequence.mountedImpactPulse(form, t) : 0;
            float echo = visual.consuming() ? ConsumeSequence.mountedImpactPulse(form, Math.max(0, t - .049f)) : 0;
            float pull = stroke.pull(), drive = stroke.drive(), slump = stroke.release();
            float angle = (yaw - visual.facing()) * Mth.DEG_TO_RAD;
            float side = Mth.sin(angle), back = Mth.cos(angle);
            float fight = (1 - slump) * Mth.sin(time*.55f) * (1 - .55f*drive);
            float force = .68f*stroke.brace() + 1.38f*hit + .67f*drive - 1.27f*pull;
            // Recoil along the incoming strike, followed by a delayed
            // abdomen/jaw ripple, then buckle toward the extraction side.
            float front = Math.max(0, -back);
            x -= side * force;
            z -= back * force;
            y += -.68f - .91f*stroke.brace() - 1.65f*drive - 1.16f*hit + 1.15f*pull - 3.32f*slump;
            pitch += .025f*fight + back*((.064f - .035f*front)*force - .093f*slump);
            twist += .046f*fight + .081f*pull + side*.045f*drive;
            roll += side*(-.063f*force + .11f*slump);
            abdomen += -.09f*drive - .122f*echo + .172f*pull + .065f*slump;
            tail += .06f*fight - .09f*side*echo;
            head += .112f*fight - (.235f - .172f*front)*hit + .125f*pull - .15f*slump;
            gaze += -.142f*side*hit - .073f*fight;
            jaws += .112f*fight + .3f*hit + .14f*drive - .085f*slump;
            curl += -.26f*echo + .18f*pull;
            sacs = -.084f*hit - .067f*drive + .072f*pull - .102f*slump;
            lash = .21f*echo - .11f*pull;
            beat *= 1 - slump;
        } else {
            int action = body.action();
            boolean casting = action == BioHorrorRules.ACTION_PRIMARY || action == BioHorrorRules.ACTION_SPECIAL;
            boolean roar = action == BioHorrorRules.ACTION_ROAR;
            boolean player = ClientMorphState.isAnyTrackedBody(body);
            float age = motion.castAge(action, now - (long)body.actionAge(0), body.actionAge(p), player);
            float phase = castTime(action, age, player);
            float look = body.committedAction() && !player
                    ? 1 - ease(age, 0, 3)*(1 - ease(phase, 5, 11)) : 1;
            float net = Mth.wrapDegrees(Mth.rotLerp(p, body.yHeadRotO, body.yHeadRot) - yaw);
            gaze -= Mth.clamp(net, -42, 42)*Mth.DEG_TO_RAD*.65f*look;
            head -= Mth.clamp(body.getViewXRot(p), -32, 32)*Mth.DEG_TO_RAD*.55f*look;
            float swing = bite(body.getAttackAnim(p), player, casting, age, roar);
            if (swing > 0) {
                // The strike lands near the start of the native swing. Snap
                // both mandibles shut, then let the abdomen lag the recovery.
                float snap = pulse(swing, 0, .24f, .65f);
                float open = pulse(swing, 0, .12f, .31f);
                float returnPull = pulse(swing, .31f, .62f, 1);
                z += -3.7f*snap + .83f*returnPull;
                y -= .84f*snap;
                pitch += -.089f*snap + .045f*returnPull;
                head += .085f*open - .053f*snap + .14f*returnPull;
                jaws += .40f*open - .285f*snap + .10f*returnPull;
                curl += .17f*snap - .10f*returnPull;
                abdomen += .095f*snap - .13f*returnPull;
                lash += .13f*returnPull;
            }
            if (casting || roar) {
                float load = player ? 0 : pulse(phase, roar ? -7 : -12, -3, .25f);
                float burst = pulse(phase, player ? -.8f : -2.9f, .55f, 5.2f);
                float recoil = pulse(phase, .5f, 3.6f, 10.5f);
                float settle = pulse(phase, 3.4f, 7.1f, 11.8f);
                if (roar) {
                    float cry = pulse(phase, -7, 0, 12);
                    y += 2.35f*cry;
                    pitch += .28f*cry;
                    head += .28f*cry;
                    jaws += .44f*cry;
                    lash += .25f*cry;
                } else if (action == BioHorrorRules.ACTION_PRIMARY) {
                    z += 1.76f*load - 2.22f*burst + 1.4f*recoil;
                    pitch += .225f*load - .106f*burst + .11f*recoil - .047f*settle;
                    y += .9f*load - .78f*burst;
                    head += -.065f*load + .20f*burst - .072f*recoil;
                    abdomen += -.24f*load + .19f*burst - .12f*recoil + .046f*settle;
                    jaws += .22f*load + .44f*burst - .09f*recoil;
                    curl += -.25f*burst + .15f*recoil;
                    sacs += .12f*load - .098f*recoil;
                    lash += .22f*recoil - .11f*settle;
                } else {
                    y += -3.2f*load + 3.32f*burst - 1.55f*recoil + .53f*settle;
                    pitch += -.113f*load + .125f*burst;
                    abdomen += .23f*load - .31f*burst + .148f*recoil;
                    head += -.102f*load + .135f*burst;
                    jaws += -.081f*load + .434f*burst + .13f*recoil;
                    curl += .16f*load - .29f*burst;
                    sacs += .18f*load - .18f*recoil;
                    vent = .48f*burst;
                    lash += .31f*burst - .15f*recoil;
                }
                wave = phase + 4;
            }
        }

        var torso = model.getAnimationProcessor().getBone("torso");
        if (torso == null) return;
        torso.setPosX(-x);
        torso.setPosY(y);
        torso.setPosZ(z);
        rotate(model, "torso", pitch, twist, roll);
        rotate(model, "abdomen", abdomen, tail, -.65f*roll);
        rotate(model, "head", head, gaze, -.67f*roll);
        rotate(model, "left_forearm", curl + leftLunge, -jaws, -.14f*jaws);
        rotate(model, "right_forearm", curl + rightLunge, jaws, .14f*jaws);
        rotate(model, "left_claw", -.55f*curl - .32F*leftLunge, .51f*jaws, -.035f*breathe);
        rotate(model, "right_claw", -.55f*curl - .32F*rightLunge, -.51f*jaws, .035f*breathe);
        rotate(model, "feeler_left", .083f*Mth.sin(.22f*time) - lash, -.15f*jaws - .12f*turn, .087f*sway);
        rotate(model, "feeler_right", .075f*Mth.sin(.22f*time + 1) - lash, .15f*jaws - .12f*turn, .087f*sway);
        for (int i = 0; i < TENDRILS.length; i++) {
            float a = time*.14f + i*1.3f;
            rotate(model, TENDRILS[i], .12f*Mth.sin(a) + lash + .16f*lean, -.16f*turn,
                    .095f*Mth.cos(a) - .12f*sway + ((i & 1) == 0 ? lash : -lash));
        }
        for (int i = 0; i < SACS.length; i++) {
            int row = i == 0 ? 1 : (i - 1)/2;
            float spasm = Math.max(0, Mth.sin(pulseTime - .41f*row));
            spasm = spasm*spasm*spasm;
            scale(model, SACS[i], 1 + sacs + beat*spasm*spasm + .16f*pulse(wave, 1+row, 3+row, 6+row));
        }
        scale(model, "brood_vent", 1 + .09f*breathe + vent + .6f*sacs);
        if (struggle != null) {
            y += com.codex.blacklight.client.animation.HeavyClawFloor.shellLift(model);
            torso.setPosY(y);
        }
        offset.set(x, y, z);
        inverse.rotationZYX(roll, twist, pitch).conjugate();
        float cos = Mth.cos(yaw*Mth.DEG_TO_RAD), sin = Mth.sin(yaw*Mth.DEG_TO_RAD);
        double rx = Mth.lerp(p, body.xo, body.getX()), ry = Mth.lerp(p, body.yo, body.getY());
        double rz = Mth.lerp(p, body.zo, body.getZ());
        float grip = 0, gripX = 0, gripZ = 0;
        if (visual != null && visual.stage() == ConsumeVisual.HUNTER_CONSUME) {
            float angle = (yaw - visual.facing()) * Mth.DEG_TO_RAD;
            gripX = Mth.sin(angle);
            gripZ = Mth.cos(angle);
            grip = ease(visual.elapsed(now, p), 0, 10);
        }
        for (int i = 0; i < BroodLeg.LEGS.length; i++) {
            var leg = BroodLeg.LEGS[i];
            gait.target(i, p, rx, ry, rz, cos, sin, target);
            float pole = grip > 0 ? leg.clearGrip(gripX, gripZ, grip) : 0;
            if (struggle != null) pole += BroodStruggle.foot(struggle, i, gripX, gripZ, target);
            solver.solve(leg, target, inverse, offset, pole);
            var upper = solver.thighAngles;
            var lower = solver.shinAngles;
            rotate(model, leg.leg, upper.x, upper.y, upper.z);
            rotate(model, leg.shin, lower.x, lower.y, lower.z);
        }
    }

    private static double floor(BlacklightBioHorror body, double x, double y, double z, float scale) {
        var hit = body.level().clip(new ClipContext(new Vec3(x, y + 1.02*scale, z),
                new Vec3(x, y - 1.02*scale, z), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, body));
        return hit.getType() == HitResult.Type.BLOCK ? hit.getLocation().y : y;
    }

    private static void rotate(GeoModel<?> model, String name, float x, float y, float z) {
        var bone = model.getAnimationProcessor().getBone(name);
        if (bone == null) return;
        bone.setRotX(x);
        bone.setRotY(y);
        bone.setRotZ(z);
    }

    private static void scale(GeoModel<?> model, String name, float scale) {
        var bone = model.getAnimationProcessor().getBone(name);
        if (bone == null) return;
        bone.setScaleX(scale);
        bone.setScaleY(scale);
        bone.setScaleZ(scale);
    }
}
