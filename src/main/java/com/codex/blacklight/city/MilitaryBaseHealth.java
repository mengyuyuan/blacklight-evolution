package com.codex.blacklight.city;

/** A command-core observation is evidence, not a percentage of remaining building blocks. */
final class MilitaryBaseHealth {
    enum Status { UNKNOWN, ACTIVE, OBSERVING, INACTIVE }
    private boolean inactive;
    private long missingSince=-1;
    private Status status=Status.UNKNOWN;
    private int integrity=100;
    private boolean combatDegraded;
    MilitaryBaseHealth(boolean previouslyInactive){inactive=previouslyInactive;if(previouslyInactive)integrity=0;}
    boolean observe(long now,boolean allLoaded,boolean anyTerminal){
        boolean previous=inactive;
        if(anyTerminal){inactive=false;missingSince=-1;status=Status.ACTIVE;}
        else if(!allLoaded){missingSince=-1;status=Status.UNKNOWN;}
        else if(inactive)status=Status.INACTIVE;
        else{
            if(missingSince<0||now<missingSince)missingSince=now;
            if(now-missingSince>=200){inactive=true;status=Status.INACTIVE;}else status=Status.OBSERVING;
        }
        if(inactive)integrity=0;
        return previous!=inactive;
    }
    /** Comprehensive base structural & logistical readiness [0..100] combining terminals, ammo stores and garrison. */
    void observeInfrastructure(int terminalsAlive,int terminalsTotal,int ammoAlive,int ammoTotal,int livingGarrison,int totalGarrison){
        int termPct=terminalsTotal<=0?100:Math.clamp(terminalsAlive*100/terminalsTotal,0,100);
        int ammoPct=ammoTotal<=0?100:Math.clamp(ammoAlive*100/ammoTotal,0,100);
        int garPct=totalGarrison<=0?100:Math.clamp(livingGarrison*100/totalGarrison,0,100);
        integrity=inactive?0:Math.clamp((termPct*50+ammoPct*25+garPct*25)/100,0,100);
        combatDegraded=inactive||(ammoTotal>0&&ammoAlive==0)||(terminalsAlive<=1&&garPct<25);
    }
    int integrityPercent(){return integrity;}
    boolean combatDegraded(){return combatDegraded;}
    boolean operational(){return status==Status.ACTIVE;}
    boolean inactive(){return inactive;}
    String label(){return inactive&&status==Status.UNKNOWN?"INACTIVE_UNLOADED":status.name();}
}
