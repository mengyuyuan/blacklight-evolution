package com.codex.blacklight.infection;

/** A survey is already spatially bounded. All scores refer to this one observation. */
final class TissuePack {
    private TissuePack(){}
    enum Role { IDLE, RALLY, HUNT, FLANK, GUARD, RETREAT, RETURN, CHALLENGE, DUEL, TRACK }
    static final int WARNING=28, MAX_HUNTERS=3;
    static double hunt(double distance,double health,int hunters,boolean hungry,boolean inTerritory){
        if(!Double.isFinite(distance)||distance<0||!Double.isFinite(health)||health<=0
                ||hunters<0||hunters>=MAX_HUNTERS)return Double.NEGATIVE_INFINITY;
        // Share a visible hunt, fan out when crowded. A starving hunter puts
        // more weight on attainable injured prey than a well-fed guard.
        return (1-Math.min(1,health))*(hungry?12:5)+(hunters==1?5:hunters==2?2:0)
                +(inTerritory?6:0)-distance;
    }
    static Role rivalry(boolean same,boolean hungry,boolean territorial,boolean weak,
                        boolean dominant,long challenged){
        if(!dominant&&!weak)return Role.IDLE;
        if(same&&!hungry&&!territorial&&!weak)return Role.IDLE;
        // A pack mate is challenged first, even if already badly injured.
        if(same||territorial)return challenged>=WARNING?Role.DUEL:Role.CHALLENGE;
        return Role.DUEL;
    }
    static float restrained(float amount,float hp,float maximum,double threshold){
        if(!(amount>0)||!Float.isFinite(amount)||!(hp>0)||!Float.isFinite(hp)
                ||!(maximum>0)||!Float.isFinite(maximum)||!Double.isFinite(threshold))return 0;
        float floor=(float)(maximum*Math.max(.01,Math.min(.5,threshold))*.8);
        return Math.min(amount,Math.min(maximum*.32F,Math.max(0,hp-floor)));
    }
}
