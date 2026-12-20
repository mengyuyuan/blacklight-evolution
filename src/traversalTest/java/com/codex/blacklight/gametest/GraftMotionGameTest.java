package com.codex.blacklight.gametest;

import com.codex.blacklight.disguise.*;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.*;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.*;
import java.util.UUID;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class GraftMotionGameTest {
    private static TissueInheritance genes(TissueCore... organs){
        var map=new java.util.EnumMap<TissueCore,TissueInheritance.Organ>(TissueCore.class);
        for(var c:organs)map.put(c,new TissueInheritance.Organ(75,0,0,0,0,87,1,OrganQuality.FINE));
        return new TissueInheritance(map,8,1400,false,UUID.randomUUID(),6);
    }
    private static DisguiseIdentity host(GameTestHelper h,String species,TissueCore core,TissueCore... grafts){
        BlacklightInfectedHost mob=ModEntities.INFECTED_HOST.get().create(h.getLevel());
        boolean bird=species.equals("chicken");
        var data=new CompoundTag();
        data.putString("Type","minecraft:"+species);
        data.putString("Family",switch(species){case "salmon","squid"->"water";case "bee","bat"->"air";default->"ground";});
        data.putBoolean("Quadruped",!bird);data.putString("NativeCore",core.key());
        data.putFloat("Width",bird?.4F:.9F);data.putFloat("Height",bird?.7F:1.4F);
        var tag=new CompoundTag();tag.put("BlacklightHost",data);tag.putLong("BlacklightTissueAge",240000);
        tag.put("BlacklightTissueInheritance",TissueInheritanceCodec.write(genes(grafts)));
        mob.load(tag);
        return DisguiseIdentity.capture(mob).compact();
    }
    private static ServerPlayer player(GameTestHelper h){
        var p=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.randomUUID(),"morph322"));
        p.setPos(h.absoluteVec(new Vec3(4.5,40,2)));p.setYRot(0);p.setXRot(0);p.setOnGround(true);p.tickCount=100;
        var state=ModAttachments.getData(p,ModAttachments.PLAYER_STATE);
        state.infect();state.setPrototypeMode(true);
        ModAttachments.setData(p,ModAttachments.PLAYER_STATE,state);
        return p;
    }
    private static BlacklightInfectedHost morph(GameTestHelper h,ServerPlayer p,DisguiseIdentity id){
        MorphSkillExecutor.clearCooldowns(p);
        return equip(h,p,id);
    }
    private static BlacklightInfectedHost equip(GameTestHelper h,ServerPlayer p,DisguiseIdentity id){
        var state=ModAttachments.getData(p,ModAttachments.PLAYER_STATE);
        state.captureIdentity(id.type());state.setDisguised(true);
        ModAttachments.setData(p,ModAttachments.PLAYER_STATE,state);
        ModAttachments.setData(p,ModAttachments.DISGUISE_IDENTITY,id);
        MorphBodyManager.ensureAndTickBody(p);
        var body=MorphBodyManager.activeBody(p);
        h.assertTrue(body instanceof BlacklightInfectedHost,"missing body");
        var host=(BlacklightInfectedHost)body;
        h.assertTrue(host.speciesId().equals(id.appearance().getCompound("BlacklightHost").getString("Type")),"wrong species");
        return host;
    }
    private static void finish(GameTestHelper h,ServerPlayer p){
        MorphBodyManager.removeBody(p,true);MorphSkillExecutor.clearCooldowns(p);h.succeed();
    }
    private static int index(DisguiseIdentity id,TissueCore core){
        var skills=id.profile().skills();
        for(int i=0;i<skills.size();i++)if(skills.get(i).skillId().equals("organ:"+core.id))return i;
        return -1;
    }
    private static void profile(GameTestHelper h,DisguiseIdentity id,TissueCore core){
        var skills=id.profile().skills();
        h.assertTrue(index(id,core)==1 && skills.get(1).boundKeyCode()==MorphKeyPool.MOUSE_RIGHT
                && skills.get(0).boundKeyCode()==MorphKeyPool.MOUSE_LEFT,"mouse slot mismatch "+skills);
    }
    @GameTest(template="wall_test",timeoutTicks=80)
    public static void graftIdentityAndProfile(GameTestHelper h){
        var a=host(h,"cow",TissueCore.HORN,TissueCore.PATAGIAL_WING,TissueCore.GILL_LAMELLA);
        var b=host(h,"cow",TissueCore.HORN,TissueCore.HYDRAULIC,TissueCore.SETAL_PAD);
        profile(h,a,TissueCore.HORN);profile(h,b,TissueCore.HORN);
        int slot=index(a,TissueCore.PATAGIAL_WING);
        h.assertTrue(slot>=2 && index(a,TissueCore.GILL_LAMELLA)<0 && index(b,TissueCore.SETAL_PAD)<0,"passive got empty binding");
        var fav=a.withProfile(a.profile().withFavorite(true).withReboundKey(slot,79));
        var lib=DisguiseLibrary.EMPTY.upsertCapture(fav).upsertCapture(b).upsertCapture(a);
        var ops=net.minecraft.nbt.NbtOps.INSTANCE;
        var saved=DisguiseLibrary.CODEC.encodeStart(ops,lib).result().orElseThrow();
        var read=DisguiseLibrary.CODEC.parse(ops,saved).result().orElseThrow();
        h.assertTrue(read.equals(lib)&&read.identities().size()==2,"combination collision after reload");
        var p=player(h);
        for(var id:read.identities()){
            var actor=morph(h,p,id);
            var caps=MorphMovementProfile.resolve(actor,id);
            boolean wing=id.matchesAppearance(a);
            if(wing)h.assertTrue(id.profile().skills().get(slot).boundKeyCode()==79 && id.profile().favorite(),"lost preference");
            h.assertTrue(caps.wallClimber()!=wing && caps.breatheUnderwater()==wing,"wrong passive "+caps);
            var inherited=actor.tissueInheritance();
            h.assertTrue(inherited.organs().size()==2 && inherited.meals()==0 && inherited.lastOperation()==null
                    && inherited.organ(wing?TissueCore.PATAGIAL_WING:TissueCore.HYDRAULIC).quality()==OrganQuality.FINE,"genes not restored");
        }
        finish(h,p);
    }
    @GameTest(template="wall_test",timeoutTicks=80)
    public static void acquiredSpringAndSwitch(GameTestHelper h){
        var p=player(h);
        var id=host(h,"cow",TissueCore.CARAPACE,TissueCore.HYDRAULIC);
        profile(h,id,TissueCore.HYDRAULIC);
        var actor=morph(h,p,id);
        int stock=ModAttachments.getData(p,ModAttachments.PLAYER_STATE).getBiomass();
        p.setDeltaMovement(.24,0,.32);
        h.assertTrue(MorphSkillExecutor.triggerSlot(p,1),"earned organ refused");
        var v=p.getDeltaMovement();
        h.assertTrue(v.y>=.63 && v.x==.24 && v.z==.32 && actor.organActionCore()==TissueCore.HYDRAULIC,"spring did not preserve momentum");
        h.assertTrue(ModAttachments.getData(p,ModAttachments.PLAYER_STATE).getBiomass()==stock-3,"wrong spring cost");
        morph(h,p,host(h,"chicken",TissueCore.HYDRAULIC));
        h.assertTrue(!MorphSkillExecutor.triggerSlot(p,1) && ModAttachments.getData(p,ModAttachments.PLAYER_STATE).getBiomass()==stock-3,"morph bypassed ability cooldown");
        finish(h,p);
    }
    @GameTest(template="wall_test",timeoutTicks=80)
    public static void noResourceAndRetry(GameTestHelper h){
        var p=player(h);
        var actor=morph(h,p,host(h,"cow",TissueCore.HORN));
        var state=ModAttachments.getData(p,ModAttachments.PLAYER_STATE);state.spendBiomass(state.getBiomass());
        h.assertTrue(!MorphSkillExecutor.triggerSlot(p,1) && actor.organActionCore()==null && state.getBiomass()==0,"free ram");
        state.addBiomass(5);
        h.assertTrue(MorphSkillExecutor.triggerSlot(p,1) && state.getBiomass()==0,"failed cast imposed cooldown");
        h.assertTrue(!MorphSkillExecutor.triggerSlot(p,1) && state.getBiomass()==0,"repeated cast");
        finish(h,p);
    }
    @GameTest(template="wall_test",timeoutTicks=80)
    public static void glidingChicken(GameTestHelper h){
        var p=player(h);
        var id=host(h,"chicken",TissueCore.PATAGIAL_WING);
        profile(h,id,TissueCore.PATAGIAL_WING);
        var actor=morph(h,p,id);
        var caps=MorphMovementProfile.resolve(actor,id);
        h.assertTrue(caps.glider()&&!caps.fullFlier(),"lost ordinary chicken descent");
        int stock=ModAttachments.getData(p,ModAttachments.PLAYER_STATE).getBiomass();
        h.assertTrue(!MorphSkillExecutor.triggerSlot(p,1) && ModAttachments.getData(p,ModAttachments.PLAYER_STATE).getBiomass()==stock,"wing on ground");
        p.setOnGround(false);p.setDeltaMovement(.14,-.1,.25);p.fallDistance=4;
        h.assertTrue(MorphSkillExecutor.triggerSlot(p,1),"chicken wing refused");
        h.runAfterDelay(1,()->{
            p.tickCount++;MorphBodyManager.ensureAndTickBody(p);
            var v=p.getDeltaMovement();
            h.assertTrue(MorphOrgans.gliding(actor,p) && v.y>-.08 && v.y<0 && v.x==.14 && v.z==.25
                    && p.fallDistance==0 && ModAttachments.getData(p,ModAttachments.PLAYER_STATE).getBiomass()==stock-2,"descent not reduced "+v);
            p.setOnGround(true);
        });
        h.runAfterDelay(2,()->{
            p.tickCount++;MorphBodyManager.ensureAndTickBody(p);
            h.assertTrue(actor.organActionCore()==null && !MorphOrgans.gliding(actor,p),"wing stayed open after landing");
            finish(h,p);
        });
    }
    @GameTest(template="wall_test",timeoutTicks=80)
    public static void ramStopsAtWall(GameTestHelper h){ram(h,true);}
    @GameTest(template="wall_test",timeoutTicks=80)
    public static void ramHitsOnce(GameTestHelper h){ram(h,false);}
    @GameTest(template="wall_test",timeoutTicks=80)
    public static void aquaticBodyAndDryCast(GameTestHelper h){
        var p=player(h);
        for(String species:new String[]{"salmon","squid"}){
            var id=host(h,species,TissueCore.CAUDAL_PROPULSOR);
            profile(h,id,TissueCore.CAUDAL_PROPULSOR);
            var actor=morph(h,p,id);
            var cap=MorphMovementProfile.resolve(actor,id);
            h.assertTrue(cap.aquatic()&&cap.breatheUnderwater()&&!cap.fullFlier(),"swimmer lost propulsion "+cap);
            var data=ModAttachments.getData(p,ModAttachments.PLAYER_STATE);
            int stock=data.getBiomass();
            h.assertTrue(!MorphSkillExecutor.triggerSlot(p,1) && data.getBiomass()==stock && actor.organActionCore()==null,
                    "dry fin cast or consumed biomass");
        }
        finish(h,p);
    }
    @GameTest(template="wall_test",timeoutTicks=80)
    public static void wingsReturnAfterGroundForm(GameTestHelper h){
        var p=player(h);
        for(String species:new String[]{"bee","silverfish","bat"}){
            boolean insect=species.equals("silverfish");
            var id=host(h,species,insect?TissueCore.HYDRAULIC:TissueCore.PATAGIAL_WING);
            var actor=morph(h,p,id);
            var cap=MorphMovementProfile.resolve(actor,id);
            h.assertTrue(cap.fullFlier()!=insect && !cap.aquatic() && !cap.glider(),"leaked family "+species+" "+cap);
            h.assertTrue(MorphBodyManager.allowsAuthorizedFlight(p)!=insect,"flight authority "+species);
        }
        finish(h,p);
    }
    @GameTest(template="wall_test",timeoutTicks=80)
    public static void spiderCastCarriesOverToNewSlot(GameTestHelper h){
        var p=player(h);
        // Fake players are stage zero. Move the web into the other unlocked slot
        // of a legacy binding layout, keeping every move and its own key.
        var a=host(h,"cave_spider",TissueCore.CARAPACE);
        var next=host(h,"spider",TissueCore.HYDRAULIC);
        var order=new java.util.ArrayList<>(next.profile().skills());
        java.util.Collections.swap(order,0,slot(next,"preset:spider_web_leap"));
        var b=next.withProfile(new MorphProfile(next.profile().stats(),order,false));
        var actor=morph(h,p,a);
        h.assertTrue(MorphMovementProfile.resolve(actor,a).wallClimber(),"cannot climb");
        var prey=EntityType.COW.create(h.getLevel());
        prey.setNoAi(true);prey.setNoGravity(true);prey.setPos(p.position().add(0,0,1.5));
        h.getLevel().addFreshEntity(prey);
        int initial=slot(a,"preset:spider_web_leap"),moved=slot(b,"preset:spider_web_leap");
        h.assertTrue(initial==1 && moved==0,"expected new web slot "+initial+" -> "+moved);
        h.assertTrue(MorphSkillExecutor.triggerSlot(p,initial) && p.getDeltaMovement().z>1 && prey.getHealth()<prey.getMaxHealth()
                && prey.hasEffect(net.minecraft.world.effect.MobEffects.POISON),"lost cave spider effect");
        prey.discard();
        equip(h,p,b);
        var current=ModAttachments.peekData(p,ModAttachments.DISGUISE_IDENTITY,DisguiseIdentity.EMPTY);
        h.assertTrue(slot(current,"preset:spider_web_leap")==moved,"skill layout changed during equip");
        p.setDeltaMovement(Vec3.ZERO);p.setOnGround(true);
        h.assertTrue(!MorphSkillExecutor.triggerSlot(p,moved) && p.getDeltaMovement().equals(Vec3.ZERO),"moved preset lost cooldown");
        h.assertTrue(MorphSkillExecutor.triggerSlot(p,1)&&p.getDeltaMovement().y>.6,"unrelated spring blocked by previous slot");
        h.runAfterDelay(48,()->{
            p.tickCount+=48;MorphBodyManager.ensureAndTickBody(p);
            h.assertTrue(MorphSkillExecutor.triggerSlot(p,moved) && p.getDeltaMovement().z>1,"preset never became ready");
            finish(h,p);
        });
    }
    private static int slot(DisguiseIdentity id,String skill){
        var skills=id.profile().skills();
        for(int i=0;i<skills.size();i++)if(skills.get(i).skillId().equals(skill))return i;
        return -1;
    }
    @GameTest(template="wall_test",timeoutTicks=80)
    public static void legacyHostWithoutOrgans(GameTestHelper h){
        var p=player(h);
        var captured=host(h,"spider",TissueCore.HYDRAULIC);
        var old=captured.appearance().copy();var host=old.getCompound("BlacklightHost");
        for(String key:new String[]{"Family","NativeCore","NativeClimbs","MorphSeed","MorphBranch"})host.remove(key);
        old.remove("BlacklightGrafts");
        var legacy=new DisguiseIdentity(captured.type(),captured.family(),old,captured.profile());
        var ops=net.minecraft.nbt.NbtOps.INSTANCE;
        var saved=DisguiseLibrary.CODEC.encodeStart(ops,DisguiseLibrary.EMPTY.upsertCapture(legacy)).result().orElseThrow();
        var restored=DisguiseLibrary.CODEC.parse(ops,saved).result().orElseThrow().identities().get(0);
        h.assertTrue(index(restored,TissueCore.HYDRAULIC)<0 && slot(restored,"native_melee")==0,"stale graft slot or lost basic action");
        var body=morph(h,p,restored);
        h.assertTrue(body.speciesId().equals("minecraft:spider")&&MorphMovementProfile.resolve(body,restored).wallClimber(),"legacy body unusable");
        finish(h,p);
    }
    private static void ram(GameTestHelper h,boolean wall){
        var p=player(h);
        for(int x=1;x<8;x++)for(int z=0;z<=9;z++)h.setBlock(x,39,z,net.minecraft.world.level.block.Blocks.STONE);
        if(wall)for(int x=1;x<8;x++)for(int y=40;y<=44;y++)h.setBlock(x,y,4,net.minecraft.world.level.block.Blocks.STONE);
        var id=host(h,"cow",TissueCore.HORN);profile(h,id,TissueCore.HORN);
        var actor=morph(h,p,id);
        var first=EntityType.COW.create(h.getLevel());var second=EntityType.COW.create(h.getLevel());
        var origin=p.position();first.setPos(origin.add(0,0,wall?4:3.1));second.setPos(origin.add(0,0,5.8));
        for(var mob:java.util.List.of(first,second)){mob.setNoAi(true);mob.setNoGravity(true);h.getLevel().addFreshEntity(mob);}
        h.assertTrue(MorphSkillExecutor.triggerSlot(p,1),"cow ram refused");
        double[] peak={0};
        for(int n=1;n<=16;n++){
            int tick=n;
            h.runAfterDelay(tick,()->{
                p.tickCount++;
                if(tick>6){
                    var v=p.getDeltaMovement();
                    p.move(net.minecraft.world.entity.MoverType.SELF,new Vec3(v.x,-.08,v.z));
                }
                MorphBodyManager.ensureAndTickBody(p);
                peak[0]=Math.max(peak[0],p.getDeltaMovement().horizontalDistance());
                if(tick==5)h.assertTrue(peak[0]==0 && first.getHealth()==first.getMaxHealth(),"contact before release");
                if(tick==16){
                    double distance=p.getZ()-origin.z;
                    System.out.println("RAM322 wall="+wall+" distance="+distance+" peak="+peak[0]+" health="+first.getHealth()+" rear="+second.getHealth());
                    h.assertTrue(peak[0]>1.2 && distance>.5 && (!wall || distance<2.01),"wrong travel");
                    h.assertTrue(wall?first.getHealth()==first.getMaxHealth():first.getHealth()<first.getMaxHealth(),"invalid impact");
                    h.assertTrue(second.getHealth()==second.getMaxHealth() && actor.organActionCore()==null
                            && p.getDeltaMovement().horizontalDistance()<.24,"ran through target or no recovery");
                    first.discard();second.discard();finish(h,p);
                }
            });
        }
    }
}
