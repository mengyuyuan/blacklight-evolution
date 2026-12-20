package com.codex.blacklight.disguise;

import com.codex.blacklight.infection.TissueCore;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class MorphOrgansTest {
    private static DisguiseIdentity wolf(TissueCore core,long age,long seed,boolean host){
        var tag=new CompoundTag();
        if(host){
            var data=new CompoundTag();data.putString("Type","minecraft:wolf");
            data.putString("NativeCore",core.key());data.putLong("MorphSeed",seed);
            tag.put("BlacklightHost",data);tag.putLong("BlacklightTissueAge",age);
        }else{
            tag.putString("BlacklightNativeCore",core.key());tag.putLong("BlacklightNativeAge",age);
            tag.putLong("BlacklightNativeSeed",seed);
        }
        var skills=List.of(new CapturedSkill("native_melee","bite",CapturedSkill.SkillKind.NATIVE_MELEE,10,MorphKeyPool.MOUSE_LEFT,""),
                new CapturedSkill("preset:beast_pounce","pounce",CapturedSkill.SkillKind.PRESET_BOSS,40,MorphKeyPool.MOUSE_RIGHT,""));
        return new DisguiseIdentity(host?"blacklight:infected_host":"minecraft:wolf","ground",tag,
                new MorphProfile(new MorphStatsSnapshot(22,6,1,0,.25F,0,0,.7F,1,.8F,true,true),skills,false));
    }
    @Test void onlyTheCoreSeparatesIdenticalHosts(){
        for(boolean host:new boolean[]{false,true}){
            var leap=wolf(TissueCore.TENDON,50000,42,host);
            var nose=wolf(TissueCore.OLFACTORY_TURBINATE,50000,42,host);
            var again=wolf(TissueCore.TENDON,50001,43,host);
            assertTrue(leap.matchesAppearance(again));
            assertFalse(leap.matchesAppearance(nose));
            assertEquals(2,DisguiseLibrary.EMPTY.upsertCapture(leap).upsertCapture(nose).upsertCapture(again).identities().size());
            assertEquals(leap,leap.compact());
        }
    }
    @Test void shortIdsAndQualifiedIdsShareAForm(){
        for(boolean host:new boolean[]{false,true}){
            var a=wolf(TissueCore.TENDON,100,1,host);
            var b=wolf(TissueCore.TENDON,999,2,host);
            if(host)b.appearance().getCompound("BlacklightHost").putString("NativeCore",TissueCore.TENDON.id);
            else b.appearance().putString("BlacklightNativeCore",TissueCore.TENDON.id);
            assertTrue(a.matchesAppearance(b));
        }
    }
    @Test void retainSpeciesActionAndRebind(){
        for(var ability:MorphOrgans.Ability.values()){
            var form=wolf(ability.core,82000,42,true);
            var skills=form.profile().skills();
            assertEquals(MorphKeyPool.MOUSE_LEFT,skills.get(0).boundKeyCode());
            assertEquals(ability.id(),skills.get(1).skillId());
            assertEquals(MorphKeyPool.MOUSE_RIGHT,skills.get(1).boundKeyCode());
            assertEquals("preset:beast_pounce",skills.get(2).skillId());
            assertEquals(3L,skills.stream().map(CapturedSkill::boundKeyCode).distinct().count());
            var rebound=form.withProfile(form.profile().withReboundKey(1,79).withFavorite(true));
            assertEquals(79,rebound.compact().profile().skills().get(1).boundKeyCode());
            assertTrue(rebound.profile().favorite());
        }
    }
    @Test void largeEquipmentDoesNotEraseCore(){
        var id=wolf(TissueCore.HORN,100000,9,true);
        id.appearance().getCompound("BlacklightHost").putString("Visual","x".repeat(4096));
        assertEquals(MorphOrgans.Ability.RAM,MorphOrgans.resolve(id.compact().appearance()));
    }
    @Test void relativeScentTracksTurning(){
        var z=new Vec3(0,0,4);
        assertEquals("正前",MorphOrgans.bearing(0,z));
        assertEquals("左侧",MorphOrgans.bearing(90,z));
        assertEquals("右侧",MorphOrgans.bearing(-90,z));
        assertEquals("身后",MorphOrgans.bearing(180,z));
    }
}
