package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.vehicle.HullKinetics;
import com.codex.blacklight.client.vehicle.HullKinetics.Surface;
import com.codex.blacklight.combat.ExternalHull;
import com.codex.blacklight.combat.HullImpact;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.vehicle.PlateImpact;
import com.codex.blacklight.military.vehicle.VehicleDeformation.Dent;
import com.codex.blacklight.network.GunplayFeedbackPayload;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import static com.codex.blacklight.client.renderer.GunplayGeometry.*;

/** The scorch follows the deformed plate. Ejected chips retain the original
 * release frame and continue on a ballistic path even when the vehicle turns. */
final class HullStrikeVisuals {
    static final int LIFE = 14;
    private static final int HOT = 0xfff3c8, GLOW = 0xff942d, EDGE = 0x572313;
    private static final int LIGHT = LightTexture.FULL_BRIGHT;
    private HullStrikeVisuals() {}

    static void draw(PoseStack pose, VertexConsumer out, ClientLevel world, GunplayFeedbackPayload p,
                     Vec3 start, Vec3 origin, double age, float yaw, float partial) {
        if (age < 0 || age >= LIFE) return;
        var kind = HullImpact.byId(p.weapon());
        var hull = world.getEntity(p.actor());
        boolean timber = ExternalHull.timber(hull);
        var normal = new Vec3(p.nx(),p.ny(),p.nz()).normalize();
        var surface = HullKinetics.surface(hull,p.seed());
        if (surface == null) {
            // The hull may have been destroyed in the same tick or not yet be tracked.
            var center = start;
            if (hull != null && Float.isFinite(yaw) && origin.distanceToSqr(hull.position()) < 24*24) {
                float turn = Mth.wrapDegrees(yaw - Mth.rotLerp(partial,hull.yRotO,hull.getYRot())) * Mth.DEG_TO_RAD;
                if (hull instanceof MilitaryVehicle || hull instanceof BlackwatchHelicopter) turn = -turn;
                center = hull.getPosition(partial).add(start.subtract(origin).yRot(turn));
                normal = normal.yRot(turn);
            }
            var imprint = new PlateImpact(kind,p.seed(),p.size());
            var dent = imprint.press(new Dent("body",Vec3.ZERO,normal.scale(-1),.55,.08));
            var field = new PlateImpact.Field(dent,age);
            surface = new Surface(center,normal,field.side,field.up,field);
        }
        double radius = surface.field().dent.radius();
        double size = Math.min(1.65,p.size());
        double fade = Math.min(1,(LIFE-age)/7);
        double bloom = Math.max(0,1-age/3.7);
        double reach = radius * Math.min(1,.36+age*.47);
        if (kind == HullImpact.THROWN_BODY) {
            // A soft strike pushes dust off the plate. No hot steel or cannon flash.
            bodyContact(pose,out,surface,age,reach,fade,p.seed(),timber);
            return;
        }
        switch (kind) {
            case CLAWS, BLADE, WHIP -> {
                int cuts = kind == HullImpact.CLAWS ? 1 : 0;
                for (int i=-cuts; i<=cuts; i++) {
                    double half = reach * (i == 0 ? .92 : .75);
                    double width = (kind == HullImpact.BLADE ? .047 : .029)*size;
                    slice(pose,out,surface,i*.308*radius,half,width,fade,bloom,timber);
                }
            }
            case TENDRILS -> {
                // A raised fold separates the two anchor pits.
                for (int sign : new int[]{-1,1}) {
                    Vec3 prior = surface.point(sign*.18*radius,-.61*reach,.034);
                    for (int i=1;i<=7;i++) {
                        double y = reach*(i/7.0-.50);
                        double x = sign*.34*radius+y*.24;
                        Vec3 next = surface.point(x,y,.045);
                        rod(pose,out,prior,next,.032*size,.024*size,
                                alpha(timber?0xd69a65:0xe55a24,fade),LIGHT);
                        prior=next;
                    }
                    rod(pose,out,prior,surface.point(0,.39*reach,.05),.031,.002,
                            alpha(timber?0xffd5a0:HOT,fade*(.36+bloom*.64)),LIGHT);
                }
            }
            default -> buckle(pose,out,surface,kind,age,bloom,fade,reach,p.seed(),timber);
        }
        if (bloom > 0) {
            double r = size*bloom;
            Vec3 flare = surface.point(0,0,.09);
            Vec3 ray = surface.side().scale(.12+.42*r).add(surface.up().scale(.17*r));
            int color = alpha(timber?0xffd9a0:HOT,bloom);
            rod(pose,out,flare,flare.add(ray),.053*r,.001,color,LIGHT);
            rod(pose,out,flare,flare.subtract(ray),.053*r,.001,color,LIGHT);
            rod(pose,out,flare,surface.center().add(surface.normal().scale(.17*r)),.135*r,.009,color,LIGHT);
        }
        var release = HullKinetics.release(hull,p.seed());
        spray(pose,out,p.seed(),release==null ? start : release.center(),release==null ? normal : release.normal(),
                release==null ? surface.side() : release.side(),age,size,kind,timber,surface.field());
    }

    private static void slice(PoseStack pose,VertexConsumer out,Surface s,double offset,
                              double length,double width,double fade,double bloom,boolean timber) {
        var f = s.field();
        double u = f.cosine, v = f.sine;
        var prior = s.point(-u*length-v*offset,-v*length+u*offset,.036);
        double last = .002;
        for (int i=1;i<=10;i++) {
            double along = i*.2-1;
            var next = s.point(u*length*along-v*offset,v*length*along+u*offset,.036);
            double w = .002+width*(1-along*along);
            rod(pose,out,prior,next,last*1.42,w*1.42,alpha(EDGE,fade),LIGHT);
            Vec3 bias = s.normal().scale(.014);
            rod(pose,out,prior.add(bias),next.add(bias),last,w,
                    alpha(timber?0xe4b07f:bloom>.4?HOT:GLOW,fade*.94),LIGHT);
            prior = next;
            last = w;
        }
    }

    private static void bodyContact(PoseStack pose, VertexConsumer out, Surface s, double age,
                                    double reach, double fade, long seed, boolean timber) {
        double impulse = Math.max(0,1-age/7);
        for (int i=0;i<10;i++) {
            double a = (i + .38*noise(seed,i))*Math.PI/5;
            double x = .67*Math.cos(a), y = Math.sin(a);
            double r = reach*(.41+.43*noise(seed,20+i));
            double trail = r*(.28+.27*noise(seed,30+i));
            int stain = timber ? 0x58392d : 0x483f40;
            var p = s.point(x*r,y*r,.032);
            var q = s.point(x*trail,y*trail,.023);
            rod(pose,out,q,p,.058*r,.014*r,alpha(stain,.79*fade),LIGHT);
            if (impulse <= 0) continue;
            double w = .02+.05*impulse;
            double t = .13 + age*.085;
            var dust = s.normal().scale(t*.46).add(0,-.008*age*age,0);
            rod(pose,out,p.add(dust),s.point(x*(r+t),y*(r+t),.04).add(dust),w,.003,
                    alpha(timber?0xdfb87a:0xb7aea2,.75*impulse),LIGHT);
        }
    }

    private static void buckle(PoseStack pose,VertexConsumer out,Surface s,HullImpact kind,double age,
                               double bloom,double fade,double reach,long seed,boolean timber) {
        boolean crush = kind == HullImpact.HAMMER || kind == HullImpact.BLAST || kind == HullImpact.THROWN_BLOCK;
        boolean spike = kind == HullImpact.SPIKE;
        double r = reach*(.48+.29*(1-bloom));
        double compression = kind == HullImpact.MUSCLE ? .78 : 1;
        var previous = s.point(r,0,.031);
        for (int i=1;i<=16;i++) {
            double angle = Math.PI*2*i/16, x = Math.cos(angle), y = Math.sin(angle)*compression;
            if (kind == HullImpact.THROWN_BLOCK) {
                double edge = Math.max(Math.abs(x),Math.abs(y));
                x /= edge;
                y /= edge;
            }
            Vec3 next = s.point(x*r,y*r,.031);
            if (spike && i%4==0) {
                var edge = s.point(x*r*1.28,y*r*1.28,.13*reach);
                rod(pose,out,s.point(0,0,.041),edge,.064*reach,.008,
                        alpha(timber?0xe8bc76:0xffbf74,fade*(.52+.45*bloom)),LIGHT);
            }
            if (age < 5 && i%4 != 0) rod(pose,out,previous,next,.016*r,.009,
                    alpha(timber?0xffcd86:HOT,1-age/5),LIGHT);
            if (crush && (i%3)==0) {
                double end = reach*(.68+.15*noise(seed,i));
                var p = s.point(x*.12*end,y*.12*end,.032);
                for (int j=1;j<=4;j++) {
                    double t=j*.25, offset=(noise(seed,7*i+j)-.5)*.07;
                    var q = s.point((x*t-y*offset)*end,(y*t+x*offset)*end,.036);
                    rod(pose,out,p,q,.031*(1.25-t),.025*(1.04-t),
                            alpha(timber?0xe5aa62:0xf48129,fade*(.4+.6*bloom)),LIGHT);
                    p=q;
                }
            }
            previous=next;
        }
    }

    private static void spray(PoseStack pose,VertexConsumer out,long seed,Vec3 at,Vec3 normal,
                              Vec3 side,double age,double size,HullImpact kind,boolean timber,PlateImpact.Field stroke) {
        var up = normal.cross(side);
        boolean skim = kind == HullImpact.WHIP || kind == HullImpact.BLADE || kind == HullImpact.CLAWS;
        double along = skim ? .72*stroke.cosine : 0, lift = skim ? .72*stroke.sine : 0;
        int count = kind == HullImpact.THROWN_BLOCK ? 6 : Math.min(15,(int)(6+6*size));
        for (int i=0;i<count;i++) {
            boolean chip = timber || i%(skim?4:3)==0;
            double duration = (chip?7:4)+noise(seed,3*i)*6;
            double t = age-(i%3)*.26;
            if (t<0 || t>=duration) continue;
            double a = (i+.72*noise(seed,3*i+1))*Math.PI*2/count;
            double speed = (.14+.18*noise(seed,3*i+2))*size*(chip?.72:1);
            var v = side.scale((Math.cos(a)+along)*speed)
                    .add(up.scale((Math.sin(a)+lift)*speed+.101)).add(normal.scale(.065+speed*.52));
            double h=t+.45, drag=h/(1+h*.048);
            var tip = at.add(v.scale(drag)).add(0,-.016*h*h,0);
            double life = 1-t/duration;
            if (chip) {
                // Rotate irregular strips around two axes. Bright metal is
                // visible at the torn edge only while the fragment is hot.
                double spin = t*(.49+.33*noise(seed,6*i+4));
                var tangent = side.scale(Math.cos(a+spin)).add(up.scale(Math.sin(a+spin)));
                double scale = (.052+.057*noise(seed,4*i))*size*(timber?1.67:1);
                var axis = tangent.scale(Math.cos(spin)).add(normal.scale(Math.sin(spin))).scale(scale);
                var root = tip.subtract(axis);
                double w = scale*(timber?.18:.35);
                rod(pose,out,root,tip.add(axis),w,w*.32,alpha(timber?0xbb864f:0x514e4b,Math.min(1,life*3)),LIGHT);
                rod(pose,out,root.add(up.scale(w*.76)),tip.add(axis.scale(.73)),w*.46,.003,
                        alpha(timber?0xffd18d:life>.77?0xffaa4e:0xaba89f,Math.min(1,life*2)),LIGHT);
            } else {
                var tail=tip.subtract(v.add(0,-.032*h,0).scale(1.2*life));
                rod(pose,out,tail,tip,.001,(.005+.016*life)*size,
                        alpha(life>.72?HOT:GLOW,Math.min(1,2.7*life)),LIGHT);
            }
        }
    }

    private static double noise(long seed, int index) {
        long x = seed + 0x9e3779b97f4a7c15L * (index + 1);
        x = (x ^ x >>> 30) * 0xbf58476d1ce4e5b9L;
        return ((x ^ x >>> 27) >>> 11) * 0x1.0p-53;
    }
}
