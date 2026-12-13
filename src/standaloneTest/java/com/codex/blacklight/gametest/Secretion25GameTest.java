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
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static com.codex.blacklight.infection.TissueCore.*;

/** Detached shooters use actual level time, collision and live targets. Their
 * selectors cannot spend reserves or move them before a scheduled assertion. */
@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class Secretion25GameTest {
    private static final class Arena {
        final GameTestHelper h;
        final ServerLevel level;
        final Difficulty original;
        final int x,z;
        final List<Mob> all=new ArrayList<>();
        final Map<BlockPos,BlockState> changed=new LinkedHashMap<>();
        final Map<Integer,List<Runnable>> calls=new HashMap<>();
        boolean closed;
        int age;
        long zero;
        Arena(GameTestHelper helper){
            h=helper;level=h.getLevel();original=level.getDifficulty();
            var origin=h.absolutePos(BlockPos.ZERO);
            x=(origin.getX()&~15)+5;z=(origin.getZ()&~15)+5;
        }
        void check(boolean ok,String label){h.assertTrue(ok,"Secretion at "+age+"t "+label);}
        void place(BlockPos pos,BlockState state){
            if(!changed.containsKey(pos)){
                var old=level.getBlockState(pos);
                check(old.isAir(),"occupied test cell "+pos);changed.put(pos,old);
            }
            level.setBlock(pos,state,2);
        }
        BlacklightInfectedHost source(int y,TissueCore... organs){
            var m=ModEntities.INFECTED_HOST.get().create(level);
            all.add(m);m.inherit(EntityType.PIG.create(level),false);
            var tag=new CompoundTag();m.saveWithoutId(tag);
            tag.getCompound("BlacklightHost").putString("NativeCore",MUSCLE.key());
            var map=new EnumMap<TissueCore,TissueInheritance.Organ>(TissueCore.class);
            for(var organ:organs)map.put(organ,new TissueInheritance.Organ(82,0,0,0,0,325L));
            tag.put("BlacklightTissueInheritance",TissueInheritanceCodec.write(new TissueInheritance(map,0,0,false,null,2)));
            tag.putLong("BlacklightTissueAge",18500);tag.putInt("BlacklightTissueNutrition",70);
            m.readAdditionalSaveData(tag);m.setNoAi(false);m.setNoGravity(true);
            m.setPos(x+.5,y,z+.5);m.setOnGround(true);
            m.tickCount=Math.floorMod(-m.getId(),5);
            for(var organ:organs)check(m.organPower(organ)>0,"fixture lost "+organ);
            return m;
        }
        Mob victim(BlacklightInfectedHost m,double distance){
            var pig=EntityType.PIG.create(level);
            all.add(pig);pig.setNoAi(true);pig.setNoGravity(true);pig.setPersistenceRequired();
            pig.getAttribute(Attributes.MAX_HEALTH).setBaseValue(400);
            pig.setHealth(pig.getMaxHealth());pig.setPos(m.position().add(0,0,distance));
            pig.getPersistentData().putLong(InfectionRules.NEXT_CONTACT_EXPOSURE,Long.MAX_VALUE);
            check(level.addFreshEntity(pig),"prey spawn");m.setTarget(pig);
            check(m.getTarget()==pig&&NativeInfectionCombat.validTarget(m,pig),"prey eligibility");
            return pig;
        }
        void at(int tick,Runnable action){calls.computeIfAbsent(tick,k->new ArrayList<>()).add(action);}
        void sample(BlacklightInfectedHost m,int end){
            TissueSecretion.tick(m);
            for(int n=1;n<=end;n++)at(n,()->{m.tickCount++;TissueSecretion.tick(m);});
        }
        void begin(){
            zero=level.getGameTime();
            if(original==Difficulty.PEACEFUL)level.getServer().setDifficulty(Difficulty.NORMAL,true);
            var dry=source(187,ELECTRIC_ORGAN);var v=victim(dry,3);
            int reserve=dry.tissueNutrition();
            TissueSecretion.tick(dry);
            check(v.getHealth()==v.getMaxHealth()&&dry.tissueNutrition()==reserve,"dry range");
            var wet=source(191,ELECTRIC_ORGAN);var fish=victim(wet,3);
            // Enclose the water before placing it. No spreading into another chamber.
            for(int i=-1;i<=1;i++)for(int j=-1;j<=1;j++)for(int k=-1;k<=4;k++){
                if(i!=0||j<0||k<0||k>3)place(new BlockPos(x+i,191+j,z+k),Blocks.STONE.defaultBlockState());
            }
            for(int j=0;j<=1;j++)for(int k=0;k<=3;k++)place(new BlockPos(x,191+j,z+k),Blocks.WATER.defaultBlockState());
            int charge=wet.tissueNutrition();sample(wet,12);
            check(wet.tissueNutrition()==charge-4&&fish.getHealth()<fish.getMaxHealth(),"continuous water path");
            at(12,()->check(wet.tissueNutrition()==charge-4,"pulse recovery"));
            var silk=source(202,SILK_GLAND,SPINNERET);var tied=victim(silk,4);
            int food=silk.tissueNutrition();
            var root=new BlockPos(x,201,z+4);place(root,Blocks.STONE.defaultBlockState());
            sample(silk,4);
            check(TissueSecretion.tethered(silk,tied)&&TissueSecretion.filament(silk)==0&&silk.tissueNutrition()==food-2,"paid anchored silk");
            place(root,Blocks.AIR.defaultBlockState());
            at(2,()->check(!TissueSecretion.tethered(silk,tied)&&TissueSecretion.filament(silk)==0,"broken root gave a refund"));
            var voidHost=source(208,SILK_GLAND,SPINNERET);var noFloor=victim(voidHost,4);
            TissueSecretion.tick(voidHost);
            check(!TissueSecretion.tethered(voidHost,noFloor)&&TissueSecretion.filament(voidHost)==2,"unanchored silk lost stock");
            var bare=source(214,SPINNERET);var empty=victim(bare,4);
            place(new BlockPos(x,213,z+4),Blocks.STONE.defaultBlockState());
            TissueSecretion.tick(bare);
            check(!TissueSecretion.tethered(bare,empty),"free silk");
            var reactor=source(219,BIPARTITE_REACTOR);var heated=victim(reactor,3);
            int fuel=reactor.tissueNutrition();sample(reactor,18);
            check(reactor.tissueNutrition()==fuel-4&&heated.getHealth()==heated.getMaxHealth(),"reactor prep");
            at(9,()->check(heated.getHealth()==heated.getMaxHealth(),"early release"));
            at(12,()->check(heated.getHealth()<heated.getMaxHealth()&&reactor.tissueNutrition()==fuel-4,"pulse contact"));
            var adhesive=source(226,ADHESIVE_PAPILLA);var stuck=victim(adhesive,3);sample(adhesive,10);
            at(6,()->check(stuck.hasEffect(MobEffects.MOVEMENT_SLOWDOWN),"jet missed stationary prey"));
            at(46,()->check(!stuck.hasEffect(MobEffects.MOVEMENT_SLOWDOWN),"adhesion did not end"));
            var stopped=source(233,ADHESIVE_PAPILLA);var behind=victim(stopped,3);sample(stopped,9);
            place(new BlockPos(x,233,z+1),Blocks.STONE.defaultBlockState());
            place(new BlockPos(x,234,z+1),Blocks.STONE.defaultBlockState());
            at(7,()->check(!behind.hasEffect(MobEffects.MOVEMENT_SLOWDOWN),"jet crossed wall"));
            var ink=source(239,INK_SAC);var observer=victim(ink,4);ink.hurtTime=9;
            TissueSecretion.tick(ink);
            check(TissueSecretion.screened(observer,ink),"ink did not obscure sight");
            at(46,()->check(!TissueSecretion.screened(observer,ink),"ink never dispersed"));
            var mouth=source(245,BLADE,VENOM_GLAND,CORROSIVE_GLAND,ALARM_GLAND);
            var pig=victim(mouth,1.55);
            check(mouth.organAbilities().tryStart(pig)&&mouth.organActionCore()==BLADE,"paid puncture not started");
            int paid=mouth.tissueNutrition();
            int contact=TissueOrganCycle.cycle(BLADE).contact();
            for(int i=1;i<=contact;i++){
                int t=i;
                at(i,()->{
                    BlacklightInfectedHost listener=null;
                    if(t==contact){
                        listener=source(245,MUSCLE);listener.setPos(x+3.5,245,z+.5);
                        check(level.addFreshEntity(listener)&&listener.getTarget()==null,"receiver spawn");
                    }
                    mouth.organAbilities().tick();
                    if(t<contact)check(pig.getHealth()==pig.getMaxHealth()&&!pig.hasEffect(MobEffects.POISON),"early exposure");
                    else{
                        check(pig.getHealth()<pig.getMaxHealth()&&pig.hasEffect(MobEffects.POISON)
                                &&pig.hasEffect(MobEffects.WEAKNESS),"toxic and corrosive effects after actual strike hp="
                                +pig.getHealth()+" marks="+pig.getActiveEffects()+" food="+mouth.tissueNutrition()+"/"+paid
                                +" core="+mouth.organActionCore()+" time="+mouth.organActionElapsed(0)
                                +" sight="+mouth.hasLineOfSight(pig)+" distance="+mouth.distanceTo(pig)
                                +" valid="+NativeInfectionCombat.validTarget(mouth,pig)+" ai="+!mouth.isNoAi()
                                +" poisoned="+pig.hasEffect(MobEffects.POISON)+" weak="+pig.hasEffect(MobEffects.WEAKNESS));
                        check(listener.getTarget()==pig,"compatible listener was not recruited");
                        check(mouth.tissueNutrition()==paid-6,"separate secretion costs");
                        mouth.organAbilities().interrupt();listener.discard();
                    }
                });
            }
            at(48,()->{close();h.succeed();});
        }
        void step(){
            if(closed)return;
            // onEachTick can run immediately on the registration tick.
            // Contact, pressure and ink clocks all read level game time.
            int elapsed=(int)(level.getGameTime()-zero);
            if(elapsed<=age)return;
            age=elapsed;
            var due=calls.remove(age);
            if(due==null)return;
            try{for(var task:due)task.run();}catch(RuntimeException|Error ex){close();throw ex;}
        }
        void close(){
            if(closed)return;closed=true;
            for(var m:all){TissueSecretion.clear(m);m.discard();}
            var keys=new ArrayList<>(changed.keySet());Collections.reverse(keys);
            for(var pos:keys)level.setBlock(pos,changed.get(pos),2);
            if(original==Difficulty.PEACEFUL)level.getServer().setDifficulty(original,true);
        }
    }
    @GameTest(template="wall_test",batch="r25_secretion",timeoutTicks=120)
    public static void nineSecretionsRequireContactChargeAndSupport(GameTestHelper h){
        var a=new Arena(h);
        try{a.begin();h.onEachTick(a::step);}catch(RuntimeException|Error ex){a.close();throw ex;}
    }
}
