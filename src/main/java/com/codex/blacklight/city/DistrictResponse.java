package com.codex.blacklight.city;

/** Bounded presentation and attention curves shared between both loaders. */
public final class DistrictResponse {
    private DistrictResponse() {}

    public enum Stimulus { MORPH, COMBAT, IMPACT, SPRINT }

    public static double unit(double x) { return Math.min(1, Math.max(0, x)); }

    public static double smooth(double x) {
        x=unit(x);
        return x*x*(3-2*x);
    }

    public static double variation(long seed) {
        seed=(seed^(seed>>>30))*0xbf58476d1ce4e5b9L;
        seed=(seed^(seed>>>27))*0x94d049bb133111ebL;
        return ((seed^(seed>>>31))>>>11)*0x1.0p-53;
    }

    public static int growthStage(boolean active,int zone,int stage) {
        if(!active || zone<1 || stage<=0)return 0;
        return Math.min(zone==1?1:4,stage);
    }

    public static int branches(int stage) {
        return stage<=0?0:1+Math.min(4,stage);
    }

    /** Leave a small border along the surface, but retain points on either face plane. */
    public static boolean inFaceRange(double value,double min,double max,int normalStep) {
        double inset=normalStep==0?.007:-.001;
        return value>=min+inset && value<=max-inset;
    }

    public static double fade(double age,double duration) {
        if(age<0 || age>=duration)return 0;
        return smooth((duration-age)/Math.min(duration*.4,32));
    }

    /** A propagating suspension impulse, in degrees, sampled against game time. */
    public static double rock(double age,double distance,double radius) {
        if(radius<=0 || distance>=radius)return 0;
        double local=age-distance/1.6;
        if(local<=0 || local>=16)return 0;
        return 2.45*Math.sin(local*1.13)*Math.exp(-local*.26)*fade(local,16)*smooth(1-distance/radius);
    }

    public static double reactionRange(Stimulus kind) {
        return switch(kind){case MORPH->14;case SPRINT->9;case COMBAT->16;case IMPACT->20;};
    }

    public static boolean perceives(Stimulus kind,boolean resident,double distanceSq,double facing,boolean visible) {
        double reach=reactionRange(kind);
        if(distanceSq>reach*reach || !Double.isFinite(distanceSq))return false;
        if(resident && kind==Stimulus.SPRINT)return false;
        if(visible && (distanceSq<6.25 || facing>.12))return true;
        if(resident || kind==Stimulus.MORPH)return false;
        // No visual recognition through obstacles. A loud noise can make an
        // idle enemy inspect a static location without acquiring a target.
        double hearing=kind==Stimulus.IMPACT?16:kind==Stimulus.COMBAT?10:6;
        if(!visible)hearing*=.45;
        return distanceSq<=hearing*hearing;
    }

    public static boolean looksBack(long age) {
        return age>=0 && (age<5 || (age>=19 && age<26) || (age>=40 && age<47));
    }
}
