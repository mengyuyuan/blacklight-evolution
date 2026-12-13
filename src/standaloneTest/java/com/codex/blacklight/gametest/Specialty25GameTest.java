package com.codex.blacklight.gametest;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.*;
import com.codex.blacklight.registry.ModEntities;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static com.codex.blacklight.infection.TissueCore.*;

/** A stationary live prey isolates organ physics from target selectors and the mob's native combat.
 * The actor is detached. Only the real controller advances once per actual server tick. */
@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class Specialty25GameTest {
    private static final String[] ROSTER="""
            allay armadillo axolotl bat bee blaze bogged breeze
            camel cat cave_spider chicken cod cow creeper dolphin
            donkey drowned elder_guardian enderman endermite evoker fox frog
            ghast giant glow_squid goat guardian hoglin horse husk
            illusioner llama magma_cube mooshroom mule ocelot panda parrot
            phantom pig piglin piglin_brute pillager polar_bear pufferfish rabbit
            ravager salmon sheep shulker silverfish skeleton skeleton_horse slime
            sniffer snow_golem spider squid stray strider tadpole trader_llama
            tropical_fish turtle vex villager vindicator wandering_trader witch wither_skeleton
            wolf zoglin zombie zombie_horse zombie_villager zombified_piglin
            """.trim().split("\\s+");
    private record Trial(BlacklightInfectedHost host,Mob prey,TissueCore core,Vec3 origin,Vec3 mark,float hp){}
    @GameTest(template="wall_test",timeoutTicks=800,batch="r25_diet")
    public static void allOrdinaryFormsPayConnectAndRecover(GameTestHelper h){
        var level=h.getLevel();var origin=h.absolutePos(BlockPos.ZERO);
        var site=new BlockPos(origin.getX()&~15,133,origin.getZ()&~15);
        var initial=level.getDifficulty();
        if(initial==Difficulty.PEACEFUL)level.getServer().setDifficulty(Difficulty.NORMAL,true);
        var blocks=new LinkedHashMap<BlockPos,BlockState>();
        var pairs=new ArrayList<Trial>();
        Runnable clean=()->{
            for(var p:pairs){p.host.organAbilities().interrupt();p.host.discard();p.prey.discard();}
            pairs.clear();
            blocks.forEach((pos,old)->level.setBlock(pos,old,2));blocks.clear();
        };
        class Check {
            boolean failed;
            int tested;
            void start(int i){
                String id=ROSTER[i];
                var host=ModEntities.INFECTED_HOST.get().create(level);
                var source=(Mob)EntityType.byString("minecraft:"+id).orElseThrow().create(level);
                host.inherit(source,false);
                var core=TissueSpecialty.primary(host.speciesId());
                h.assertTrue(core!=null&&host.family()!=null,"missing species "+id);
                UUID uuid=new UUID(0x125,101+i);
                while(TissueAdaptationState.rare(uuid))uuid=new UUID(0x125,uuid.getLeastSignificantBits()+1000);
                host.setUUID(uuid);
                var save=new CompoundTag();host.saveWithoutId(save);
                save.putLong("BlacklightTissueAge",60000);
                save.putInt("BlacklightTissueNutrition",100);
                var body=save.getCompound("BlacklightHost");body.putString("NativeCore",MUSCLE.key());
                var state=TissueRemodeling.learn(TissueAdaptationState.baseline(host.speciesId(),uuid),new CompoundTag(),
                        TissueInheritance.EMPTY,host.speciesId(),uuid,60000,-1,TissueAdaptationState.Habitat.NONE,false);
                body.put(TissueAdaptationState.KEY,state.write());host.readAdditionalSaveData(save);
                host.setNoAi(false);host.setNoGravity(true);
                var floor=site.above(18*(i%10));
                var at=floor.offset(7,1,5).getBottomCenter();
                if("water".equals(host.family())){
                    for(int x=4;x<=10;x++)for(int z=2;z<=10;z++)for(int y=0;y<5;y++){
                        var pos=floor.offset(x,y,z);
                        blocks.put(pos,level.getBlockState(pos));
                        level.setBlock(pos,(x==4||x==10||z==2||z==10||y==0?Blocks.GLASS:Blocks.WATER).defaultBlockState(),2);
                    }
                }
                host.setPos(at.x,at.y,at.z);host.baseTick();host.setOnGround("ground".equals(host.family()));
                var prey=EntityType.CHICKEN.create(level);
                prey.setNoAi(true);prey.setNoGravity(true);prey.setPersistenceRequired();
                prey.getAttribute(Attributes.MAX_HEALTH).setBaseValue(500);prey.setHealth(prey.getMaxHealth());
                prey.getPersistentData().putLong(InfectionRules.NEXT_CONTACT_EXPOSURE,Long.MAX_VALUE);
                double gap=core==HORN?3.15:core==TONGUE||core==TENDON?1.55:.3;
                Vec3 mark=at.add(0,0,gap+(host.getBbWidth()+prey.getBbWidth())*.5);
                prey.setPos(mark);h.assertTrue(level.addFreshEntity(prey),"target rejected for "+id);
                pairs.add(new Trial(host,prey,core,at,mark,prey.getHealth()));
                int food=host.tissueNutrition();var cycle=TissueOrganCycle.cycle(core);
                h.assertTrue(host.organAbilities().tryStart(prey)&&host.organActionCore()==core&&host.tissueNutrition()==food-cycle.cost(),
                        "start "+id+" "+core+" got "+host.organActionCore()+" family="+host.family()+" wet="+host.isInWater()+" food="+food+" power="+host.organPower(core));
            }
            void tick(Trial p,int t){
                var host=p.host;var core=p.core;var prey=p.prey;var cycle=TissueOrganCycle.cycle(core);
                if(t>cycle.end())return;
                prey.setPos(p.mark);prey.setDeltaMovement(Vec3.ZERO);prey.setAirSupply(300);
                var travel=core==TENDON||core==HORN;
                // Consume only the controller's forward velocity. The target never moves into range for it.
                if(travel&&t>cycle.windup()&&t<cycle.retract()&&prey.getHealth()==p.hp){
                    var velocity=host.getDeltaMovement();
                    host.setPos(host.position().add(velocity.x,0,velocity.z));
                }
                host.organAbilities().tick();
                if(t<(travel?cycle.windup()+1:cycle.contact()))h.assertTrue(prey.getHealth()==p.hp,"premature "+core+" hit");
                if(core==TONGUE&&prey.getBbHeight()>host.getBbHeight()*2)
                    h.assertTrue(TissueGrapples.owner(prey)==null,"oversized prey was pinned");
                if(t!=cycle.end())return;
                h.assertTrue(prey.getHealth()<p.hp&&host.organActionCore()==null&&!host.organAbilities().tryStart(prey),
                    "no accepted contact or no cooldown "+host.speciesId()+" "+core+" hp="+prey.getHealth()+" at "+host.position());
                h.assertTrue(host.tissueInheritance().meals()==0&&host.tissueInheritance().organs().isEmpty(),"fabricated donor");
                System.out.println("R25_HIT "+host.speciesId()+" "+core+" cost="+cycle.cost()+" hp="+(p.hp-prey.getHealth()));
                tested++;
            }
            void run(int step){
                if(failed)return;
                try{
                    int phase=step%66,offset=step/66*10;
                    if(phase==0){
                        clean.run();
                        if(offset>=ROSTER.length){
                            h.assertTrue(tested==78,"wrong census "+tested);
                            if(initial==Difficulty.PEACEFUL)level.getServer().setDifficulty(initial,true);
                            h.succeed();return;
                        }
                        for(int i=offset;i<Math.min(offset+10,ROSTER.length);i++)start(i);
                    }else for(var p:pairs)tick(p,phase);
                }catch(RuntimeException|Error ex){
                    failed=true;clean.run();if(initial==Difficulty.PEACEFUL)level.getServer().setDifficulty(initial,true);throw ex;
                }
            }
        }
        var check=new Check();
        for(int i=0;i<=528;i++){int step=i;h.runAfterDelay(i+1,()->check.run(step));}
    }
}
