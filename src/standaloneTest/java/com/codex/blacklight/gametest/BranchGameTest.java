package com.codex.blacklight.gametest;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.entity.InfectedTumor;
import com.codex.blacklight.infection.*;
import com.codex.blacklight.registry.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.*;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import java.util.*;
import static com.codex.blacklight.infection.NativeInfectedProfile.*;

/** Detached sources and combatants. The server owns the action clock and
 * projectile admission. Remove all emitted shots before their first tick. */
@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class BranchGameTest {
    private record Lane(BlacklightInfectedHost host,Mob target,int branch,NativeInfectedProfile profile,float hp) {
        String label(){return host.speciesId()+" branch "+branch+" "+profile;}
    }
    private static UUID sample(String id,int branch) {
        for(int i=1;i<=1000;i++){
            UUID uuid=new UUID(0x23741023L+id.hashCode(),i*0x9e3779b97f4a7c15L);
            if(TissueVariation.select(id,uuid)==branch)return uuid;
        }
        throw new AssertionError("Missing branch "+id+" "+branch);
    }
    private static void check(GameTestHelper h,BlacklightInfectedHost host,String id,UUID uuid,int branch,NativeInfectedProfile expected){
        String label=id+" branch "+branch;
        h.assertTrue(host.speciesId().equals(id)&&uuid.equals(host.getUUID())&&InfectionBranch.index(host)==branch,
                label+" changed identity or variant on inheritance/load");
        h.assertTrue(!host.giantBoss()&&host.evolutionTicks()==0&&!host.hostData().getBoolean("Colossal")
                        &&(host.bossProfile()==null||host.bodyScale()>0&&host.bodyScale()<1),
                label+" unexpected giant scale "+host.bodyScale());
        h.assertTrue(host.nativeCombat().profile()==expected,label+" profile "+host.nativeCombat().profile()+" expected "+expected);
    }
    private static Lane lane(GameTestHelper h,EntityType<? extends Mob> type,int branch,NativeInfectedProfile profile){
        var level=h.getLevel();
        var id=BuiltInRegistries.ENTITY_TYPE.getKey(type).toString();
        var uuid=sample(id,branch);
        // Test in unobstructed air within the origin chunk. No terrain edits
        // and no summons of a vanilla dragon or wither into the world.
        var base=h.absolutePos(BlockPos.ZERO);
        var at=net.minecraft.world.phys.Vec3.atBottomCenterOf(new BlockPos((base.getX()&~15)+8,141,(base.getZ()&~15)+3));
        var original=ModEntities.INFECTED_HOST.get().create(level);
        original.setUUID(uuid);
        original.moveTo(at.x,at.y,at.z,0,0);
        original.inherit(type.create(level),false);
        check(h,original,id,uuid,branch,profile);
        var data=new CompoundTag();
        original.saveWithoutId(data);
        var host=ModEntities.INFECTED_HOST.get().create(level);
        host.moveTo(at.x,at.y,at.z,0,0);
        host.load(data);host.moveTo(at.x,at.y,at.z,0,0);
        check(h,host,id,uuid,branch,profile);
        h.assertTrue(Math.abs(host.bodyScale()-original.bodyScale())<1e-5&&host.nativeAction().isEmpty(),id+" invalid restored state");
        host.setHealth(host.getMaxHealth());
        host.setNoAi(false);
        host.setOnGround("ground".equals(host.family()));
        host.tickCount=1;
        var target=EntityType.HUSK.create(level);
        target.setNoAi(true);
        target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
        target.setHealth(target.getMaxHealth());
        target.getPersistentData().putLong(InfectionRules.NEXT_CONTACT_EXPOSURE,Long.MAX_VALUE);
        target.setPos(at.add(0,0,type==EntityType.IRON_GOLEM?.92:9));
        host.setTarget(target);
        h.assertTrue(host.getTarget()==target&&host.hasLineOfSight(target),id+" target="+(host.getTarget()==target)+" sight="+host.hasLineOfSight(target)+" eyes="+host.getEyePosition()+" targetPos="+target.getEyePosition());
        return new Lane(host,target,branch,profile,target.getHealth());
    }

    private static void advance(GameTestHelper h,Lane lane,int elapsed){
        var host=lane.host();var kind=lane.profile();var target=lane.target();
        float before=target.getHealth();
        host.tickCount++;
        host.nativeCombat().tick();
        var shots=h.getLevel().getEntitiesOfClass(Projectile.class,host.getBoundingBox().inflate(16),p->p.getOwner()==host);
        try {
            if(elapsed==kind.duration){
                h.assertTrue(host.nativeAction().isEmpty(),lane.label()+" action did not finish");
            }else{
                h.assertTrue(kind.name().equals(host.nativeAction())&&host.nativeActionTarget()==target.getId()
                                &&host.nativeActionElapsed(0)==elapsed,
                        lane.label()+" bad action at "+elapsed+" got "+host.nativeAction()+" age "+host.nativeActionElapsed(0));
            }
            if(elapsed!=kind.contact){
                h.assertTrue(shots.isEmpty()&&target.getHealth()==before,lane.label()+" unexpected extra release at "+elapsed);
            }else if(kind==SONIC||kind==IRON_RUSH||kind==IRON_SLAM){
                h.assertTrue(target.getHealth()<lane.hp()&&shots.isEmpty(),lane.label()+" no accepted damage at contact");
            }else if(kind==SNOW){
                h.assertTrue(shots.size()==1&&shots.get(0) instanceof Snowball&&shots.get(0).getDeltaMovement().z>.4,
                        lane.label()+" expected one owned forward snowball");
            }else{
                int tumors=kind==DRAGON&&lane.branch()==0?2:kind==WITHER&&lane.branch()==2?3:1;
                int nativeCount=lane.branch()==0?1:0;
                h.assertTrue(shots.size()==tumors+nativeCount
                                &&shots.stream().filter(p->p instanceof InfectedTumor&&p.getDeltaMovement().z>.25).count()==tumors
                                &&shots.stream().filter(p->kind==WITHER?p instanceof WitherSkull:p instanceof DragonFireball).count()==nativeCount,
                        lane.label()+" incorrect physical volley expected "+tumors+"+"+nativeCount+" found "+shots);
            }
        }finally{shots.forEach(Projectile::discard);}
    }

    @GameTest(template="wall_test",timeoutTicks=90,batch="r23_branches")
    public static void fifteenNormalBranchesSurviveReloadAndRelease(GameTestHelper h){
        var level=h.getLevel();
        var previous=level.getDifficulty();
        Runnable restore=()->{if(previous==Difficulty.PEACEFUL)level.getServer().setDifficulty(previous,true);};
        try{
            if(previous==Difficulty.PEACEFUL)level.getServer().setDifficulty(Difficulty.NORMAL,true);
            var lanes=new ArrayList<Lane>();
            for(int b=0;b<3;b++){
                lanes.add(lane(h,EntityType.IRON_GOLEM,b,b==0?MELEE:b==1?IRON_RUSH:IRON_SLAM));
                lanes.add(lane(h,EntityType.WARDEN,b,SONIC));
                lanes.add(lane(h,EntityType.WITHER,b,WITHER));
                lanes.add(lane(h,EntityType.ENDER_DRAGON,b,DRAGON));
                lanes.add(lane(h,EntityType.SNOW_GOLEM,b,SNOW));
            }
            int end=lanes.stream().mapToInt(l->l.profile().duration).max().orElseThrow();
            for(var lane:lanes){
                var host=lane.host();
                if(lane.profile()==MELEE){
                    h.assertTrue(!host.nativeCombat().ownsGroundCombat()&&host.isWithinMeleeAttackRange(lane.target())
                                    &&host.doHurtTarget(lane.target())&&lane.target().getHealth()<lane.hp(),
                            lane.label()+" vanilla melee did not land");
                }else{
                    // Drain the normal post-load cooldown, without advancing the server clock.
                    for(int i=0;i<11;i++)host.nativeCombat().tick();
                    advance(h,lane,0);
                }
            }
            for(int i=1;i<=end;i++){
                int age=i;
                h.runAfterDelay(age,()->{
                    try {
                        for(var lane:lanes)if(age<=lane.profile().duration)advance(h,lane,age);
                    }catch(RuntimeException|Error ex){restore.run();throw ex;}
                    if(age==end){restore.run();h.succeed();}
                });
            }
        }catch(RuntimeException|Error ex){restore.run();throw ex;}
    }
    @GameTest(template="wall_test",timeoutTicks=68,batch="r23_snow")
    public static void heavySnowballOnlyChillsOnActualContact(GameTestHelper h){
        var level=h.getLevel();
        // Three lanes separated by six blocks. Gravity is enabled on the snowballs.
        var tests=new ArrayList<Lane>();
        for(int i=0;i<3;i++){
            var l=lane(h,EntityType.SNOW_GOLEM,i,SNOW);
            var a=l.host();var t=l.target();
            a.setPos(a.position().add((i-1)*5,5,0));t.setPos(a.position().add(0,0,7));t.setNoGravity(true);
            h.assertTrue(level.addFreshEntity(t),"missing target");
            tests.add(l);
            for(int j=0;j<12;j++)a.nativeCombat().tick();
            h.assertTrue(a.nativeAction().equals("SNOW"),"no windup "+i);
        }
        for(int i=1;i<=SNOW.contact;i++){
            int at=i;
            h.runAfterDelay(at,()->{
                for(var l:tests){
                    l.host().nativeCombat().tick();
                    h.assertTrue(!l.target().hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN),"chill applied before projectile impact");
                    if(at==SNOW.contact)h.assertTrue(level.getEntitiesOfClass(Snowball.class,l.host().getBoundingBox().inflate(3),b->b.getOwner()==l.host()).size()==1,"snowball did not spawn");
                }
            });
        }
        h.runAfterDelay(SNOW.contact+14,()->{
            try{
                for(var l:tests){
                    var slow=l.target().getEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN);
                    h.assertTrue((slow!=null)==(l.branch()==2),l.label()+" unexpected chill "+slow);
                    if(slow!=null)h.assertTrue(slow.getDuration()>0&&slow.getDuration()<=28,"chill duration");
                }
            }finally{for(var l:tests)l.target().discard();}
            h.succeed();
        });
    }

    @GameTest(template="wall_test",timeoutTicks=35,batch="r23_interrupt")
    public static void changingTargetsCannotRedirectTheMarkedAttack(GameTestHelper h){
        var l=lane(h,EntityType.WITHER,2,WITHER);
        var host=l.host();
        for(int j=0;j<12;j++)host.nativeCombat().tick();
        h.assertTrue(host.nativeAction().equals("WITHER"),"did not prepare");
        h.runAfterDelay(WITHER.contact-1,()->{
            var alternate=EntityType.HUSK.create(h.getLevel());
            alternate.setPos(l.target().position().add(1,0,0));
            host.setTarget(alternate);host.nativeCombat().tick();
            h.assertTrue(host.nativeAction().isEmpty(),"failed to interrupt");
        });
        h.runAfterDelay(WITHER.contact+1,()->{
            host.nativeCombat().tick();
            h.assertTrue(host.nativeAction().isEmpty()&&host.nativeCombat().save().getInt("Cooldown")>20,
                    "incorrect recovery on changing targets");
            h.assertTrue(h.getLevel().getEntitiesOfClass(Projectile.class,host.getBoundingBox().inflate(14),e->e.getOwner()==host).isEmpty(),"released after interruption");
            h.succeed();
        });
    }


}
