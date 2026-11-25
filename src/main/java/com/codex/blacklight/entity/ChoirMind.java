package com.codex.blacklight.entity;

import com.codex.blacklight.swarm.SwarmController;
import com.codex.blacklight.swarm.SwarmHierarchy;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.minecraft.server.level.ServerPlayer;
import java.util.Comparator;
import java.util.UUID;

/** Two intelligent game species share physical movement and ordinary player squad ownership. */
public final class ChoirMind extends HiveVariant {
    private final boolean arbiter;
    private BlockPos objective;
    private long until;
    private BlockPos lastSight;
    private long sightUntil;
    private UUID challenger;
    private long challengeUntil;

    /** Only an independent arbiter and its current chorus oppose this particular player's escorts. */
    public static boolean opponents(Mob first, Entity second){
        if(!(second instanceof Mob other))return false;
        Mob escort=SwarmController.bound(first)?first:other;
        Mob wild=escort==first?other:first;
        if(!SwarmController.bound(escort)||SwarmController.bound(wild))return false;
        var chief=wild instanceof ChoirMind c?c:wild instanceof BlacklightCommonInfected r?r.chorusArbiter():null;
        return chief!=null&&chief.isAlive()&&!SwarmController.bound(chief)&&chief.challenger!=null
                &&chief.level().getGameTime()<chief.challengeUntil&&chief.challenger.equals(SwarmController.order(escort).getUUID("Owner"));
    }

    private void rallyAgainst(ServerPlayer player){
        if(!SwarmController.active(player)||!validTarget(player)||distanceToSqr(player)>24*24||!hasLineOfSight(player))return;
        challenger=player.getUUID();challengeUntil=level().getGameTime()+45;
        var ranks=level().getEntitiesOfClass(BlacklightCommonInfected.class,getBoundingBox().inflate(14),
                r->r.distanceToSqr(this)<=14*14&&hasLineOfSight(r)&&(r.chorusArbiter()==this||com.codex.blacklight.city.EvolvedFieldCommand.availableToCommander(r)))
                .stream().sorted(Comparator.comparing((BlacklightCommonInfected r)->r.chorusArbiter()!=this).thenComparingDouble(this::distanceToSqr))
                .limit(3).sorted(Comparator.comparing(Mob::getUUID)).toList();
        if(ranks.isEmpty())return;
        var escorts=level().getEntitiesOfClass(Mob.class,getBoundingBox().inflate(16),m->m.isAlive()&&opponents(this,m)&&hasLineOfSight(m));
        int front=(tickCount/60)%ranks.size();
        for(int i=0;i<ranks.size();i++){
            var rank=ranks.get((front+i)%ranks.size());
            if(rank.chorusArbiter()==this&&rank.attackStarted()>=0)continue; // finish an actual swing or leap
            var contact=i==1?escorts.stream().filter(rank::hasLineOfSight).min(Comparator.comparingDouble(rank::distanceToSqr)).orElse(null):null;
            if(i==0||contact!=null){var enemy=contact==null?(net.minecraft.world.entity.LivingEntity)player:contact;
                if(rank.hasLineOfSight(enemy))rank.receiveChorus(this,enemy.blockPosition(),enemy,false);
            }else if(rank.hasLineOfSight(player))rank.takeSide(this,sideMark(player,rank,i==1?-1:1));
        }
    }

    private BlockPos sideMark(ServerPlayer player,BlacklightCommonInfected rank,int side){
        // Both lanes stay on the chief's side of the player. No ring of reserved attack points behind them.
        Vec3 toward=position().subtract(player.position()).multiply(1,0,1).normalize();
        if(toward.lengthSqr()<.01)toward=Vec3.directionFromRotation(0,player.getYRot());
        var mid=player.position().add(toward.scale(3));
        var mark=BlockPos.containing(mid.add(-toward.z*4*side,0,toward.x*4*side));
        if(level().hasChunkAt(mark)&&level().getBlockState(mark.below()).isSolid()&&level().isEmptyBlock(mark)&&level().isEmptyBlock(mark.above())){
            var path=rank.getNavigation().createPath(mark,0);if(path!=null&&path.canReach())return mark;
        }
        return rank.blockPosition();
    }
    public void notice(BlockPos at){if(!SwarmController.bound(this)){lastSight=at.immutable();sightUntil=level().getGameTime()+160;}}
    public BlockPos lastSight(){return !SwarmController.bound(this)&&level().getGameTime()<sightUntil?lastSight:null;}
    public ChoirMind(EntityType<? extends Monster> type,Level level,boolean arbiter){super(type,level);this.arbiter=arbiter;}
    public boolean arbiter(){return arbiter;}
    public void direct(BlockPos goal,boolean withdrawing){
        if(SwarmController.bound(this)||isNoAi()||!isAlive())return;
        objective=goal;until=level().getGameTime()+65;setAction(withdrawing?2:1);
    }
    @Override protected void registerGoals(){
        super.registerGoals();
        goalSelector.addGoal(3,new MeleeAttackGoal(this,1,false));
        goalSelector.addGoal(2,new Goal(){
            {setFlags(EnumSet.of(Flag.MOVE));}
            @Override public boolean canUse(){return objective!=null&&level().getGameTime()<=until&&!SwarmController.bound(ChoirMind.this)
                    && (action()==2||getTarget()==null);}
            @Override public void tick(){if(tickCount%10==0&&level().hasChunkAt(objective)){
                if(distanceToSqr(objective.getCenter())>16)getNavigation().moveTo(objective.getX()+.5,objective.getY(),objective.getZ()+.5,1);
                else getNavigation().stop();}}
            @Override public void stop(){getNavigation().stop();}
        });
    }
    @Override public void tick(){
        super.tick();
        if(level().isClientSide)return;
        if(strategicOrder()!=null){com.codex.blacklight.city.StrategicHordeSystem.direct(this);return;}
        if(SwarmController.bound(this)){lastSight=null;challenger=null;if(action()!=0)cancelVariantAction();if(tickCount%40==0)SwarmHierarchy.updateCommander(this);}
        else if(action()!=0&&level().getGameTime()>until)cancelVariantAction();
        else if(arbiter&&objective==null&&!isNoAi()&&!isPassenger()&&tickCount%20==0&&!com.codex.blacklight.combat.ImpactControl.stunned(this)
                &&getTarget() instanceof ServerPlayer player)rallyAgainst(player);
    }
    @Override public void cancelVariantAction(){super.cancelVariantAction();objective=null;until=0;}
}
