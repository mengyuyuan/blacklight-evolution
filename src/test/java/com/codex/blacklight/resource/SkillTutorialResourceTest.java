package com.codex.blacklight.resource;

import com.codex.blacklight.client.screen.SkillTutorial;
import com.codex.blacklight.power.*;
import com.google.gson.*;
import com.codex.blacklight.util.TutorialFrames;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SkillTutorialResourceTest {
    @Test void everyPurchasableSkillHasTranslatedInstructionsAndAnAnimatedDemo()throws Exception{
        Set<String> ids=new LinkedHashSet<>(List.of("mode","grab","target_lock","disguise","groundspike","claws"));
        for(var u:MovementUpgrade.values())ids.add(u.id());
        for(var u:ClawUpgrade.values())ids.add(u.id());
        for(var u:CombatSkill.values())ids.add(u.id());
        for(var u:GrowthUpgrade.values())ids.add(u.id);
        for(var u:PowerForm.values())if(u!=PowerForm.NONE)ids.add(u.id());
        var zh=json("lang/zh_cn.json");var en=json("lang/en_us.json");var manifest=json("tutorials/manifest.json");
        Set<String> checked=new HashSet<>();
        for(String id:ids){
            var tutorial=SkillTutorial.forSkill(id);
            for(var language:List.of(zh,en)){
                assertTrue(language.has("upgrade.blacklight."+id),id);
                for(String field:List.of("controls","steps")){
                    String key="tutorial.blacklight."+tutorial.instructionFamily()+"."+field;
                    assertTrue(language.has(key),id+": "+key);
                    var matcher=java.util.regex.Pattern.compile("%(\\d+)\\$s").matcher(language.get(key).getAsString());
                    while(matcher.find())assertTrue(Integer.parseInt(matcher.group(1))<=tutorial.bindings().length,"Unresolved binding in "+id);
                }
            }
            assertTrue(manifest.has(tutorial.family()),id);
            if(!checked.add(tutorial.family()))continue;
            var metadata = manifest.getAsJsonObject(tutorial.family());
            try (var stream = resource("tutorials/" + tutorial.family() + ".blt")) {
                var clip = TutorialFrames.unpack(stream.readNBytes(TutorialFrames.MAX_BYTES + 1), () -> false);
                int count = clip.pixels().size();
                assertTrue(count > 1 && count <= 180);
                assertEquals(320, clip.width());
                assertEquals(180, clip.height());
                assertEquals(metadata.get("frames").getAsInt(), count);
                assertEquals(metadata.get("duration_ms").getAsInt(), clip.duration());
                assertEquals(320 * 180, clip.pixels().get(count - 1).length);
            }
        }
    }
    @Test void gameplayMessagesDoNotTeachHardCodedButtons()throws Exception{
        for(String language:List.of("zh_cn","en_us")){
            var data=json("lang/"+language+".json");
            for(String id:List.of("infected","prototype_mode_required","survival_locked","consume_no_target","grab_held","grab_mounted","gene_unlocked","identity_captured","disguise_enabled","awakening_guide")){
                String message=data.get("message.blacklight."+id).getAsString();
                assertFalse(message.matches(".*(按 [BEZU]|右键|左键|[Pp]ress [BEZU]|[Rr]ight.click|[Ll]eft.click).*"),id);
            }
        }
    }
    @Test void openingDemosExplainTheRemainingGroundedHits()throws Exception{
        var lessons=json("tutorials/lessons.json").getAsJsonObject("lessons");
        for(String key:List.of("hammer","blade")){
            boolean hammer=key.equals("hammer");
            var move=hammer?com.codex.blacklight.combat.WeaponMove.HAMMER_JAB
                    :com.codex.blacklight.combat.WeaponMove.BLADE_CUT;
            int taps=0,chain=0;
            for(var entry:lessons.getAsJsonObject(key).getAsJsonArray("cues")){
                var cue=entry.getAsJsonArray();
                if(cue.size()>2&&cue.get(2).getAsString().equals("key.attack"))taps++;
            }
            while(move!=null&&chain<16){chain++;move=move.nextAttack();}
            assertEquals(3,taps,key);
            assertEquals(hammer?4:5,chain,key);
            for(String language:List.of("zh_cn","en_us")){
                String last=language.equals("zh_cn")?(hammer?"第四":"第五"):(hammer?"fourth":"fifth");
                String tip=json("lang/"+language+".json").get("guide.blacklight.tip."+key).getAsString();
                assertTrue(tip.contains(last),key+" "+language);
                var drills=json("patchouli_books/survival_manual/"+language+"/entries/drills.json");
                assertTrue(drills.toString().contains(last));
                try(var in=new InputStreamReader(resource("field_manual/"+language+".json"),StandardCharsets.UTF_8)){
                    assertTrue(JsonParser.parseReader(in).toString().contains(last));
                }
            }
        }
    }
    private static InputStream resource(String path){var in=SkillTutorialResourceTest.class.getResourceAsStream("/assets/blacklight/"+path);assertNotNull(in,path);return in;}
    private static JsonObject json(String path)throws Exception{try(var in=new InputStreamReader(resource(path),StandardCharsets.UTF_8)){return JsonParser.parseReader(in).getAsJsonObject();}}
}
