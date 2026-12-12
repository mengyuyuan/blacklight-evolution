package com.codex.blacklight.gametest;

import com.codex.blacklight.infection.*;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.registry.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.effect.MobEffects;
import net.neoforged.neoforge.gametest.*;
import java.util.UUID;
import static com.codex.blacklight.infection.TissueAdaptationState.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class RemodelGameTest {
    private static UUID adult(boolean elite){
        for(int i=1;i<10000;i++){var id=new UUID(0x52424012aL,i);if(rare(id)==elite)return id;}
        throw new AssertionError();
    }
    private static BlacklightInfectedHost spawn(GameTestHelper h,boolean elite){
        var host=ModEntities.INFECTED_HOST.get().create(h.getLevel());
        host.setUUID(adult(elite));host.inherit(EntityType.WOLF.create(h.getLevel()),false);
        var tag=new CompoundTag();host.saveWithoutId(tag);tag.getCompound("BlacklightHost").putString("NativeCore",TissueCore.MUSCLE.key());
        tag.putInt("BlacklightTissueNutrition",1500);host.readAdditionalSaveData(tag);
        var pos=h.absolutePos(BlockPos.ZERO);
        host.setPos((pos.getX()&~15)+7,152,(pos.getZ()&~15)+6);
        host.setPersistenceRequired();host.setNoGravity(true);host.setNoAi(true);
        host.advanceTissue(52000);host.refreshDimensions();host.setHealth(host.getMaxHealth());
        return host;
    }
    private static void tick(BlacklightInfectedHost host,int count){
        for(int i=0;i<count;i++){host.setDeltaMovement(Vec3.ZERO);host.tick();}
    }
    @GameTest(template="wall_test",timeoutTicks=40,batch="r24_donors")
    public static void sameWolfAdaptsToActuallyIntegratedPrey(GameTestHelper h){
        String[] diets={"rabbit","cow","squid","spider"};
        Trait[] outcomes={Trait.RUSH,Trait.CRUSH,Trait.GRIP,Trait.VENOM};
        TissueCore[] cores={TissueCore.TENDON,TissueCore.CLUB,TissueCore.TONGUE,TissueCore.CNIDOCYTE};
        for(int i=0;i<diets.length;i++){
            var host=spawn(h,false);
            try {
                host.inheritTissue(new UUID(93,1),TissueInheritance.EMPTY,382,84000,1,TissueCore.MUSCLE,"minecraft:"+diets[i]);
                h.assertTrue(!host.adaptation().active()&&host.organPower(cores[i])==0,"undigested donor granted active skill");
                host.fastForwardTissue(4500);
                h.assertTrue(!host.adaptation().active(),"skipping time forged activity");
                tick(host,20);
                var form=host.adaptation();
                h.assertTrue(form.trait()==outcomes[i]&&form.stage()==3&&form.donor().equals("minecraft:"+diets[i])&&host.organPower(cores[i])>0,
                        "donor "+diets[i]+" failed "+form+" genes="+host.tissueInheritance().sources().size()+" busy="+TissueDevelopment.integrating(host.tissueInheritance()));
                h.assertTrue(host.tissueInheritance().meals()==1&&host.tissueInheritance().acquiredOrgans()==1,"adaptation created extra meals");
                var data=new CompoundTag();host.saveWithoutId(data);
                var copy=ModEntities.INFECTED_HOST.get().create(h.getLevel());copy.load(data);
                try{
                    h.assertTrue(copy.adaptation().equals(form)&&copy.getUUID().equals(host.getUUID()),"reload changed phenotype");
                    h.assertTrue(form.progress(h.getLevel().getGameTime(),0)<.1F,"no molt at commitment");
                    tick(copy,20);
                    h.assertTrue(copy.adaptation().equals(form),"load duplicated molt");
                }finally{copy.discard();}
            }finally{host.discard();}
        }
        h.succeed();
    }
    @GameTest(template="wall_test",timeoutTicks=165,batch="r24_ranged")
    public static void acceptedRangedHitsProduceRealLivingPlateAndMitigation(GameTestHelper h){
        var host=spawn(h,false);
        var level=h.getLevel();var shooter=EntityType.HUSK.create(level);shooter.setNoAi(true);
        shooter.setPos(host.position().add(0,0,6));host.setYBodyRot(0);
        var arrow=EntityType.ARROW.create(level);arrow.setOwner(shooter);
        arrow.setPos(host.position().add(0,.54*host.getBbHeight(),.7));arrow.setDeltaMovement(0,0,-1);
        var hit=host.damageSources().arrow(arrow,shooter);
        host.setInvulnerable(true);host.hurt(hit,2);host.setInvulnerable(false);
        var seed=new CompoundTag();host.saveWithoutId(seed);
        h.assertTrue(seed.getCompound(TissueRemodeling.MEMORY).getInt("Shots")==0,"rejected hit learned armor");
        h.assertTrue(!host.defenseProfile().active(),"fixture started armored");
        for(int i=0;i<4;i++){
            int n=i;
            h.runAfterDelay(1+i*22,()->{
                host.invulnerableTime=0;host.setHealth(host.getMaxHealth());host.setYBodyRot(0);
                h.assertTrue(host.hurt(hit,2.25F),"arrow "+n+" rejected");
                var saved=new CompoundTag();host.saveWithoutId(saved);
                h.assertTrue(saved.getCompound(TissueRemodeling.MEMORY).getInt("Shots")==n+1,"lost receipt "+n);
            });
        }
        h.runAfterDelay(73,()->{
            try{
                tick(host,20);
                h.assertTrue(host.adaptation().armored()&&host.adaptation().branch()==2&&host.defenseProfile().active(),"no defense after real arrows");
                host.setYBodyRot(0);
                arrow.setPos(host.position().add(0,.54*host.getBbHeight(),.7));
                var reduced=TissueDefenseSystem.incoming(host,hit,10);
                h.assertTrue(reduced.damage()<8&&reduced.damage()>2,"missing directional mitigation "+reduced);
                host.invulnerableTime=0;host.setHealth(host.getMaxHealth());host.hurt(hit,2);
                h.assertTrue(host.defense().integrity(TissueCore.NACRE)<1,"accepted impact did not wear living plate");
                h.succeed();
            }finally{host.discard();shooter.discard();arrow.discard();}
        });
    }
    @GameTest(template="wall_test",timeoutTicks=90,batch="r24_rare")
    public static void eliteBoneAndPaidSiphonArePersistentAndDoNotStack(GameTestHelper h){
        var host=spawn(h,true);tick(host,20);
        var target=EntityType.HUSK.create(h.getLevel());target.setPos(host.position().add(1,0,0));
        h.assertTrue(host.adaptation().elite()&&host.organPower(TissueCore.BLADE)>0,"rare skeleton missing");
        h.runAfterDelay(66,()->{
            try{
                host.setHealth(host.getMaxHealth()*.55F);
                float hp=host.getHealth();int food=host.tissueNutrition();
                TissueRemodeling.onContact(host,target,TissueCore.BLADE);
                h.assertTrue(host.getHealth()>hp&&target.hasEffect(MobEffects.WEAKNESS)&&host.tissueNutrition()==food-2,"elite siphon did not settle");
                var saved=new CompoundTag();host.saveWithoutId(saved);var copy=ModEntities.INFECTED_HOST.get().create(h.getLevel());copy.load(saved);
                int reserve=copy.tissueNutrition();
                TissueRemodeling.onContact(copy,target,TissueCore.BLADE);
                h.assertTrue(copy.tissueNutrition()==reserve&&copy.adaptation().equals(host.adaptation()),"reload reset siphon cooldown");copy.discard();
                h.succeed();
            }finally{host.discard();target.discard();}
        });
    }
}
