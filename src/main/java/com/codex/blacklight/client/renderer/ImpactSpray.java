package com.codex.blacklight.client.renderer;

import com.codex.blacklight.infection.InfectedAttackStyle;
import com.codex.blacklight.combat.FleshStrike;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.phys.Vec3;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Vector3f;

/** Authored translucent geometry inspired by P1's directional blood and spark sprites.
 * Source emission windows are seconds; speed, droplet life and dimensions below are
 * Minecraft presentation choices, not a claim to decode P1's particle time units.
 * No source atlas, emissive pass, render-frame state or simulation-side particles. */
public final class ImpactSpray {
    private static final double BLOOD_EMISSION = .16666699945926666;
    private static final double HUNTER_EMISSION = .1333329975605011;
    private static final double FAN_EMISSION = .33333298563957214;
    private ImpactSpray() {}

    public static void flesh(PoseStack pose, VertexConsumer out, Vec3 origin, Vec3 normal,
                             Vec3 camera, InfectedAttackStyle style, double ageTicks,
                             float size, long seed, boolean hunter, int light) {
        flesh(pose,out,new SprayEmitterPath(origin,normal,false),camera,style,FleshStrike.GENERIC,
                false,false,ageTicks,size,seed,hunter,light);
    }

    // Dimensions are tuned in blocks. The lash is a narrow streak along its sweep,
    // the hammer spreads sideways and an ordinary punch stays close to contact.
    private record Shape(int drops,int strands,double spread,double speed,double width,double stretch,double window) {}
    private static final Shape FIST=new Shape(10,2,.88,1.12,1.22,1.12,.36);
    private static final Shape FIST_FINISH=new Shape(14,3,1.25,1.43,1.38,1.50,.52);
    private static final Shape RUPTURE=new Shape(19,4,1.45,1.55,1.48,1.20,.63);
    private static final Shape LIGHT_LASH=new Shape(7,1,.21,1.38,.61,2.4,.62);
    private static final Shape LASH=new Shape(15,3,.26,1.45,.86,2.05,.72);
    private static final Shape HAMMER=new Shape(20,4,2.65,.90,1.58,.94,.75);
    private static final Shape MUSCLE=new Shape(16,3,.72,1.68,1.28,1.36,.85);
    private static final Shape CUT=new Shape(17,3,.39,1.32,1.08,1.62,.85);
    private static final Shape RAKE=new Shape(11,3,.35,1.13,.87,1.81,.62);
    private static final Shape SPIKE=new Shape(14,3,.98,1.60,1.44,1.46,.76);
    private static final Shape PUNCTURE=new Shape(10,0,.24,1,.9,1.25,1);
    private static final Shape CRUSH=new Shape(21,5,.52,1,1,1,1);
    private static Shape shape(FleshStrike strike,InfectedAttackStyle style) {
        if(style==InfectedAttackStyle.PIERCE)return strike==FleshStrike.CLAW?SPIKE:PUNCTURE;
        return switch(strike){
            case EDGE -> CUT;
            case CLAW -> RAKE;
            case QUILL -> PUNCTURE;
            case FIST -> FIST;
            case LASH -> LASH;
            case HAMMER -> HAMMER;
            case MUSCLE -> MUSCLE;
            default -> style==InfectedAttackStyle.CRUSH||style==InfectedAttackStyle.BURST?CRUSH:CUT;
        };
    }

    static void flesh(PoseStack pose,VertexConsumer out,SprayEmitterPath path,Vec3 camera,
                      InfectedAttackStyle style,FleshStrike strike,boolean charged,boolean lightLash,double ageTicks,
                      float size,long seed,boolean hunter,int light){
        float detail=com.codex.blacklight.client.PresentationSettings.effects();
        if(detail>0)flesh(pose,out,path,camera,style,strike,charged,lightLash,ageTicks,size,seed,hunter,light,detail);
    }

    static void flesh(PoseStack pose,VertexConsumer out,SprayEmitterPath path,Vec3 camera,
                      InfectedAttackStyle style,FleshStrike strike,boolean charged,boolean lightLash,double ageTicks,
                      float size,long seed,boolean hunter,int light,float detail){
        if (!Double.isFinite(ageTicks) || ageTicks < 0 || ageTicks > 14) return;
        double age = ageTicks / 20, scale = scale(size)*(charged?1.16:1);
        boolean rupture=strike==FleshStrike.MUSCLE && style==InfectedAttackStyle.BURST;
        var shape=lightLash ? LIGHT_LASH : rupture ? RUPTURE : strike==FleshStrike.FIST && (size>=.78F || charged) ? FIST_FINISH : shape(strike,style);
        int drops=strike==FleshStrike.QUILL && size<.4F ? 4 : shape.drops+(charged?4:0);
        drops=Math.min(drops,Math.max(2,Math.round(drops*detail)));
        int strands=Math.round(shape.strands*detail);
        for (int i = 0; i < drops; i++) {
            long s = seed + i * 53L;
            double delay = i == 0 ? 0 : unit(s + 1) * BLOOD_EMISSION * shape.window;
            // Put a small leading group on the contact frame. The rest follows
            // the moving wound across its emission window.
            if(strike!=FleshStrike.GENERIC&&i<3)delay=0;
            double t = age - delay, life = .27 + unit(s + 2) * .20;
            if (t < 0 || t >= life) continue;
            var frame=path.at(delay);
            var axis=frame.axis();var u=frame.tangent();var v=frame.bitangent();
            double angle = unit(s + 3) * Math.PI * 2;
            var radial = u.scale(Math.cos(angle)).add(v.scale(Math.sin(angle)));
            double spread = shape.spread;
            var velocity = axis.scale((1.5 + unit(s + 4) * 2.7) * scale * shape.speed)
                    .add(radial.scale(spread * (.3 + unit(s + 5)) * scale));
            if(strike==FleshStrike.HAMMER && style==InfectedAttackStyle.BURST)
                velocity=radial.scale((1.8+2.6*unit(s+4))*scale).add(axis.scale(.25+.48*unit(s+5)));
            var point = frame.point().add(radial.scale(.012 * scale))
                    .add(velocity.scale(t)).add(0, -.5 * 7.5 * t * t, 0);
            var travel = velocity.add(0, -7.5 * t, 0);
            double fade = fade(t, life), width = (.018 + unit(s + 6) * .017) * scale * shape.width;
            double length=width*(1.8+unit(s+7)*2.1)*shape.stretch;
            int color = i % 3 == 0 ? 0x540410 : i % 3 == 1 ? 0xbf1b27 : 0x8e0c1b;
            soft(pose, out, camera, point, travel, length,
                    width, color, 220 * fade, light, s, false);
            // Small wet highlight within selected droplets, lit by the world.
            // This is a surface glint, not a white flash over the receiving body.
            if(i%3==1)soft(pose,out,camera,point.add(u.scale(width*.28)),travel,
                    length*.42,width*.20,0xd1927b,155*fade,light,s,false);
        }
        // Short torn fluid strands establish the instant of contact before the
        // separated drops fan out. Their thin tails disappear before the spray.
        for(int i=0;i<strands;i++){
            long s=seed+401+i*29L;double t=age-i*.012,life=.16+unit(s)*.07;
            if(t<0||t>=life)continue;
            var frame=path.at(i*.012);
            var axis=frame.axis();var u=frame.tangent();var v=frame.bitangent();
            double a=unit(s+1)*Math.PI*2;
            var travel=axis.scale(2.4*shape.speed).add(u.scale(Math.cos(a)*shape.spread)).add(v.scale(Math.sin(a)*shape.spread));
            var point=frame.point().add(travel.scale((t+.012)*scale)).add(0,-3*t*t,0);
            double width=(.018+unit(s+2)*.014)*scale*shape.width, length=(.10+t*.55)*scale*shape.stretch;
            soft(pose,out,camera,point,travel,length,width,0x81121a,205*fade(t,life),light,s,false);
        }
        // The source Hunter branch adds Gush003, separate from its ordinary Gush001.
        boolean hunterCut=hunter&&style==InfectedAttackStyle.TEAR;
        if (hunterCut||hunter&&strike==FleshStrike.GENERIC) for (int i = 0; i < 5; i++) {
            long s = seed + 701 + i * 37L;
            double delay=unit(s)*HUNTER_EMISSION;
            double t = age - delay, life = .19 + unit(s + 1) * .10;
            if (t < 0 || t >= life) continue;
            var frame=path.at(delay);
            var axis=frame.axis();var u=frame.tangent();var v=frame.bitangent();
            double a = unit(s + 2) * Math.PI * 2;
            var velocity = axis.scale((1.6 + unit(s + 3)) * scale)
                    .add(u.scale(Math.cos(a) * .65 * scale)).add(v.scale(Math.sin(a) * .65 * scale));
            var point = frame.point().add(velocity.scale(t)).add(0, -3.75 * t * t, 0);
            soft(pose, out, camera, point, velocity.add(0, -7.5 * t, 0), .055 * scale,
                    .012 * scale, 0x6b1017, 170 * fade(t, life), light, s, false);
        }
        // Full-charge slashes against a Hunter add the longer fan to the player's hit.
        boolean fan=hunterCut&&charged || strike==FleshStrike.GENERIC&&(style==InfectedAttackStyle.CRUSH||style==InfectedAttackStyle.BURST);
        int clouds = rupture ? 3 : fan ? 4 : 1;
        for (int i = 0; i < clouds; i++) {
            long s = seed + 1301 + i * 61L;
            double delay = rupture ? i*.012 : fan ? unit(s) * FAN_EMISSION : .025;
            double t = age - delay, life = rupture ? .19 : fan ? .25 : .19;
            if (t < 0 || t >= life) continue;
            var frame=path.at(delay);
            var axis=frame.axis();var u=frame.tangent();var v=frame.bitangent();
            double a = unit(s + 1) * Math.PI * 2;
            var drift = axis.scale(.5 * scale).add(u.scale(Math.cos(a) * .28 * scale))
                    .add(v.scale(Math.sin(a) * .28 * scale));
            if(rupture)drift=axis.scale(.9+i*.37).add(u.scale(Math.cos(a)*.65)).add(v.scale(Math.sin(a)*.65));
            var point = frame.point().add(drift.scale(t)).add(0, -.8 * t * t, 0);
            double radius = (.09 + t * .70) * scale * (rupture ? 1.35 : fan ? 1.5 : 1);
            double envelope = Math.sin(Math.PI * t / life);
            soft(pose, out, camera, point, u, radius * 1.4, radius,
                    0x76141d, (rupture ? 110 : fan ? 45 : 30) * envelope, light, s, true);
        }
    }

    /** Small warm streaks for an explicitly metallic or blocked contact. */
    public static void sparks(PoseStack pose, VertexConsumer out, Vec3 origin, Vec3 normal,
                              Vec3 camera, double ageTicks, float size, long seed, int light) {
        if (!Double.isFinite(ageTicks) || ageTicks < 0 || ageTicks > 7) return;
        double age = ageTicks / 20, scale = Math.min(1.2, scale(size));
        // Hot metallic sparks emit light; flesh above always uses scene light.
        light=net.minecraft.client.renderer.LightTexture.FULL_BRIGHT;
        var axis = direction(normal, new Vec3(0, 1, 0));
        var u = tangent(axis);
        var v = axis.cross(u);
        for (int i = 0; i < 11; i++) {
            long s = seed + i * 43L;
            double t = age - (i == 0 ? 0 : unit(s) * .035), life = .09 + unit(s + 1) * .22;
            if (t < 0 || t >= life) continue;
            double a = unit(s + 2) * Math.PI * 2, spread = .35 + unit(s + 3) * .8;
            var velocity = axis.scale((1.6 + unit(s + 4) * 3.2) * scale)
                    .add(u.scale(Math.cos(a) * spread * scale)).add(v.scale(Math.sin(a) * spread * scale));
            var point = origin.add(velocity.scale(t)).add(0, -4 * t * t, 0);
            int color = i % 3 == 0 ? 0xe9ac52 : i % 3 == 1 ? 0xbf6021 : 0xe58c37;
            soft(pose, out, camera, point, velocity.add(0, -8 * t, 0),
                    (.034 + unit(s + 5) * .075) * scale, (.006 + unit(s + 6) * .0055) * scale,
                    color, 220 * fade(t, life), light, s, false);
        }
    }

    /** A tapered soft silhouette: inner coverage falls to zero at its outer edge.
     * Vertex alpha supplies the feathering; the shared white texture carries no art. */
    private static void soft(PoseStack pose, VertexConsumer out, Vec3 camera, Vec3 center,
                             Vec3 travel, double length, double width, int rgb, double opacity,
                             int light, long seed, boolean cloud) {
        if (opacity < 1 || width <= 0 || length <= 0) return;
        var facing = direction(camera.subtract(center), new Vec3(0, 0, 1));
        var across = travel.subtract(facing.scale(travel.dot(facing)));
        across = direction(across, tangent(facing));
        var side = facing.cross(across);
        int alpha = (int) Math.min(255, opacity);
        int innerAlpha = (int) (alpha * (cloud ? .55 : .98));
        double core = cloud ? .42 : .82;
        if (!cloud && com.codex.blacklight.client.ShaderPackCompat.active()) {
            // Pack reconstruction loses narrow, colour-only translucent rings against bright sky.
            // Two convex halves give the moving core depth and shrink as they fade. No
            // invisible rim writes depth over the next drop. Keep the soft pass for dust.
            if (alpha<12) return;
            double size=Math.sqrt(Math.min(1,opacity/170));
            var tail=center.subtract(across.scale(length*1.22*size));
            var tip=center.add(across.scale(length*.72*size));
            var shoulder=center.subtract(across.scale(length*.12*size));
            var nose=center.add(across.scale(length*.42*size));
            var thick=side.scale(width*1.14*size);
            var thin=thick.scale(.79);
            int ink=Math.min(252,136+alpha);
            vertex(pose,out,tail,facing,rgb,ink*3/4,light);
            vertex(pose,out,shoulder.subtract(thick),facing,rgb,ink,light);
            vertex(pose,out,nose.subtract(thin),facing,rgb,ink,light);
            vertex(pose,out,tip,facing,rgb,ink,light);
            vertex(pose,out,tail,facing,rgb,ink*3/4,light);
            vertex(pose,out,tip,facing,rgb,ink,light);
            vertex(pose,out,nose.add(thin),facing,rgb,ink,light);
            vertex(pose,out,shoulder.add(thick),facing,rgb,ink,light);
            return;
        }
        if (ShaderQuads.sink(out) instanceof ShaderQuads page) {
            page.sprayRing.emit(page, pose.last(), center, facing, across, side, length, width, rgb,
                    alpha, innerAlpha, core, light, seed, cloud);
            return;
        }
        var ra = rim(across, side, 0, length, width, seed, cloud);
        var ia = center.add(ra.scale(core));
        for (int i = 1; i <= SECTORS; i++) {
            var rb = rim(across, side, i, length, width, seed, cloud);
            var ib = center.add(rb.scale(core));
            vertex(pose, out, center, facing, rgb, alpha, light);
            vertex(pose, out, ia, facing, rgb, innerAlpha, light);
            vertex(pose, out, ib, facing, rgb, innerAlpha, light);
            vertex(pose, out, center, facing, rgb, alpha, light);
            vertex(pose, out, ia, facing, rgb, innerAlpha, light);
            vertex(pose, out, center.add(ra), facing, rgb, 0, light);
            vertex(pose, out, center.add(rb), facing, rgb, 0, light);
            vertex(pose, out, ib, facing, rgb, innerAlpha, light);
            ra = rb;
            ia = ib;
        }
    }

    /** Low, widening plumes leave the receiver and settle over the original collision point. */
    static void groundDust(PoseStack pose, VertexConsumer out, Vec3 camera, Vec3 at, double ticks,
                           int blockColor, float size, long seed, int light) {
        if (ticks<0 || ticks>=20) return;
        int r=(blockColor>>16)&255, g=(blockColor>>8)&255, b=blockColor&255;
        int tint=((r*3+180)/4<<16)|((g*3+161)/4<<8)|(b*3+143)/4;
        for (int i=0;i<12;i++) {
            long strand=seed+i*59L;
            double age=(ticks-(i<5?0:.5+unit(strand)*2.5))/20.0;
            double life=.43+unit(strand+1)*.40;
            if(age<0 || age>=life)continue;
            double t=age/life;
            double angle=(i+unit(strand+2)*.65)*Math.PI*2/12;
            Vec3 outwards=new Vec3(Math.cos(angle),0,Math.sin(angle));
            double travel=(.04+(1-Math.pow(1-t,3))*(.52+unit(strand+3)*.55))*size;
            double lift=(.065+Math.sin(t*Math.PI*.78)*(.09+.19*unit(strand+4)))*size;
            var point=at.add(outwards.scale(travel)).add(0,lift,0);
            double radius=(.08+Math.sqrt(t)*.26)*size;
            double opacity=126*Math.min(1,(age+.012)/.045)*(1-t)*(1-t);
            soft(pose,out,camera,point,outwards,radius*1.40,radius*.75,tint,opacity,light,strand,true);
        }
    }

    private static final int SECTORS = 8;
    private static final double[] COS = new double[SECTORS+1], SIN = new double[SECTORS+1];
    static {
        for (int i = 0; i <= SECTORS; i++) {
            double angle = i * Math.PI * 2 / SECTORS;
            COS[i] = Math.cos(angle);
            SIN[i] = Math.sin(angle);
        }
    }

    // The two quads in a sector share five points, and the next sector
    // starts at the previous edge. Keep the exact vertex order for Iris sorting.
    static final class PackedRing {
        private final Vector3f origin = new Vector3f(), normal = new Vector3f();
        private final Vector3f innerA = new Vector3f(), innerB = new Vector3f();
        private final Vector3f outerA = new Vector3f(), outerB = new Vector3f();

        void emit(PackedFaces out, PoseStack.Pose pose, Vec3 center, Vec3 facing, Vec3 across, Vec3 side,
                  double length, double width, int rgb, int alpha, int innerAlpha, double core,
                  int light, long seed, boolean cloud) {
            var matrix = pose.pose();
            matrix.transformPosition((float)center.x, (float)center.y, (float)center.z, origin);
            pose.normal().transform((float)facing.x, (float)facing.y, (float)facing.z, normal);
            int n = CrowdStream.packNormal(normal.x,normal.y,normal.z);
            int edge = (rgb & 0xff00ff00) | (rgb & 255) << 16 | (rgb >> 16 & 255);
            int middle = (innerAlpha << 24) | edge;
            int solid = (alpha << 24) | edge;
            var ia = innerA;
            var ib = innerB;
            var oa = outerA;
            var ob = outerB;
            for (int i = 0; i <= SECTORS; i++) {
                var r = rim(across,side,i,length,width,seed,cloud);
                matrix.transformPosition((float)(center.x+r.x*core), (float)(center.y+r.y*core), (float)(center.z+r.z*core), ib);
                matrix.transformPosition((float)(center.x+r.x), (float)(center.y+r.y), (float)(center.z+r.z), ob);
                if (i > 0) {
                    put(out,origin,solid,light,n);
                    put(out,ia,middle,light,n);
                    put(out,ib,middle,light,n);
                    put(out,origin,solid,light,n);
                    put(out,ia,middle,light,n);
                    put(out,oa,edge,light,n);
                    put(out,ob,edge,light,n);
                    put(out,ib,middle,light,n);
                }
                var swap = ia; ia = ib; ib = swap;
                swap = oa; oa = ob; ob = swap;
            }
        }
        private static void put(PackedFaces out, Vector3f p, int tint, int light, int n) {
            out.packed(p.x,p.y,p.z,tint,.5F,.5F,OverlayTexture.NO_OVERLAY,light,n);
        }
    }

    private static Vec3 rim(Vec3 along, Vec3 side, int sector, double length, double width,
                            long seed, boolean cloud) {
        double x = COS[sector], y = SIN[sector];
        int index = sector % SECTORS;
        double irregular = cloud ? .78 + unit(seed + index * 17L) * .36 : 1;
        // Uneven tail/head length avoids a rectangular streak or perfect circular blob.
        return along.scale(x * length * (x < 0 ? 1.25 : .7) * irregular)
                .add(side.scale(y * width * irregular));
    }

    private static void vertex(PoseStack pose, VertexConsumer out, Vec3 p, Vec3 normal,
                               int rgb, int alpha, int light) {
        ConsumedMobVisuals.vertex(pose,out,light,p,normal,(alpha<<24)|rgb,.5F,.5F);
    }

    private static Vec3 direction(Vec3 v, Vec3 fallback) {
        return Double.isFinite(v.lengthSqr()) && v.lengthSqr() > 1.0e-8 ? v.normalize() : fallback;
    }
    private static Vec3 tangent(Vec3 axis) {
        return direction(axis.cross(Math.abs(axis.y) < .9 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0)), new Vec3(1, 0, 0));
    }
    // Incoming size is weapon strength, not a world-space radius. Previously a
    // normal .5-strength hit halved already centimetre-sized droplets.
    private static double scale(float size) { return Float.isFinite(size) ? .45+Math.max(0,Math.min(2.4,size))*.8 : .45; }
    private static double fade(double age, double life) {
        double t = Math.max(0, Math.min(1, (age / life - .25) / .75));
        return 1 - t * t * (3 - 2 * t);
    }
    private static double unit(long seed) {
        seed = (seed ^ (seed >>> 30)) * 0xbf58476d1ce4e5b9L;
        seed = (seed ^ (seed >>> 27)) * 0x94d049bb133111ebL;
        return ((seed ^ (seed >>> 31)) >>> 11) * 0x1.0p-53;
    }
}
