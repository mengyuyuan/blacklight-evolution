package com.codex.blacklight.gametest;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.*;
import com.codex.blacklight.registry.ModBlocks;
import com.codex.blacklight.registry.ModEntities;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.RandomStrollGoal;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** One origin column in an isolated GameTest world. Remove only random selection
 * and roaming, leaving real pathfinding, movement, metabolism and damage live. */
@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class Ecology24GameTest {
    private static final class Lane {
        final GameTestHelper h;
        final BlockPos floor;
        final Difficulty difficulty;
        final Map<BlockPos,BlockState> restore=new LinkedHashMap<>();
        final List<Mob> born=new ArrayList<>();
        boolean closed;
        Lane(GameTestHelper h,int height){
            this.h=h;
            var origin=h.absolutePos(BlockPos.ZERO);
            floor=new BlockPos(origin.getX()&~15,height,origin.getZ()&~15);
            difficulty=h.getLevel().getDifficulty();
            if(difficulty==Difficulty.PEACEFUL)h.getLevel().getServer().setDifficulty(Difficulty.NORMAL,true);
            for(int x=0;x<16;x++)for(int z=0;z<16;z++)block(floor.offset(x,0,z),Blocks.STONE.defaultBlockState());
        }
        void block(BlockPos at,BlockState s){
            restore.putIfAbsent(at,h.getLevel().getBlockState(at));
            h.getLevel().setBlock(at,s,2);
        }
        Vec3 at(int x,int z){return floor.offset(x,1,z).getBottomCenter();}
        <M extends Mob> M spawn(M mob,int x,int z){
            mob.setPersistenceRequired();mob.setPos(at(x,z));mob.setOnGround(true);
            mob.getPersistentData().putLong(InfectionRules.NEXT_CONTACT_EXPOSURE,Long.MAX_VALUE);
            h.assertTrue(h.getLevel().addFreshEntity(mob),"test entity admission failed "+mob);
            born.add(mob);return mob;
        }
        BlacklightInfectedHost host(EntityType<? extends Mob> type,int x,int z,long age){
            var mob=ModEntities.INFECTED_HOST.get().create(h.getLevel());
            mob.setUUID(new UUID(0x24ec0100L+floor.getY(),born.size()+1L));
            mob.inherit(type.create(h.getLevel()),false);
            var data=new CompoundTag();mob.saveWithoutId(data);
            data.getCompound("BlacklightHost").putString("NativeCore",TissueCore.MUSCLE.key());
            mob.readAdditionalSaveData(data);
            mob.setPos(at(x,z));mob.advanceTissue(age);
            mob.setHealth(mob.getMaxHealth());
            mob.targetSelector.removeAllGoals(g->true);
            mob.goalSelector.removeAllGoals(g->g instanceof RandomStrollGoal);
            mob.setNoAi(false);
            return spawn(mob,x,z);
        }
        Mob dummy(int x,int z){
            var mob=EntityType.HUSK.create(h.getLevel());mob.setNoAi(true);
            mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);mob.setHealth(mob.getMaxHealth());
            return spawn(mob,x,z);
        }
        void watch(int ticks,java.util.function.IntConsumer sample,Runnable verify){
            for(int i=1;i<=ticks;i++){
                int age=i;
                h.runAfterDelay(age,()->{
                    if(closed)return;
                    try{
                        sample.accept(age);
                        if(age==ticks){verify.run();close();h.succeed();}
                    }catch(RuntimeException|Error ex){close();throw ex;}
                });
            }
        }
        void close(){
            if(closed)return;
            closed=true;born.forEach(Entity::discard);
            restore.forEach((pos,state)->h.getLevel().setBlock(pos,state,2));
            if(difficulty==Difficulty.PEACEFUL)h.getLevel().getServer().setDifficulty(difficulty,true);
        }
    }
    private static void scene(GameTestHelper h,int height,java.util.function.Consumer<Lane> run){
        var lane=new Lane(h,height);
        try{run.accept(lane);}catch(RuntimeException|Error ex){lane.close();throw ex;}
    }

    @GameTest(template="wall_test",timeoutTicks=124,batch="r24_pack_flank")
    public static void packMateWalksAFlankBeforeJoiningTheSameHunt(GameTestHelper h){
        scene(h,160,s->{
            var leader=s.host(EntityType.PIG,4,3,13000);
            var mate=s.host(EntityType.PIG,8,2,13000);
            var prey=s.dummy(8,12);
            leader.goalSelector.removeAllGoals(g->true);
            leader.setTarget(prey);
            var from=mate.position();
            double[] side={0};int[] flank={-1},joined={-1};
            s.watch(95,t->{
                if("FLANK".equals(TissueEcology.behavior(mate))){
                    if(flank[0]<0)flank[0]=t;
                    side[0]=Math.max(side[0],Math.abs(mate.getX()-from.x));
                }
                if(mate.getTarget()==prey&&joined[0]<0)joined[0]=t;
                h.assertTrue(mate.getTarget()!=leader&&leader.getTarget()!=mate,"pack turned on a companion");
            },()->{
                h.assertTrue(flank[0]>0&&joined[0]>flank[0]&&side[0]>.45,
                        "expected actual flank, then a shared target. flank="+flank[0]+" joined="+joined[0]+" lateral="+side[0]);
                h.assertTrue(mate.position().distanceTo(from)>2&&leader.getTarget()==prey,
                        "missing pursuit or leader reassigned "+mate.position());
            });
        });
    }

    @GameTest(template="wall_test",timeoutTicks=126,batch="r24_territory")
    public static void residentApproachesAndYoungerIntruderWithdraws(GameTestHelper h){
        scene(h,176,s->{
            s.block(s.floor.offset(4,0,8),ModBlocks.INFECTED_STONE.get().defaultBlockState());
            var resident=s.host(EntityType.PIG,4,8,24001);
            var visitor=s.host(EntityType.COW,9,8,12001);
            var home=resident.position();var start=visitor.position();
            boolean[] roles={false,false};double[] travel={0,0};
            s.watch(95,t->{
                roles[0]|="GUARD".equals(TissueEcology.behavior(resident));
                roles[1]|="RETREAT".equals(TissueEcology.behavior(visitor));
                travel[0]=Math.max(travel[0],resident.getX()-home.x);
                travel[1]=Math.max(travel[1],visitor.getX()-start.x);
                h.assertTrue(resident.getTarget()==null&&visitor.getTarget()==null,"premature rivalry before ancient age");
            },()->h.assertTrue(roles[0]&&roles[1]&&travel[0]>1&&travel[1]>2,
                    "territory roles="+Arrays.toString(roles)+" travel="+Arrays.toString(travel)));
        });
    }

    @GameTest(template="wall_test",timeoutTicks=150,batch="r24_same_species")
    public static void hungryAncientRivalWarnsThenCannotOneShotItsKin(GameTestHelper h){
        scene(h,192,s->{
            var a=s.host(EntityType.PIG,6,8,48001);var b=s.host(EntityType.PIG,10,8,48001);
            a.spendTissueNutrition(a.tissueNutrition());
            int[] warned={-1},duel={-1};
            s.watch(110,t->{
                if(duel[0]>=0)return;
                if("CHALLENGE".equals(TissueEcology.behavior(a))&&warned[0]<0)warned[0]=t;
                if(a.getTarget()==b){
                    duel[0]=t;
                    h.assertTrue(warned[0]>0&&t-warned[0]>=28&&"DUEL".equals(TissueEcology.behavior(a)),
                            "same-species warning did not precede rivalry: "+warned[0]+" -> "+t);
                    float hp=b.getHealth();
                    b.hurt(a.damageSources().mobAttack(a),100000);
                    h.assertTrue(b.isAlive()&&b.getHealth()<hp&&b.getHealth()>=hp-b.getMaxHealth()*.321F,
                            "huge opening hit escaped pack restraint: "+hp+" -> "+b.getHealth());
                    h.assertTrue(a.tissueInheritance().meals()==0&&!TissueCompetition.controls(a),"free contact meal");
                }
            },()->h.assertTrue(duel[0]>=0,"no actual rivalry after warning "+warned[0]+" role="+TissueEcology.behavior(a)));
        });
    }

    @GameTest(template="wall_test",timeoutTicks=112,batch="r24_keep_target")
    public static void tamedHostAndExistingEnemyAreNotReassigned(GameTestHelper h){
        scene(h,208,s->{
            var a=s.host(EntityType.PIG,3,7,48001);
            var b=s.host(EntityType.PIG,8,8,48001);
            var tame=s.host(EntityType.PIG,6,7,48001);
            var data=new CompoundTag();tame.saveWithoutId(data);
            data.getCompound("BlacklightHost").putBoolean("Tamed",true);
            tame.readAdditionalSaveData(data);
            var villager=EntityType.VILLAGER.create(h.getLevel());
            h.assertTrue(TissueEcology.permits(a,villager),"natural-infection filter suppressed ordinary combat");
            villager.discard();
            var target=s.dummy(3,13);a.setTarget(target);a.spendTissueNutrition(a.tissueNutrition());
            b.setHealth(b.getMaxHealth()*.05F);
            h.assertTrue(!TissueCompetition.contender(a,tame)&&!TissueEcology.permits(a,tame),"owned body admitted");
            s.watch(76,t->{
                h.assertTrue(a.getTarget()==target,"replaced active target at "+t);
                h.assertTrue(tame.getTarget()==null&&!TissueCompetition.controls(tame),"claimed a companion");
            },()->h.assertTrue(a.tissueInheritance().meals()==0,"awarded a meal while occupied"));
        });
    }
}
