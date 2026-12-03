package com.codex.blacklight.military;

import java.util.ArrayList;
import java.util.UUID;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.entity.EntityTypeTest;

/** Persistent individual variation and short-lived pressure. Promotion never rolls either trait. */
public final class SoldierTemper {
    public final int training,composure;
    private int pressure,contacts,companions;
    private boolean shaken;
    private long lastContact=Long.MIN_VALUE;
    private boolean byPeer;
    private String decision="ready";
    private final ArrayList<Mob> sample=new ArrayList<>(12);
    private SoldierTemper(int training,int composure){this.training=training;this.composure=composure;}
    public static final int REGULAR_TRAIN_MIN = 32, REGULAR_TRAIN_SPAN = 54;
    public static final int REGULAR_COMP_MIN = 25, REGULAR_COMP_SPAN = 59;
    public static final int WATCH_TRAIN_MIN = 65, WATCH_TRAIN_SPAN = 31;
    public static final int WATCH_COMP_MIN = 57, WATCH_COMP_SPAN = 40;

    public static SoldierTemper issue(UUID id,MilitaryFaction faction){
        boolean watch=faction==MilitaryFaction.BLACKWATCH;
        int a=Mth.murmurHash3Mixer(id.hashCode()),b=Mth.murmurHash3Mixer(a+0x2997);
        return new SoldierTemper(
                (watch?WATCH_TRAIN_MIN:REGULAR_TRAIN_MIN)+Math.floorMod(a,watch?WATCH_TRAIN_SPAN:REGULAR_TRAIN_SPAN),
                (watch?WATCH_COMP_MIN:REGULAR_COMP_MIN)+Math.floorMod(b,watch?WATCH_COMP_SPAN:REGULAR_COMP_SPAN));
    }

    public static int shakeThreshold(int composure) {
        return 34 + composure / 2;
    }
    public int pressure(){return pressure;}
    public boolean shaken(){return shaken;}
    public int contacts(){return contacts;}
    public int companions(){return companions;}
    public String decision(){return decision;}
    public void decision(String value){decision=value;}
    public void remember(long at,boolean fromPeer){if(at>=lastContact){lastContact=at;byPeer=fromPeer;}}
    public int contactAge(long now){return lastContact>=now-com.codex.blacklight.entity.BlackwatchSquad.CONTACT_TICKS&&lastContact<=now?(int)(now-lastContact):-1;}
    public boolean relayed(){return byPeer;}
    private void assess(){int limit=34+composure/2;shaken=shaken?pressure>limit-18:pressure>=limit;}
    public void hurt(){pressure=Math.min(100,pressure+9+(100-composure)/7);assess();}
    public void observe(MilitarySoldier s,ServerLevel l){
        if(Math.floorMod(s.tickCount+s.getId(),12)!=0)return;
        var target=s.getTarget();
        if(target==null&&!shaken&&pressure==0){contacts=companions=0;decision="ready";return;}
        sample.clear();contacts=companions=0;boolean led=false;
        l.getEntities(EntityTypeTest.<Entity,Mob>forClass(Mob.class),s.getBoundingBox().inflate(9,4,9),m->m!=s&&m.isAlive()&&
                (m instanceof MilitarySoldier||BlacklightInfectionSystem.isInfected(m))&&s.hasLineOfSight(m),sample,12);
        for(var m:sample)if(m instanceof MilitarySoldier ally&&ally.faction()==s.faction()&&ally.tacticsAvailable()&&!BlacklightInfectionSystem.isInfected(m)){
            companions++;if(ally.commandRole()!=MilitaryRole.TROOPER)led=true;
        }else if(s.validTarget(m)&&BlacklightInfectionSystem.isInfected(m))contacts++;
        int demand=Math.min(56,contacts*13)+(contacts>0&&!s.hasBattleAmmunition()?22:0)
                +(contacts>0&&s.getHealth()<s.getMaxHealth()*.5F?21:0)+(contacts>1&&companions==0?15:0);
        if(target!=null&&target.getBbHeight()>2.6&&s.distanceToSqr(target)<100&&s.hasLineOfSight(target))demand+=20;
        demand=Math.clamp(demand-Math.min(16,companions*4)-(led?9:0),0,100);
        if(demand>pressure)pressure+=Math.min(demand-pressure,5+(100-composure)/7);
        else pressure-=Math.min(pressure-demand,3+composure/13+(led?3:0));
        if(target==null)decision="ready";assess();sample.clear();
    }
    public CompoundTag save(){var t=new CompoundTag();t.putInt("training",training);t.putInt("composure",composure);
        t.putInt("pressure",pressure);t.putBoolean("shaken",shaken);return t;}
    public static SoldierTemper load(CompoundTag t){var v=new SoldierTemper(Math.clamp(t.getInt("training"),0,100),Math.clamp(t.getInt("composure"),0,100));
        v.pressure=Math.clamp(t.getInt("pressure"),0,100);v.shaken=t.getBoolean("shaken");v.assess();return v;}
}
