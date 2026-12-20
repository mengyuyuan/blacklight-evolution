package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.client.renderer.MountedConsumeWound.Load;
import com.codex.blacklight.combat.HeavyConsumeMove;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import static com.codex.blacklight.client.animation.HeavyAction.ease;

/** Counterforce at the shoulders of a planted actor. Both weapon sockets
 * and the visible player sample this same pose, including in first person. */
final class HeavyBrace {
    private HeavyBrace() {}

    static void balance(BlacklightPose pose, HeavyConsumeMove move, float tick, float span, Load hit) {
        float age = hit == null ? -1 : tick - hit.tick();
        if (age > 0 && age < 7) {
            float amplitude = Mth.clamp(span / 2.95F,.76F,1.28F)*hit.strength()*(hit.closing()?1:.69F);
            float pulse = (float)(Math.sin(age*1.49F)*Math.exp(-age*.52F))*amplitude*(1-ease(age,4.5F,7));
            float pitch = switch (move) {
                case CRUSH -> hit.closing() ? .26F : -.12F;
                case KNEE, PRESS, VAULT -> .17F;
                case BIND, LASH, FLURRY -> hit.closing() ? -.24F : .13F;
                case ORIGINAL, RAKE -> .095F;
            };
            float twist = switch (move) {
                case ORIGINAL, RAKE, LASH -> .19F;
                case PRESS, VAULT, FLURRY -> .14F;
                default -> .046F;
            };
            float reaction = pitch*pulse;
            float turn = twist*pulse*(hit.right()?1:-1);
            pose.orElseEmpty("Torso").rotation().rotateX(.39F*reaction).rotateY(.41F*turn);
            pose.orElseEmpty("Chest").rotation().rotateX(.61F*reaction).rotateY(.59F*turn).rotateZ(.36F*turn);
            pose.orElseEmpty("Head").rotation().rotateX(-.6F*reaction).rotateY(-.48F*turn);
            // Let the elbow yield, not the feet or the gameplay root.
            pose.orElseEmpty(hit.right()?"Arm_R":"Arm_L").rotation().rotateX(-.47F*reaction).rotateZ(-.41F*turn);
            if (move==HeavyConsumeMove.CRUSH || move==HeavyConsumeMove.BIND)
                pose.orElseEmpty(hit.right()?"Arm_L":"Arm_R").rotation().rotateX(-.47F*reaction);
        }
        if (move == HeavyConsumeMove.CRUSH && tick > 30.2F && tick < 39.5F) {
            braceMaul(pose, tick, span, hit);
        }
    }

    private static void braceMaul(BlacklightPose pose, float tick, float span, Load hit) {
        var rig = BlacklightSkeleton.get();
        float held = ease(tick,30.2F,32.4F)*(1-ease(tick,36,39.5F));
        float size = Mth.clamp((span-1.85F)*.55F,0,1);
        // A deep slam on a standing target stops against the loaded body.
        // Rotate the spine about the hips in stance space, retaining the
        // recorded root and both knee angles even on a sloping source pose.
        var skull = rig.getBoundTransformFor(pose,rig.head);
        float target = .77F+.15F*size;
        float lift = held*Mth.clamp((target-skull.m31())*1.64F,0,.83F);
        if (lift>0) {
            var bone = rig.searchJointByName("Torso");
            var axis = rig.getBoundTransformFor(pose,bone).getUnnormalizedRotation(new Quaternionf())
                    .normalize().conjugate().transform(new Vector3f(1,0,0));
            pose.orElseEmpty("Torso").rotation().rotateAxis(lift,axis);
            pose.orElseEmpty("Head").rotation().rotateX(-lift*.31F);
        }
        if (hit == null || !hit.closing()) return;
        float age = tick-hit.tick();
        float handle = ease(age,0,1.36F)*(1-ease(tick,36.5F,39.5F));
        if (handle <= 0) return;
        // The face of each hammer follows the supported surface. Anchor depth
        // and height come from the struck triangle in actor space. Reach only
        // for the loaded interval and then return to the authored rotation.
        float drive = ease(age,0,1.34F);
        float rebound = .069F*(float)Math.sin((age-1.3F)*1.66F)*(1-ease(age,1.4F,4.6F));
        float height = Mth.clamp(hit.height()-(.39F+.14F*size)*drive+rebound,.53F,1.18F);
        float depth = Mth.clamp(hit.depth(),.55F,1.18F) + .06F*drive;
        for (int sign=-1;sign<=1;sign+=2) {
            String side = sign>0 ? "R" : "L";
            var arm = pose.orElseEmpty("Arm_"+side).rotation();
            var hand = pose.orElseEmpty("Hand_"+side).rotation();
            var freeArm = new Quaternionf(arm);
            var freeHand = new Quaternionf(hand);
            var at = new Vector3f(sign*(.19F+.10F*drive),height,-depth);
            BracedArms.lockPalm(rig,pose,HeavyConsumeMove.CRUSH.weapon(),side,sign,at,1);
            arm.slerp(freeArm,1-handle);
            hand.slerp(freeHand,1-handle);
        }
    }
}
