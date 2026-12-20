package com.codex.blacklight.gametest;

import com.codex.blacklight.disguise.*;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.TissueCore;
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
public final class MorphOrganGameTest {
    static DisguiseIdentity capture(GameTestHelper h,TissueCore core,long age){
        var host=ModEntities.INFECTED_HOST.get().create(h.getLevel());
        var visual=new CompoundTag();
        visual.putString("Type","minecraft:wolf");visual.putString("Family","ground");
        visual.putBoolean("Quadruped",true);visual.putString("NativeCore",core.key());
        visual.putFloat("Width",.72F);visual.putFloat("Height",.95F);
        var tag=new CompoundTag();tag.put("BlacklightHost",visual);tag.putLong("BlacklightTissueAge",age);
        host.load(tag);
        var captured=DisguiseIdentity.capture(host);
        h.assertTrue(captured!=null && captured.valid(),"missing capture");
        h.assertTrue(captured.appearance().getCompound("BlacklightHost").getLong("MorphSeed")==host.tissueSeed(),"lost seed");
        h.assertTrue(captured.profile().skills().get(0).boundKeyCode()==MorphKeyPool.MOUSE_LEFT,"missing left click");
        var right=captured.profile().skills().get(1);
        h.assertTrue(right.boundKeyCode()==MorphKeyPool.MOUSE_RIGHT && right.skillId().equals("organ:"+core.id),"wrong right click "+captured);
        return captured;
    }
    static void transform(GameTestHelper h,ServerPlayer p,DisguiseIdentity identity,TissueCore expected){
        var state=ModAttachments.getData(p,ModAttachments.PLAYER_STATE);
        state.infect();state.setPrototypeMode(true);state.captureIdentity(identity.type());state.setDisguised(true);
        ModAttachments.setData(p,ModAttachments.PLAYER_STATE,state);
        ModAttachments.setData(p,ModAttachments.DISGUISE_IDENTITY,identity);
        MorphSkillExecutor.clearCooldowns(p);
        MorphBodyManager.ensureAndTickBody(p);
        var body=MorphBodyManager.activeBody(p);
        h.assertTrue(body instanceof BlacklightInfectedHost host && host.nativeTissueCore()==expected
                && host.tissueSeed()==identity.appearance().getCompound("BlacklightHost").getLong("MorphSeed")
                && host.speciesId().equals("minecraft:wolf"),"morph identity mismatch "+body);
    }
    @GameTest(template="wall_test",timeoutTicks=90)
    public static void twoWolfOrgans(GameTestHelper h){
        var a=capture(h,TissueCore.TENDON,240000);
        var b=capture(h,TissueCore.OLFACTORY_TURBINATE,240000);
        var lib=DisguiseLibrary.EMPTY.upsertCapture(a).upsertCapture(b).upsertCapture(capture(h,TissueCore.TENDON,240060));
        h.assertTrue(lib.identities().size()==2 && !a.displayName().equals(b.displayName()),"same-species core dedupe");
        var p=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.randomUUID(),"organ-audit"));
        p.setPos(h.absoluteVec(new Vec3(4.5,40,2)));p.setYRot(0);p.setXRot(0);p.setOnGround(true);p.tickCount=100;
        var target=EntityType.PIG.create(h.getLevel());
        target.setPos(p.position().add(0,0,4));target.setNoAi(true);target.setNoGravity(true);h.getLevel().addFreshEntity(target);
        transform(h,p,a,TissueCore.TENDON);
        h.assertTrue(MorphSkillExecutor.triggerSlot(p,1),"leap refused");
        for(int i=1;i<=6;i++){
            int tick=i;
            h.runAfterDelay(i,()->{
                p.tickCount++;
                MorphBodyManager.ensureAndTickBody(p);
                if(tick==4){
                    h.assertTrue(p.getDeltaMovement().z>1 && p.getDeltaMovement().y>.2,"no physical launch "+p.getDeltaMovement());
                    p.setPos(target.position().add(0,0,-.7));
                }
                if(tick==5)h.assertTrue(target.getHealth()<target.getMaxHealth(),"no contact damage");
                if(tick==6){
                    transform(h,p,b,TissueCore.OLFACTORY_TURBINATE);
                    target.discard();
                    var prey=EntityType.COW.create(h.getLevel());
                    prey.setPos(p.position().add(0,0,4));prey.setNoAi(true);prey.setNoGravity(true);h.getLevel().addFreshEntity(prey);
                    h.assertTrue(p.hasLineOfSight(prey) && prey.isAlive(),"scent fixture obstructed");
                    h.assertTrue(MorphSkillExecutor.triggerSlot(p,1),"no scent result "+prey.getHealth()+" "+p.position());
                    prey.discard();
                    transform(h,p,a,TissueCore.TENDON);
                    h.assertTrue(!MorphSkillExecutor.triggerSlot(p,1),"form swap reset tendon");
                    MorphBodyManager.removeBody(p,true);target.discard();MorphSkillExecutor.clearCooldowns(p);
                    h.succeed();
                }
            });
        }
    }

    @GameTest(template="wall_test",timeoutTicks=80)
    public static void noTargetAndBlockedLeap(GameTestHelper h){
        var p=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.randomUUID(),"organ-wall"));
        p.setPos(h.absoluteVec(new Vec3(4.5,40,2)));p.setYRot(0);p.setXRot(0);p.setOnGround(true);p.tickCount=100;
        var target=EntityType.COW.create(h.getLevel());
        target.setPos(p.position().add(0,0,2.8));target.setNoAi(true);target.setNoGravity(true);h.getLevel().addFreshEntity(target);
        for(int y=39;y<=44;y++)for(int x=1;x<=7;x++)h.setBlock(x,y,3,net.minecraft.world.level.block.Blocks.STONE);
        transform(h,p,capture(h,TissueCore.TENDON,240000),TissueCore.TENDON);
        h.assertTrue(!p.hasLineOfSight(target),"wall fixture");
        h.assertTrue(MorphSkillExecutor.triggerSlot(p,1),"blocked leap not started");
        for(int i=1;i<=6;i++){
            int t=i;
            h.runAfterDelay(i,()->{
                p.tickCount++;p.horizontalCollision=t>=5;
                MorphBodyManager.ensureAndTickBody(p);
                if(t==6){
                    h.assertTrue(target.getHealth()==target.getMaxHealth(),"contact through wall");
                    h.assertTrue(p.getDeltaMovement().horizontalDistance()<.28,"did not brake");
                    MorphBodyManager.removeBody(p,true);target.discard();MorphSkillExecutor.clearCooldowns(p);
                    h.succeed();
                }
            });
        }
    }
    @GameTest(template="wall_test",timeoutTicks=60)
    public static void wingMembraneAndRam(GameTestHelper h){
        var p=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.randomUUID(),"organ-flight"));
        p.setPos(h.absoluteVec(new Vec3(4.5,42,2)));p.setYRot(0);p.setXRot(0);p.setOnGround(true);p.tickCount=100;
        transform(h,p,capture(h,TissueCore.PATAGIAL_WING,240000),TissueCore.PATAGIAL_WING);
        h.assertTrue(!MorphSkillExecutor.triggerSlot(p,1),"gliding from ground");
        p.setOnGround(false);p.setDeltaMovement(0,-1,0);
        h.assertTrue(MorphSkillExecutor.triggerSlot(p,1),"glide refused after failed grounded attempt");
        h.runAfterDelay(1,()->{
            MorphBodyManager.ensureAndTickBody(p);
            h.assertTrue(p.getDeltaMovement().y>-.12 && p.getDeltaMovement().y<0,"no glide effect");
            p.setOnGround(true);p.setDeltaMovement(Vec3.ZERO);
            transform(h,p,capture(h,TissueCore.HORN,240000),TissueCore.HORN);
            h.assertTrue(MorphSkillExecutor.triggerSlot(p,1),"ram refused");
        });
        for(int i=2;i<=7;i++){
            int t=i;
            h.runAfterDelay(i,()->{
                MorphBodyManager.ensureAndTickBody(p);
                if(t==7){
                    h.assertTrue(p.getDeltaMovement().z>1.2 && p.getDeltaMovement().y==0,"no grounded ram");
                    MorphBodyManager.removeBody(p,true);MorphSkillExecutor.clearCooldowns(p);h.succeed();
                }
            });
        }
    }

    @GameTest(template="wall_test",timeoutTicks=60)
    public static void reverseCaptureAndPrimaryAttack(GameTestHelper h){
        var scent=capture(h,TissueCore.OLFACTORY_TURBINATE,240000);
        var leap=capture(h,TissueCore.TENDON,240000);
        var lib=DisguiseLibrary.EMPTY.upsertCapture(scent).upsertCapture(leap);
        var ops=net.minecraft.nbt.NbtOps.INSTANCE;
        var saved=DisguiseLibrary.CODEC.encodeStart(ops,lib).result().orElseThrow();
        var restored=DisguiseLibrary.CODEC.parse(ops,saved).result().orElseThrow();
        h.assertTrue(lib.equals(restored) && restored.identities().size()==2,"shape library save/load");
        for(var identity:restored.identities()){
            var p=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.randomUUID(),"organ-primary"));
            p.setPos(h.absoluteVec(new Vec3(4.5,40,2)));p.setYRot(0);p.setXRot(8);p.setOnGround(true);p.tickCount=100;
            transform(h,p,identity,identity.matchesAppearance(leap)?TissueCore.TENDON:TissueCore.OLFACTORY_TURBINATE);
            var prey=EntityType.COW.create(h.getLevel());
            prey.setPos(p.position().add(0,0,2.25));prey.setNoAi(true);prey.setNoGravity(true);h.getLevel().addFreshEntity(prey);
            h.assertTrue(MorphSkillExecutor.triggerSlot(p,0) && prey.getHealth()<prey.getMaxHealth(),"left click after reload");
            h.assertTrue(!MorphSkillExecutor.triggerSlot(p,0),"melee cooldown bypass");
            var species=identity.profile().skills().get(2);
            h.assertTrue(species.skillId().equals("preset:beast_pounce") && species.boundKeyCode()!=0,"native species skill missing: "+species);
            var limits=com.codex.blacklight.apex.ApexMorphLimits.forStage(
                    com.codex.blacklight.apex.ApexVirusEngine.effectiveMorphStage(p),com.codex.blacklight.apex.ApexWorldData.get(p.server).active());
            boolean ok=MorphSkillExecutor.triggerSlot(p,2);
            h.assertTrue(ok==(limits.maxSkillSlots()>2),"species slot limit");
            if(ok)h.assertTrue(p.getDeltaMovement().horizontalDistance()>.7,"species pounce missing");
            prey.discard();MorphBodyManager.removeBody(p,true);MorphSkillExecutor.clearCooldowns(p);
        }
        h.succeed();
    }
}
