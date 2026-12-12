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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static com.codex.blacklight.infection.TissueAdaptationState.*;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class Environment24GameTest {
    private record Contact(BlacklightInfectedHost host,Mob prey,TissueCore core,float hp){}
    private static final class Arena {
        final GameTestHelper h;
        final ServerLevel level;
        final Difficulty difficulty;
        final int x,z;
        final Map<BlockPos,BlockState> old=new LinkedHashMap<>();
        final List<Mob> entities=new ArrayList<>();
        final Map<Habitat,BlacklightInfectedHost> samples=new EnumMap<>(Habitat.class);
        BlockPos cave;
        boolean closed;
        Arena(GameTestHelper h){
            this.h=h;level=h.getLevel();difficulty=level.getDifficulty();
            var origin=h.absolutePos(BlockPos.ZERO);
            x=(origin.getX()&~15)+8;z=(origin.getZ()&~15)+8;
        }
        // Closed chambers. Build the shell before adding any fluid and remove
        // all interior blocks before removing the shell. Only replace air.
        void cell(BlockPos center,BlockState fill){
            for(int pass=0;pass<2;pass++)for(int i=-2;i<=2;i++)for(int j=-1;j<=3;j++)for(int k=-2;k<=2;k++){
                boolean edge=Math.abs(i)==2||Math.abs(k)==2||j==-1||j==3;
                if(edge!=(pass==0))continue;
                var p=center.offset(i,j,k);
                var prior=level.getBlockState(p);
                h.assertTrue(prior.isAir(),"fixture would overwrite non-air at "+p);
                if(edge||!fill.isAir()){
                    old.put(p,prior);
                    level.setBlock(p,edge?Blocks.STONE.defaultBlockState():fill,2);
                }
            }
        }
        void setup(){
            if(difficulty==Difficulty.PEACEFUL)level.getServer().setDifficulty(Difficulty.NORMAL,true);
            int low=Math.min(43,level.getSeaLevel()-12);
            if(Math.abs(h.absolutePos(BlockPos.ZERO).getY()-low)<12)low-=22;
            cave=new BlockPos(x,low,z);
            cell(cave,Blocks.AIR.defaultBlockState());
            cell(new BlockPos(x,146,z),Blocks.WATER.defaultBlockState());
            cell(new BlockPos(x,166,z),Blocks.POWDER_SNOW.defaultBlockState());
            begin(1);
        }
        BlacklightInfectedHost create(ServerLevel world){
            var host=ModEntities.INFECTED_HOST.get().create(world);
            entities.add(host);
            host.inherit(EntityType.PIG.create(world),false);
            var tag=new CompoundTag();host.saveWithoutId(tag);
            tag.getCompound("BlacklightHost").putString("NativeCore",TissueCore.MUSCLE.key());
            tag.putInt("BlacklightTissueNutrition",80);host.readAdditionalSaveData(tag);
            host.setPersistenceRequired();host.setNoAi(true);host.setInvulnerable(true);
            return host;
        }
        void admit(Habitat habitat,BlockPos p){
            var host=create(level);
            host.setPos(p.getBottomCenter());host.setOnGround(true);host.advanceTissue(12500);
            h.assertTrue(level.addFreshEntity(host),"failed to add "+habitat);
            samples.put(habitat,host);
        }
        // GameTestInfo iterates its own callback map on every tick. Scheduling
        // more callbacks into that map inside a running step can invalidate its
        // iterator. Register the driver once and keep follow-ups local to this arena.
        final Map<Integer,List<Runnable>> tasks=new HashMap<>();
        int elapsed;
        void after(int delay,Runnable body){
            if(delay<=0)throw new IllegalArgumentException("A step must advance time");
            tasks.computeIfAbsent(elapsed+delay,t->new ArrayList<>()).add(body);
        }
        void step(){
            if(closed)return;
            var due=tasks.remove(++elapsed);
            if(due==null)return;
            try{
                for(var action:due)if(!closed)action.run();
            }catch(RuntimeException|Error ex){close();throw ex;}
        }
        void begin(int attempt){
            after(2,()->{
                if(level.getBrightness(LightLayer.SKY,cave)>=3||level.canSeeSky(cave)){
                    h.assertTrue(attempt<90,"sealed chamber never darkened; sky="+level.getBrightness(LightLayer.SKY,cave));
                    begin(attempt+1);return;
                }
                admit(Habitat.CAVE,cave);
                admit(Habitat.WATER,new BlockPos(x,146,z));
                admit(Habitat.FROST,new BlockPos(x,166,z));
                // No synthetic exposure credit. The three hosts tick in place
                // for the full 45 real loaded observations.
                int settled=TissueRemodeling.SETTLE*20;
                for(int age=50;age<=settled+100;age+=50)after(age,()->{
                    var swimmer=samples.get(Habitat.WATER);
                    swimmer.setAirSupply(swimmer.getMaxAirSupply());
                });
                after(settled-10,()->samples.forEach((habitat,host)->{
                    var tag=new CompoundTag();host.saveWithoutId(tag);
                    int n=tag.getCompound(TissueRemodeling.MEMORY).getInt(habitat.name());
                    h.assertTrue(n==TissueRemodeling.SETTLE-1&&host.adaptation().habitat()==Habitat.NONE,
                            habitat+" premature/missing adaptation count="+n+" at "+host.position()+" ticks="+host.tickCount
                                    +" water="+host.isInWater()+" powder="+host.isInPowderSnow);
                }));
                after(settled+9,()->samples.forEach(this::check));
                after(settled+82,this::combat);
            });
        }
        void check(Habitat expected,BlacklightInfectedHost host){
            var state=host.adaptation();
            var core=switch(expected){
                case WATER->TissueCore.HYDROSTAT;
                case CAVE->TissueCore.TONGUE;
                default->TissueCore.CLUB;
            };
            int branch=expected==Habitat.CAVE?0:expected==Habitat.WATER?1:2;
            h.assertTrue(state.habitat()==expected&&state.active()&&state.branch()==branch
                    &&host.organPower(core)>0&&host.tissueInheritance().meals()==0&&host.tissueInheritance().organ(core)==null,
                    expected+" failed to express "+core+" without a fabricated meal: "+state);
            var save=new CompoundTag();host.saveWithoutId(save);
            var restored=ModEntities.INFECTED_HOST.get().create(level);
            try{
                restored.load(save);
                h.assertTrue(restored.adaptation().equals(state)&&restored.organPower(core)>0
                        &&restored.getUUID().equals(host.getUUID()),"restore rerolled "+expected);
            }finally{restored.discard();}
        }
        void combat(){
            var cold=samples.get(Habitat.FROST);
            h.assertTrue(cold.adaptation().progress(level.getGameTime(),0)==1,"frost molt still in progress");
            var coldSave=new CompoundTag();cold.saveWithoutId(coldSave);
            cold.discard();
            strike(coldSave,TissueCore.CLUB,198);
            // Use the real Nether dimension predicate on one detached native-size
            // body. Seed 44 prior observations; do not load/modify a Nether arena.
            var nether=level.getServer().getLevel(Level.NETHER);
            h.assertTrue(nether!=null,"missing Nether dimension");
            var ember=create(nether);
            var memory=new CompoundTag();memory.putInt("NETHER",TissueRemodeling.SETTLE-1);
            var result=TissueRemodeling.observe(ember,nether,memory,TissueInheritance.EMPTY,12500,ember.adaptation());
            h.assertTrue(result.habitat()==Habitat.NETHER&&result.branch()==1&&memory.getInt("NETHER")==TissueRemodeling.SETTLE,
                    "real Nether classification failed "+result);
            // Relocate the finished phenotype, without ticking or spawning in the Nether.
            var fireSave=new CompoundTag();ember.saveWithoutId(fireSave);
            fireSave.getCompound("BlacklightHost").put(KEY,result.write());
            after(DURATION+2,()->{
                strike(fireSave,TissueCore.EXTRAORAL,210);
                after(25,()->{close();h.succeed();});
            });
        }
        void strike(CompoundTag save,TissueCore core,int y){
            var host=ModEntities.INFECTED_HOST.get().create(level);
            entities.add(host);host.load(save);host.setPos(x+.5,y,z+.5);host.setNoAi(false);host.setNoGravity(true);
            if(host.tissueAge()<12500)host.advanceTissue(12500);
            var target=EntityType.PIG.create(level);entities.add(target);
            target.setPersistenceRequired();target.setNoAi(true);target.setNoGravity(true);
            target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(500);
            target.setHealth(target.getMaxHealth());target.setPos(host.position().add(0,0,1.55));
            target.getPersistentData().putLong(InfectionRules.NEXT_CONTACT_EXPOSURE,Long.MAX_VALUE);
            h.assertTrue(level.addFreshEntity(target),"target not admitted");
            int food=host.tissueNutrition();
            var cycle=TissueOrganCycle.cycle(core);
            h.assertTrue(host.adaptation().progress(level.getGameTime(),0)==1&&host.organAbilities().tryStart(target)
                    &&host.organActionCore()==core&&host.tissueNutrition()==food-cycle.cost(),
                    "missing paid "+core+" on "+host.adaptation()+" got "+host.organActionCore());
            var check=new Contact(host,target,core,target.getHealth());
            // The shooter stays detached from unrelated target selectors.
            // Advance the actual ability controller once per server game tick.
            for(int i=1;i<=cycle.contact();i++){
                int t=i;after(t,()->{
                    host.organAbilities().tick();
                    if(t<cycle.contact())h.assertTrue(target.getHealth()==check.hp()&&!target.isOnFire()
                            &&target.getTicksFrozen()==0,"premature "+core+" effect at "+t);
                    else{
                        boolean effect=core==TissueCore.CLUB?target.getTicksFrozen()>=60
                                &&target.hasEffect(MobEffects.MOVEMENT_SLOWDOWN):target.getRemainingFireTicks()>=50;
                        h.assertTrue(target.getHealth()<check.hp()&&effect,"missing "+core+" accepted contact or effect at "+t
                                +" hp="+target.getHealth()+" frozen="+target.getTicksFrozen()+" fire="+target.getRemainingFireTicks());
                        host.organAbilities().interrupt();target.discard();
                    }
                });
            }
        }
        void close(){
            if(closed)return;closed=true;tasks.clear();
            try{
                for(var e:entities){TissueGrapples.release(e);e.discard();}
                var pos=new ArrayList<>(old.keySet());Collections.reverse(pos);
                for(var p:pos)level.setBlock(p,old.get(p),2);
            }finally{if(difficulty==Difficulty.PEACEFUL)level.getServer().setDifficulty(difficulty,true);}
        }
    }
    @GameTest(template="wall_test",batch="r24_environments",timeoutTicks=1350)
    public static void waterCaveAndPowderSnowSettleAndGiveRealContactEffects(GameTestHelper h){
        var a=new Arena(h);
        try{a.setup();a.after(1345,a::close);h.onEachTick(a::step);}catch(RuntimeException|Error ex){a.close();throw ex;}
    }
}
