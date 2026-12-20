package com.codex.blacklight.disguise;

import com.codex.blacklight.infection.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class MorphHabitatTest {
    private static DisguiseIdentity form(String type,String family){
        var tag=new CompoundTag();var host=new CompoundTag();
        host.putString("Type",type);
        if(family!=null)host.putString("Family",family);
        tag.put("BlacklightHost",host);
        return new DisguiseIdentity("blacklight:infected_host","ground",tag,MorphProfile.EMPTY);
    }
    @Test void aquaticLegacyAndModdedHost(){
        for(var id:List.of(form("minecraft:cod",null),form("minecraft:squid","water"),form("example:reef_lurker","water"))){
            var c=MorphMovementProfile.resolve(null,id);
            assertTrue(c.aquatic() && c.breatheUnderwater());
            assertFalse(c.fullFlier() || c.glider());
        }
        assertFalse(MorphMovementProfile.resolve(null,form("example:cod","ground")).aquatic());
    }
    @Test void canIdentifySpeciesBeforeBodyLoads(){
        assertTrue(MorphMovementProfile.resolve(null,form("minecraft:spider",null)).wallClimber());
        assertTrue(MorphMovementProfile.resolve(null,form("minecraft:cave_spider","ground")).wallClimber());
        assertTrue(MorphMovementProfile.resolve(null,form("minecraft:bee",null)).fullFlier());
        assertTrue(MorphMovementProfile.resolve(null,form("example:glider","air")).fullFlier());
        var chicken=MorphMovementProfile.resolve(null,form("minecraft:chicken","air"));
        assertTrue(chicken.glider());assertFalse(chicken.fullFlier());
        assertEquals(MorphMovementProfile.Capabilities.NONE,MorphMovementProfile.resolve(null,form("example:spider","ground")));
    }
    @Test void gillAloneDoesNotAddSwimPropulsion(){
        var id=MorphGraftsTest.form(false,TissueCore.GILL_LAMELLA,TissueInheritance.EMPTY);
        assertTrue(MorphMovementProfile.canBreatheUnderwater(null,id));
        assertFalse(MorphMovementProfile.resolve(null,id).aquatic());
    }
    @Test void unbackedSkillsAndDuplicatesLeaveNoEmptyBindings(){
        var good=MorphGraftsTest.form(false,TissueCore.HYDRAULIC,TissueInheritance.EMPTY);
        var main=good.profile().skills().get(0);
        var jump=good.profile().skills().get(1).withKey(79);
        var stale=new CapturedSkill("organ:absent","stale",CapturedSkill.SkillKind.PRESET_BOSS,20,71,"");
        var lost=MorphOrgans.Ability.SWIM.skill(82);
        var id=good.withProfile(new MorphProfile(good.profile().stats(),List.of(main,stale,lost,jump,jump.withKey(83)),true)).compact();
        assertTrue(id.profile().favorite());
        assertEquals(List.of(main,jump),id.profile().skills());
        assertEquals(TissueCore.HYDRAULIC,MorphOrgans.preview(id.profile(),-1));
    }
    @Test void legacyWithoutOrgansPreservesNativeSkills(){
        var orig=MorphGraftsTest.form(false,TissueCore.HYDRAULIC,TissueInheritance.EMPTY);
        var old=new DisguiseIdentity(orig.type(),"ground",form("minecraft:wolf","ground").appearance(),orig.profile());
        assertNull(MorphOrgans.preview(old.profile(),0));
        assertEquals(2,old.profile().skills().size());
        assertEquals(orig.profile().skills().get(2),old.profile().skills().get(1));
        assertEquals(orig.profile().skills().get(0),old.profile().skills().get(0));
    }
    @Test void timersFollowSkillWhenBindingsMove(){
        var id=form("minecraft:spider","ground");
        var id2=form("minecraft:cave_spider","ground");
        var web=new CapturedSkill("preset:spider_web_leap","web",CapturedSkill.SkillKind.PRESET_BOSS,45,79,"");
        var spring=MorphOrgans.Ability.SPRING.skill(79);
        var timers=new MorphCooldowns();
        timers.start(id,web,500,545,45);
        assertNotNull(timers.read(id2,web.withKey(80),544));
        assertNull(timers.read(id2,spring,510));
        assertNull(timers.read(id2,web,545));
        assertNull(timers.read(id,web,1));
    }
    @Test void genericDelegatesAreSpecificToTheirSpecies(){
        var spine=new CapturedSkill("ranged_mob","ranged",CapturedSkill.SkillKind.RANGED_MOB,20,79,"performRangedAttack");
        var timers=new MorphCooldowns();
        timers.start(form("minecraft:skeleton","ground"),spine,400,420,20);
        assertNull(timers.read(form("minecraft:llama","ground"),spine,401));
        assertNotNull(timers.read(form("minecraft:skeleton","ground"),spine,419));
    }
    @Test void previewCyclesBoundOrgans(){
        var id=MorphGraftsTest.form(false,TissueCore.HYDRAULIC,MorphGraftsTest.genes(80,TissueCore.CAUDAL_PROPULSOR));
        assertEquals(TissueCore.HYDRAULIC,MorphOrgans.preview(id.profile(),0));
        assertEquals(TissueCore.CAUDAL_PROPULSOR,MorphOrgans.preview(id.profile(),1));
        assertEquals(TissueCore.HYDRAULIC,MorphOrgans.preview(id.profile(),2));
    }
}
