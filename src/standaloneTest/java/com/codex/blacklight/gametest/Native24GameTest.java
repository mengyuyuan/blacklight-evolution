package com.codex.blacklight.gametest;

import com.codex.blacklight.config.InfectionEcologyConfig;
import com.codex.blacklight.infection.*;
import com.codex.blacklight.registry.ModEffects;
import io.netty.buffer.Unpooled;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** An explicitly preserved vanilla animal runs exactly the same native-host path
 * as a supported third-party animal. The test changes only its age and innate
 * organ fixture. Every projectile receipt, plate, contact and wire tag is live. */
@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class Native24GameTest {
    private static final String DATA="BlacklightNativeInfection", FOREIGN="R24UnrelatedNativeData";
    private static final class Scene {
        final GameTestHelper h;
        final List<? extends String> preserve=InfectionEcologyConfig.PRESERVE.get();
        final Map<BlockPos,BlockState> floor=new LinkedHashMap<>();
        final List<Arrow> shots=new ArrayList<>();
        final Mob cow,shooter;
        final UUID identity;
        final Difficulty difficulty;
        final List<Goal> nativeGoals;
        float previous,preContact;
        int food,started=-1,contact=-1;
        boolean closed;
        Scene(GameTestHelper h){
            this.h=h;var level=h.getLevel();
            difficulty=level.getDifficulty();
            cow=EntityType.COW.create(level);shooter=EntityType.PIG.create(level);
            identity=cow.getUUID();
            nativeGoals=cow.goalSelector.getAvailableGoals().stream().map(w->w.getGoal()).toList();
        }
        void setup(){
            var level=h.getLevel();
            if(difficulty==Difficulty.PEACEFUL)level.getServer().setDifficulty(Difficulty.NORMAL,true);
            var rules=new ArrayList<String>(preserve);rules.add("minecraft:cow");
            InfectionEcologyConfig.PRESERVE.set(List.copyOf(rules));
            var origin=h.absolutePos(BlockPos.ZERO);
            var base=new BlockPos((origin.getX()&~15)+8,224,(origin.getZ()&~15)+6);
            for(int x=-3;x<=3;x++)for(int z=-3;z<=8;z++){
                var pos=base.offset(x,-1,z);
                floor.put(pos,level.getBlockState(pos));level.setBlock(pos,Blocks.STONE.defaultBlockState(),2);
            }
            for(var mob:List.of(cow,shooter)){
                mob.setPersistenceRequired();mob.setNoAi(true);
                mob.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
                mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(160);
                mob.setHealth(mob.getMaxHealth());
                mob.setPos(base.getBottomCenter().add(0,0,mob==cow?0:6));
                mob.setOnGround(true);
                mob.getPersistentData().putLong(InfectionRules.NEXT_CONTACT_EXPOSURE,Long.MAX_VALUE);
                h.assertTrue(level.addFreshEntity(mob),"native fixture admission failed");
            }
            cow.getPersistentData().putString(FOREIGN,"keep");
            h.assertTrue(BlacklightInfectionSystem.infect(cow,null)&&NativeInfection.active(cow),
                    "configured cow did not enter the preserved in-place infection path");
            var seed=new CompoundTag();seed.putString("Core",TissueCore.CLUB.key());seed.putInt("Nutrition",0);
            cow.getPersistentData().put(DATA,seed);
            NativeInfection.tick(cow,level);cow.setHealth(cow.getMaxHealth());
            h.assertTrue(!NativeTissueDefense.profile(cow).active()&&receipts()==0,"unexpected initial armour");
            var rejected=arrow();
            cow.setInvulnerable(true);
            try{
                float hp=cow.getHealth();
                cow.hurt(cow.damageSources().arrow(rejected,shooter),3);
                h.assertTrue(hp==cow.getHealth()&&receipts()==0,"vetoed damage granted armour progress");
            }finally{cow.setInvulnerable(false);rejected.discard();}
        }
        int receipts(){return cow.getPersistentData().getCompound(DATA).getCompound(TissueRemodeling.MEMORY).getInt("Shots");}
        Arrow arrow(){
            cow.setYRot(0);cow.setYHeadRot(0);cow.yBodyRot=0;
            var arrow=new Arrow(h.getLevel(),shooter,new ItemStack(Items.ARROW),null);
            arrow.setPos(cow.position().add(0,cow.getBbHeight()*.54,3.5));
            arrow.setNoGravity(true);arrow.setDeltaMovement(0,0,-1.15);arrow.setBaseDamage(3);
            return arrow;
        }
        void fire(){
            previous=cow.getHealth();
            var arrow=arrow();shots.add(arrow);
            h.assertTrue(h.getLevel().addFreshEntity(arrow),"arrow admission failed");
        }
        void checkHit(int count){
            h.assertTrue(cow.getHealth()<previous&&cow.isAlive()&&receipts()==count,
                    "physical shot "+shots.size()+" hp "+previous+" -> "+cow.getHealth()+" receipts="+receipts()
                            +" tick="+cow.tickCount+" arrow="+shots.get(shots.size()-1).position());
        }
        void wire(Mob nativeHost,TissueAdaptationState state){
            var before=NativeTissue.snapshot(nativeHost);
            var buf=new FriendlyByteBuf(Unpooled.buffer());
            try{
                NativeTissueCodec.STREAM_CODEC.encode(buf,before);
                var projection=NativeTissueCodec.STREAM_CODEC.decode(buf);
                h.assertTrue(!buf.isReadable()&&projection.equals(before)&&projection.getInt("Schema")==1
                        &&projection.contains(TissueAdaptationState.KEY,10)
                        &&TissueAdaptationState.read(projection,"minecraft:cow",identity).equals(state)
                        &&!projection.contains(TissueRemodeling.MEMORY)&&!projection.contains(FOREIGN),
                        "wire projection lost the phenotype or leaked native/private history");
            }finally{buf.release();}
        }
        void mature(){
            var state=TissueRemodeling.state(cow);
            var p=NativeTissueDefense.profile(cow);
            h.assertTrue(cow.getType()==EntityType.COW&&h.getLevel().getEntity(identity)==cow&&NativeInfection.active(cow)
                    &&NativeInfection.age(cow)>=TissueGrowth.MATURITY_TICKS&&state.stage()==1&&state.armored()
                    &&state.branch()==2&&p.osteoderm()>.9&&p.nacre()>.9,"no actual guard after natural sample: "+state+" "+p);
            h.assertTrue(NativeTissue.inheritance(cow).meals()==0&&NativeTissue.inheritance(cow).acquiredOrgans()==0,
                    "incoming projectiles granted a free consumption");
            wire(cow,state);
        }
        void persist(){
            var wear=NativeTissueDefense.saved(cow);
            var rendered=NativeTissue.snapshot(cow).getCompound("Defense");
            h.assertTrue((wear.getFloat("Shell")<1||wear.getFloat("Bone")<1)&&rendered.contains("HitAt",99)
                    &&rendered.getFloat("Shell")==wear.getFloat("Shell")&&rendered.getFloat("Bone")==wear.getFloat("Bone"),
                    "post-maturity projectile did not wear and publish its actual plate: "+wear+" / "+rendered);
            var state=TissueRemodeling.state(cow);
            var save=new CompoundTag();cow.saveWithoutId(save);
            // A fresh instance prevents any cache or transient attachment from satisfying reload.
            var restored=EntityType.COW.create(h.getLevel());
            try{
                restored.load(save);
                h.assertTrue(restored.getUUID().equals(identity)&&NativeInfection.active(restored)
                        &&"keep".equals(restored.getPersistentData().getString(FOREIGN)),"lost original identity/data on reload");
                NativeInfection.tick(restored,h.getLevel());
                var saved=NativeTissueDefense.saved(restored);
                h.assertTrue(TissueRemodeling.state(restored).equals(state)
                        &&restored.getPersistentData().getCompound(DATA).getCompound(TissueRemodeling.MEMORY).getInt("Shots")==4
                        &&saved.getFloat("Shell")==wear.getFloat("Shell")&&saved.getFloat("Bone")==wear.getFloat("Bone"),
                        "reload rerolled phenotype, restored integrity or lost evidence");
                wire(restored,state);
            }finally{restored.discard();}
        }
        void combat(){
            shooter.setPos(cow.position().add(0,0,1.75));preContact=shooter.getHealth();
            NativeTissue.feed(cow,40);food=NativeTissue.nutrition(cow);
            cow.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0);
            cow.setLastHurtByMob(null);cow.setNoAi(false);cow.setTarget(shooter);
            h.assertTrue(cow.getTarget()==shooter&&TissueActions.power(cow,TissueCore.CLUB)>0&&food>=5
                    &&cow.goalSelector.getAvailableGoals().stream().anyMatch(w->w.getGoal() instanceof NativeTissueAbilityGoal),
                    "native animal lost its usable paid organ goal");
        }
        void step(int t){
            if(t==3||t==21||t==39||t==57||t==105)fire();
            if(t==12||t==30||t==48||t==66)checkHit((t-12)/18+1);
            if(t==70){
                h.assertTrue(receipts()==4&&!TissueRemodeling.state(cow).active()&&!NativeTissueDefense.profile(cow).active(),
                        "four real hits must not bypass biological maturity");
                // Advance only the starting age. The next ordinary native 20t
                // metabolism pass, not this test, decides and publishes the molt.
                cow.getPersistentData().getCompound(DATA).putLong("Age",TissueGrowth.MATURITY_TICKS+1L);
            }
            if(t==100)mature();
            if(t==114){checkHit(4);persist();}
            if(t==124)combat();
            if(t>=124){
                if(TissueActions.core(cow)==TissueCore.CLUB&&started<0)started=t;
                if(shooter.getHealth()<preContact&&contact<0)contact=t;
            }
            if(t==194){
                h.assertTrue(started>=124&&contact>=started+TissueOrganCycle.cycle(TissueCore.CLUB).contact()-1
                        &&NativeTissue.nutrition(cow)<food&&NativeInfection.active(cow),
                        "native ability lacked windup, paid contact or accepted damage: start="+started+" contact="+contact
                                +" food="+food+" -> "+NativeTissue.nutrition(cow)+" hp="+shooter.getHealth());
                cow.removeEffect(ModEffects.BLACKLIGHT_INFECTION);NativeInfection.clear(cow);
                h.assertTrue(!NativeInfection.active(cow)&&!TissueRemodeling.state(cow).active()
                        &&!NativeTissue.snapshot(cow).contains(TissueAdaptationState.KEY)
                        &&"keep".equals(cow.getPersistentData().getString(FOREIGN))
                        &&nativeGoals.stream().allMatch(g->cow.goalSelector.getAvailableGoals().stream().anyMatch(w->w.getGoal()==g)),
                        "cure retained adaptation or removed native state/goals");
                close();h.succeed();
            }
        }
        void close(){
            if(closed)return;
            closed=true;
            try{
                shots.forEach(Entity::discard);cow.discard();shooter.discard();
                floor.forEach((p,b)->h.getLevel().setBlock(p,b,2));
            }finally{
                InfectionEcologyConfig.PRESERVE.set(preserve);
                if(difficulty==Difficulty.PEACEFUL)h.getLevel().getServer().setDifficulty(difficulty,true);
            }
        }
    }
    @GameTest(template="wall_test",timeoutTicks=235,batch="r24_preserved_host")
    public static void nativeAnimalLearnsFromPhysicalArrowsAndKeepsItsOwnGoals(GameTestHelper h){
        var s=new Scene(h);
        try{s.setup();}catch(RuntimeException|Error ex){s.close();throw ex;}
        h.runAfterDelay(223,s::close);
        for(int i=1;i<=194;i++){
            int t=i;
            h.runAfterDelay(t,()->{
                if(s.closed)return;
                try{s.step(t);}catch(RuntimeException|Error ex){s.close();throw ex;}
            });
        }
    }
}
