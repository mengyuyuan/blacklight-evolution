package com.codex.blacklight.city;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MilitaryDimensionTest {
    @Test void comparesExactSavedKeysWithoutCreatingNewDimensionStrings() {
        for (String name : new String[]{"minecraft:overworld", "blacklight:sector/assault_1", "a:b"}) {
            var id = ResourceLocation.tryParse(name);
            assertNotNull(id);
            assertTrue(MilitaryHomeSystem.matchesDimension(id, name));
            for (String other : new String[]{"", name.replace(':','/'), name + "a", name.substring(1),
                    id.getPath(), "p" + name, " " + name, name.substring(0, name.length() - 1) + "!"})
                assertFalse(MilitaryHomeSystem.matchesDimension(id, other));
        }
    }
}
