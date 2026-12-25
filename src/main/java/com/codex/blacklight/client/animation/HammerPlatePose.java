package com.codex.blacklight.client.animation;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.BlacklightSkeleton;
import com.codex.blacklight.animation.BoneTransform;
import com.codex.blacklight.animation.MotionLibrary;
import com.codex.blacklight.client.vehicle.HullKinetics;
import com.codex.blacklight.combat.HammerGroundPose;
import com.codex.blacklight.combat.HullImpact;
import com.codex.blacklight.combat.WeaponAttackScales;
import com.codex.blacklight.combat.WeaponMove;
import com.codex.blacklight.combat.WeaponVisual;
import com.codex.blacklight.network.GunplayFeedbackPayload;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Catch a downward hammer swing on the armour. The ordinary clip continues
 * through its floor follow-through only if the striker did not hit a hull. */
public final class HammerPlatePose {
    private HammerPlatePose() {}
    private record Contact(UUID player, WeaponMove move, long started, long at, int target,
                           long token, Vec3 point) {}
    private static final Map<LivingEntity,Contact> CONTACTS = new WeakHashMap<>();

    public static void hit(ClientLevel world, GunplayFeedbackPayload p, long now) {
        var actor = world.getEntity((int)(p.seed() >>> 32));
        if (!(actor instanceof AbstractClientPlayer player)) return;
        var v = ModAttachments.getData(player,ModAttachments.WEAPON_VISUAL);
        if (!HullImpact.brace(v.spec()) || v.charging()) return;
        var old = CONTACTS.get(player);
        if (old != null && old.at == now) return;
        CONTACTS.put(player,new Contact(player.getUUID(),v.spec(),v.started(),now,p.actor(),p.seed(),
                new Vec3(p.x(),p.y(),p.z())));
    }

    static boolean active(LivingEntity entity,WeaponVisual visual) {
        var c=CONTACTS.get(entity);
        if(c==null || c.move!=visual.spec() || !c.player.equals(entity.getUUID()))return false;
        long age=entity.level().getGameTime()-c.at;
        return age>=0 && age<=c.move.duration+5 && visual.started()>=c.started && visual.started()<=c.started+5;
    }

    public static BlacklightPose adjust(LivingEntity entity, WeaponVisual visual, float partial, BlacklightPose base) {
        var contact = CONTACTS.get(entity);
        if (contact == null) return null;
        double age = entity.level().getGameTime()-contact.at+partial;
        if (contact.move != visual.spec() || !entity.getUUID().equals(contact.player)
                || visual.started() < contact.started || visual.started() > contact.started+5
                || age < 0 || age > contact.move.duration+5) {
            CONTACTS.remove(entity);
            return null;
        }
        var surface = HullKinetics.surface(entity.level().getEntity(contact.target),contact.token);
        Vec3 point = surface == null ? contact.point : surface.point(0,0,.04);
        Vector3f target = point.subtract(entity.getPosition(partial)).toVector3f();
        if (!target.isFinite() || target.lengthSquared() > 25) return null;
        target.rotateY((float)Math.toRadians(visual.yaw()-180)).div(.9375F*Math.max(.1F,entity.getScale()));
        return brace(contact.move,age,target,base);
    }

    private static float ease(double t) {
        float x=(float)Math.min(1,Math.max(0,t));
        return x*x*(3-2*x);
    }

    /** Sample the descending knuckles on the actual strike track. The hand
     * pivots at the shoulder and unloads to guard instead of passing below
     * the panel. The planted feet stay in the source pose during compression. */
    static BlacklightPose brace(WeaponMove move, double age, Vector3f target, BlacklightPose guard) {
        var base = move.uncharged();
        boolean hook = base == WeaponMove.HAMMER_HOOK || base == WeaponMove.HAMMER_COMBO_D;
        float transition=MotionLibrary.transition(move.id);
        float contact=(move.start+(hook?2:1))/20F-transition;
        // A low fuselage catches the descending wrist later than a tall grille.
        if (!hook) contact+=.031F*ease((1.18-target.y)/.81);
        float drive=ease(age/.85);
        float recoil=ease((age-1.25)/3.6);
        float time=Math.max(0,contact-.033F*(1-drive)-.024F*recoil);
        var pose = MotionLibrary.pose(move.id,time,false);
        float release=ease((age-2.65)/(hook?9:8));
        if (release < .999F) {
            boolean left=hook;
            var shape=WeaponAttackScales.sample(move.id,time,left);
            fit(pose,shape,left,target,(.76F+.24F*drive)*(1-recoil*.42F));
        }
        if (release <= 0) return pose;
        return release >= .999F ? guard : BlacklightPose.interpolatePose(pose,guard,release);
    }

    private static void fit(BlacklightPose pose, WeaponAttackScales.Shape shape, boolean left,
                            Vector3f target, float weight) {
        var rig=BlacklightSkeleton.get();
        var arm=left ? rig.armL : rig.armR;
        var world=rig.getBoundTransformFor(pose,arm);
        var pivot=world.getTranslation(new Vector3f());
        var low=new Vector3f(Float.POSITIVE_INFINITY);
        var high=new Vector3f(Float.NEGATIVE_INFINITY);
        for (var v:HammerGroundPose.fist(pose,shape,left)) {
            low.min(v);
            high.max(v);
        }
        var fist=low.add(high).mul(.5F).sub(pivot);
        var aim=new Vector3f(target).sub(pivot);
        if (!fist.isFinite() || fist.lengthSquared() < .01F || aim.lengthSquared() < .01F) return;
        var turn=new Quaternionf().rotationTo(fist.normalize(),aim.normalize());
        float angle=turn.angle();
        if (!Float.isFinite(angle) || angle < .0001F) return;
        turn=new Quaternionf().slerp(turn,weight*Math.min(1,1.13F/angle));
        var parent=rig.getBoundTransformFor(pose,arm.parent()).mul(arm.getLocalTransform());
        var corrected=new Matrix4f().translation(pivot).rotate(turn)
                .translate(-pivot.x,-pivot.y,-pivot.z).mul(world);
        pose.getJointTransformData().put(arm.getName(),BoneTransform.fromMatrix(parent.invert().mul(corrected)));
    }
}
