package com.codex.blacklight.gametest;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.*;
import com.codex.blacklight.registry.ModEntities;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import static com.codex.blacklight.infection.TissueCore.*;

/** Real damage and world time, with detached hosts to isolate the cost of
 * each specialist from hunger, unrelated targets, and random movement.
 * Vanilla baseTick advances fluid contact, effects and damage immunity. */
@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class Specialized25GameTest {
    private static final class Scene {
        final GameTestHelper h;
        final ServerLevel level;
        final BlockPos origin;
        final Difficulty difficulty;
        final List<Mob> actors=new ArrayList<>();
        final Map<BlockPos,BlockState> blocks=new LinkedHashMap<>();
        int tick;
        boolean closed;
        Scene(GameTestHelper h){
            this.h=h;level=h.getLevel();difficulty=level.getDifficulty();
            var p=h.absolutePos(BlockPos.ZERO);
            origin=new BlockPos((p.getX()&~15)+8,206,(p.getZ()&~15)+8);
            if(difficulty==Difficulty.PEACEFUL)level.getServer().setDifficulty(Difficulty.NORMAL,true);
        }
        void check(boolean ok,String reason){h.assertTrue(ok,"specialized t="+tick+" "+reason);}
        void put(int x,int y,int z,net.minecraft.world.level.block.Block block){
            var p=origin.offset(x,y,z);blocks.putIfAbsent(p,level.getBlockState(p));level.setBlock(p,block.defaultBlockState(),2);
        }
        void pool(){
            for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)for(int y=-1;y<=1;y++)
                put(x,y,z,y==-1||Math.abs(x)==2||Math.abs(z)==2?Blocks.GLASS:Blocks.WATER);
        }
        BlacklightInfectedHost host(int dy,TissueCore... cores){
            var m=ModEntities.INFECTED_HOST.get().create(level);actors.add(m);
            m.inherit(EntityType.PIG.create(level),false);
            var tag=new CompoundTag();m.saveWithoutId(tag);
            tag.getCompound("BlacklightHost").putString("NativeCore",MUSCLE.key());
            var genes=new EnumMap<TissueCore,TissueInheritance.Organ>(TissueCore.class);
            for(var core:cores)genes.put(core,new TissueInheritance.Organ(82,0,0,0,0,402L));
            tag.put("BlacklightTissueInheritance",TissueInheritanceCodec.write(new TissueInheritance(genes,0,0,false,null,2)));
            tag.putLong("BlacklightTissueAge",48001);tag.putInt("BlacklightTissueNutrition",80);
            m.readAdditionalSaveData(tag);m.setNoAi(false);m.setNoGravity(true);
            m.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(origin.above(dy)));m.setOnGround(true);
            m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(160);m.setHealth(m.getMaxHealth());
            m.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
            // Measure the organ multiplier in isolation. Seed-dependent vanilla armor applies
            // a nonlinear reduction after the multiplier, so health-loss ratios otherwise drift.
            var armor=m.getAttribute(Attributes.ARMOR);
            for(var modifier:List.copyOf(armor.getModifiers()))armor.removeModifier(modifier);
            armor.setBaseValue(0);
            check(m.getArmorValue()==0,"armor must not mask the organ ratio");
            m.setYRot(0);m.setYHeadRot(0);m.yBodyRot=0;
            m.tickCount=Math.floorMod(-m.getId(),20);
            for(var c:cores)check(m.organPower(c)>0,"fixture missing "+c);
            return m;
        }
        Mob enemy(BlacklightInfectedHost m,double offset){
            var foe=EntityType.PIG.create(level);actors.add(foe);foe.setNoAi(true);foe.setNoGravity(true);
            foe.getAttribute(Attributes.MAX_HEALTH).setBaseValue(160);foe.setHealth(foe.getMaxHealth());
            foe.setPos(m.position().add(0,0,offset));return foe;
        }
        float hit(BlacklightInfectedHost m,Mob foe,float amount){
            float before=m.getHealth();
            boolean accepted=m.hurt(foe.damageSources().mobAttack(foe),amount);
            check(accepted&&m.isAlive()&&m.getHealth()<before,"damage not accepted "+before+" -> "+m.getHealth());
            return before-m.getHealth();
        }
        void sample(BlacklightInfectedHost m){
            m.tickCount+=20;TissueSpecialized.tick(m);
        }
        CompoundTag ledger(Mob m){return m.getPersistentData().getCompound("BlacklightSpecialization");}
        void paid(BlacklightInfectedHost m,int cost,TissueCore c){
            check(m.tissueNutrition()==80-cost,c+" expected cost "+cost+" left "+m.tissueNutrition());
        }
        void run(int end,java.util.function.IntConsumer step){
            for(int t=1;t<=end;t++){
                int age=t;
                h.runAfterDelay(age,()->{
                    if(closed)return;
                    try{
                        tick=age;
                        for(var m:actors)if(m.level().getEntity(m.getId())!=m&&!m.isRemoved())m.baseTick();
                        step.accept(age);
                        if(age==end){close();h.succeed();}
                    }catch(RuntimeException|Error ex){close();throw ex;}
                });
            }
        }
        void close(){
            if(closed)return;
            closed=true;
            for(var m:actors){TissueSpecialized.clear(m);m.discard();}
            var keys=new ArrayList<>(blocks.keySet());Collections.reverse(keys);
            for(var p:keys)level.setBlock(p,blocks.get(p),2);
            if(difficulty==Difficulty.PEACEFUL)level.getServer().setDifficulty(difficulty,true);
        }
    }
    private static void scene(GameTestHelper h,java.util.function.Consumer<Scene> body){
        var s=new Scene(h);
        try{body.accept(s);}catch(RuntimeException|Error ex){s.close();throw ex;}
    }

    @GameTest(template="wall_test",timeoutTicks=125,batch="r25_surface")
    public static void filmCurlCamouflageQuillsAndSpecificImmuneMemory(GameTestHelper h){
        scene(h,s->{
            s.pool();
            var film=s.host(0,MUCUS_SHEATH);var striker=s.enemy(film,1.2);
            var curl=s.host(6,ROLLING_SHIELD);var pursuer=s.enemy(curl,1.3);
            var stealth=s.host(12,CHROMATOPHORE);var spotter=s.enemy(stealth,1.3);
            var spikes=s.host(18,QUILL_FIELD);var foe=s.enemy(spikes,1.25);
            var memory=s.host(24,THYMIC_ORGAN);var familiar=s.enemy(memory,1.3);var stranger=s.enemy(memory,-1.3);
            float[] damage=new float[5];
            s.run(88,t->{
                if(t==1){
                    s.check(film.isInWater(),"film needs a real bath");
                    s.sample(film);s.paid(film,2,MUCUS_SHEATH);
                    damage[0]=s.hit(film,striker,6);
                    s.check(striker.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)&&!s.ledger(film).contains("Film"),"film did not transfer");
                    damage[1]=s.hit(curl,pursuer,6);s.paid(curl,3,ROLLING_SHIELD);
                    s.check(TissueSpecialized.curled(curl)&&TissueSpecialized.pulse(curl)==ROLLING_SHIELD,"curl or pulse not active");
                    curl.setDeltaMovement(.25,0,0);TissueSpecialized.tick(curl);
                    s.check(curl.getDeltaMovement().x<.05,"curl did not brace");
                    s.hit(spikes,foe,5);s.paid(spikes,0,QUILL_FIELD);
                    s.check(foe.getHealth()==foe.getMaxHealth(),"forward contact hit rear quills");
                    damage[2]=s.hit(memory,familiar,6);
                }
                if(t==14){
                    float plain=s.hit(film,striker,6);
                    s.check(Math.abs(damage[0]/plain-.75)<.03,"single-use film "+damage[0]+" vs "+plain);
                    float covered=s.hit(curl,pursuer,6);
                    s.check(Math.abs(covered/damage[1]-.56)<.03,"curl mitigation "+covered+" vs "+damage[1]);
                    s.paid(curl,3,ROLLING_SHIELD);
                    foe.setPos(spikes.position().add(0,0,-1.25));
                    s.hit(spikes,foe,5);s.paid(spikes,1,QUILL_FIELD);
                    damage[3]=foe.getHealth();s.check(damage[3]<foe.getMaxHealth(),"no rear quill damage");
                    s.hit(memory,familiar,6);s.paid(memory,0,THYMIC_ORGAN);
                }
                if(t==27){
                    s.hit(spikes,foe,5);s.paid(spikes,1,QUILL_FIELD);
                    s.check(foe.getHealth()==damage[3],"quill cooldown bypass");
                    s.hit(memory,familiar,6);s.paid(memory,2,THYMIC_ORGAN);
                    s.sample(film);s.paid(film,2,MUCUS_SHEATH);
                }
                if(t==40){
                    s.check(!TissueSpecialized.curled(curl)&&TissueSpecialized.pulse(curl)==null,"curl did not expire");
                    s.check(Math.abs(s.hit(curl,pursuer,6)-damage[1])<.03&&!TissueSpecialized.curled(curl),"curl rearmed early");
                    damage[4]=s.hit(memory,familiar,6);
                    s.check(Math.abs(damage[4]/damage[2]-.85)<.03,"no learned protection");
                }
                if(t==54){
                    s.check(Math.abs(s.hit(memory,stranger,6)-damage[2])<.03,"protection leaked to another foe");
                    s.hit(spikes,foe,5);s.paid(spikes,2,QUILL_FIELD);
                    s.check(foe.getHealth()<damage[3],"quills never recovered");
                }
                if(t==70){
                    s.sample(film);s.paid(film,4,MUCUS_SHEATH);
                    s.sample(stealth);s.paid(stealth,1,CHROMATOPHORE);
                    s.check(TissueSpecialized.concealed(stealth),"still body failed to conceal");
                    stealth.setDeltaMovement(.1,0,0);s.check(!TissueSpecialized.concealed(stealth),"concealment while moving");
                    stealth.setDeltaMovement(Vec3.ZERO);s.hit(stealth,spotter,3);
                    s.check(!s.ledger(stealth).contains("Conceal"),"hit did not break camouflage");
                }
                if(t==88)s.check(!TissueSpecialized.concealed(stealth),"camouflage returned after hit");
            });
        });
    }

    @GameTest(template="wall_test",timeoutTicks=130,batch="r25_filter")
    public static void metabolismRespondsToFluidWasteColdAndActualEffects(GameTestHelper h){
        scene(h,s->{
            s.pool();var wet=s.host(0,NEPHRIC_FILTER,MALPIGHIAN_TUBULE,SALT_GLAND);
            var dry=s.host(7,NEPHRIC_FILTER,MALPIGHIAN_TUBULE);
            for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)s.put(x,10,z,Blocks.STONE);
            var detox=s.host(13,HEPATIC_LOBE,LYMPH_NODE_CHAIN);
            var cold=s.host(18,COUNTERCURRENT_RETE);
            var surge=s.host(23,ADRENAL_COMPLEX);var prey=s.enemy(surge,1.3);
            // Persisted salt burden. Fresh water removes four first, the gland
            // must then dispose of the excess. No biome or weather override.
            var brine=new CompoundTag();brine.putInt("Salt",14);wet.getPersistentData().put("BlacklightSpecialization",brine);
            wet.setTarget(s.enemy(wet,1.3));dry.setTarget(s.enemy(dry,1.3));surge.setTarget(prey);
            s.run(102,t->{
                if(t==1){
                    s.check(wet.isInWater()&&!dry.isInWaterOrRain(),"wet and dry chambers");
                    detox.addEffect(new MobEffectInstance(MobEffects.POISON,300));
                    detox.addEffect(new MobEffectInstance(MobEffects.HUNGER,300));
                    detox.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,300));
                    s.sample(detox);s.paid(detox,3,HEPATIC_LOBE);
                    s.check(!detox.hasEffect(MobEffects.POISON)&&!detox.hasEffect(MobEffects.HUNGER)
                            &&detox.hasEffect(MobEffects.WEAKNESS),"detox effects not selective");
                    cold.setTicksFrozen(110);s.sample(cold);s.paid(cold,1,COUNTERCURRENT_RETE);
                    s.check(cold.getTicksFrozen()==56,"incorrect heat exchange");
                    surge.setHealth(surge.getMaxHealth()*.45F);s.sample(surge);s.paid(surge,3,ADRENAL_COMPLEX);
                    s.check(surge.hasEffect(MobEffects.MOVEMENT_SPEED)&&surge.hasEffect(MobEffects.DAMAGE_BOOST),"no stress burst");
                }
                if(t<=61&&(t-1)%20==0){
                    s.sample(wet);s.sample(dry);
                    if(t==1){s.paid(wet,1,SALT_GLAND);s.check(s.ledger(wet).getInt("Salt")==2,"salt burden");}
                    if(t==61){
                        s.paid(wet,2,NEPHRIC_FILTER);s.paid(dry,1,MALPIGHIAN_TUBULE);
                        s.check(s.ledger(wet).getInt("Waste")==0&&s.ledger(dry).getInt("Waste")==0
                                &&s.ledger(wet).contains(NEPHRIC_FILTER.id)&&!s.ledger(wet).contains(MALPIGHIAN_TUBULE.id)
                                &&s.ledger(dry).contains(MALPIGHIAN_TUBULE.id)&&!s.ledger(dry).contains(NEPHRIC_FILTER.id),"wrong excretion route");
                    }
                }
                if(t==21){
                    detox.addEffect(new MobEffectInstance(MobEffects.POISON,100));
                    detox.addEffect(new MobEffectInstance(MobEffects.HUNGER,100));s.sample(detox);
                    s.check(detox.hasEffect(MobEffects.POISON)&&detox.hasEffect(MobEffects.HUNGER),"detox recovery bypass");
                    cold.setTicksFrozen(110);s.sample(cold);s.check(cold.getTicksFrozen()==110,"heat recovery bypass");
                }
                if(t==81){
                    s.sample(surge);s.paid(surge,3,ADRENAL_COMPLEX);
                    s.check(!surge.hasEffect(MobEffects.MOVEMENT_SPEED)&&!surge.hasEffect(MobEffects.DAMAGE_BOOST)
                            &&surge.hasEffect(MobEffects.MOVEMENT_SLOWDOWN),"missing post-burst cost");
                }
            });
        });
    }

    @GameTest(template="wall_test",timeoutTicks=204,batch="r25_repair")
    public static void lossMarrowRegrowthAndMoltNeedRealInjuryAndRest(GameTestHelper h){
        scene(h,s->{
            var broken=s.host(6,AUTOTOMY_RING,HEMATOPOIETIC_MARROW,BLASTEMA_NICHE);
            var foe=s.enemy(broken,1.2);
            var molt=s.host(12,ECDYSIAL_COMPLEX);var enemy=s.enemy(molt,-1.3);
            float[] hp={0};
            s.run(175,t->{
                if(t==1){
                    broken.setHealth(broken.getMaxHealth()*.4F);
                    s.hit(broken,foe,4);s.paid(broken,6,AUTOTOMY_RING);
                    s.check(s.ledger(broken).getInt("Lost")==6&&broken.getDeltaMovement().z<-.25
                            &&broken.hasEffect(MobEffects.MOVEMENT_SPEED),"loss did not trigger escape");
                    hp[0]=broken.getHealth();s.sample(broken);s.paid(broken,7,HEMATOPOIETIC_MARROW);
                    s.check(s.ledger(broken).getInt("Blood")==2&&broken.getHealth()==hp[0],"marrow skipped quiet interval");
                    s.hit(molt,enemy,4);
                }
                if(t==21){
                    s.sample(broken);s.check(broken.getHealth()==hp[0],"regrowth before quiet interval");
                }
                if(t==70){
                    s.sample(broken);s.paid(broken,8,BLASTEMA_NICHE);
                    s.check(broken.getHealth()>hp[0]&&broken.getHealth()<=hp[0]+4.01F
                            &&s.ledger(broken).getInt("Blood")==1&&s.ledger(broken).getInt("Lost")==5,"no paid partial replacement "
                            +hp[0]+" to "+broken.getHealth()+" maximum="+broken.getMaxHealth()+" units="
                            +com.codex.blacklight.power.CombatScale.units(broken)+" ledger="+s.ledger(broken));
                    hp[0]=broken.getHealth();
                }
                if(t==90){s.sample(broken);s.check(broken.getHealth()==hp[0],"regrowth recovery bypass");}
                if(t>=70&&t<=150&&(t-70)%20==0){
                    s.sample(molt);
                    if(t<150)s.check(s.ledger(molt).getInt("Wound")>0&&!molt.hasEffect(MobEffects.DAMAGE_RESISTANCE),"premature molt");
                    else{
                        s.paid(molt,5,ECDYSIAL_COMPLEX);
                        s.check(!s.ledger(molt).contains("Wound")&&molt.hasEffect(MobEffects.DAMAGE_RESISTANCE)
                                &&molt.tissueInheritance().meals()==0,"failed five-sample molt");
                    }
                }
            });
        });
    }

    @GameTest(template="wall_test",timeoutTicks=110,batch="r25_brood")
    public static void broodFeedsARealYoungHostAndOnlyOneDependentBud(GameTestHelper h){
        scene(h,s->{
            for(int x=-4;x<=4;x++)for(int z=-4;z<=4;z++)s.put(x,-1,z,Blocks.STONE);
            var parent=s.host(0,BROOD_POUCH,BUDDING_DISC);
            s.run(72,t->{
                if(t!=70)return;
                var young=ModEntities.INFECTED_HOST.get().create(s.level);s.actors.add(young);
                young.inherit(EntityType.PIG.create(s.level),false);young.setPos(parent.position().add(0,0,3));
                young.spendTissueNutrition(young.tissueNutrition());young.setPersistenceRequired();
                s.check(s.level.addFreshEntity(young),"juvenile admission");
                var rule=s.level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
                boolean before=rule.get();
                try{
                    rule.set(false,s.level.getServer());s.sample(parent);
                    s.paid(parent,0,BROOD_POUCH);s.check(young.tissueNutrition()==0,"ignored spawning rule");
                    rule.set(true,s.level.getServer());parent.setOnGround(true);s.sample(parent);
                    var buds=s.level.getEntitiesOfClass(BlacklightInfectedHost.class,parent.getBoundingBox().inflate(6),
                            m->m.getPersistentData().hasUUID("BlacklightBudFrom")
                                    &&parent.getUUID().equals(m.getPersistentData().getUUID("BlacklightBudFrom")));
                    s.actors.addAll(buds);s.paid(parent,52,BUDDING_DISC);
                    s.check(young.tissueNutrition()==3&&young.hasEffect(MobEffects.DAMAGE_RESISTANCE),"no paid dependent feeding");
                    s.check(buds.size()==1&&buds.get(0).speciesId().equals("minecraft:silverfish")
                            &&buds.get(0).tissueAge()==0&&buds.get(0).tissueInheritance().meals()==0
                            &&buds.get(0).tissueInheritance().acquiredOrgans()==0,"bad bud count or inherited meals");
                    parent.feedApexSpore(100);int supply=parent.tissueNutrition();s.sample(parent);
                    s.check(parent.tissueNutrition()==supply&&s.ledger(parent).getInt("Buds")==1
                            &&s.ledger(parent).getLong(BUDDING_DISC.id)==s.level.getGameTime()+24000,"brood cooldown");
                }finally{rule.set(before,s.level.getServer());}
            });
        });
    }
}
