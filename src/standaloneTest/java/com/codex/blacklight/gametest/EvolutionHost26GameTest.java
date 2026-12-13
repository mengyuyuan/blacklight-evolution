package com.codex.blacklight.gametest;

import com.codex.blacklight.config.InfectionEcologyConfig;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.*;
import com.codex.blacklight.power.CombatScale;
import com.codex.blacklight.registry.ModEntities;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Direct settlement of verified donor snapshots, independent of autonomous prey selection. */
@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class EvolutionHost26GameTest {
    private static final String DATA="BlacklightNativeInfection";
    private static final double FRACTION=.375;
    private record Meal(UUID id,TissueSubject.Donor donor,EvolutionGain gain){}
    private static final class Fixture {
        final GameTestHelper h;
        final List<Mob> all=new ArrayList<>();
        final boolean nativeActor;
        Fixture(GameTestHelper h,boolean nativeActor){this.h=h;this.nativeActor=nativeActor;}
        void check(boolean ok,String message){
            h.assertTrue(ok,(nativeActor?"preserved":"converted")+" "+message);
        }
        void near(double actual,double expected,String label){
            check(Double.isFinite(actual)&&Math.abs(actual-expected)<.0005,label+" expected "+expected+" got "+actual);
        }
        Mob create(boolean preserved){
            Mob m=preserved?EntityType.COW.create(h.getLevel()):ModEntities.INFECTED_HOST.get().create(h.getLevel());
            all.add(m);
            var origin=h.absolutePos(BlockPos.ZERO);
            m.setPos(origin.getX()+4.5,170,origin.getZ()+4.5);
            m.setNoAi(true);
            m.setNoGravity(true);
            return m;
        }
        Mob mature(boolean preserved,TissueCore core,int id){
            var mob=create(preserved);
            // Distinct entity identities with the same primary quality seed isolate repeat gains.
            mob.setUUID(new UUID(62800L^id,17200L^id));
            var tag=new CompoundTag();
            if(preserved){
                check(BlacklightInfectionSystem.infect(mob,null),"fixture infection refused");
                tag.putLong("Age",72000);
                tag.putString("Core",core.key());
                mob.getPersistentData().put(DATA,tag);
            }else{
                var host=(BlacklightInfectedHost)mob;
                host.inherit(EntityType.SHEEP.create(h.getLevel()),false);
                host.saveWithoutId(tag);
                tag.getCompound("BlacklightHost").putString("NativeCore",core.key());
                tag.putLong("BlacklightTissueAge",72000);
                host.readAdditionalSaveData(tag);
            }
            refresh(mob);
            var subject=TissueSubject.of(mob);
            check(subject!=null&&subject.age()==72000&&subject.core()==core,"fixture missing mature "+core);
            return mob;
        }
        void refresh(Mob mob){
            if(mob instanceof BlacklightInfectedHost host)host.advanceTissue(0);
            else NativeInfection.tick(mob,h.getLevel());
        }
        Meal snapshot(int id){
            var mob=mature(!nativeActor,TissueCore.HEART,id);
            mob.getAttribute(Attributes.ARMOR_TOUGHNESS).setBaseValue(10);
            var standard=EvolutionLedger.quote(mob);
            var expected=EvolutionLedger.competitionQuote(mob);
            near(expected.health(),standard.health()*5,"infected competition receives 25% instead of 5% health");
            check(expected.equals(new EvolutionGain(expected.health(),standard.attack(),standard.armor(),
                    standard.toughness(),standard.regen(),standard.traits())),
                    "competition changed non-health inheritance "+standard+" vs "+expected);
            var snapshot=TissueSubject.of(mob).donor();
            check(snapshot!=null&&snapshot.gain().equals(expected)&&expected.health()>0
                    &&expected.traits().constitution()>0,"donor snapshot lost innate traits "+expected);
            near(expected.toughness(),.2,"two percent of donor toughness");
            // Changing the old donor after capture must not change its frozen receipt.
            mob.getAttribute(Attributes.ARMOR_TOUGHNESS).setBaseValue(0);
            mob.discard();
            return new Meal(mob.getUUID(),snapshot,expected);
        }
        Mob reload(Mob mob,boolean nextStage){
            var saved=new CompoundTag();
            mob.saveWithoutId(saved);
            var copy=create(nativeActor);
            copy.load(saved);
            check(copy.getUUID().equals(mob.getUUID()),"reload rerolled the host identity");
            if(nextStage){
                if(copy instanceof BlacklightInfectedHost host)host.advanceTissue(144000-host.tissueAge());
                else copy.getPersistentData().getCompound(DATA).putLong("Age",144000);
            }
            refresh(copy);
            return copy;
        }
        void verify(Mob mob,long count,EvolutionGain gain,int stage,double toughness){
            var genes=TissueSubject.of(mob).inheritance();
            var view=EvolutionLedger.view(mob);
            check(EvolutionLedger.meals(mob)==count&&genes.meals()==count&&genes.acquiredOrgans()==count,
                    "unexpected receipts / gene meals / acquisitions "+EvolutionLedger.meals(mob)+"/"+genes.meals()+"/"+genes.acquiredOrgans());
            check(EvolutionLedger.gain(mob).equals(gain),"permanent gain differs from the captured quote");
            check(view!=null&&view.meals()==count&&view.stage()==stage&&view.score()>0&&Double.isFinite(view.score()),
                    "stale synchronized projection "+view);
            check(view.quality()==OrganQuality.forSeed(TissueOrgans.seed(mob.getUUID()),TissueCore.MUSCLE).ordinal(),
                    "native quality changed on projection or reload");
            near(view.traits().constitution(),gain.traits().constitution(),"unintegrated heart already counted as a second trait");
            near(mob.getAttributeValue(Attributes.ARMOR_TOUGHNESS),toughness+gain.toughness(),"real armor toughness");
            near(mob.getHealth()/mob.getMaxHealth(),FRACTION,"health fraction");
            check(!genes.qualified(),"two receipts met the six-meal gate");
        }
        void exercise(){
            var actor=mature(nativeActor,TissueCore.MUSCLE,1);
            actor.setHealth((float)(actor.getMaxHealth()*FRACTION));
            double health=CombatScale.originalMaximum(actor);
            double toughness=actor.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
            var a=snapshot(2);
            var b=snapshot(3);
            var subject=TissueSubject.of(actor);
            check(subject.inherit(a.id(),a.donor()),"first valid meal was rejected");
            verify(actor,1,a.gain(),4,toughness);
            near(CombatScale.originalMaximum(actor),health+a.gain().totalHealth(),"first absolute health gain");
            check(!subject.inherit(a.id(),a.donor()),"consecutive duplicate accepted");
            verify(actor,1,a.gain(),4,toughness);
            check(subject.inherit(b.id(),b.donor()),"second genuine donor rejected");
            var total=a.gain().plus(b.gain());
            check(a.gain().equals(b.gain()),"equal source fixtures yielded different quotes");
            refresh(actor);
            verify(actor,2,total,4,toughness);
            near(CombatScale.originalMaximum(actor),health+total.totalHealth(),"two linear health gains");
            var organ=subject.inheritance().organ(TissueCore.HEART);
            check(organ!=null&&organ.pending()>0&&organ.integrated()==0,"pending organ was lost or instantly activated");
            var copy=reload(actor,false);
            verify(copy,2,total,4,toughness);
            near(copy.getMaxHealth(),actor.getMaxHealth(),"maximum after full NBT load");
            check(!TissueSubject.of(copy).inherit(a.id(),a.donor()),"interleaved A/B/save/A replay accepted");
            check(!EvolutionLedger.accept(copy,b.id(),b.gain()),"ledger accepted second receipt after reload");
            verify(copy,2,total,4,toughness);
            check(organ.equals(TissueSubject.of(copy).inheritance().organ(TissueCore.HEART)),
                    "replay affected organ strength or donor grade");
            var older=reload(copy,true);
            verify(older,2,total,5,toughness);
            check(older.getMaxHealth()>copy.getMaxHealth(),"higher stage did not affect live health");
            var stable=reload(older,false);
            for(int i=0;i<3;i++)refresh(stable);
            verify(stable,2,total,5,toughness);
            near(stable.getMaxHealth(),older.getMaxHealth(),"repeated age projection compounded maximum health");
        }
    }
    private static void run(GameTestHelper h,boolean preserved){
        var f=new Fixture(h,preserved);
        var old=InfectionEcologyConfig.PRESERVE.get();
        InfectionEcologyConfig.PRESERVE.set(List.of("minecraft:cow"));
        try{f.exercise();}
        finally{
            for(var m:f.all)if(!m.isRemoved())m.discard();
            InfectionEcologyConfig.PRESERVE.set(old);
        }
        h.succeed();
    }
    @GameTest(template="wall_test",batch="r26_converted_receipts")
    public static void convertedHostKeepsNativeDonorRewardsOnceAcrossGrowth(GameTestHelper h){run(h,false);}
    @GameTest(template="wall_test",batch="r26_native_receipts")
    public static void nativeHostKeepsConvertedDonorRewardsOnceAcrossGrowth(GameTestHelper h){run(h,true);}
    @GameTest(template="wall_test",batch="r26_foreign_modifiers")
    public static void foreignMultipliersAffectNativeBaselineOnceAndDoNotEnterConvertedQuotes(GameTestHelper h){
        var f=new Fixture(h,true);
        var old=InfectionEcologyConfig.PRESERVE.get();
        InfectionEcologyConfig.PRESERVE.set(List.of("minecraft:cow"));
        try{
            var total=new AttributeModifier(ResourceLocation.fromNamespaceAndPath("fixture","health_total"),1,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
            var base=new AttributeModifier(ResourceLocation.fromNamespaceAndPath("fixture","health_base"),.5,
                    AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
            var attack=new AttributeModifier(ResourceLocation.fromNamespaceAndPath("fixture","attack_total"),1,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
            var cow=f.create(true);
            var health=cow.getAttribute(Attributes.MAX_HEALTH);
            health.setBaseValue(10);
            health.addTransientModifier(total);
            health.addTransientModifier(base);
            f.near(cow.getMaxHealth(),30,"foreign health baseline");
            f.check(BlacklightInfectionSystem.infect(cow,null),"preserved cow infection failed");
            // The existing infection effect adds six before foreign multipliers. This is part of
            // the active combat baseline, not a donor reward. The two foreign multipliers survive.
            f.near(cow.getMaxHealth(),(10+6)*1.5*2,"active infection and foreign baseline");
            cow.setHealth((float)(cow.getMaxHealth()*FRACTION));
            var data=new CompoundTag();
            data.putString("Core",TissueCore.MUSCLE.key());
            data.putInt("Nutrition",0); // Isolate projection from ordinary paid healing after 20 ticks.
            cow.getPersistentData().put(DATA,data);
            f.refresh(cow);
            f.check(NativeInfection.age(cow)<6000&&EvolutionLedger.view(cow).stage()==0,"expected a new host");
            double initial=InfectionStatScaling.health((10+6)*1.5*2,InfectionStatScaling.rules());
            f.near(cow.getMaxHealth(),initial,"infection applied the foreign multiplier twice");
            var meal=new EvolutionGain(5,0,0,0,0,EvolutionTraits.EMPTY);
            f.check(EvolutionLedger.accept(cow,new UUID(26,77),meal),"fixed health receipt rejected");
            f.near(cow.getMaxHealth(),initial+5,"five permanent health points with two multipliers");
            cow.tickCount+=20;
            f.refresh(cow);
            double maturation=1.8*TissueGrowth.progress(EvolutionLedger.stats(cow).age());
            f.near(cow.getMaxHealth(),initial*(1+maturation)+5,"refresh compounded foreign multipliers");
            f.near(cow.getHealth()/cow.getMaxHealth(),FRACTION,"native health fraction after receipt");
            f.near(health.getBaseValue(),10,"foreign base value changed");
            f.check(health.getModifier(total.id())==total&&health.getModifier(base.id())==base,
                    "native modifiers were removed or replaced");
            f.check(EvolutionLedger.meals(cow)==1&&EvolutionLedger.gain(cow).equals(meal),"wrong permanent receipt");

            // The two living donors differ only in transient effects at the time of conversion.
            var ordinary=EntityType.ZOMBIE.create(h.getLevel());
            var enhanced=EntityType.ZOMBIE.create(h.getLevel());
            f.all.add(ordinary);
            f.all.add(enhanced);
            for(Mob donor:List.of(ordinary,enhanced)){
                donor.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20);
                donor.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(12);
            }
            enhanced.getAttribute(Attributes.MAX_HEALTH).addTransientModifier(total);
            enhanced.getAttribute(Attributes.MAX_HEALTH).addTransientModifier(base);
            enhanced.getAttribute(Attributes.ATTACK_DAMAGE).addTransientModifier(attack);
            f.near(enhanced.getMaxHealth(),60,"transient donor health fixture");
            f.near(enhanced.getAttributeValue(Attributes.ATTACK_DAMAGE),24,"transient donor attack fixture");
            for(Mob prey:List.of(ordinary,enhanced)){
                f.check(TissueSubject.of(prey)==null,"ordinary prey unexpectedly has tissue");
                var standard=EvolutionLedger.quote(prey);
                f.near(standard.health(),1,"ordinary prey gives five percent of 20 base health");
                f.check(EvolutionLedger.competitionQuote(prey).equals(standard),
                        "ordinary prey received the infected competition multiplier");
            }
            var a=(BlacklightInfectedHost)f.create(false);
            var b=(BlacklightInfectedHost)f.create(false);
            a.inherit(ordinary,false);
            b.inherit(enhanced,false);
            f.refresh(a);
            f.refresh(b);
            var clean=EvolutionLedger.quote(a);
            var buffed=EvolutionLedger.quote(b);
            f.check(clean.health()>0&&clean.attack()>0,"converted donor produced no quote");
            f.check(clean.equals(buffed),"temporary effects entered permanent inheritance "+clean+" vs "+buffed);
        }finally{
            for(var m:f.all)if(!m.isRemoved())m.discard();
            InfectionEcologyConfig.PRESERVE.set(old);
        }
        h.succeed();
    }

}
