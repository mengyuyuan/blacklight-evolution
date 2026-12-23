package com.codex.blacklight.disguise;
import com.codex.blacklight.infection.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static com.codex.blacklight.infection.TissueCore.*;
import static org.junit.jupiter.api.Assertions.*;

class GraftLoadoutTest {
    @Test void everyCatalogEntryIsActiveOrFunctional() {
        assertEquals(72,TissueCore.values().length);
        assertEquals(21,MorphOrgans.Ability.values().length);
        for(var core:TissueCore.values()){
            assertEquals(core,MorphGrafts.choice(MorphGrafts.code(core)));
            assertEquals(MorphOrgans.ability(core)!=null,MorphPhysiology.function(core)==MorphPhysiology.Function.ACTION,core.id);
        }
        assertNull(MorphGrafts.choice(255));
        for(var action:MorphOrgans.Ability.values()) {
            assertTrue(action.cost>0 && action.cooldown>GraftAction.windup(action)+7);
            if(GraftAction.extended(action))assertTrue(GraftAction.windup(action)>=2);
        }
    }
    @Test void fullBankCyclesEveryOwnedOrganWithoutChangingBindingsRanksOrSpecies() {
        var original=MorphGraftsTest.form(false,HORN,MorphGraftsTest.genes(85,TissueCore.values()));
        var form=original;
        var keys=original.activeSkills().stream().map(CapturedSkill::boundKeyCode).toList();
        var abilities=new HashSet<String>();
        for(int n=0;n<MorphOrgans.Ability.values().length;n++) {
            assertTrue(original.matchesAppearance(form));
            assertEquals(keys,form.activeSkills().stream().map(CapturedSkill::boundKeyCode).toList());
            assertEquals(6,form.activeSkills().size());
            assertEquals(6,form.activeSkills().stream().map(CapturedSkill::skillId).distinct().count());
            assertEquals("native_melee",form.activeSkills().get(0).skillId());
            assertEquals("preset:beast_pounce",form.activeSkills().get(2).skillId());
            abilities.add(form.activeSkills().get(1).skillId());
            assertFalse(form.bodyTag().contains(MorphLoadout.KEY));
            form=MorphLoadout.cycle(form).compact();
        }
        assertEquals(21,abilities.size());
        assertEquals(original.activeSkills(),form.activeSkills());
        var library=DisguiseLibrary.EMPTY.upsertCapture(form);
        assertSame(library,library.cycleOrgan(library.revision()-1,0));
        assertSame(library,library.cycleOrgan(library.revision(),-1));
        assertNotEquals(library.revision(),library.cycleOrgan(library.revision(),0).revision());
    }
    @Test void fullPresetRosterAndCorruptChoiceNeverLoseASpeciesSkill() {
        var id=MorphGraftsTest.form(true,VENOM_GLAND,TissueInheritance.EMPTY);
        var source=new ArrayList<CapturedSkill>();
        for(int i=0;i<6;i++)source.add(new CapturedSkill("preset:body_"+i,"test",CapturedSkill.SkillKind.PRESET_BOSS,12,80+i,""));
        var full=id.withProfile(new MorphProfile(id.profile().stats(),source,true));
        assertEquals(source,full.activeSkills());
        var next=MorphLoadout.cycle(full);
        assertEquals("organ:venom_gland",next.activeSkills().get(1).skillId());
        assertEquals(source,MorphLoadout.cycle(next.compact()).activeSkills());
        var corrupt=next.appearance().copy();
        corrupt.putByte(MorphLoadout.KEY,(byte)MorphGrafts.code(CORROSIVE_GLAND));
        assertEquals(source,new DisguiseIdentity(id.type(),id.family(),corrupt,full.profile()).activeSkills());
    }
    @Test void traitsAreScopedToMatureCapturedCores() {
        var id=MorphGraftsTest.form(true,GRASP,MorphGraftsTest.genes(80,MUSCLE,GRASP,HEART,NACRE,LATERAL_LINE));
        var traits=MorphPhysiology.resolve(id);
        assertEquals(.18,traits.reach(),.001);
        assertEquals(1.04,traits.attack(),.001);
        assertTrue(traits.endurance()>1 && traits.toughness()>0);
        assertTrue(traits.speed(true,false)>traits.speed(false,false));
        assertTrue(GraftAction.reach(MorphOrgans.Ability.ARC,true).includes(36,-.99));
        assertFalse(GraftAction.reach(MorphOrgans.Ability.ARC,false).includes(36,-.99));
        assertFalse(GraftAction.reach(MorphOrgans.Ability.FLARE,false).includes(5,.32));
    }
}
