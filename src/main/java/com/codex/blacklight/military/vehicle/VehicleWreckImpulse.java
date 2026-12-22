package com.codex.blacklight.military.vehicle;

import net.minecraft.world.phys.Vec3;

/** Chassis-local metres per game tick and contact on the normalized footprint.
 * The existing cosmetic seed carries the motion in its upper bits. This leaves
 * the packet, its direction and the number of messages per wreck unchanged.
 * Low bits vary the tumbling. Helicopters use four of those bits to keep
 * fired missiles off the wreck, even after the server removes the airframe. */
public record VehicleWreckImpulse(Vec3 travel,double sideHit,double lengthHit,double bank,double strength,int variation) {
    private static final long SIGNATURE=0xA4DL << 52;
    private static final long MASK=0xFFFL << 52;

    public VehicleWreckImpulse {
        travel=travel==null?Vec3.ZERO:new Vec3(finite(travel.x,1.26),finite(travel.y,1.26),finite(travel.z,1.26));
        sideHit=finite(sideHit,1);
        lengthHit=finite(lengthHit,1);
        bank=finite(bank,46.5);
        strength=Math.max(0,finite(strength,1));
        variation&=2047;
    }

    private static double finite(double value,double range){
        return Double.isFinite(value)?Math.max(-range,Math.min(range,value)):0;
    }
    public int side(){return Math.abs(sideHit)>.12?sideHit<0?-1:1:(variation&1)==0?1:-1;}
    public static int helicopterVariation(long seed,int remaining){
        return (int)(seed&127)|((8-Math.max(0,Math.min(8,remaining)))<<7);
    }
    public int remainingMissiles(){
        int used=variation>>>7;
        return used>8?8:8-used;
    }
    public double severity(){return Math.min(1,.62*strength+.37*travel.horizontalDistance()+.89*Math.max(0,-travel.y));}
    public static VehicleWreckImpulse ground(Vec3 travel,Vec3 lever,Vec3 incoming,float energy,long seed){
        double x=Math.abs(lever.x)>.12?lever.x:-incoming.x;
        double z=Math.abs(lever.z)>.12?lever.z:-incoming.z;
        return new VehicleWreckImpulse(travel,x,z,0,energy,(int)seed);
    }
    private static long bin(double x,double scale,int offset,int bit){
        return (Math.round(x*scale)+offset)<<bit;
    }
    public long encode(){
        // 11 random, 3x7 velocity, 2x5 impact, 6 roll, 4 energy, 12 signature.
        return SIGNATURE | variation | bin(travel.x,50,63,11) | bin(travel.y,50,63,18)
                | bin(travel.z,50,63,25) | bin(sideHit,15,15,32) | bin(lengthHit,15,15,37)
                | bin(bank,1/1.5,31,42) | bin(strength,15,0,48);
    }
    private static double value(long bits,int bit,int max,double scale){
        return (((bits>>>bit)&(max*2+1))-max)*scale;
    }
    public static VehicleWreckImpulse decode(long bits){
        if((bits&MASK)!=SIGNATURE)return new VehicleWreckImpulse(Vec3.ZERO,0,0,0,.5,(int)bits&127);
        return new VehicleWreckImpulse(new Vec3(value(bits,11,63,.02),value(bits,18,63,.02),value(bits,25,63,.02)),
                value(bits,32,15,1.0/15),value(bits,37,15,1.0/15),value(bits,42,31,1.5),
                ((bits>>>48)&15)/15.0,(int)bits);
    }
}
