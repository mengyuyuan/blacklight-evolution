package com.codex.blacklight.gametest;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.config.InfectionEcologyConfig;
import com.codex.blacklight.infection.*;
import com.codex.blacklight.registry.ModBlocks;
import com.codex.blacklight.registry.ModEntities;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Controlled GameTest columns. No force-loaded chunks and no native End encounter.
 * The census holds each body until it chooses its own real target. Separate
 * free-motion tests exercise the native travel loop with air drag and water. */
@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class Ecology25GameTest {
    private static final String[] SPECIES="""
            allay armadillo axolotl bat bee blaze bogged breeze
            camel cat cave_spider chicken cod cow creeper dolphin
            donkey drowned elder_guardian ender_dragon enderman endermite evoker fox
            frog ghast giant glow_squid goat guardian hoglin horse
            husk illusioner iron_golem llama magma_cube mooshroom mule ocelot
            panda parrot phantom pig piglin piglin_brute pillager polar_bear
            pufferfish rabbit ravager salmon sheep shulker silverfish skeleton
            skeleton_horse slime sniffer snow_golem spider squid stray strider
            tadpole trader_llama tropical_fish turtle vex villager vindicator wandering_trader
            warden witch wither wither_skeleton wolf zoglin zombie zombie_horse
            zombie_villager zombified_piglin
            """.trim().split("\\s+");
    private static final class Site {
        final GameTestHelper h;
        final BlockPos floor;
        final Difficulty difficulty;
        final Map<BlockPos,BlockState> restore=new LinkedHashMap<>();
        final List<Mob> born=new ArrayList<>();
        boolean closed;
        Site(GameTestHelper h){
            this.h=h;var p=h.absolutePos(BlockPos.ZERO);
            floor=new BlockPos(p.getX()&~15,148,p.getZ()&~15);
            difficulty=h.getLevel().getDifficulty();
        }
        void build(){
            if(difficulty==Difficulty.PEACEFUL)h.getLevel().getServer().setDifficulty(Difficulty.NORMAL,true);
            for(int x=0;x<16;x++)for(int z=0;z<16;z++){
                block(floor.offset(x,0,z),Blocks.STONE.defaultBlockState());
                block(floor.offset(x,40,z),Blocks.STONE.defaultBlockState());
                for(int y=1;y<=5;y++)block(floor.offset(x,y,z),(x==0||x==15||z==0||z==15
                        ?Blocks.GLASS:Blocks.WATER).defaultBlockState());
            }
        }
        void block(BlockPos at,BlockState state){
            restore.putIfAbsent(at,h.getLevel().getBlockState(at));h.getLevel().setBlock(at,state,2);
        }
        Vec3 at(String family,int x,int z){
            return floor.offset(x,"water".equals(family)?3:"air".equals(family)?43:41,z).getBottomCenter();
        }
        void pin(Mob m,Vec3 p){
            m.setPos(p);m.setDeltaMovement(Vec3.ZERO);m.setAirSupply(m.getMaxAirSupply());
        }
        void spawn(Mob m,Vec3 p){
            m.setPersistenceRequired();pin(m,p);
            m.getPersistentData().putLong(InfectionRules.NEXT_CONTACT_EXPOSURE,Long.MAX_VALUE);
            born.add(m);h.assertTrue(h.getLevel().addFreshEntity(m),"entity admission "+m);
        }
        BlacklightInfectedHost host(String species,int x,int z,long age){
            return host(species,x,z,age,TissueCore.MUSCLE);
        }
        BlacklightInfectedHost host(String species,int x,int z,long age,TissueCore core){
            var m=ModEntities.INFECTED_HOST.get().create(h.getLevel());
            m.setUUID(new UUID(0x2525ec01L,born.size()+1L));
            var source=(Mob)EntityType.byString("minecraft:"+species).orElseThrow().create(h.getLevel());
            m.inherit(source,false);
            // Isolate pack decisions from genes that can distract or obscure.
            var saved=new net.minecraft.nbt.CompoundTag();m.saveWithoutId(saved);
            saved.getCompound("BlacklightHost").putString("NativeCore",core.key());
            m.readAdditionalSaveData(saved);
            var p=at(m.family(),x,z);m.setPos(p);m.advanceTissue(age);m.setHealth(m.getMaxHealth());
            m.targetSelector.removeAllGoals(g->true);m.goalSelector.removeAllGoals(g->true);
            m.setNoAi(false);spawn(m,p);return m;
        }
        BlacklightInfectedHost fitted(TissueCore core,boolean wet){
            var m=host(wet?"cod":"pig",4,8,24000,core);
            m.feedApexSpore(60);m.setNoAi(true);
            h.assertTrue(TissueActions.power(m,core)>0,"missing organ "+core);return m;
        }
        Mob prey(boolean wet,int x,int z){
            Mob m=EntityType.PIG.create(h.getLevel());
            m.setNoAi(true);m.setNoGravity(true);
            m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);m.setHealth(m.getMaxHealth());
            spawn(m,at(wet?"water":"ground",x,z));return m;
        }
        void run(int limit,java.util.function.IntPredicate advance){
            for(int t=1;t<=limit;t++){
                int age=t;
                h.runAfterDelay(t,()->{
                    if(closed)return;
                    try{
                        if(advance.test(age)){close();h.succeed();}
                        else h.assertTrue(age<limit,"timed out at "+age);
                    }catch(RuntimeException|Error ex){close();throw ex;}
                });
            }
        }
        void close(){
            if(closed)return;
            closed=true;born.forEach(Entity::discard);
            restore.forEach((p,state)->h.getLevel().setBlock(p,state,2));
            if(difficulty==Difficulty.PEACEFUL)h.getLevel().getServer().setDifficulty(difficulty,true);
        }
    }

    @GameTest(template="wall_test",timeoutTicks=50,batch="r25_motion_organs")
    public static void supportOrgansRequireActualContactAndSpendOnlyOnce(GameTestHelper h){
        scene(h,s->{
            var wing=s.fitted(TissueCore.PATAGIAL_WING,false);
            var tail=s.fitted(TissueCore.CAUDAL_PROPULSOR,true);
            var foot=s.fitted(TissueCore.SETAL_PAD,false);
            var balance=s.fitted(TissueCore.VESTIBULAR_ORGAN,false);
            var prey=s.prey(false,10,8);
            s.run(10,t->{
                if(t<3)return false;
                for(var m:List.of(wing,tail,foot,balance)){
                    m.setNoAi(false);TissueSensory.clear(m);s.pin(m,s.at(m.family(),4,8));
                }
                wing.setPos(wing.position().add(0,6,0));wing.setOnGround(false);
                wing.fallDistance=6;wing.setDeltaMovement(.1,-.6,0);
                int cost=wing.tissueNutrition();TissueSensory.tick(wing);TissueSensory.tick(wing);
                h.assertTrue(wing.tissueNutrition()==cost-1&&wing.fallDistance<6&&wing.getDeltaMovement().y>-.6
                        &&wing.getDeltaMovement().y<0,"glide cost or lift");
                tail.setDeltaMovement(.1,0,0);cost=tail.tissueNutrition();TissueSensory.tick(tail);
                h.assertTrue(tail.isInWater()&&tail.tissueNutrition()==cost-1&&tail.getDeltaMovement().x>.15,"tail propulsion");
                balance.setTarget(prey);balance.yBodyRot=0;balance.setDeltaMovement(.12,0,0);
                cost=balance.tissueNutrition();TissueSensory.tick(balance);
                h.assertTrue(balance.tissueNutrition()==cost-1&&balance.yBodyRot<0&&balance.getTarget()==prey,
                        "vestibular correction or target");
                var wall=s.floor.offset(5,41,8);s.block(wall,Blocks.STONE.defaultBlockState());
                foot.setPos(wall.getX()-foot.getBbWidth()*.5-.01,wall.getY(),wall.getZ()+.5);
                prey.setPos(prey.position().add(0,2,0));foot.setTarget(prey);
                foot.horizontalCollision=true;cost=foot.tissueNutrition();TissueSensory.tick(foot);
                h.assertTrue(foot.tissueNutrition()==cost-1&&foot.getDeltaMovement().y>.2,"pad failed against stone");
                s.block(wall,Blocks.AIR.defaultBlockState());TissueSensory.clear(foot);
                foot.setDeltaMovement(Vec3.ZERO);TissueSensory.tick(foot);
                h.assertTrue(foot.tissueNutrition()==cost-1&&foot.getDeltaMovement().y==0,"pad climbed empty air");
                return true;
            });
        });
    }

    @GameTest(template="wall_test",timeoutTicks=52,batch="r25_sense_organs")
    public static void sixRealSensesRequirePhysicalSignalAndRespectObstruction(GameTestHelper h){
        scene(h,s->{
            var dry=s.prey(false,9,8);var wet=s.prey(true,9,8);
            var senses=List.of(TissueCore.COMPOUND_EYE,TissueCore.INFRARED_PIT,TissueCore.ECHOLOCATION,
                    TissueCore.OLFACTORY_TURBINATE,TissueCore.ELECTRORECEPTOR,TissueCore.LATERAL_LINE);
            var bodies=new ArrayList<BlacklightInfectedHost>();
            for(int i=0;i<senses.size();i++)bodies.add(s.fitted(senses.get(i),i>=4));
            for(int x=3;x<=10;x++)s.block(s.floor.offset(x,46,8),Blocks.STONE.defaultBlockState());
            s.run(10,t->{
                if(t<3)return false;
                s.pin(dry,s.at("ground",9,8));s.pin(wet,s.at("water",9,8));
                dry.igniteForSeconds(2);dry.setDeltaMovement(0,0,.1);wet.setDeltaMovement(0,0,.1);
                for(int i=0;i<bodies.size();i++){
                    var m=bodies.get(i);var prey=i>=4?wet:dry;
                    m.setNoAi(false);s.pin(m,s.at(m.family(),4,8));
                    m.setTarget(prey);m.setDeltaMovement(.1,0,0);
                    TissueSensory.clear(m);int food=m.tissueNutrition();TissueSensory.tick(m);
                    h.assertTrue(m.getTarget()==prey&&m.tissueNutrition()==food-1&&m.getDeltaMovement().x>.105,
                            "no paid tracking "+senses.get(i)+" food="+food+" to "+m.tissueNutrition());
                    var barrier=s.floor.offset(7,i>=4?3:41,8);
                    for(int y=-1;y<=1;y++)s.block(barrier.above(y),Blocks.STONE.defaultBlockState());
                    TissueSensory.clear(m);m.setDeltaMovement(.1,0,0);TissueSensory.tick(m);
                    h.assertTrue(m.tissueNutrition()==food-1&&m.getDeltaMovement().x==.1,"sensed through wall "+senses.get(i));
                    for(int y=-1;y<=1;y++)s.block(barrier.above(y),(i>=4?Blocks.WATER:y==-1?Blocks.STONE:Blocks.AIR).defaultBlockState());
                    if(i>=4){
                        s.block(barrier,Blocks.AIR.defaultBlockState());TissueSensory.clear(m);TissueSensory.tick(m);
                        h.assertTrue(m.tissueNutrition()==food-1,"sensed across dry gap "+senses.get(i));
                        s.block(barrier,Blocks.WATER.defaultBlockState());
                    }
                }
                return true;
            });
        });
    }

    @GameTest(template="wall_test",timeoutTicks=98,batch="r25_scent")
    public static void olfactoryTrailGoesOnlyToLastObservedPoint(GameTestHelper h){
        scene(h,s->{
            var m=s.fitted(TissueCore.OLFACTORY_TURBINATE,false);var prey=s.prey(false,11,8);
            for(int x=3;x<=12;x++)s.block(s.floor.offset(x,46,8),Blocks.STONE.defaultBlockState());
            var start=m.position();boolean[] trail={false};
            s.run(82,t->{
                if(t<3)return false;
                if(t==3){
                    s.pin(m,start);m.setNoAi(false);m.setOnGround(true);
                    m.setTarget(prey);prey.setDeltaMovement(.1,0,0);TissueSensory.clear(m);
                    int before=m.tissueNutrition();TissueSensory.tick(m);
                    h.assertTrue(m.tissueNutrition()==before-1,"no scent captured");
                    m.setTarget(null);prey.discard();return false;
                }
                h.assertTrue(m.getTarget()==null,"invented a live target");
                trail[0]|="TRACK".equals(TissueEcology.behavior(m))&&TissueEcology.steering(m);
                return trail[0]&&m.getX()-start.x>1.1;
            });
        });
    }

    @GameTest(template="wall_test",timeoutTicks=30,batch="r25_native_senses")
    public static void nativeSensingKeepsTheOriginalControllerAndExistingTarget(GameTestHelper h){
        scene(h,s->{
            var level=h.getLevel();var old=InfectionEcologyConfig.PRESERVE.get();
            var cow=EntityType.COW.create(level);cow.setNoAi(true);
            s.spawn(cow,s.at("ground",4,8));var prey=s.prey(false,9,8);
            try{
                var rules=new ArrayList<String>(old);rules.add("minecraft:cow");
                InfectionEcologyConfig.PRESERVE.set(List.copyOf(rules));
                h.assertTrue(BlacklightInfectionSystem.infect(cow,null)&&NativeInfection.active(cow),"native fixture");
                var data=new net.minecraft.nbt.CompoundTag();data.putLong("Age",24000);
                data.putString("Core",TissueCore.COMPOUND_EYE.key());data.putInt("Nutrition",32);
                cow.getPersistentData().put("BlacklightNativeInfection",data);
                NativeInfection.tick(cow,level);
                cow.setNoAi(false);cow.setTarget(prey);cow.setDeltaMovement(.1,0,0);
                prey.setDeltaMovement(0,0,.1);
                var nav=cow.getNavigation();var path=nav.getPath();var control=cow.getMoveControl();
                int food=NativeTissue.nutrition(cow);TissueSensory.clear(cow);
                TissueSensory.tick(cow);TissueSensory.tick(cow);
                h.assertTrue(cow.getTarget()==prey&&cow.getNavigation()==nav&&nav.getPath()==path&&cow.getMoveControl()==control,
                        "native controller, target or active route replaced");
                h.assertTrue(NativeTissue.nutrition(cow)==food-1&&cow.getDeltaMovement().x>.105
                        &&TissueSpecialized.pulse(cow)==TissueCore.COMPOUND_EYE,"no paid native motion and pulse");
                NativeInfection.clear(cow);
            }finally{InfectionEcologyConfig.PRESERVE.set(old);}
            s.close();h.succeed();
        });
    }
    private static void scene(GameTestHelper h,java.util.function.Consumer<Site> setup){
        var s=new Site(h);
        try{s.build();setup.accept(s);}catch(RuntimeException|Error ex){s.close();throw ex;}
    }

    @GameTest(template="wall_test",timeoutTicks=1300,batch="r25_species_hunt")
    public static void everyVanillaSourceChoosesAnActualLivePrey(GameTestHelper h){
        scene(h,s->{
            var land=s.prey(false,8,8);var water=s.prey(true,8,8);
            var slots=new BlacklightInfectedHost[4];int[] started=new int[4],count={0};
            Set<String> passed=new TreeSet<>();
            s.run(1280,t->{
                s.pin(land,s.at("ground",8,8));s.pin(water,s.at("water",8,8));
                for(int i=0;i<slots.length;i++){
                    int x=(i&1)==0?3:12,z=i<2?3:12;
                    var m=slots[i];
                    if(m!=null){
                        var prey=m.family().equals("water")?water:land;
                        if(m.getTarget()==null){
                            h.assertTrue(t-started[i]<72,"no hunt "+m.speciesId()+" "+m.family()+" "
                                    +TissueEcology.behavior(m)+" wet="+m.isInWater()+" grounded="+m.onGround());
                            s.pin(m,s.at(m.family(),x,z));
                            // Keep downward travel. A zero velocity every tick
                            // prevents vanilla from ever detecting the floor.
                            if("ground".equals(m.family()))m.setDeltaMovement(0,-.08,0);
                            continue;
                        }
                        h.assertTrue(m.getTarget()==prey&&"HUNT".equals(TissueEcology.behavior(m))
                                &&!m.giantBoss()&&TissueEcology.enabled(m)&&!"FALLBACK".equals(TissueEcology.profile(m)),
                                "wrong target or profile "+m.speciesId()+" "+TissueEcology.behavior(m));
                        h.assertTrue(passed.add(m.speciesId()),"duplicate "+m.speciesId());
                        System.out.println("R25_HUNT "+m.speciesId()+" "+m.family()+" "+TissueEcology.profile(m)
                                +" target="+prey.getId()+" ticks="+(t-started[i]));
                        m.discard();slots[i]=null;
                    }
                    if(count[0]<SPECIES.length){
                        slots[i]=s.host(SPECIES[count[0]++],x,z,13000);started[i]=t;
                    }
                }
                return passed.size()==82;
            });
        });
    }

    @GameTest(template="wall_test",timeoutTicks=120,batch="r25_flight_swim")
    public static void flockAndShoalUseVerticalFlanksThenJoinTheHunt(GameTestHelper h){
        scene(h,s->{
            var leader=new BlacklightInfectedHost[2];var mate=new BlacklightInfectedHost[2];
            var prey=new Mob[2];var start=new Vec3[2];boolean[] ordered=new boolean[2],joined=new boolean[2];
            double[] side=new double[2],height=new double[2];
            for(int i=0;i<2;i++){
                String species=i==0?"cod":"bat";
                leader[i]=s.host(species,4,3,13000);mate[i]=s.host(species,8,2,13000);
                start[i]=mate[i].position();prey[i]=s.prey(i==0,8,12);
                if(i==1)s.pin(prey[i],s.at("air",8,12));
                leader[i].setTarget(prey[i]);
            }
            s.run(100,t->{
                for(int i=0;i<2;i++){
                    var m=mate[i];s.pin(leader[i],s.at(m.family(),4,3));s.pin(prey[i],s.at(m.family(),8,12));
                    if("FLANK".equals(TissueEcology.behavior(m))){
                        ordered[i]|=TissueEcology.steering(m);
                        side[i]=Math.max(side[i],Math.abs(m.getX()-start[i].x));
                        height[i]=Math.max(height[i],(i==0?-1:1)*(m.getY()-start[i].y));
                    }else if(!ordered[i])s.pin(m,start[i]);
                    joined[i]|=m.getTarget()==prey[i]&&"HUNT".equals(TissueEcology.behavior(m));
                    if(joined[i]||t==99)h.assertTrue(ordered[i]&&joined[i]&&side[i]>.25&&height[i]>.07
                            &&leader[i].getTarget()==prey[i],"failed "+m.speciesId()+" steering="+ordered[i]
                            +" joined="+joined[i]+" lateral="+side[i]+" height="+height[i]);
                }
                return joined[0]&&joined[1];
            });
        });
    }

    @GameTest(template="wall_test",timeoutTicks=120,batch="r25_rally")
    public static void scatteredSwimmersAndFliersReturnToTheirLeader(GameTestHelper h){
        scene(h,s->{
            var first=new BlacklightInfectedHost[]{s.host("cod",3,8,13000),s.host("bat",3,8,13000)};
            var second=new BlacklightInfectedHost[]{s.host("cod",12,8,13000),s.host("bat",12,8,13000)};
            boolean[] rally=new boolean[2],moved=new boolean[2];
            s.run(98,t->{
                for(int i=0;i<2;i++){
                    var m=second[i];s.pin(first[i],s.at(m.family(),3,8));
                    rally[i]|="RALLY".equals(TissueEcology.behavior(m))&&TissueEcology.steering(m);
                    if(!rally[i])s.pin(m,s.at(m.family(),12,8));
                    moved[i]|=rally[i]&&m.distanceToSqr(first[i])<25;
                    h.assertTrue(m.getTarget()==null&&first[i].getTarget()==null,"attacked the pack");
                    if(t==97)h.assertTrue(moved[i],"no regroup "+m.speciesId()+" steering="+rally[i]);
                }
                return moved[0]&&moved[1];
            });
        });
    }

    @GameTest(template="wall_test",timeoutTicks=124,batch="r25_border")
    public static void shoalAndFlockDefendAnInfectedReefOrCanopy(GameTestHelper h){
        scene(h,s->{
            for(int y:new int[]{0,40})s.block(s.floor.offset(4,y,8),ModBlocks.INFECTED_STONE.get().defaultBlockState());
            var owners=new BlacklightInfectedHost[]{s.host("cod",4,8,13000),s.host("bat",4,8,13000)};
            var guests=new BlacklightInfectedHost[]{s.host("salmon",9,8,13000),s.host("parrot",9,8,13000)};
            boolean[] guard=new boolean[2],retreat=new boolean[2],advanced=new boolean[2],fled=new boolean[2];
            s.run(104,t->{
                for(int i=0;i<2;i++){
                    var a=owners[i];var b=guests[i];
                    guard[i]|="GUARD".equals(TissueEcology.behavior(a))&&TissueEcology.steering(a);
                    retreat[i]|="RETREAT".equals(TissueEcology.behavior(b))&&TissueEcology.steering(b);
                    if(!guard[i])s.pin(a,s.at(a.family(),4,8));
                    if(!retreat[i])s.pin(b,s.at(b.family(),9,8));
                    advanced[i]|=guard[i]&&a.getX()-s.at(a.family(),4,8).x>1;
                    fled[i]|=retreat[i]&&b.getX()-s.at(b.family(),9,8).x>2;
                    if(fled[i]&&!guard[i])s.pin(b,s.at(b.family(),11,8));
                    h.assertTrue(a.getTarget()==null&&b.getTarget()==null,"territory became a lethal rivalry");
                    if(t==103)h.assertTrue(advanced[i]&&fled[i],"no territory "+a.speciesId()+" "+guard[i]+" "+retreat[i]);
                }
                return advanced[0]&&advanced[1]&&fled[0]&&fled[1];
            });
        });
    }

    @GameTest(template="wall_test",timeoutTicks=140,batch="r25_duel")
    public static void aerialAndAquaticKinWaitForWarningAndCannotOneShot(GameTestHelper h){
        scene(h,s->{
            var hunters=new BlacklightInfectedHost[]{s.host("cod",4,8,48001),s.host("bat",4,8,48001)};
            var rivals=new BlacklightInfectedHost[]{s.host("cod",10,8,48001),s.host("bat",10,8,48001)};
            for(var a:hunters)a.spendTissueNutrition(a.tissueNutrition());
            boolean[] done=new boolean[2];int[] warned={-1,-1};
            s.run(120,t->{
                for(int i=0;i<2;i++){
                    if(done[i])continue;
                    var a=hunters[i];var b=rivals[i];
                    s.pin(b,s.at(b.family(),10,8));
                    if(warned[i]<0){
                        if("CHALLENGE".equals(TissueEcology.behavior(a)))warned[i]=t;
                        else s.pin(a,s.at(a.family(),4,8));
                    }
                    if(a.getTarget()==b){
                        h.assertTrue(warned[i]>0&&t-warned[i]>=28&&"DUEL".equals(TissueEcology.behavior(a)),
                                "no warning "+a.speciesId());
                        float hp=b.getHealth();b.hurt(a.damageSources().mobAttack(a),100000);
                        h.assertTrue(b.isAlive()&&b.getHealth()<hp&&b.getHealth()>=hp-b.getMaxHealth()*.321F
                                &&a.tissueInheritance().meals()==0,"kin damage "+a.speciesId()+" "+hp+" to "+b.getHealth());
                        done[i]=true;
                    }
                    if(t==119)h.assertTrue(done[i],"missing duel "+a.speciesId()+" warned="+warned[i]);
                }
                return done[0]&&done[1];
            });
        });
    }
}
