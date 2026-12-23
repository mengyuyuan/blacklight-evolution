package com.codex.blacklight.disguise;

import com.codex.blacklight.infection.TissueCore;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import static org.junit.jupiter.api.Assertions.*;

class MorphLanguageTest {
    private static JsonObject read(String language) throws Exception {
        return JsonParser.parseString(Files.readString(Path.of(
                "src/main/resources/assets/blacklight/lang/" + language + ".json"))).getAsJsonObject();
    }

    @Test void bothLocalesCoverAllActiveAndPassiveLabelsWithoutChangingIdentityData() throws Exception {
        var en = read("en_us");
        var zh = read("zh_cn");
        var ids = new HashSet<String>();
        for (var a : MorphOrgans.Ability.values()) {
            assertTrue(ids.add(a.id()));
            assertEquals(a.name, zh.get(a.translation).getAsString());
            assertFalse(en.get(a.translation).getAsString().isBlank());
            assertNotEquals(a.name, en.get(a.translation).getAsString());
            assertEquals(a.skill(42).meta(), zh.get(a.translation + ".tip").getAsString().replace("%s", "" + a.cost));
            assertTrue(en.get(a.translation + ".tip").getAsString().contains("%s biomass"));
        }
        for (var file : new JsonObject[]{en, zh}) {
            for (var f : MorphPhysiology.Function.values())
                assertTrue(file.has("morph.blacklight.trait." + f.name().toLowerCase(Locale.ROOT)));
            for (var c : TissueCore.values()) assertTrue(file.has("upgrade.blacklight." + c.id), c.id);
            for (int i = 0; i < 8; i++) assertTrue(file.has("morph.blacklight.bearing." + i));
        }
        assertEquals(21, ids.size());
    }

    @Test void thirdPartySkillTextIsNotChangedByTheOrganCatalog() {
        var s = new CapturedSkill("foreign:skill", "Custom attack", CapturedSkill.SkillKind.PRESET_BOSS,
                45, 81, "third party");
        assertEquals(s.displayName(), MorphOrgans.skillName(s));
        assertEquals(s.meta(), MorphOrgans.skillHint(s));
        assertEquals(s.displayName(), MorphOrgans.skillComponent(s).getString());
    }
}
