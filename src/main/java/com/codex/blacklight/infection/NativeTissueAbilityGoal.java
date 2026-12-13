package com.codex.blacklight.infection;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.registry.ModAttachments;
import java.util.*;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;

/** One controller, two selector modes. Body actions acquire MOVE/LOOK; a stationary
 * organ may cooperate with an equal-priority native melee without stopping its
 * navigation, steering, velocity or body animation. Higher emergency control wins. */
public final class NativeTissueAbilityGoal extends Goal {
    private enum Mode { NONE,BODY,SUPPLEMENT }
    private final Mob mob;
    private final TissueAbilities actions;
    private Mode mode=Mode.NONE;
    private final TissueCore pairedAction;
    private final boolean checkStart;
    private int stoodAtStart,lastChecked=-1;
    private NativeTissueAbilityGoal(Mob mob){
        this.mob=mob;actions=new TissueAbilities(mob);setFlags(EnumSet.of(Flag.MOVE,Flag.LOOK));
        var id=net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString();
        var pattern=TissueNativePattern.of(id);
        checkStart=pattern==TissueNativePattern.GRIEFER;
        pairedAction=switch(pattern){
            case HOUND,MUTANT->pattern.preferred();
            default->null;
        };
    }
    public static void maintain(Mob mob){
        if(mob instanceof BlacklightInfectedHost)return;
        NativeTissueAbilityGoal found=null;
        Supplement sup1=null,sup2=null;
        for(var wrapped:mob.goalSelector.getAvailableGoals()){
            var goal=wrapped.getGoal();
            if(goal instanceof NativeTissueAbilityGoal existing&&found==null)found=existing;
            else if(goal instanceof Supplement extra){if(sup1==null)sup1=extra;else sup2=extra;}
        }
        if(!TissueActions.eligible(mob)){if(found!=null||sup1!=null)clear(mob);return;}
        if(found==null||sup2!=null||(sup1!=null&&sup1.owner!=found)){
            if(found==null){
                if(sup1!=null)for(var wrapped:List.copyOf(mob.goalSelector.getAvailableGoals()))if(wrapped.getGoal() instanceof Supplement)mob.goalSelector.removeGoal(wrapped.getGoal());
                found=new NativeTissueAbilityGoal(mob);mob.goalSelector.addGoal(1,found);
                mob.goalSelector.addGoal(4,new Supplement(found));
            }else{
                boolean supplement=false;
                for(var wrapped:List.copyOf(mob.goalSelector.getAvailableGoals()))if(wrapped.getGoal() instanceof Supplement extra){
                    if(extra.owner==found&&!supplement)supplement=true;else mob.goalSelector.removeGoal(extra);
                }
                if(!supplement)mob.goalSelector.addGoal(4,new Supplement(found));
            }
        }else if(sup1==null){
            mob.goalSelector.addGoal(4,new Supplement(found));
        }
        found.acknowledgeStart();
        if(TissueActions.core(mob)!=null&&(mob.isNoAi()||mob.isPassenger()||TissueCompetition.controls(mob)
                ||com.codex.blacklight.combat.ImpactControl.stunned(mob)
                ||ModAttachments.peekData(mob,ModAttachments.CONSUME_VISUAL,com.codex.blacklight.combat.ConsumeVisual.EMPTY).active()))found.release();
    }
    // With the widened Griefer footprint its ground navigator can repeatedly
    // issue a zero-length MoveControl order for the first node. Acknowledge
    // only that exact, already occupied point after successive live ticks.
    // Never set a destination, replace navigation, or skip an unvisited node.
    private void acknowledgeStart(){
        if(!checkStart||lastChecked==mob.tickCount)return;
        lastChecked=mob.tickCount;
        var nav=mob.getNavigation();
        var path=nav.getPath();
        var target=mob.getTarget();
        if(mode!=Mode.NONE||target==null||!target.isAlive()||!mob.onGround()||mob.isNoAi()
                ||mob.isPassenger()||mob.isVehicle()||TissueEcology.owned(mob)||mob.horizontalCollision
                ||mob.getDeltaMovement().horizontalDistanceSqr()>.00001||TissueCompetition.controls(mob)
                ||com.codex.blacklight.combat.ImpactControl.stunned(mob)||TissueSpecialized.curled(mob)
                ||path==null||path.isDone()||path.getNextNodeIndex()!=0||path.getNodeCount()<2
                ||path.getNextEntityPos(mob).distanceToSqr(mob.position())>.0004
                ||path.getTarget().distSqr(target.blockPosition())>4){
            stoodAtStart=0;return;
        }
        if(++stoodAtStart>=4){path.advance();stoodAtStart=0;}
    }
    private void release(){mode=Mode.NONE;actions.interrupt();}
    public static void clear(Mob mob){
        for(var wrapped:List.copyOf(mob.goalSelector.getAvailableGoals())){
            if(wrapped.getGoal() instanceof NativeTissueAbilityGoal goal){goal.release();mob.goalSelector.removeGoal(goal);}
            else if(wrapped.getGoal() instanceof Supplement extra){extra.owner.release();mob.goalSelector.removeGoal(extra);}
        }
    }
    public static void damaged(Mob mob,float actual){
        if(!Float.isFinite(actual)||actual<mob.getMaxHealth()*.1F)return;
        for(var wrapped:List.copyOf(mob.goalSelector.getAvailableGoals()))if(wrapped.getGoal() instanceof NativeTissueAbilityGoal goal)goal.release();
    }
    public static boolean active(Mob mob){
        for(var wrapped:mob.goalSelector.getAvailableGoals())if(wrapped.isRunning()){
            if(wrapped.getGoal() instanceof NativeTissueAbilityGoal goal&&goal.mode==Mode.BODY)return true;
            if(wrapped.getGoal() instanceof Supplement extra&&extra.owner.mode==Mode.SUPPLEMENT)return true;
        }return false;
    }
    private boolean ready(){var subject=TissueSubject.of(mob);return mode==Mode.NONE&&subject!=null&&subject.age()>=TissueGrowth.MATURITY_TICKS&&!TissueCompetition.controls(mob);}
    private boolean viable(){return TissueActions.eligible(mob)&&!mob.isNoAi()&&!TissueCompetition.controls(mob)&&TissueActions.core(mob)!=null;}
    private boolean emergency(){
        for(var wrapped:mob.goalSelector.getAvailableGoals()){
            var goal=wrapped.getGoal();if(!wrapped.isRunning()||goal==this||goal instanceof Supplement)continue;
            if((wrapped.getPriority()<1||!goal.isInterruptable())&&!goal.getFlags().isEmpty())return true;
        }return false;
    }
    // Some foreign melee controllers continuously reserve MOVE, even before
    // their windup. A stationary organ may share that real target. Never take
    // over a jump, flee, float, mounted action, held body or an invalid target.
    private boolean busyForSupplement(){
        if(!emergency())return false;
        if(pairedAction==null||mob.isPassenger()||mob.isVehicle()||mob.isOnFire()||mob.hurtTime>0
                ||!NativeInfectionCombat.validTarget(mob,mob.getTarget()))return true;
        for(var wrapped:mob.goalSelector.getAvailableGoals()){
            if(!wrapped.isRunning())continue;
            var g=wrapped.getGoal();
            if(g instanceof net.minecraft.world.entity.ai.goal.FloatGoal
                    ||g instanceof net.minecraft.world.entity.ai.goal.PanicGoal
                    // A grounded slam reserves JUMP for the whole gesture.
                    // A real leap, unlike that reservation, interrupts the organ.
                    ||g.getFlags().contains(Flag.JUMP)&&(!mob.onGround()||mob.getDeltaMovement().y>.15))return true;
        }
        return false;
    }
    @Override public boolean canUse(){
        if(!ready()||emergency())return false;
        var prey=NativeInfectionCombat.target(mob);
        if(pairedAction!=null&&prey!=null){
            double gap=Math.max(0,mob.distanceTo(prey)-(mob.getBbWidth()+prey.getBbWidth())*.5);
            if(TissueOrganCycle.range(pairedAction,gap)&&TissueActions.power(mob,pairedAction)>0)return false;
        }
        if(actions.cooperate(prey)||!actions.tryStart(prey,true))return false;
        mode=Mode.BODY;return true;
    }
    @Override public boolean canContinueToUse(){return mode==Mode.BODY&&viable();}
    @Override public boolean requiresUpdateEveryTick(){return true;}
    @Override public void tick(){actions.tick();}
    @Override public void stop(){if(mode==Mode.BODY)release();}
    private static final class Supplement extends Goal {
        final NativeTissueAbilityGoal owner;
        Supplement(NativeTissueAbilityGoal owner){this.owner=owner;setFlags(EnumSet.noneOf(Flag.class));}
        @Override public boolean canUse(){
            if(!owner.ready()||owner.busyForSupplement()||!owner.actions.tryStart(NativeInfectionCombat.target(owner.mob),false))return false;
            owner.mode=Mode.SUPPLEMENT;return true;
        }
        @Override public boolean canContinueToUse(){
            var target=NativeInfectionCombat.target(owner.mob);
            return owner.mode==Mode.SUPPLEMENT&&owner.viable()&&!owner.busyForSupplement()
                    &&target!=null&&target.getId()==TissueActions.target(owner.mob);
        }
        @Override public boolean requiresUpdateEveryTick(){return true;}
        @Override public void tick(){if(canContinueToUse())owner.actions.tick();else if(owner.mode==Mode.SUPPLEMENT)owner.release();}
        @Override public void stop(){if(owner.mode==Mode.SUPPLEMENT)owner.release();}
    }
}
