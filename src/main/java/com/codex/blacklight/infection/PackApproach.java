package com.codex.blacklight.infection;

import java.util.UUID;
import net.minecraft.world.phys.Vec3;

/** Three short leases per visible quarry. The first runner keeps the direct line.
 * No references back to actors or worlds, no changes to their attack targets. */
final class PackApproach {
    private final UUID[] members=new UUID[3];
    private final long[] renewed=new long[3];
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
        members[slot]=id;renewed[slot]=tick;
        return slot==0?0:slot==1?-1:1;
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
