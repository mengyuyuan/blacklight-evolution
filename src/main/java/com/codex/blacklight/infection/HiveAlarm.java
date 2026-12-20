package com.codex.blacklight.infection;

import com.codex.blacklight.entity.*;
import java.util.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;

/** Recent, confirmed hive injuries. Look up loaded IDs only, never scan the surrounding chunks. */
public final class HiveAlarm extends Goal {
    private record Alarm(UUID hive,UUID enemy,long expires){}
    private static final Map<ServerLevel,Deque<Alarm>> ALERTS=new WeakHashMap<>();
    private final Mob guard;
    private Alarm alert;
    private LivingEntity selected;
    private int nextCheck;
    public HiveAlarm(Mob guard){
        this.guard=guard;setFlags(EnumSet.of(Flag.TARGET));
    }
    public static void signal(BlacklightHive hive,LivingEntity attacker){
        if(!(hive.level() instanceof ServerLevel level)||!hive.isAlive()||attacker==null
                ||attacker.level()!=level||!attacker.isAlive()||!TissueNicheSystem.enabled()
                ||!(attacker instanceof Player)&&BlacklightInfectionSystem.isInfected(attacker))return;
        var all=ALERTS.computeIfAbsent(level,l->new ArrayDeque<>());
        long now=level.getGameTime();
        all.removeIf(a->a.expires<=now||a.hive.equals(hive.getUUID()));
        if(all.size()>=16)all.removeLast();
        all.addFirst(new Alarm(hive.getUUID(),attacker.getUUID(),now+80));
    }
    static void unload(ServerLevel level){ALERTS.remove(level);}
    static void reset(){ALERTS.clear();}
    private boolean available(){
        if(!guard.isAlive()||guard.isNoAi()||guard.level().getDifficulty()==net.minecraft.world.Difficulty.PEACEFUL
                ||!TissueNicheSystem.enabled()||TissueEcology.owned(guard)||!TissueCompetition.free(guard)
                ||TissueCompetition.controls(guard))return false;
        if(guard instanceof BlacklightCommonInfected c)return c.combatAvailable()&&c.attackStarted()<0;
        if(guard instanceof BlacklightMutant m)return !m.committedAttack();
        return guard instanceof BlacklightInfectedHost h&&TissueEcology.enabled(h)&&!h.hasMultipartBody()
                &&h.nativeAction().isEmpty()&&h.organActionCore()==null&&h.tissueStrikeElapsed(0)<0
                &&!h.vascular().active()&&!h.vascular().seeking();
    }
    private boolean valid(ServerLevel level,Alarm alarm,LivingEntity enemy){
        if(alarm==null||enemy==null||level.getGameTime()>=alarm.expires||!enemy.isAlive()||enemy.isRemoved()
                ||!enemy.getUUID().equals(alarm.enemy)||enemy.level()!=level||enemy.isPassenger()
                ||!(level.getEntity(alarm.hive) instanceof BlacklightHive hive)||!hive.isAlive()||hive.isRemoved()
                ||hive.distanceToSqr(enemy)>16*16||!guard.isWithinRestriction(enemy.blockPosition()))return false;
        var data=guard.getPersistentData();
        boolean brood=data.hasUUID("BlacklightHiveGuard");
        if(brood&&!data.getUUID("BlacklightHiveGuard").equals(alarm.hive)
                ||guard.distanceToSqr(hive)>(brood?24*24:12*12))return false;
        if(enemy instanceof Mob m&&TissueEcology.protectedPrey(m))return false;
        return !enemy.isInvulnerable()&&!enemy.isInvisible()&&!enemy.isAlliedTo(guard)
                &&NativeInfectionCombat.validTarget(guard,enemy)&&InfectedAirTargets.permits(guard,enemy)
                &&guard.hasLineOfSight(enemy);
    }
    @Override public boolean canUse(){
        if(!(guard.level() instanceof ServerLevel level)||guard.tickCount<nextCheck)return false;
        nextCheck=guard.tickCount+6;
        var alarms=ALERTS.get(level);
        if(alarms==null||alarms.isEmpty())return false;
        long now=level.getGameTime();
        while(!alarms.isEmpty()&&alarms.peekLast().expires<=now)alarms.removeLast();
        if(alarms.isEmpty()||guard.getTarget() instanceof Player||!available())return false;
        for(var a:alarms){
            if(level.getEntity(a.enemy) instanceof LivingEntity e&&valid(level,a,e)){
                alert=a;selected=e;return true;
            }
        }
        return false;
    }
    @Override public void start(){guard.setTarget(selected);}
    @Override public boolean canContinueToUse(){
        return guard.level() instanceof ServerLevel level&&guard.getTarget()==selected&&guard.isAlive()
                &&!TissueEcology.owned(guard)&&!TissueCompetition.controls(guard)&&TissueNicheSystem.enabled()
                &&valid(level,alert,selected);
    }
    @Override public void stop(){
        if(guard.getTarget()==selected&&selected!=null)guard.setTarget(null);
        selected=null;alert=null;
    }
}
