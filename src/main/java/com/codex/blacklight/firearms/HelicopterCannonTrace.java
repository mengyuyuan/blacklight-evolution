package com.codex.blacklight.firearms;

import net.minecraft.world.phys.Vec3;

/** Shared tracer timing. Server hitscan and player input stay instantaneous. */
public final class HelicopterCannonTrace {
    public static double travel(int id,double length){
        double speed=id==1?50:id==2||id==12?62:id==15?70:58;
        // A short automatic burst should be readable at 20-30 fps, including up close.
        double minimum=id==12?1.45:id==2||id==15?1.35:.8;
        return Math.max(minimum,Math.max(0,length)/speed);
    }
    public static double head(int id,double age,double length){
        return Math.min(length,Math.max(0,age)*length/travel(id,length));
    }
    public static double tail(int id,double age,double length){
        double span=id==1?7:id==0?10:id==15?18:13;
        double speed=length/travel(id,length);
        return Math.max(0,Math.min(length,age*speed-Math.max(span,speed*.46)));
    }
    public static boolean visibleFrom(Vec3 observer,Vec3 from,Vec3 to,double radius){
        double limit=radius*radius;
        if(observer.distanceToSqr(from)<=limit||observer.distanceToSqr(to)<=limit)return true;
        // A long tracer can cross the viewer while both endpoints are far away.
        Vec3 span=to.subtract(from);
        if(span.lengthSqr()<1e-9)return false;
        double t=observer.subtract(from).dot(span)/span.lengthSqr();
        return t>0&&t<1&&observer.distanceToSqr(from.add(span.scale(t)))<=Math.min(32*32,limit);
    }
    private HelicopterCannonTrace(){}
}
