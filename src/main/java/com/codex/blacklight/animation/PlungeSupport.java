package com.codex.blacklight.animation;

import com.codex.blacklight.combat.HammerGroundPose;
import com.codex.blacklight.combat.WeaponAttackScales;

/** Model-space correction for attacks that carry vertical travel in the pose.
 * The entity, camera, hit box and flight distance stay in world coordinates. */
final class PlungeSupport {
    private PlungeSupport() {}

    private static float smooth(float f) {
        return f<=0 ? 0 : f>=1 ? 1 : f*f*(3-2*f);
    }

    static void align(BlacklightPose pose,String key,float time) {
        var root=pose.orElseEmpty("Root").translation();
        if (!key.equals("hammer_drop")) {
            // The cutting edge at contact is 1.20 model units above the
            // support plane. The charge and release share that datum.
            root.y-=1.20F;
            return;
        }
        if(time<.93F)return;
        // Preserve the crouch while the leading knuckle takes the load.
        // The wrist recedes as the hips sink, so the correction changes
        // over the compression interval. Leave the idle pose untouched.
        float compression=smooth((-root.y-.09F)/.59F);
        float returnToStance=smooth((time-2.92F)/.43F);
        root.y+=(.266F+.192F*compression)*smooth((time-.93F)/.18F)*(1-returnToStance);
        if(time<2.92F || time>=3.72F)return;
        // Independently refit the two fists during extraction. Lifting
        // the entire root here would leave the feet off the ground.
        HammerGroundPose.stabilize(pose,WeaponAttackScales.sample(key,time,false),
                WeaponAttackScales.sample(key,time,true),-.025F,-.025F,.65F);
    }
}
