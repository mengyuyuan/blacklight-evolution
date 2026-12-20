package com.codex.blacklight.client.animation;

import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.entity.BioHorrorKind;
import com.codex.blacklight.entity.BlacklightBioHorror;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import software.bernie.geckolib.model.GeoModel;

import java.util.Locale;

/** Local-space response for articulated Gecko receivers. A neck must inherit
 * the chest, a wrist must inherit the elbow, and none may accumulate across draws. */
final class HeavyGeckoPose {
    private HeavyGeckoPose() {}

    static int apply(GeoModel<?> model, LivingEntity entity, ConsumeVisual scene, float partial) {
        var m = HeavyReceiverMotion.sample(scene, entity.level().getGameTime(), partial);
        float angle = (Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot) - scene.facing())*Mth.DEG_TO_RAD;
        float front = -Mth.cos(angle), side = Mth.sin(angle);
        var rig = model.getAnimationProcessor();
        boolean split = rig.getBone("torso") != null && rig.getBone("chest") != null;
        boolean jointed = rig.getBone("neck") != null;
        boolean reaver = entity instanceof BlacklightBioHorror horror && horror.kind() == BioHorrorKind.REAVER;
        int bound = 0;
        for (var bone : rig.getRegisteredBones()) {
            String key = bone.getName().toLowerCase(Locale.ROOT);
            int joint = ReceiverModelPose.joint(bone.getName());
            float pitch = 0, yaw = 0, roll = 0;
            int sign = joint == 3 || joint == 5 || joint == 8 || joint == 10 ? 1 : -1;
            float swing = Math.max(0, sign*m.step());
            if (key.equals("root") || key.contains("dorsal") || key.endsWith("_end") || key.contains("horn")) {
                continue;
            } else if (key.startsWith("tail")) {
                yaw = -.26F*m.trail() + .12F*m.bank();
                pitch = .11F*m.rise() + .09F*m.gasp();
            } else if (key.startsWith("back_arm")) {
                float s = key.contains("_l") ? 1 : -1;
                roll = s*(.24F*m.spread() + .32F*m.gasp());
                pitch = .38F*m.trail()*s - .31F*m.look();
            } else if (key.contains("jaw") || key.contains("mandible") || key.contains("mouth")) {
                pitch = (key.endsWith("top") ? .25F : -.46F)*m.gasp();
                yaw = key.endsWith("left") ? -.28F*m.gasp() : key.endsWith("right") ? .28F*m.gasp() : 0;
            } else if (key.equals("neck") || key.equals("head") || key.startsWith("skull")) {
                float weight = key.equals("neck") ? .38F : jointed ? .62F : 1;
                yaw = weight*(.37F*m.trail() - .21F*m.turn() - .13F*side);
                pitch = weight*(-.58F*m.look() + .19F*front*m.fold());
                roll = weight*(.16F*m.bank() + .18F*m.trail());
            } else if (key.equals("pelvis") || key.equals("hips")) {
                yaw = .08F*m.turn();
                roll = -.064F*m.bank();
            } else if (key.equals("torso") || key.equals("body") || key.equals("chest") || key.equals("upper_body")) {
                float weight = split ? (key.equals("chest") ? .42F : .58F) : 1;
                pitch = weight*(-.52F*front*m.fold() - .43F*side*m.bank() - .16F*m.collapse());
                roll = weight*(-.42F*side*m.fold() + .38F*front*m.bank());
                yaw = weight*(.36F*m.turn() + .07F*m.trail());
            } else if (key.contains("claw") || key.contains("hand") || key.contains("wrist")) {
                pitch = .37F*m.reach() - .31F*m.gasp();
                roll = sign*(.17F*m.spread() + .14F*m.step());
            } else if (joint == 7 || joint == 8 || key.contains("elbow")) {
                pitch = .32F*m.reach() + .22F*swing;
                yaw = sign*.27F*m.spread();
            } else if (joint == 2 || joint == 3) {
                pitch = .27F + front*(.71F*m.reach() + .28F*sign*m.step()) - .26F*m.rise();
                roll = sign*(.23F + .67F*m.spread() + .27F*m.reach()) + .32F*side*m.reach();
                yaw = sign*(.22F*m.reach() - .19F*m.spread()) - .18F*m.trail();
            } else if (key.contains("foot") || key.contains("ankle")) {
                if (reaver) {
                    // The long toes project ahead of the shin. Counter the
                    // hip and shin angles so they roll onto the sole on landing.
                    pitch = .19F*swing + .08F*sign*m.drive() - .04F*m.rise();
                    roll = .064F*m.bank() - sign*(.09F*m.spread() + .17F*swing);
                } else {
                    pitch = -.15F*swing;
                }
            } else if (joint == 4 || joint == 5) {
                pitch = .47F*swing - .08F*sign*m.drive() - .12F*m.rise();
                roll = sign*(.09F*m.spread() + .17F*swing);
            } else if (joint == 9 || joint == 10) {
                pitch = -.66F*swing + .16F*m.rise();
            } else {
                continue;
            }
            var bind = bone.getInitialSnapshot();
            if (bind == null) continue;
            bone.updateRotation(bind.getRotX() + pitch, bind.getRotY() + yaw, bind.getRotZ() + roll);
            bound++;
        }
        HeavyClawFloor.fit(model, entity);
        return bound;
    }
}
