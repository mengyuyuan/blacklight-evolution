package com.codex.blacklight.client.animation;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ShieldStyleTest {
    private static JsonObject model(String name) throws IOException {
        try(var input=ShieldStyleTest.class.getResourceAsStream("/assets/blacklight/models/"+name+".json")){
            assertNotNull(input,name);
            return JsonParser.parseReader(new InputStreamReader(input,StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
    @Test void bothShieldsUseTheWeaponAtlases() throws IOException {
        for(String shield:List.of("shield_block","shield_heller_spiked")){
            var mesh=model(shield);
            for(String weapon:List.of("claw_blender","form_blade","form_hammerfists")){
                var reference=model(weapon);
                for(String key:List.of("texture","emissiveTexture")){
                    assertNotNull(reference.get(key),weapon);
                    assertEquals(reference.get(key),mesh.get(key),shield);
                }
            }
        }
    }
    @Test void faceUvsStayInsideTheirSwatchAtEveryDamageStage() throws IOException {
        for(String shield:List.of("shield_block","shield_heller_spiked")){
            var mesh=model(shield);
            assertEquals(9,mesh.getAsJsonArray("materials").size());
            Set<Integer> stages=new HashSet<>(),materials=new HashSet<>();
            for(var part:mesh.getAsJsonArray("parts")){
                var p=part.getAsJsonObject();
                int m=p.get("material").getAsInt();
                stages.add(p.get("maxStage").getAsInt());
                materials.add(m);
                assertEquals(8,p.getAsJsonArray("points").size());
                assertEquals(m==7||m==8,p.get("vein").getAsBoolean());
                var uv=p.getAsJsonArray("uv");
                double u0=uv.get(0).getAsDouble(),u1=uv.get(2).getAsDouble();
                double v0=uv.get(1).getAsDouble(),v1=uv.get(3).getAsDouble();
                assertTrue(u0>m/9.0 && u0<u1 && u1<(m+1)/9.0,shield);
                assertTrue(v0>0 && v0<v1 && v1<1,shield);
            }
            assertEquals(Set.of(0,1,2,3),stages);
            assertEquals(Set.of(0,1,2,3,4,5,6,7,8),materials);
        }
    }
}
