package com.codex.blacklight.infection;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;

/** Reuse only a still-progressing approach. Never cache a failed path or a world lookup. */
public final class PursuitNavigation extends GroundPathNavigation {
    boolean chasing;
    @Override protected net.minecraft.world.level.pathfinder.PathFinder createPathFinder(int limit){
        var walker=new net.minecraft.world.level.pathfinder.WalkNodeEvaluator();
        walker.setCanPassDoors(true);
        nodeEvaluator=walker;
        return new PursuitRoutes(this,walker,limit);
    }
    private int previousTarget=-1;
    private Path previousPath;
    private long plannedAt;

    public PursuitNavigation(Mob mob,Level level){super(mob,level);}

    // Do not refresh the timestamp on a hit. A moving quarry cannot postpone a new search indefinitely.
    @Override public boolean moveTo(Entity target,double speed){
        long now=level.getGameTime();
        if(target==mob.getTarget()&&target.getId()==previousTarget&&path!=null&&path==previousPath
                &&target.isAlive()&&target.onGround()&&target.level()==level
                &&canContinue(mob,target.blockPosition(),now-plannedAt)){
            setSpeedModifier(speed);
            return true;
        }
        boolean started;
        chasing=target==mob.getTarget()&&target.isAlive()&&target.level()==level;
        try{started=super.moveTo(target,speed);}
        finally{chasing=false;}
        previousTarget=started?target.getId():-1;
        previousPath=started?getPath():null;
        plannedAt=now;
        return started;
    }

    @Override public void stop(){
        super.stop();
        previousPath=null;
        previousTarget=-1;
    }

    public static boolean canContinue(Mob mob,BlockPos destination,long age){
        var navigation=mob.getNavigation();
        var current=navigation.getPath();
        if(current==null||current.isDone()||!current.canReach()||current.getEndNode()==null
                ||navigation.isStuck()||mob.horizontalCollision||!mob.onGround()||mob.isPassenger()
                ||mob.isInWaterOrBubble()||mob.isInLava())return false;
        var end=current.getEndNode();
        return useful(age,current.getNodeCount()-current.getNextNodeIndex(),mob.distanceToSqr(
                destination.getX()+.5,destination.getY(),destination.getZ()+.5),
                end.x-destination.getX(),end.y-destination.getY(),end.z-destination.getZ())
                &&mob.level().hasChunkAt(destination)&&mob.level().getWorldBorder().isWithinBounds(destination)
                &&mob.isWithinRestriction(destination);
    }

    static boolean useful(long age,int remaining,double distanceSquared,int dx,int dy,int dz){
        return age>=0&&age<20&&remaining>=4&&distanceSquared>36&&dy==0
                &&dx>=-1&&dx<=1&&dz>=-1&&dz<=1;
    }
}
