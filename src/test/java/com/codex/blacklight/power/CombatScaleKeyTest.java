package com.codex.blacklight.power;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CombatScaleKeyTest {
    @Test void commonModifierKeysKeepExistingSaveIds(){
        for(String path:new String[]{"health_units","combat_speed","combat_attack_speed"}){
            var key=new ResourceLocation("blacklight",path);
            var expected=UUID.nameUUIDFromBytes(key.toString().getBytes(StandardCharsets.UTF_8));
            assertEquals(expected,CombatScale.modifierId(key));
            assertSame(CombatScale.modifierId(key),CombatScale.modifierId(new ResourceLocation("blacklight",path)));
            var external=new ResourceLocation("other",path);
            assertEquals(UUID.nameUUIDFromBytes(external.toString().getBytes(StandardCharsets.UTF_8)),CombatScale.modifierId(external));
            assertNotEquals(expected,CombatScale.modifierId(external));
        }
    }
}
