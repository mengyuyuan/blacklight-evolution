package com.codex.blacklight.disguise;

import com.codex.blacklight.infection.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.codex.blacklight.infection.TissueCore.*;

class MorphGraftsTest {
    static TissueInheritance genes(double value,TissueCore... types){
        var organs=new EnumMap<TissueCore,TissueInheritance.Organ>(TissueCore.class);
        for(var type:types)organs.put(type,new TissueInheritance.Organ(value,18,200,0,3,8765432101L,2,OrganQuality.FINE));
        return new TissueInheritance(organs,12,900,true,UUID.randomUUID(),900);
    }
    static DisguiseIdentity form(boolean nativeMob,TissueCore core,TissueInheritance genes){
        var tag=new CompoundTag();
        if(nativeMob){
            tag.putString("BlacklightNativeCore",core.key());
            tag.putLong("BlacklightNativeAge",80000);
            tag.putLong("BlacklightNativeSeed",11111L);
        }else{
            var host=new CompoundTag();
            host.putString("Type","minecraft:cow");host.putString("Family","ground");
            host.putString("NativeCore",core.key());host.putLong("MorphSeed",11111L);
            host.putFloat("Width",.9F);host.putFloat("Height",1.4F);
            tag.put("BlacklightHost",host);tag.putLong("BlacklightTissueAge",80000);
        }
        MorphGrafts.capture(tag,genes);
        var melee=new CapturedSkill("native_melee","hit",CapturedSkill.SkillKind.NATIVE_MELEE,10,MorphKeyPool.MOUSE_LEFT,"");
        var nativeSkill=new CapturedSkill("preset:beast_pounce","species",CapturedSkill.SkillKind.PRESET_BOSS,40,MorphKeyPool.MOUSE_RIGHT,"");
        return new DisguiseIdentity(nativeMob?"sample:beast":"blacklight:infected_host","ground",tag,
                new MorphProfile(new MorphStatsSnapshot(22,6,1,0,.25F,0,0,.9F,1.4F,.8F,true,true),List.of(melee,nativeSkill),false));
    }
    @Test void onlyMatureIntegratedTissueSurvives(){
        var tag=new CompoundTag();
        var map=Map.of(TENDON,new TissueInheritance.Organ(22,1,200,1,0,1),
                HORN,new TissueInheritance.Organ(0,99,200,0,0,1),SETAL_PAD,new TissueInheritance.Organ(43,6,100,0,0,1));
        MorphGrafts.capture(tag,new TissueInheritance(map,20,100,true,UUID.randomUUID(),1));
        var loaded=MorphGrafts.decode(tag);
        assertEquals(Set.of(SETAL_PAD),loaded.organs().keySet());
        assertEquals(43,loaded.organ(SETAL_PAD).integrated());
        assertEquals(0,loaded.organ(SETAL_PAD).pending());
        assertEquals(0,loaded.meals());assertNull(loaded.lastOperation());assertFalse(loaded.qualified());
    }
    @Test void sameHostSameBirthDifferentGraftsStaySeparate(){
        for(boolean nativeMob:new boolean[]{true,false}){
            var a=form(nativeMob,HORN,genes(20,TENDON,GILL_LAMELLA));
            var b=form(nativeMob,HORN,genes(20,TENDON,SETAL_PAD));
            var c=form(nativeMob,HORN,genes(55,GILL_LAMELLA,TENDON));
            assertFalse(a.matchesAppearance(b));assertTrue(a.matchesAppearance(c));
            var first=a.withProfile(a.profile().withReboundKey(3,79).withFavorite(true));
            var lib=DisguiseLibrary.EMPTY.upsertCapture(first).upsertCapture(b).upsertCapture(c);
            assertEquals(2,lib.identities().size());
            var same=lib.identities().stream().filter(e->e.matchesAppearance(a)).findFirst().orElseThrow();
            assertTrue(same.profile().favorite());assertEquals(79,same.profile().skills().get(3).boundKeyCode());
            assertEquals(MorphKeyPool.MOUSE_LEFT,same.profile().skills().get(0).boundKeyCode());
            assertEquals(MorphKeyPool.MOUSE_RIGHT,same.profile().skills().get(1).boundKeyCode());
            assertEquals("preset:beast_pounce",same.profile().skills().get(2).skillId());
            assertEquals("organ:elastic_tendon",same.profile().skills().get(3).skillId());
            assertTrue(MorphGrafts.has(a,GILL_LAMELLA));assertFalse(MorphGrafts.has(a,SETAL_PAD));
            assertEquals(4,a.profile().skills().size());
        }
    }
    @Test void bodyAndBothPreviewsRecoverSameGenes(){
        for(boolean nativeMob:new boolean[]{true,false}){
            var id=form(nativeMob,HORN,genes(22,TENDON,HYDRAULIC,CAUDAL_PROPULSOR));
            var tag=id.bodyTag();
            if(nativeMob)id.restoreNativeGenes(tag);
            var decoded=TissueInheritanceCodec.read(tag.getCompound(nativeMob?"Genes":"BlacklightTissueInheritance"));
            assertEquals(8765432101L,decoded.organ(TENDON).variant());
            assertEquals(OrganQuality.FINE,decoded.organ(TENDON).quality());
            assertEquals(2,decoded.organ(TENDON).donorPlan());assertEquals(3,decoded.organ(TENDON).weapons());
            assertFalse(tag.contains(MorphGrafts.KEY));
            assertTrue(id.appearance().contains(MorphGrafts.KEY));
            if(nativeMob)assertEquals(11111L,tag.getLong("MorphSeed"));
        }
    }
    @Test void allOrgansFitEvenWithOversizeVisual(){
        for(boolean nativeMob:new boolean[]{true,false}){
            var id=form(nativeMob,HORN,genes(80,TissueCore.values()));
            id.appearance().putString("HandItems","X".repeat(12000));
            if(!nativeMob)id.appearance().getCompound("BlacklightHost").putString("Visual","X".repeat(4096));
            var saved=id.compact();
            assertEquals(Set.of(TissueCore.values()),MorphGrafts.decode(saved.appearance()).organs().keySet());
            assertEquals(MorphProfile.MAX_SKILLS,saved.profile().skills().size());
            assertEquals(6,saved.profile().skills().stream().map(CapturedSkill::boundKeyCode).distinct().count());
            assertEquals(saved,saved.compact());
            assertTrue(MorphOrgans.details(saved).stream().anyMatch(t->t.contains("未入槽")));
        }
    }
    @Test void sameCoreNeverDoubleBindsAndUnknownBitsNeverMintPowers(){
        var a=form(false,HORN,genes(34,HORN));
        assertEquals(3,a.profile().skills().size());
        for(byte[] invalid:new byte[][]{{14,4},{7,-1,0,66,0,0,0,1},{7,5,0,127,-128,0,0,1},{99,9}}){
            var bad=new CompoundTag();bad.putByteArray(MorphGrafts.KEY,invalid);
            assertTrue(MorphGrafts.decode(bad).organs().isEmpty());
            assertTrue(MorphGrafts.grafts(bad).isEmpty());
        }
    }
    @Test void acquiredSkillCanLeadButUnboundControlsStayUnbound(){
        var id=form(false,CARAPACE,genes(23,PATAGIAL_WING,GILL_LAMELLA));
        assertEquals("organ:patagial_wing",id.profile().skills().get(1).skillId());
        assertEquals(MorphKeyPool.MOUSE_RIGHT,id.profile().skills().get(1).boundKeyCode());
        var old=id.withProfile(id.profile().withReboundKey(1,0));
        assertEquals(0,old.compact().profile().skills().get(1).boundKeyCode());
        assertTrue(old.profile().skills().get(1).meta().contains("生物质"));
    }
    @Test void steeringWrapsAndContactRejectsCorners(){
        var faced=Vec3.directionFromRotation(0,179);
        assertTrue(MorphOrgans.steer(faced,-176,4).distanceTo(Vec3.directionFromRotation(0,-177))<.001);
        assertTrue(MorphOrgans.steer(new Vec3(0,0,1),90,4).distanceTo(Vec3.directionFromRotation(0,4))<.001);
        var start=Vec3.ZERO;var end=new Vec3(2,0,2);
        assertFalse(MorphOrgans.swept(new AABB(0,0,1.7,.2,1,2),start,end,.4,1.2));
        assertTrue(MorphOrgans.swept(new AABB(1,0,1,1.15,1,1.15),start,end,.4,1.2));
        assertFalse(MorphOrgans.swept(new AABB(1,3,1,1.15,4,1.15),start,end,.4,1.2));
    }
    @Test void landingFoldsWingsAndBreaksTheFallOnlyAfterContact(){
        var pose=new MorphPosture();
        for(int i=0;i<=5;i++)pose.tick(i,0,true,-1,.1F,PATAGIAL_WING,i);
        assertEquals(1,pose.wings(1));assertEquals(0,pose.landing(1));
        pose.tick(6,22,false,0,.25F,null,0);
        assertEquals(1,pose.landing(1));assertTrue(pose.turn(1)>0);
        pose.tick(6,22,false,0,.25F,null,0);
        assertEquals(.78F,pose.wings(1),.001F);
        for(int i=7;i<=12;i++)pose.tick(i,22,false,0,0,null,0);
        assertEquals(0,pose.wings(1));assertEquals(0,pose.landing(1));
    }
    @Test void ramCompressesBeforeLaunchAndRelaxesOnAbort(){
        var pose=new MorphPosture();
        for(int i=1;i<=6;i++)pose.tick(i,0,false,0,.1F,HORN,i);
        assertEquals(1,pose.brace(1));
        pose.tick(7,0,false,0,0,null,0);
        assertTrue(pose.brace(1)<1 && pose.brace(1)>0);
        pose.tick(55,0,false,0,0,null,0);
        assertEquals(0,pose.brace(0));assertEquals(0,pose.brace(1));
    }
}
