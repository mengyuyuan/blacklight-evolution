package com.codex.blacklight.registry;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ImpactSoundRangeTest {
    private static JsonObject read(String asset) throws Exception {
        try (var in = ImpactSoundRangeTest.class.getResourceAsStream("/assets/blacklight/"+asset+".json")) {
            assertNotNull(in, asset);
            try (var reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                return JsonParser.parseReader(reader).getAsJsonObject();
            }
        }
    }
    @Test void registeredDeliveryCoversTheFreeAimSpikeAtEveryUpgrade() {
        double range = com.codex.blacklight.combat.GroundSpikeRules.BASE_CAST_DISTANCE*1.25*1.55;
        assertTrue(ImpactSoundRange.action("skill")>=range);
        assertTrue(ImpactSoundRange.action("consume")>=range);
        assertTrue(ImpactSoundRange.weapon("hammerfists","metal")>16);
        assertTrue(ImpactSoundRange.weapon("muscle_mass","metal")>16);
    }

    @Test void fixedRadiiMatchEverySampleInEachRoutedEvent() throws Exception {
        var basic = Set.of("grip","pierce","cleave","tear","dent","crush","slash","absorb","finish");
        int matches=0;
        for (var pair : read("sounds").entrySet()) {
            String id=pair.getKey();
            String[] parts=id.split("\\.");
            float delivery;
            if (id.startsWith("weapon.")) delivery=ImpactSoundRange.weapon(parts[1],parts[2]);
            else if (id.startsWith("skill.") || (id.startsWith("consume.") && basic.contains(parts[1])))
                delivery=ImpactSoundRange.action(parts[0]);
            else continue;
            var clips=pair.getValue().getAsJsonObject().getAsJsonArray("sounds");
            assertTrue(clips.size()>0,id);
            for(var clip:clips)
                assertEquals(delivery,clip.getAsJsonObject().get("attenuation_distance").getAsFloat(),id);
            matches++;
        }
        assertTrue(matches>90);
    }

    @Test void skillTooltipsHaveTranslatedEntityNames() throws Exception {
        for(String lang: new String[]{"en_us","zh_cn"}) {
            var names=read("lang/"+lang);
            for(String entity: new String[]{"ground_spike","thrown_block","tendril_web","blacklight_spit",
                    "hellfire_blast","hydra_debris","infected_tumor","military_ordnance","supreme_hunter_debris","vehicle_ordnance"})
                assertFalse(names.get("entity.blacklight."+entity).getAsString().isBlank());
        }
    }
}
