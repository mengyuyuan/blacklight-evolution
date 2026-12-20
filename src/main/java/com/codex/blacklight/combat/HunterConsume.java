package com.codex.blacklight.combat;

import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.LivingEntity;
import com.codex.blacklight.entity.BlacklightHunter;

/** Audited ordinary Hunter branch. Weapon-specific human branches exclude brawler.
 * See docs/RC24-hunter-consume.md for source paths and adaptation boundaries. */
public final class HunterConsume {
    public static final float COMPLETE_SECONDS=2.5F, RECEIVER_END_SECONDS=94F/30;
    public static final float EFFECT_BEGIN_SECONDS=20F/30, EFFECT_REVERSE_SECONDS=1.5F;
    public static final int COMPLETE_TICKS=50, ACTOR_TICKS=71;
    // Minecraft corpse retention policy, not a recovered source event.
    public static final int REMAINS_TICKS=100;
    // R_Wrist_Grapple relative to the performer's Motion_Root, evaluated
    // through Wrist_R in the supplied 30 Hz clip. The child Motion_Root faces
    // the actor. Frames 0..67 keep a constant transform (within 3 mm).
    // Store the short separation relative to that rest attachment in blocks.
    private static final float[] WITHDRAW = {0, .014F, .056F, .119F, .200F, .293F, .394F, .498F, .600F};
    private static final float[] SLIP = {0, .001F, .003F, .006F, .009F, .015F, .021F, .030F, .039F};
    private static final float MODEL_SCALE = .875F * .9375F;

    private static float exit(float[] values, float seconds) {
        float t = net.minecraft.util.Mth.clamp(seconds * 30 - 67, 0, values.length - 1);
        int i = (int)t;
        return net.minecraft.util.Mth.lerp(t - i, values[i], values[Math.min(i + 1, values.length - 1)]) * MODEL_SCALE;
    }

    /** The receiver collider stays put. Transfer the relative separation to
     * the actor so terrain collisions and prediction use one identical path. */
    static Vec3 withdraw(Vec3 stance, float yaw, float seconds) {
        if (seconds <= 67F / 30) return stance;
        Vec3 front = Vec3.directionFromRotation(0, yaw);
        double slip = exit(SLIP, seconds);
        return stance.subtract(front.scale(exit(WITHDRAW, seconds))).add(-front.z * slip, 0, front.x * slip);
    }

    /** Per-rig translation in model space. Both roles still sample their
     * authored rotations at exactly the same time. */
    public record Fit(float right, float up, float forward) {}
    public record Sockets(Vec3 wrist, Vec3 chest) {}

    private static float ease(float frame, float low, float high) {
        float t = net.minecraft.util.Mth.clamp((frame - low) / (high - low), 0F, 1F);
        return t * t * (3 - 2 * t);
    }

    public static Fit fit(boolean hunter, float seconds, float surface) {
        float frame = seconds * 30;
        if (hunter) {
            // Opposite sides of the jaw, narrower than the exported rig.
            float right = ease(frame, 9, 20) * (1 - ease(frame, 22, 33));
            float left = ease(frame, 31, 45) * (1 - ease(frame, 47, 59));
            return new Fit(.20F * right - .32F * left, .10F * right + .14F * left,
                    .04F * right + .25F * left);
        }
        float grip = ease(frame, 8, 20) * (1 - ease(frame, 57, 74));
        return new Fit(0, net.minecraft.util.Mth.clamp(surface - 1.98F, -.52F, .28F) * grip, .07F * grip);
    }

    public static Fit fit(LivingEntity actor, LivingEntity victim, float seconds, float partial) {
        boolean hunter = victim instanceof BlacklightHunter;
        float scale = Math.max(.1F, actor.getScale() * .9375F);
        float step = (float)(victim.getPosition(partial).y - actor.getPosition(partial).y);
        float surface = HeavyConsume.brood(victim) ? 1.52F * victim.getBbHeight() / 2.2F
                : victim.getBbHeight() * .82F;
        return fit(hunter, seconds, (surface + step) / scale);
    }

    /** Use the paired clip's baked Tool_R and Chest tracks when the server
     * has no skeleton or the first-person camera culls the actor. */
    public static Sockets sockets(LivingEntity actor, LivingEntity victim, float yaw, float seconds, float partial) {
        var row = ConsumePlacementTrack.contactFrame("large", actorProgress(seconds)).orElse(null);
        if (row == null) return null;
        var front = Vec3.directionFromRotation(0, yaw);
        var right = new Vec3(-front.z, 0, front.x);
        var fit = fit(actor, victim, seconds, partial);
        float scale = .9375F * actor.getScale();
        Vec3 feet = actor.getPosition(partial);
        Vec3 root = feet.add(right.scale(fit.right * scale)).add(front.scale(fit.forward * scale)).add(0, fit.up * scale, 0);
        Vec3 wrist = root.add(right.scale(row[0] * scale)).add(front.scale(row[2] * scale)).add(0, row[1] * scale, 0);
        Vec3 chest = root.add(right.scale(row[7] * scale)).add(front.scale(row[9] * scale)).add(0, row[8] * scale, 0);
        return new Sockets(wrist, chest);
    }

    private record Profile(float actorSeconds,float[][] scale) {}
    private static Profile profile;
    private HunterConsume() {}
    private static synchronized Profile profile() {
        if(profile!=null)return profile;
        var data=MotionResources.read("hunter-consume.data",64*1024);
        if(data.isEmpty())return profile=new Profile(11F/3,new float[0][]);
        var root=data.orElseThrow();
        if(root.get("schema").getAsInt()!=1)throw new IllegalArgumentException("Hunter consume schema");
        float seconds=root.get("actorClipSeconds").getAsFloat();
        if(!Float.isFinite(seconds)||seconds<COMPLETE_SECONDS||seconds>10)throw new IllegalArgumentException("Hunter actor duration");
        var rows=root.getAsJsonArray("jawScale");
        if(rows.isEmpty()||rows.size()>1000)throw new IllegalArgumentException("Hunter scale count");
        float[][] scale=new float[rows.size()][4];float previous=-1;
        for(int i=0;i<scale.length;i++) {
            var row=rows.get(i).getAsJsonArray();
            if(row.size()!=4)throw new IllegalArgumentException("Hunter scale width");
            for(int j=0;j<4;j++) {
                float v=row.get(j).getAsFloat();
                if(!Float.isFinite(v)||v<0||v>10||(j>0&&v==0))throw new IllegalArgumentException("Hunter scale value");
                scale[i][j]=v;
            }
            if(scale[i][0]<=previous)throw new IllegalArgumentException("Hunter scale time order");
            previous=scale[i][0];
        }
        return profile=new Profile(seconds,scale);
    }
    public static float seconds(ConsumeVisual visual,long now,float partial) {
        return Math.max(0,(now-visual.started()+partial)/20F);
    }
    /** Linear elapsed fraction between the reverse cue and detachment.
     * Each surface point owns its easing, so do not ease this clock as well. */
    public static float returnFraction(float seconds) {
        return net.minecraft.util.Mth.clamp((seconds - EFFECT_REVERSE_SECONDS)
                / (COMPLETE_SECONDS - EFFECT_REVERSE_SECONDS), 0F, 1F);
    }
    public static float actorProgress(float seconds) { return com.codex.blacklight.util.MathCompat.clamp(seconds/profile().actorSeconds(),0,1); }
    public static float[] jawScale(float seconds) {
        var keys=profile().scale();
        if(keys.length==0)return new float[]{1,1,1};
        int index=0;while(index+1<keys.length&&keys[index+1][0]<=seconds)index++;
        var a=keys[index];var b=keys[Math.min(index+1,keys.length-1)];
        float t=b[0]>a[0]?com.codex.blacklight.util.MathCompat.clamp((seconds-a[0])/(b[0]-a[0]),0,1):0;
        return new float[]{a[1]+(b[1]-a[1])*t,a[2]+(b[2]-a[2])*t,a[3]+(b[3]-a[3])*t};
    }
}
