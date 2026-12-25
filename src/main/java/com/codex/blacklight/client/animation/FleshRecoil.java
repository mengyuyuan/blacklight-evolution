package com.codex.blacklight.client.animation;

import com.codex.blacklight.combat.CombatTargeting;
import com.codex.blacklight.combat.FleshStrike;
import com.codex.blacklight.network.InfectedImpactPayload;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.combat.HitReaction;
import com.codex.blacklight.combat.WeaponDismemberment;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import java.util.WeakHashMap;

/** Reaction to a confirmed strike, evaluated in victim space on the render clock. */
public final class FleshRecoil {
    record Contact(FleshStrike strike, double start, float side, float facing, float strength, int region,
                   float pull, float twist, float roll, float mass, float lift, float low, Pose interrupted) {}
    public record Pose(float pitch, float twist, float roll, float head, float brace, float dip, float leg, float arm) {
        Pose(float pitch,float twist,float roll,float head,float brace,float dip){this(pitch,twist,roll,head,brace,dip,0,0);}
    }
    private static final WeakHashMap<LivingEntity, Contact> contacts = new WeakHashMap<>();

    private FleshRecoil() {}

    public static void accept(LivingEntity victim, InfectedImpactPayload receipt, double start) {
        FleshStrike strike = receipt.strike();
        if (strike == FleshStrike.GENERIC || (strike == FleshStrike.QUILL && receipt.size() < .4F) || !victim.isAlive()
                || CombatTargeting.anchoredBody(victim)) return;
        double yaw = Math.toRadians(victim.yBodyRot);
        Vec3 left = new Vec3(Math.cos(yaw), 0, Math.sin(yaw));
        Vec3 forward = new Vec3(-left.z, 0, left.x);
        Vec3 normal = new Vec3(receipt.dx(), receipt.dy(), receipt.dz());
        Vec3 offset = new Vec3(receipt.x(), receipt.y(), receipt.z()).subtract(victim.position());
        double radius = Math.max(.1, victim.getBbWidth() * .5);
        float height=(float)(offset.y/Math.max(.1,victim.getBbHeight()));
        // Let a massive target give less than a small one. Preserve the impact location
        // and the short onset, even when physical knockdown is resisted.
        float weight=(float)Math.min(1,Math.max(.52,1.12/Math.max(1,victim.getBbWidth())));
        contacts.put(victim, contact(strike, start, (float)(offset.dot(left)/radius), (float)(offset.dot(forward)/radius),
                (float)normal.dot(left), (float)normal.dot(forward), receipt.size()*weight, receipt.charged(),
                receipt.region(), contacts.get(victim), receipt.dy(), height));
    }

    private static float signed(float x) { return Math.max(-1, Math.min(1, x)); }

    /** x is positive on the receiver's left, z toward its face. A slice carries
     * tangential travel, whereas a punch supplies the outward surface normal. */
    static Contact contact(FleshStrike strike, double start, float x, float z, float dx, float dz,
                           float size, boolean charged, int region, Contact previous) {
        return contact(strike,start,x,z,dx,dz,size,charged,region,previous,0,.55F);
    }

    static Contact contact(FleshStrike strike, double start, float x, float z, float dx, float dz,
                           float size, boolean charged, int region, Contact previous, float dy, float height) {
        float strength = Math.min(1.30F, .28F + size * .77F + (charged ? .16F : 0));
        if (previous != null && previous.start == start && previous.strength >= strength) return previous;
        float side = switch (region) {
            case WeaponDismemberment.RIGHT_ARM, WeaponDismemberment.RIGHT_LEG -> -1;
            case WeaponDismemberment.LEFT_ARM, WeaponDismemberment.LEFT_LEG -> 1;
            default -> signed(x);
        };
        boolean sweep = strike == FleshStrike.CLAW || strike == FleshStrike.EDGE || strike == FleshStrike.LASH;
        float front = signed(z);
        float facing = sweep ? signed(.80F*front + .45F*dz) : signed(.82F*dz + .38F*front);
        float turn = sweep ? signed(-front*dx - side*.46F*facing) : signed(front*dx - side*dz);
        float roll = sweep ? signed(dx - side*.28F) : signed(-dx - side*.33F);
        float pull = Math.abs(dx) > .12F ? dx : side;
        float mass = Math.max(0, Math.min(1, (size-.5F)*1.35F + (charged ? .45F : 0)
                + (strike == FleshStrike.HAMMER || strike == FleshStrike.MUSCLE ? .25F : 0)));
        // A multi-edge contact still has one onset. Interruptions store just
        // the visible pose, so even sustained combos have constant memory cost.
        Pose carry = previous == null ? null : previous.start == start ? previous.interrupted
                : sampleAt(previous, (float)(start - previous.start));
        float lift=(strike==FleshStrike.FIST || strike==FleshStrike.MUSCLE)
                ? Math.max(0,signed((dy-.47F)*2.5F)) : 0;
        float low=strike==FleshStrike.HAMMER && (region&24)==0 ? Math.max(0,signed((.44F-height)*4F)) : 0;
        return new Contact(strike, start, side, facing, strength, region, pull, turn, roll, mass, lift, low, carry);
    }

    public static Pose sample(LivingEntity victim, float partial) {
        Contact contact = contacts.get(victim);
        if (contact == null || !victim.isAlive()) return null;
        long now = victim.level().getGameTime();
        float age = (float)(now - contact.start + partial);
        // Retain the prior interval for out-of-order depth/shadow passes.
        if (age >= 13) { contacts.remove(victim); return null; }
        if (contacts.size()>16 && !(victim instanceof net.minecraft.world.entity.player.Player)) {
            var camera=net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            double d2=com.codex.blacklight.client.SceneDetail.contactDistance(victim.getId(),victim.position().distanceToSqr(camera));
            if (d2>32*32 || (d2>20*20 && age>5)) return null;
        }
        var hit = ModAttachments.peekData(victim, ModAttachments.HIT_REACTION, HitReaction.EMPTY);
        if (fullBody(hit.kind()) && hit.weight(now, partial) > 0) return null;
        return sampleAt(contact, age);
    }

    static boolean fullBody(int kind) {
        return kind == HitReaction.DOWN || kind == HitReaction.GETUP || kind == HitReaction.DEATH;
    }

    static Pose sampleAt(Contact contact, float age) {
        if (age < 0) return null;
        float duration = switch (contact.strike) {
            case FIST, CLAW -> 7;
            case EDGE -> 9;
            case QUILL -> 6;
            case LASH -> 10;
            case HAMMER -> 12;
            default -> 11;
        };
        if (age >= duration) return null;
        Pose pose = response(contact, age, duration);
        if (contact.interrupted == null || age >= 1.6F) return pose;
        var old = contact.interrupted;
        float fast = smooth(age / (.60F + .32F * contact.mass));
        float slow = smooth(age / (1.15F + .45F * contact.mass));
        return new Pose(mix(old.pitch, pose.pitch, fast), mix(old.twist, pose.twist, fast),
                mix(old.roll, pose.roll, fast), mix(old.head, pose.head, fast),
                mix(old.brace, pose.brace, slow), mix(old.dip, pose.dip, slow),
                mix(old.leg, pose.leg, slow), mix(old.arm, pose.arm, slow));
    }

    private static float smooth(float t) { return t >= 1 ? 1 : t*t*(3-2*t); }
    private static float mix(float a, float b, float t) { return a + (b-a)*t; }

    private static Pose response(Contact contact, float age, float duration) {
        // The torso starts at contact. Weight transfer and the counter-motion
        // arrive later on a heavy strike, without changing any gameplay clock.
        float snap = pulse(age, .60F + .32F * contact.mass, duration * .83F) * contact.strength;
        float weight = pulse(age, 1.65F + 1.15F * contact.mass, duration) * contact.strength;
        float rebound = pulse(Math.max(0, age - duration * .40F), 1.5F, duration * .55F) * contact.strength;
        float turn = contact.twist * (snap - .24F * rebound);
        float roll = contact.roll * (snap - .17F * rebound);
        float pitch = contact.facing * (snap - .22F * rebound);
        if (contact.lift>0) {
            float up=contact.lift*contact.strength;
            float sternum=pulse(age,.60F,duration*.75F)*up;
            float head=pulse(age,1.15F,duration*.82F)*up;
            float rise=pulse(Math.max(0,age-.35F),1.6F,duration*.83F)*up;
            float facing=Math.abs(contact.facing)<.10F ? 1 : Math.signum(contact.facing);
            float power=contact.strike==FleshStrike.MUSCLE ? .72F : .39F;
            return new Pose(-power*(pitch*(1-.45F*contact.lift)+.64F*sternum*facing),
                    .32F*turn,.20F*roll,-.21F*pitch-.46F*head*facing,
                    .63F*weight+.28F*rise,-.45F*weight-1.15F*rise);
        }
        if (contact.strike==FleshStrike.HAMMER) {
            boolean knee=(contact.region&24)!=0;
            float low=knee?1:contact.low;
            float buckle=pulse(age,.51F,9.6F)*contact.strength*low;
            float side=contact.side==0?1:contact.side;
            // Low contact buckles the near knee before the chest catches up.
            return new Pose(.76F*pitch*(1-.34F*low)+.14F*weight*low, .18F*turn, .30F*roll+.10F*side*buckle,
                    .42F*pitch,.62F*weight,(2.6F+1.35F*low)*weight+.68F*buckle,
                    (.79F*buckle+.21F*low*weight)*side,(contact.region&6)!=0?weight*contact.side:0);
        }
        if(contact.strike==FleshStrike.LASH && contact.region!=0){
            float limb=pulse(age,.65F,5.4F)*contact.strength*contact.side;
            float follow=pulse(Math.max(0,age-.6F),1.55F,8)*contact.strength*contact.pull;
            return new Pose(.12F*pitch,.72F*follow,.28F*follow,.14F*pitch,.32F*weight,.52F*weight,
                    (contact.region&24)!=0?.68F*limb:0,(contact.region&6)!=0?.80F*limb:0);
        }
        return switch (contact.strike) {
            case CLAW -> new Pose(-.16F*pitch, .64F*turn, .23F*roll, -.28F*pitch, .36F*weight, .76F*weight);
            case EDGE -> new Pose(-.21F*pitch, .70F*turn, .24F*roll, -.27F*pitch, .46F*weight, 1.12F*weight);
            case QUILL -> new Pose(-.31F*pitch, .34F*turn, .18F*roll, -.36F*pitch, .27F*weight, .46F*weight,
                    (contact.region&24)!=0?1.6F*weight*contact.side:0,(contact.region&6)!=0?.65F*contact.side*weight:0);
            case FIST -> new Pose(-.34F*pitch, .32F*turn, .13F*roll, -.54F*pitch, .38F*weight, .84F*weight);
            case LASH -> new Pose(.18F*pitch, 1.03F*turn, .52F*roll, .30F*pitch, .94F*weight, 1.4F*weight);
            default -> new Pose(-.82F*pitch, .44F*turn, .30F*roll, -.48F*pitch, 1.02F*weight, -.6F*weight);
        };
    }

    private static float pulse(float age, float peak, float end) {
        if (age >= end) return 0;
        float x = age < peak ? age / peak : (end - age) / (end - peak);
        return x*x*(3-2*x);
    }
}
