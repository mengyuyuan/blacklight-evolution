package com.codex.blacklight.client.renderer;

import com.codex.blacklight.firearms.HelicopterCannonTrace;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.phys.Vec3;
import static com.codex.blacklight.client.renderer.GunplayGeometry.*;

/** A travelling incandescent tip and a short exposure trail along each confirmed
 * shot. Everything stays in the normal, depth-tested gunplay batch. */
final class AutomaticTracer {
    private AutomaticTracer() {}
    private static final int LIGHT = LightTexture.FULL_BRIGHT;

    static boolean applies(int id) { return id == 2 || id == 12 || id == 15; }

    record Sample(double back, double core, double head, double heat, double glow) {}

    static Sample sample(int id, double length, double age) {
        if (!applies(id) || length < .10 || age < 0 || !Double.isFinite(age+length)) return null;
        double travel = HelicopterCannonTrace.travel(id, length);
        double linger = id == 12 ? 2.54 : id == 15 ? 2.22 : 1.86;
        if (age >= travel + linger) return null;
        double head = Math.min(length, (age + .045) * length / travel);
        if (head < .03) return null;
        // Let the rear burn away first. Earlier shots stay on their own trajectories.
        double phase = unit((age - .40) / (travel + linger - .40));
        double span = id == 12 ? 70 : id == 15 ? 76 : 50;
        double back = Math.max(head - span, head * phase * phase);
        double core = Math.max(back, head - Math.min(length * .78, 5 + .42 * length / travel));
        double heat = 1 - unit((age - travel) / .73);
        double glow = 1 - unit((age - travel) / linger);
        return new Sample(back, core, head, heat, glow);
    }

    static double width(int id, double distance) {
        // Scale each end independently. A fixed world radius either blankets
        // the first-person sight or disappears at the far end of a long lane.
        double size = id == 12 ? 1.19 : id == 15 ? 1.44 : 1;
        return size * Math.min(.32, Math.min(.008, distance * .004) + distance * .00195);
    }

    private static double unit(double f) { return Math.max(0, Math.min(1,f)); }

    static Vec3 barrelRay(Vec3 forward, Vec3 left, Vec3 up, double x, double y) {
        if (!Double.isFinite(x+y) || Math.abs(x) > .85 || Math.abs(y) > .72) return null;
        return forward.add(left.scale(-x)).add(up.scale(y)).scale(.80);
    }

    static double rear(Sample s, boolean firstPerson) {
        // Preserve the visible path out of the gun during the flash. The trail
        // pulls away as the tip cools, including in a head-on perspective.
        return firstPerson ? s.back * (1 - s.heat) * (1 - s.heat) : s.back;
    }

    static void draw(PoseStack pose, VertexConsumer out, Vec3 start, Vec3 end,
                     int id, double age, Vec3 camera, boolean local) {
        if (age > 7) return;
        double length = start.distanceTo(end);
        var s = sample(id, length, age);
        if (s == null) return;
        var axis = end.subtract(start).scale(1 / length);
        var side = axis.cross(camera.subtract(start));
        if (side.lengthSqr() < 1.e-8)
            side = axis.cross(Math.abs(axis.y) < .92 ? new Vec3(0,1,0) : new Vec3(1,0,0));
        side = side.normalize();
        var normal = side.cross(axis);
        var head = start.add(axis.scale(s.head));
        boolean hand = id == 2 && local;
        var back = start.add(axis.scale(rear(s,hand)));
        double r = width(id, camera.distanceTo(head));
        double tail = width(id, camera.distanceTo(back));
        int ember = id == 12 ? 0xff761d : id == 15 ? 0xff6321 : 0xffa728;
        int gold = id == 12 ? 0xffbb43 : id == 15 ? 0xffa04d : 0xffdc72;
        if(com.codex.blacklight.client.ShaderPackCompat.active()){
            // Three coplanar translucent ribbons fight for depth in shader packs.
            // Join two halves at the incandescent centre instead of overlapping them.
            int edge=id==15?0xbc320a:id==12?0xce440c:0xdc580c;
            int hot=id==15?0xff842b:id==12?0xffa32a:0xffb83a;
            int tip=s.heat>.4?0xffeb98:hot;
            int tailEdge=alpha(edge,(hand?.19:.12)*s.glow),noseEdge=alpha(edge,.69*s.glow);
            int tailCore=alpha(hot,(hand?.65:.54)*s.glow),noseCore=alpha(tip,s.glow);
            Vec3 lo=side.scale(tail*.85),hi=side.scale(r*1.96);
            vertex(pose,out,back.subtract(lo),normal,tailEdge,LIGHT);
            vertex(pose,out,back,normal,tailCore,LIGHT);
            vertex(pose,out,head,normal,noseCore,LIGHT);
            vertex(pose,out,head.subtract(hi),normal,noseEdge,LIGHT);
            vertex(pose,out,back,normal,tailCore,LIGHT);
            vertex(pose,out,back.add(lo),normal,tailEdge,LIGHT);
            vertex(pose,out,head.add(hi),normal,noseEdge,LIGHT);
            vertex(pose,out,head,normal,noseCore,LIGHT);
        }else{
            strip(pose,out,back,head,side,normal,tail*.90,r*2.20,
                    alpha(ember,.08*s.glow),alpha(ember,.48*s.glow));
            strip(pose,out,back,head,side,normal,tail*.31,r*.91,
                    alpha(ember,(hand?.51:.21)*s.glow),alpha(gold,.93*s.glow));
            if(s.heat>.015){
                var core=start.add(axis.scale(s.core));
                strip(pose,out,core,head,side,normal,width(id,camera.distanceTo(core))*.19,r*.55,
                        alpha(gold,.56*s.heat),alpha(0xffffe4,s.heat));
            }
        }
        if(s.heat<=.015)return;
        // End-on views project a ray to a single point. Close the bright tip
        // with a small square normal to the shot, never beyond the impact plane.
        var towards = camera.subtract(head);
        if (towards.lengthSqr() < .16 || Math.abs(axis.dot(towards.normalize())) < .82) return;
        double radius = Math.min(r*.88, s.head*.24);
        var up = normal.scale(radius);
        int color = alpha(0xfff9ca,s.heat);
        strip(pose,out,head.subtract(up),head.add(up),side,
                towards.dot(axis) < 0 ? axis.scale(-1) : axis,radius,radius,color,color);
    }

    private static void strip(PoseStack p, VertexConsumer out, Vec3 a, Vec3 b, Vec3 side,
                              Vec3 normal, double r0, double r1, int c0, int c1) {
        Vec3 lo = side.scale(r0), hi = side.scale(r1);
        vertex(p,out,a.subtract(lo),normal,c0,LIGHT);
        vertex(p,out,a.add(lo),normal,c0,LIGHT);
        vertex(p,out,b.add(hi),normal,c1,LIGHT);
        vertex(p,out,b.subtract(hi),normal,c1,LIGHT);
    }

    /** Shells are real projectiles. A fresh shell must not draw a streak
     * behind its own muzzle while it is still clearing the barrel. */
    static double shellSpan(String weapon, double speed, double ticks, double halfBody) {
        double cap = switch (weapon) {
            case "tank_ap" -> 12.0;
            case "tank_he" -> 9.5;
            case "autocannon" -> 6.2;
            default -> 0;
        };
        return Math.min(cap, Math.max(0, speed * Math.max(0, ticks) - halfBody));
    }
}
