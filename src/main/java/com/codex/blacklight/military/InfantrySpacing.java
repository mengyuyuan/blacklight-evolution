package com.codex.blacklight.military;

import com.codex.blacklight.entity.BlackwatchSquadSystem;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.Vec3;

/** A local movement decision for a mob with a known contact; no new pathfinder or chunk tickets. */
public final class InfantrySpacing {
    public enum Choice { NORMAL, MAKE_ROOM, NO_EXIT }
    private static final int[][] STEPS={{0,1},{1,1},{1,0},{1,-1},{0,-1},{-1,-1},{-1,0},{-1,1}};
    private final ArrayList<Mob> nearby=new ArrayList<>(8);
    private BlockPos destination;
    private UUID threat;
    private int tried,heading;
    private long nextScan,nextSend,progressAt,selectedAt,restUntil,fireWindowUntil;
    private double bestDistance;

    public void clear(){
        destination=null;threat=null;tried=0;nextScan=nextSend=restUntil=fireWindowUntil=0;nearby.clear();
    }
    public boolean delayFormation(long now,BlockPos slot,LivingEntity enemy){
        return now<restUntil&&slot!=null&&enemy.distanceToSqr(slot.getCenter())<7*7;
    }
    public Choice choose(MilitarySoldier s,LivingEntity enemy,boolean vulnerable,long now){
        if(!(s.level() instanceof ServerLevel l))return Choice.NORMAL;
        double radius=s.temper().shaken()?11:vulnerable?8:5, distance=s.distanceToSqr(enemy);
        if(distance>(radius+3)*(radius+3)||!s.hasLineOfSight(enemy)){
            if(destination!=null)s.getNavigation().stop();
            destination=null;threat=null;tried=0;return Choice.NORMAL;
        }
        if(destination==null&&distance>radius*radius)return Choice.NORMAL;
        if(destination==null&&!vulnerable&&!s.temper().shaken()&&now<fireWindowUntil
                &&distance>MilitaryFireControl.MELEE_RANGE*MilitaryFireControl.MELEE_RANGE)return Choice.NORMAL;
        if(s.getAttributeValue(Attributes.MOVEMENT_SPEED)<=.001)return Choice.NO_EXIT;
        // GroundPathNavigation cannot update while airborne, including the tick a new actor lands.
        if(!s.onGround()&&!s.isInWaterOrBubble()&&s.getBlockStateOn().isFaceSturdy(l,s.getOnPos(),Direction.UP))return Choice.MAKE_ROOM;
        if(!enemy.getUUID().equals(threat)){
            destination=null;tried=0;nextScan=now;threat=enemy.getUUID();
        }
        if(destination!=null){
            var feet=destination.getBottomCenter();double left=s.distanceToSqr(feet);
            if(left<1.4||distance>(radius+2)*(radius+2)){
                destination=null;tried=0;nextScan=now;restUntil=now+45;fireWindowUntil=now+35;s.getNavigation().stop();
                if(distance>radius*radius||!vulnerable&&!s.temper().shaken()
                        &&distance>MilitaryFireControl.MELEE_RANGE*MilitaryFireControl.MELEE_RANGE)return Choice.NORMAL;
            }else{
                var plan=MilitaryFormationSystem.lastPlan(s).orElse(null);
                boolean ours=plan!=null&&plan.at()>=selectedAt&&plan.requested().distanceToSqr(feet)<.01;
                if(left+.12<bestDistance){bestDistance=left;progressAt=now;}
                if(ours&&(!plan.reachable()||now-progressAt>24)||enemy.distanceToSqr(feet)+.5<distance){
                    tried|=1<<heading;destination=null;nextScan=now;s.getNavigation().stop();
                }else{
                    if(now>=nextSend){MilitaryFormationSystem.navigateExact(s,destination,1.16);nextSend=now+8;}
                    restUntil=now+45;return Choice.MAKE_ROOM;
                }
            }
        }
        if(now<nextScan)return Choice.NO_EXIT;
        nextScan=now+9;nearby.clear();
        l.getEntities(EntityTypeTest.<Entity,Mob>forClass(Mob.class),s.getBoundingBox().inflate(8,3,8),
                m->m!=enemy&&m.isAlive()&&s.validTarget(m)&&BlacklightInfectionSystem.isInfected(m)&&s.hasLineOfSight(m),nearby,6);
        double baseline=room(s.position(),enemy),best=baseline+.35;
        var here=s.blockPosition();
        for(int k=0;k<STEPS.length;k++){
            int dir=(k+(s.getId()&7))&7;if((tried&(1<<dir))!=0)continue;
            int[] step=STEPS[dir];var stand=here;
            for(int n=1;n<=5;n++){
                var at=stand.offset(step[0],0,step[1]);var supported=standAt(l,s,at);
                if(supported==null)break;
                if(step[0]!=0&&step[1]!=0&&(standAt(l,s,stand.offset(step[0],0,0))==null||
                        standAt(l,s,stand.offset(0,0,step[1]))==null))break;
                stand=supported;var feet=stand.getBottomCenter();double score=room(feet,enemy);
                if(score+.25<baseline)break;
                if(n<2||score<=best||!BlackwatchSquadSystem.withinTerritory(s,feet))continue;
                var box=s.getDimensions(Pose.STANDING).makeBoundingBox(feet);
                if(!l.getEntities(s,box.inflate(.15),e->e instanceof LivingEntity&&e.isAlive()).isEmpty())continue;
                destination=stand;best=score;heading=dir;
            }
        }
        if(destination==null){tried=0;return Choice.NO_EXIT;}
        selectedAt=progressAt=now;bestDistance=s.distanceToSqr(destination.getBottomCenter());
        MilitaryFormationSystem.navigateExact(s,destination,1.16);nextSend=now+8;restUntil=now+45;
        return Choice.MAKE_ROOM;
    }
    private double room(Vec3 point,LivingEntity enemy){
        double nearest=point.distanceToSqr(enemy.position());
        for(var m:nearby)nearest=Math.min(nearest,point.distanceToSqr(m.position()));
        return Math.sqrt(nearest);
    }
    private static BlockPos standAt(ServerLevel l,MilitarySoldier s,BlockPos pos){
        if(!l.hasChunkAt(pos)||!l.getWorldBorder().isWithinBounds(pos))return null;
        for(int dy:new int[]{0,1,-1}){
            var at=pos.above(dy);var below=at.below();var state=l.getBlockState(below);
            if(!state.isFaceSturdy(l,below,Direction.UP)||state.is(Blocks.MAGMA_BLOCK)||state.is(Blocks.CAMPFIRE)
                    ||state.is(Blocks.SOUL_CAMPFIRE)||!l.getFluidState(at).isEmpty()||l.getBlockState(at).is(Blocks.FIRE)
                    ||l.getBlockState(at).is(Blocks.SOUL_FIRE))continue;
            var box=s.getDimensions(Pose.STANDING).makeBoundingBox(at.getBottomCenter());
            if(l.noCollision(s,box))return at;
        }return null;
    }
}
