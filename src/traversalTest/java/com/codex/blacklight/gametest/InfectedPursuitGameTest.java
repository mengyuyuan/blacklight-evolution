package com.codex.blacklight.gametest;

import com.codex.blacklight.entity.*;
import com.codex.blacklight.infection.*;
import com.codex.blacklight.registry.ModEntities;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class InfectedPursuitGameTest {
    private abstract static class Scene {
        final GameTestHelper h;
        final ServerLevel level;
        final Vec3 base;
        final Difficulty difficulty;
        final Map<BlockPos,BlockState> before=new HashMap<>();
        final List<Entity> actors=new ArrayList<>();
        int ticks,waiting;
        boolean closed;
        Scene(GameTestHelper h){
            this.h=h;level=h.getLevel();difficulty=level.getDifficulty();
            var at=h.absolutePos(new BlockPos(4,64,4));
            base=new Vec3((at.getX()&~15)+7.5,at.getY(),(at.getZ()&~15)+5.5);
        }
        void check(boolean value,String issue){h.assertTrue(value,"tick "+ticks+" "+issue);}
        void place(int x,int y,int z,BlockState state){
            var p=BlockPos.containing(base).offset(x,y,z);
            before.putIfAbsent(p,level.getBlockState(p));level.setBlock(p,state,2);
        }
        <T extends Mob> T join(T mob,int x,int y,int z){
            mob.setPos(base.add(x,y,z));mob.setPersistenceRequired();mob.setOnGround(y==0);
            check(level.addFreshEntity(mob),"spawn "+mob.getType());actors.add(mob);return mob;
        }
        BlacklightCommonInfected runner(int x){return join(ModEntities.COMMON_INFECTED.get().create(level),x,0,0);}
        Mob prey(int z){var cow=EntityType.COW.create(level);cow.setNoAi(true);return join(cow,0,0,z);}
        abstract boolean step();
        void close(){
            closed=true;
            for(var e:actors)if(e instanceof BlacklightMutant)
                level.getEntitiesOfClass(BlacklightSpit.class,e.getBoundingBox().inflate(40),p->p.getOwner()==e).forEach(Entity::discard);
            actors.forEach(Entity::discard);before.forEach((p,b)->level.setBlock(p,b,2));
            if(difficulty==Difficulty.PEACEFUL)level.getServer().setDifficulty(difficulty,true);
        }
        void run(){
            if(difficulty==Difficulty.PEACEFUL)level.getServer().setDifficulty(Difficulty.NORMAL,true);
            h.onEachTick(()->{
                if(closed)return;
                try{
                    if(ticks==0){
                        if(!level.isPositionEntityTicking(BlockPos.containing(base))){check(++waiting<30,"arena inactive");return;}
                        for(int x=-7;x<=7;x++)for(int z=-5;z<=10;z++)place(x,-1,z,Blocks.SMOOTH_STONE.defaultBlockState());
                    }
                    if(step()){close();h.succeed();}else ticks++;
                }catch(RuntimeException|Error ex){close();throw ex;}
            });
        }
    }

    @GameTest(template="wall_test",timeoutTicks=60,batch="pack_lanes")
    public static void threeRunnersTakeDifferentReachableRoutes(GameTestHelper h){
        new Scene(h){
            boolean step(){
                var cow=prey(9);
                var a=runner(0);var b=runner(-1);var c=runner(1);
                a.setTarget(cow);b.setTarget(cow);c.setTarget(cow);
                var direct=new InfectedPursuit(a);var left=new InfectedPursuit(b);var right=new InfectedPursuit(c);
                check(!direct.steer(cow)&&!direct.circling(),"first runner lost direct approach");
                check(left.steer(cow)&&right.steer(cow)&&left.circling()&&right.circling(),"missing flank route");
                var l=b.getNavigation().getPath();var r=c.getNavigation().getPath();
                check(l.canReach()&&r.canReach()&&(l.getTarget().getX()-cow.getBlockX())*(r.getTarget().getX()-cow.getBlockX())<0,"same side");
                b.setTarget(null);check(!left.steer(cow)&&b.getNavigation().isDone(),"outdated path");
                right.stop();direct.stop();return true;
            }
        }.run();
    }

    @GameTest(template="wall_test",timeoutTicks=60,batch="pack_escape")
    public static void onlyRecentInjuryYieldsOneShortRetreat(GameTestHelper h){
        new Scene(h){
            boolean step(){
                var cow=prey(6);var a=runner(0);
                a.setTarget(cow);a.setHealth(a.getMaxHealth()*.25F);
                var pursuit=new InfectedPursuit(a);
                check(!pursuit.steer(cow),"low health without a hit");
                a.setLastHurtByMob(cow);
                check(pursuit.steer(cow)&&pursuit.retreating(),"no retreat from recent attacker");
                check(a.getNavigation().getPath().getTarget().getZ()<a.getBlockZ(),"wrong retreat direction");
                pursuit.stop();check(!pursuit.steer(cow)&&a.getTarget()==cow,"retreat loop or lost target");
                return true;
            }
        }.run();
    }

    @GameTest(template="wall_test",timeoutTicks=70,batch="pack_guard")
    public static void actualHiveDamageOverridesDistantPrey(GameTestHelper h){
        new Scene(h){
            BlacklightCommonInfected guard;
            BlackwatchSoldier enemy;
            boolean step(){
                if(ticks==0){
                    var hive=join(ModEntities.BLACKLIGHT_HIVE.get().create(level),-4,0,4);
                    guard=runner(0);guard.setTarget(prey(9));
                    enemy=ModEntities.BLACKWATCH_SOLDIER.get().create(level);
                    enemy.setNoAi(true);enemy.setAutomaticUnitJoin(false);join(enemy,6,0,2);
                    var alarm=new HiveAlarm(guard);
                    check(!alarm.canUse(),"alarm before injury");
                    float hp=hive.getHealth();
                    check(hive.hurt(hive.damageSources().mobAttack(enemy),8)&&hive.getHealth()<hp,"injury rejected");
                    check(new HiveAlarm(guard).canUse(),"no guard assigned");
                    return false;
                }
                check(ticks<24,"guard ignored real attack "+guard.getTarget());
                return guard.getTarget()==enemy;
            }
        }.run();
    }

    @GameTest(template="wall_test",timeoutTicks=190,batch="pack_air")
    public static void rangedActorReleasesAndReacquiresWhileMeleeIgnoresFlight(GameTestHelper h){
        new Scene(h){
            BlacklightMutant spitter;
            BlacklightCommonInfected melee;
            Mob air;
            boolean fired,released;
            boolean step(){
                if(ticks==0){
                    melee=runner(-3);
                    spitter=join(ModEntities.BLACKLIGHT_SPITTER.get().create(level),0,0,0);
                    air=EntityType.GHAST.create(level);air.setNoAi(true);air.setNoGravity(true);join(air,0,6,8);
                    check(!InfectedAirTargets.permits(melee,air)&&InfectedAirTargets.permits(spitter,air),"eligibility");
                    for(int x=-1;x<=1;x++)for(int y=0;y<10;y++)place(x,y,3,Blocks.STONE.defaultBlockState());
                    check(!InfectedAirTargets.permits(spitter,air),"could acquire through wall");
                    for(int x=-1;x<=1;x++)for(int y=0;y<10;y++)place(x,y,3,Blocks.AIR.defaultBlockState());
                    return false;
                }
                air.setPos(base.add(0,6,8));air.setDeltaMovement(Vec3.ZERO);air.setHealth(air.getMaxHealth());
                spitter.setPos(base);spitter.setDeltaMovement(Vec3.ZERO);
                check(melee.getTarget()!=air,"melee chasing flight");
                check(ticks<145,"no second windup fired="+fired+" released="+released+" action="+spitter.attackMove()+" target="+spitter.getTarget());
                if(spitter.committedAttack()){
                    check(spitter.getTarget()==air&&spitter.attackMove().projectile(),"lost focus during committed attack");
                    if(released)return true;
                }
                fired|=!level.getEntitiesOfClass(BlacklightSpit.class,spitter.getBoundingBox().inflate(16),p->p.getOwner()==spitter).isEmpty();
                if(fired&&!spitter.committedAttack()&&!spitter.airShotReady(air)&&spitter.getTarget()==null)released=true;
                return false;
            }
        }.run();
    }
}
