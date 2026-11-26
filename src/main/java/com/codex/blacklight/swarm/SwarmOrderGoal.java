package com.codex.blacklight.swarm;

import com.codex.blacklight.mode.PrototypeModeSystem;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.phys.Vec3;

public final class SwarmOrderGoal extends Goal {
    private final Mob unit;
    private int nextPath;
    public SwarmOrderGoal(Mob unit){this.unit=unit;setFlags(EnumSet.of(Flag.MOVE));}
    @Override public boolean canUse(){
        if(!SwarmController.bound(unit))return false;
        if(unit instanceof com.codex.blacklight.entity.EncounterMob flyer&&flyer.kind()==com.codex.blacklight.entity.EncounterKind.FLYER||SwarmUnits.anchored(unit))return false;
        if("attack".equals(SwarmController.order(unit).getString("Order")))return false;
        return unit.getTarget()==null || !SwarmController.permits(unit,unit.getTarget());
    }
    @Override public boolean canContinueToUse(){return canUse();}
    @Override public void start(){nextPath=0;}
    @Override public void stop(){
        unit.getNavigation().stop();
        unit.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
    }
    @Override public void tick(){
        if(nextPath-->0)return;
        nextPath=5;
        var tag=SwarmController.order(unit);
        Vec3 goal=Vec3.atBottomCenterOf(BlockPos.of(tag.getLong("Pos")));
        String order=tag.getString("Order");
        boolean follow="follow".equals(order)||"escort".equals(order);
        if(follow){
            var owner=unit.level().getPlayerByUUID(tag.getUUID("Owner"));
            if(owner==null||!owner.isAlive()||!PrototypeModeSystem.isActive(owner)
                    ||owner.distanceToSqr(unit)>64*64){stop();return;}
            goal=owner.position();
        }
        if (unit.distanceToSqr(goal) < (follow ? 7 : 1.8)) {
            if ("move".equals(order) || "attack_move".equals(order)) {
                BlockPos next = SwarmController.pollWaypoint(tag);
                if (next != null) {
                    tag.putLong("Pos", next.asLong());
                    goal = Vec3.atBottomCenterOf(next);
                    unit.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(goal, 1.12F, 0));
                    unit.getNavigation().moveTo(goal.x, goal.y, goal.z, 1.12);
                    return;
                }
                if ("attack_move".equals(order)) {
                    tag.putString("Order", "hold");
                    tag.remove("AttackMoveTarget");
                }
            }
            stop();
            return;
        }
        unit.getBrain().setMemory(MemoryModuleType.WALK_TARGET,new WalkTarget(goal,1.12F,follow?2:0));
        unit.getNavigation().moveTo(goal.x,goal.y,goal.z,1.12);
    }
}
