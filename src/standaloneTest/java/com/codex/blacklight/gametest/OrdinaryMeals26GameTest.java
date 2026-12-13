package com.codex.blacklight.gametest;

import com.codex.blacklight.config.InfectionEcologyConfig;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.*;
import com.codex.blacklight.registry.ModEntities;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Uninfected prey exercise the real death hook, never the competition or player entry points. */
@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class OrdinaryMeals26GameTest {
    private static final class Fixture {
        final GameTestHelper h;
        final List<Mob> all=new ArrayList<>();
        private int row;
        Fixture(GameTestHelper helper){h=helper;}
        <M extends Mob> M add(M mob){
            all.add(mob);
            var origin=h.absolutePos(BlockPos.ZERO);
            mob.setNoAi(true);
            mob.setNoGravity(true);
            mob.setPersistenceRequired();
            mob.setPos(origin.getX()+4.5,150+row*5,origin.getZ()+(mob.getType()==EntityType.PIG?6.5:3.5));
            h.assertTrue(h.getLevel().addFreshEntity(mob),"could not spawn "+mob.getType());
            return mob;
        }
        BlacklightInfectedHost host(TissueCore core,boolean full,boolean compact){
            row++;
            var host=ModEntities.INFECTED_HOST.get().create(h.getLevel());
            host.inherit(compact?EntityType.IRON_GOLEM.create(h.getLevel()):EntityType.SHEEP.create(h.getLevel()),false);
            var tag=new CompoundTag();
            host.saveWithoutId(tag);
            tag.getCompound("BlacklightHost").putString("NativeCore",core.key());
            tag.putLong("BlacklightTissueAge",72000);
            tag.putInt("BlacklightTissueNutrition",full?TissueMetabolism.MAX_RESERVE:0);
            host.readAdditionalSaveData(tag);
            return add(host);
        }
        Mob preserved(){
            row++;
            var cow=add(EntityType.COW.create(h.getLevel()));
            h.assertTrue(BlacklightInfectionSystem.infect(cow,null),"preserved source infection refused");
            var data=new CompoundTag();
            data.putLong("Age",72000);
            data.putString("Core",TissueCore.MUSCLE.key());
            data.putInt("Nutrition",0);
            cow.getPersistentData().put("BlacklightNativeInfection",data);
            NativeInfection.tick(cow,h.getLevel());
            h.assertTrue(NativeInfection.active(cow),"expected real preserved source");
            return cow;
        }
        Mob kill(Mob actor){
            var target=add(EntityType.PIG.create(h.getLevel()));
            target.hurt(target.damageSources().mobAttack(actor),10000);
            h.assertTrue(!target.isAlive()&&target.getKillCredit()==actor,"ordinary prey did not die to its intended hunter");
            h.assertTrue(EvolutionLedger.meals(actor)==0,"a cancellable callback paid before tick end");
            return target;
        }
        void check(Mob actor,boolean eaten,String label){
            var gain=EvolutionLedger.gain(actor);
            h.assertTrue(EvolutionLedger.meals(actor)==(eaten?1:0),label+" count "+EvolutionLedger.meals(actor));
            h.assertTrue(eaten?gain.totalHealth()>0:gain.equals(EvolutionGain.EMPTY),label+" ledger "+gain);
            h.assertTrue(TissueSubject.of(actor).inheritance().meals()==0,label+" fabricated a tissue donor");
        }
        void close(){for(var m:all)m.discard();}
    }

    @GameTest(template="wall_test",timeoutTicks=55,batch="ordinary_meals_26")
    public static void paidOnlyForActualReserveOrQueueIntake(GameTestHelper h){
        var f=new Fixture(h);
        try{
            var fed=f.host(TissueCore.MUSCLE,false,false);
            var prey=f.kill(fed);
            h.assertTrue(fed.tissueNutrition()>0,"ordinary kill did not fill the reserve");
            var queued=f.host(TissueCore.GIZZARD,false,false);
            f.kill(queued);
            h.assertTrue(queued.digestion().queued()==1,"ordinary meat absent from digestive queue");
            var full=f.host(TissueCore.MUSCLE,true,false);
            f.kill(full);
            h.assertTrue(full.tissueNutrition()==TissueMetabolism.MAX_RESERVE,"expected a full reserve");
            var blocked=f.host(TissueCore.GIZZARD,false,false);
            for(int n=0;n<blocked.digestiveProfile().capacity();n++)
                h.assertTrue(blocked.offerTissueFood(TissueDigestion.Kind.FIBRE,5),"fixture could not queue dietary fibre");
            h.assertTrue(!blocked.offerTissueFood(TissueDigestion.Kind.MEAT,5),"expected a full stomach");
            f.kill(blocked);
            var revived=f.host(TissueCore.MUSCLE,false,false);
            var restored=f.kill(revived);
            restored.setHealth(restored.getMaxHealth());
            var forage=f.host(TissueCore.GIZZARD,false,false);
            h.assertTrue(forage.offerTissueFood(TissueDigestion.Kind.FIBRE,8),"plant intake failed");
            var compact=f.host(TissueCore.MUSCLE,false,true);
            f.kill(compact);
            h.runAfterDelay(3,()->{
                try{
                    f.check(fed,true,"direct");
                    f.check(queued,true,"queued");
                    f.check(full,false,"full reserve");
                    f.check(blocked,false,"full stomach");
                    f.check(revived,false,"health restored after death");
                    f.check(forage,false,"plant intake");
                    f.check(compact,true,"compact host");
                    var paid=EvolutionLedger.gain(fed);
                    NativeTissueMeals.death(new LivingDeathEvent(prey,prey.damageSources().mobAttack(fed)));
                    NativeTissueMeals.accepted(fed,prey);
                    h.runAfterDelay(3,()->{
                        try{
                            f.check(fed,true,"repeated death notification");
                            h.assertTrue(paid.equals(EvolutionLedger.gain(fed)),"duplicate payment changed permanent stats");
                            h.succeed();
                        }finally{f.close();}
                    });
                }catch(Throwable failure){f.close();throw failure;}
            });
        }catch(Throwable failure){f.close();throw failure;}
    }

    @GameTest(template="wall_test",timeoutTicks=55,batch="ordinary_native_meals_26")
    public static void preservedSourceNeedsAnAcceptedDeathAndARealMeal(GameTestHelper h){
        var f=new Fixture(h);
        var old=InfectionEcologyConfig.PRESERVE.get();
        InfectionEcologyConfig.PRESERVE.set(List.of("minecraft:cow"));
        Runnable cleanup=()->{f.close();InfectionEcologyConfig.PRESERVE.set(old);};
        try{
            var fed=f.preserved();
            var prey=f.kill(fed);
            var revived=f.preserved();
            var restored=f.kill(revived);
            restored.setHealth(restored.getMaxHealth());
            var aborted=f.preserved();
            var victim=f.add(EntityType.PIG.create(h.getLevel()));
            Consumer<LivingDeathEvent> veto=event->{
                if(event.getEntity()==victim){
                    event.setCanceled(true);
                    victim.setHealth(victim.getMaxHealth());
                }
            };
            MinecraftForge.EVENT_BUS.addListener(veto);
            try{victim.hurt(victim.damageSources().mobAttack(aborted),10000);}
            finally{MinecraftForge.EVENT_BUS.unregister(veto);}
            h.assertTrue(victim.isAlive(),"fixture did not cancel death");
            var gone=f.preserved();
            var orphan=f.kill(gone);
            gone.discard();
            h.runAfterDelay(3,()->{
                try{
                    f.check(fed,true,"native reserve");
                    f.check(revived,false,"native restored death");
                    f.check(aborted,false,"cancelled native death");
                    h.assertTrue(NativeTissue.nutrition(fed)>0&&NativeTissue.nutrition(revived)==0
                            &&NativeTissue.nutrition(aborted)==0,"native meal and payment disagree");
                    h.assertTrue(!orphan.getPersistentData().getBoolean("BlacklightTissueMealSettled"),"removed source took its meal");
                    var paid=EvolutionLedger.gain(fed);
                    NativeTissueMeals.death(new LivingDeathEvent(prey,prey.damageSources().mobAttack(fed)));
                    h.runAfterDelay(3,()->{
                        try{
                            f.check(fed,true,"repeated native notification");
                            h.assertTrue(paid.equals(EvolutionLedger.gain(fed)),"repeated native receipt changed permanent stats");
                            h.succeed();
                        }finally{cleanup.run();}
                    });
                }catch(Throwable failure){cleanup.run();throw failure;}
            });
        }catch(Throwable failure){cleanup.run();throw failure;}
    }
}
