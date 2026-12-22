package com.codex.blacklight.client.renderer;

import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SkinRendererSelectionTest {
    private static final Map<String, Integer> MODELS = Map.of("default", 1, "slim", 2, "custom", 3);

    @Test void registeredModelsHavePriority() {
        MODELS.forEach((key, expected) ->
                assertEquals(expected, StandalonePlayerRendering.selectRenderer(MODELS, key, "default")));
    }

    @Test void opaqueOrAbsentProfileValuesUseTheVanillaFallback() {
        for (var id : new String[]{"classic", "steve", "", "other-model", null}) {
            assertEquals(1, StandalonePlayerRendering.selectRenderer(MODELS, id, "default"));
        }
    }

    @Test void resourceReloadCanLeaveTheRegistryEmpty() {
        assertNull(StandalonePlayerRendering.selectRenderer(Map.of(), "classic", "default"));
        assertNull(StandalonePlayerRendering.selectRenderer(Map.of("slim", 2), null, "default"));
    }
}
