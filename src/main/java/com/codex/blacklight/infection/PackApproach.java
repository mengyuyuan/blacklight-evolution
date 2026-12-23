package com.codex.blacklight.infection;

import java.util.UUID;
import net.minecraft.world.phys.Vec3;

/** Three short leases per visible quarry. The first runner keeps the direct line.
 * No references back to actors or worlds, no changes to their attack targets. */
final class PackApproach {
    private final UUID[] members=new UUID[3];
    private final long[] renewed=new long[3];
    // One coordinate frame for both flanks, even when hunters start on opposite sides.
    private Vec3 approach, anchor;
    private double vx, vz;
    private long sampled;
    private boolean live(int i,long tick){
        return members[i]!=null&&tick>=renewed[i]&&tick-renewed[i]<12;
    }
    int join(UUID id,long tick,int preferred){
        for(int i=0;i<3;i++)if(live(i,tick)&&id.equals(members[i])){
            renewed[i]=tick;return i==0?0:i==1?-1:1;
        }
        int lane=preferred<0?1:2;
        int slot=!live(0,tick)?0:!live(lane,tick)?lane:!live(3-lane,tick)?3-lane:-1;
        if(slot<0)return 0;
        if (slot == 0 && !live(1,tick) && !live(2,tick)) {
            approach = anchor = null;
            vx = vz = 0;
        }
        members[slot]=id;renewed[slot]=tick;
        return slot==0?0:slot==1?-1:1;
    }
    int reserve(UUID id, long now, int preferred, Vec3 actor, Vec3 target) {
        double dx = target.x - actor.x, dz = target.z - actor.z;
        double length = Math.sqrt(dx*dx + dz*dz);
        if (!Double.isFinite(length) || length < .1) return 0;
        if (approach != null) {
            double along = (actor.z - target.z)*approach.x - (actor.x - target.x)*approach.z;
            if (Math.abs(along) > .8) preferred = along > 0 ? 1 : -1;
        }
        int side = join(id, now, preferred);
        if (side == 0 && !id.equals(members[0])) return 0;
        if (anchor == null || now < sampled || now - sampled > 12) {
            vx = vz = 0;
            anchor = target;
            sampled = now;
        } else if (now - sampled >= 3) {
            double x = (target.x-anchor.x)/(now-sampled), z = (target.z-anchor.z)/(now-sampled);
            boolean track = x*x+z*z < 1.44;
            vx = track ? .30*vx + .70*x : 0;
            vz = track ? .30*vz + .70*z : 0;
            anchor = target;
            sampled = now;
        }
        if (side == 0 && (approach == null || !live(1,now) && !live(2,now)))
            approach = new Vec3(dx/length, 0, dz/length);
        return side;
    }

    Vec3 intercept(Vec3 actor, Vec3 target, int side) {
        if (approach == null) return point(actor,target,side,false);
        if (side == 0 || Math.abs(actor.y-target.y)>2) return null;
        double dx = target.x-actor.x, dz = target.z-actor.z, gap = Math.sqrt(dx*dx+dz*dz);
        if (!Double.isFinite(gap) || gap < 5 || gap > 18) return null;
        double speed = Math.sqrt(vx*vx+vz*vz);
        double lead = speed < .035 ? 0 : Math.min(2.8/speed, Math.min(8,gap*.86));
        double width = Math.min(3.35,gap*.49) * side;
        double back = speed < .07 ? 1.75 : .45;
        double x = dx + vx*lead - approach.z*width - approach.x*back;
        double z = dz + vz*lead + approach.x*width - approach.z*back;
        double stride = Math.sqrt(x*x+z*z);
        // Never spend the search budget walking away from a runner or crossing a teammate.
        if (!Double.isFinite(stride) || stride < 1 || dx*x+dz*z < gap*stride*.45) return null;
        double scale = Math.min(1,9/stride);
        return actor.add(x*scale,0,z*scale);
    }

    void leave(UUID id){
        for(int i=0;i<3;i++)if(id.equals(members[i]))members[i]=null;
    }

    static boolean hurt(float hp,float maximum,int age,boolean fresh,long now,long retry){
        return fresh&&age>=0&&age<=30&&hp>0&&Float.isFinite(maximum)&&hp<=maximum*.32F&&now>=retry;
    }

    /** Stop short of the target and to its side. The ordinary goal owns the final approach. */
    static Vec3 point(Vec3 actor,Vec3 target,int side,boolean retreat){
        Vec3 line=target.subtract(actor).multiply(1,0,1);
        double gap=line.length();
        if(!Double.isFinite(gap)||gap<.1||Math.abs(actor.y-target.y)>2||gap>18)return null;
        if(!retreat&&(gap<5||side==0))return null;
        var aim=line.scale(1/gap);
        var lateral=new Vec3(-aim.z,0,aim.x);
        return retreat?actor.subtract(aim.scale(4.2)).add(lateral.scale(side*1.15))
                :actor.add(aim.scale(Math.min(8,gap-2.2))).add(lateral.scale(side*Math.min(3.6,gap*.5)));
    }
}
