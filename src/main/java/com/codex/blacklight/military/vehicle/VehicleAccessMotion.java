package com.codex.blacklight.military.vehicle;

import net.minecraft.nbt.CompoundTag;

/**
 * Opening pulses inferred from existing seat snapshots. A previously loaded
 * vehicle, a seat swap and a duplicate packet must all leave the doors alone.
 * Each attachment has a separate clock so a squad can board together.
 */
public final class VehicleAccessMotion {
    public enum Port { LEFT, RIGHT, REAR, HATCH }
    private static final int NEVER = -100;
    private final int[] start = {NEVER,NEVER,NEVER,NEVER};
    private int occupied = -1;

    public void snapshot(CompoundTag seats,int tick) {
        int next=0;
        for(String key:seats.getAllKeys()) {
            if(!seats.hasUUID(key))continue;
            next|=switch(key){
                case "driver" -> 1;
                case "officer" -> 2;
                case "gunner" -> 4;
                case "commander" -> 8;
                case "passenger_1" -> 16;
                case "passenger_2" -> 32;
                case "passenger_3" -> 64;
                case "passenger_4" -> 128;
                case "passenger_5" -> 256;
                case "passenger_6" -> 512;
                default -> 0;
            };
        }
        int changed=next^occupied;
        if(occupied!=-1 && tick>1 && Integer.bitCount(next)!=Integer.bitCount(occupied)){
            if((changed&1)!=0)trigger(Port.LEFT,tick);
            if((changed&2)!=0)trigger(Port.RIGHT,tick);
            if((changed&12)!=0)trigger(Port.HATCH,tick);
            if((changed&~15)!=0)trigger(Port.REAR,tick);
        }
        occupied=next;
    }

    private void trigger(Port port,int tick){
        int i=port.ordinal(),age=tick-start[i];
        // During closing, mirror the ease onto the opening curve rather
        // than snapping the door shut when another passenger boards.
        if(age<7)return;
        if(age<12)start[i]=tick-7;
        else if(age<19)start[i]=tick-(19-age);
        else start[i]=tick;
    }

    public float openness(Port port,int tick,float partial) {
        float age=(tick-start[port.ordinal()])+partial;
        if(age<=0||age>=19)return 0;
        float t=Math.min(1,Math.min(age,19-age)/7);
        return t*t*(3-2*t);
    }
}
