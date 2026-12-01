package com.codex.blacklight.perf;

import com.codex.blacklight.city.CityData;
import com.codex.blacklight.client.renderer.AdaptiveRagdoll;
import com.codex.blacklight.client.renderer.ConsumeAnatomy;
import com.codex.blacklight.config.InfectionEcologyConfig;
import com.codex.blacklight.world.TissueAttachmentBlock;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class PerformanceOptimizationTest {

    @Test
    void adaptiveRagdollReportsNoActiveFrameWhenIdle() {
        assertFalse(AdaptiveRagdoll.hasActiveFrame());
    }

    @Test
    void cityDataEditedBlocksIsBounded() {
        var data = new CityData();
        int total = CityData.MAX_EDITED_BLOCKS + 12;
        for (long i = 0; i < total; i++) {
            assertTrue(data.editedBlocks.add(i));
        }
        assertEquals(CityData.MAX_EDITED_BLOCKS, data.editedBlocks.size());
        assertFalse(data.editedBlocks.contains(0L));
        assertFalse(data.editedBlocks.contains(11L));
        assertTrue(data.editedBlocks.contains(12L));
        assertTrue(data.editedBlocks.contains((long) (total - 1)));
    }

    @Test
    void tissueAttachmentBlockCachesVoxelShapes() throws Exception {
        Field shapesField = TissueAttachmentBlock.class.getDeclaredField("SHAPES");
        assertEquals(VoxelShape[][][].class, shapesField.getType());
        assertTrue(java.lang.reflect.Modifier.isStatic(shapesField.getModifiers()));
        assertTrue(java.lang.reflect.Modifier.isFinal(shapesField.getModifiers()));
        String source = Files.readString(Path.of("src/main/java/com/codex/blacklight/world/TissueAttachmentBlock.java"));
        assertTrue(source.contains("return SHAPES[state.getValue(FACING).ordinal()][state.getValue(AGE)][state.getValue(VARIANT)];"));
        assertTrue(source.contains("state.getValue(AGE) + 1), 2)"));
    }

    @Test
    void infectionEcologyConfigCachesImmuneTagAndResults() throws Exception {
        assertNotNull(InfectionEcologyConfig.class.getDeclaredField("INFECTION_IMMUNE_TAG"));
        assertNotNull(InfectionEcologyConfig.class.getDeclaredField("IMMUNE_CACHE"));
    }

    @Test
    void consumeAnatomyCachesNamesAndModels() throws Exception {
        assertNotNull(ConsumeAnatomy.class.getDeclaredField("NAME_CACHE"));
        assertNotNull(ConsumeAnatomy.class.getDeclaredField("MODEL_CACHE"));
        assertEquals(ConsumeAnatomy.LEFT_ARM, ConsumeAnatomy.named("left_arm", ConsumeAnatomy.BODY));
        assertEquals(ConsumeAnatomy.LEFT_ARM, ConsumeAnatomy.named("left_arm", ConsumeAnatomy.BODY));
    }

    @Test
    void lairSystemCheckpointDoesNotBlockMainThreadDiskIO() throws Exception {
        Path path = Path.of("src/main/java/com/codex/blacklight/world/LairSystem.java");
        String source = Files.readString(path);
        assertFalse(source.contains("waitUntilIOWorkerComplete"));
        int start = source.indexOf("private static void checkpoint");
        assertTrue(start >= 0);
        int end = source.indexOf("}", start);
        assertTrue(end > start);
        String body = source.substring(start, end);
        assertFalse(body.contains("getDataStorage().save()"));
        assertTrue(body.contains("data.setDirty()"));
    }
}
