package com.codex.blacklight.infection;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.entity.BlacklightMutant;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** Optional movement inside a live melee goal. No global proximity query and no new attack. */
public final class InfectedPursuit {
    private static final Map<LivingEntity,PackApproach> LANES=new WeakHashMap<>();
    private static final Map<ServerLevel,Budget> BUDGETS=new WeakHashMap<>();
    private static final class Budget {long tick;int count;}
    private final Mob mob;
    private Path route;
    private PackApproach pack;
    private UUID quarry;
    private boolean withdrawing;
    private int injuryStamp=Integer.MIN_VALUE;
    private long until,retrySide,retryHurt;
    public InfectedPursuit(Mob mob){this.mob=mob;}
    static void unload(ServerLevel level){BUDGETS.remove(level);LANES.keySet().removeIf(e->e.level()==level);}
    static void reset(){BUDGETS.clear();LANES.clear();}
    private void release(){
        if(pack!=null)pack.leave(mob.getUUID());
        pack=null;quarry=null;
    }
    private void finish(){
        if(route!=null&&mob.getNavigation().getPath()==route)mob.getNavigation().stop();
        route=null;withdrawing=false;
    }
    public void stop(){finish();release();}
    public boolean retreating(){return withdrawing&&route!=null;}
    public boolean circling(){return !withdrawing&&route!=null;}

    private boolean route(ServerLevel level,Vec3 destination,boolean retreat,long now){
        var pos=BlockPos.containing(destination);
        if(!level.hasChunkAt(pos)||!level.getWorldBorder().isWithinBounds(pos)
                ||!mob.isWithinRestriction(pos)||!level.isInWorldBounds(pos))return false;
        var budget=BUDGETS.computeIfAbsent(level,l->new Budget());
        if(budget.tick!=now){budget.tick=now;budget.count=0;}
        if(budget.count>=TissueCompetitionConfig.SEARCHES.get())return false;
        budget.count++;
        var nav=mob.getNavigation();
        var path=nav.createPath(pos,0);
        if(path==null||!path.canReach()||path.isDone()||path.getNodeCount()>15
                ||path.getEndNode()==null||path.getEndNode().asBlockPos().distSqr(pos)>2
                ||!nav.moveTo(path,retreat?1.28:1.23))return false;
        route=nav.getPath();
        until=now+(retreat?23:15);
        withdrawing=retreat;
        return route!=null;
    }

    /** Caller excludes windups, leaps and recovery poses. Never reroute a claimed body. */
    public boolean steer(LivingEntity target){
        if(!(mob.level() instanceof ServerLevel level)||target==null||mob.getTarget()!=target
                ||!target.isAlive()||mob.isNoAi()||!mob.isAlive()||!mob.onGround()
                ||mob.isInWaterOrBubble()||mob.isInLava()||mob.isOnFire()
                ||!TissueNicheSystem.enabled()||mob.isPassenger()||target.isPassenger()
                ||InfectedAirTargets.airborne(target)||TissueCompetition.controls(mob)
                ||TissueCompetition.controls(target)||TissueEcology.owned(mob)
                ||mob instanceof BlacklightInfectedHost h && (!TissueEcology.enabled(h)||h.hasMultipartBody()
                    ||!h.nativeAction().isEmpty()||h.organActionCore()!=null||h.tissueStrikeElapsed(0)>=0)
                ||target instanceof Mob other&&(BlacklightInfectionSystem.isInfected(other)||TissueEcology.protectedPrey(other))){
            stop();return false;
        }
        long now=level.getGameTime();
        if(!target.getUUID().equals(quarry)){stop();quarry=target.getUUID();}
        var attacker=mob.getLastHurtByMob();
        int stamp=mob.getLastHurtByMobTimestamp();
        boolean hurt=PackApproach.hurt(mob.getHealth(),mob.getMaxHealth(),mob.tickCount-stamp,
                attacker==target&&stamp!=injuryStamp,now,retryHurt);
        double distance=mob.distanceToSqr(target);
        if(route!=null){
            if(now<until&&mob.getNavigation().getPath()==route&&!mob.getNavigation().isDone()
                    &&!mob.horizontalCollision&&(withdrawing?distance<110:!hurt&&distance>12)){
                if(pack!=null)pack.reserve(mob.getUUID(),now,(mob.getId()&1)==0?1:-1,mob.position(),target.position());
                mob.getLookControl().setLookAt(target,25,25);
                return true;
            }
            finish();
        }
        int preferred=(mob.getId()&1)==0?1:-1;
        if(hurt&&distance<100){
            injuryStamp=stamp;retryHurt=now+100;
            var away=PackApproach.point(mob.position(),target.position(),preferred,true);
            if(away!=null&&route(level,away,true,now)){release();quarry=target.getUUID();return true;}
        }
        if(mob instanceof BlacklightMutant mutant&&mutant.kind()!=BlacklightMutant.Kind.STALKER
                ||distance<25||distance>324||now<retrySide||mob.hurtTime>0)return false;
        if(!mob.getSensing().hasLineOfSight(target))return false;
        if(pack==null)pack=LANES.computeIfAbsent(target,t->new PackApproach());
        int side=pack.reserve(mob.getUUID(),now,preferred,mob.position(),target.position());
        if(side==0){
            // Also throttle the direct runners. Their normal attack goal keeps running.
            retrySide=now+4+(mob.getId()&3);
            return false;
        }
        var to=pack.intercept(mob.position(),target.position(),side);
        if(to!=null&&route(level,to,false,now)){
            retrySide=now+42+(mob.getId()&7);
            return true;
        }
        // An unreachable flank should not occupy a lane or trigger another path this tick.
        pack.leave(mob.getUUID());
        retrySide=now+22+(mob.getId()&7);
        return false;
    }
}
