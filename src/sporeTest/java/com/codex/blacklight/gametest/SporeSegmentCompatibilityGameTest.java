package com.codex.blacklight.gametest;

import com.Harbinger.Spore.Sentities.BaseEntities.HohlMultipart;
import com.Harbinger.Spore.Sentities.Calamities.Hohlfresser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

/** Opt-in regression checks for the real Spore 2.2.0j Hohlfresser segment fix. */
@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class SporeSegmentCompatibilityGameTest {
    private static final ResourceLocation HOHLFRESSER_ID = new ResourceLocation("spore", "hohlfresser");

    private static void arena(GameTestHelper h) {
        for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) {
            h.setBlock(x, 1, z, Blocks.STONE);
            h.setBlock(x, 5, z, Blocks.STONE);
        }
    }

    private static Hohlfresser hohl(GameTestHelper h, boolean adapted) {
        h.assertTrue(BuiltInRegistries.ENTITY_TYPE.containsKey(HOHLFRESSER_ID), "actual Spore mod must be loaded");
        var hohl = (Hohlfresser) h.spawn(BuiltInRegistries.ENTITY_TYPE.get(HOHLFRESSER_ID), 3, 2, 3);
        hohl.setNoAi(true);
        hohl.setPersistenceRequired();
        hohl.setAdapted(adapted);
        return hohl;
    }

    private static int present(HohlMultipart[] parts) {
        if (parts == null) return 0;
        int count = 0;
        for (HohlMultipart part : parts) if (part != null) count++;
        return count;
    }

    @GameTest(template = "wall_test", timeoutTicks = 40)
    public static void adaptedMissingChildRepairsToTenSegmentsAtTickTwenty(GameTestHelper h) {
        arena(h);
        var hohl = hohl(h, true);
        hohl.setChildId(UUID.randomUUID());
        hohl.tickCount = 19;
        hohl.tick();
        var parts = hohl.getHolfParts();
        h.assertTrue(parts != null && parts.length == 10, "adapted Hohlfresser keeps ten part slots");
        h.assertTrue(present(parts) == 10, "missing first segment must be rebuilt: " + present(parts));
        for (HohlMultipart part : parts) {
            h.assertTrue(part != null && part.isAlive(), "rebuilt adapted segment is alive");
        }
        h.succeed();
    }

    @GameTest(template = "wall_test", timeoutTicks = 40)
    public static void plainHohlKeepsFiveSegmentsAtTickTwenty(GameTestHelper h) {
        arena(h);
        var hohl = hohl(h, false);
        hohl.setChildId(UUID.randomUUID());
        hohl.tickCount = 19;
        hohl.tick();
        var parts = hohl.getHolfParts();
        h.assertTrue(parts != null && parts.length == 5, "plain Hohlfresser keeps five part slots");
        h.assertTrue(present(parts) == 5, "plain Hohlfresser keeps five segments: " + present(parts));
        h.succeed();
    }

    @GameTest(template = "wall_test", timeoutTicks = 40)
    public static void foreignChildSurvivesTickAndRemoval(GameTestHelper h) {
        arena(h);
        var pig = h.spawn(EntityType.PIG, 4, 2, 4);
        pig.setNoAi(true);
        pig.setPersistenceRequired();
        var hohl = hohl(h, true);
        hohl.setChildId(pig.getUUID());
        hohl.tickCount = 19;
        hohl.tick();
        h.assertTrue(pig.isAlive(), "foreign child survives an adapted Hohlfresser tick");
        h.assertTrue(present(hohl.getHolfParts()) == 0, "an invalid child link must not create segments: " + present(hohl.getHolfParts()));
        hohl.discard();
        h.assertTrue(pig.isAlive() && !pig.isRemoved(), "removing Hohlfresser must not discard the foreign child");
        h.succeed();
    }

    @GameTest(template = "wall_test", timeoutTicks = 40)
    public static void segmentsAndAdaptationSurviveSaveLoad(GameTestHelper h) {
        arena(h);
        var source = hohl(h, true);
        source.setChildId(UUID.randomUUID());
        source.tickCount = 19;
        source.tick();
        h.assertTrue(present(source.getHolfParts()) == 10, "source adapted Hohlfresser has ten segments: " + present(source.getHolfParts()));
        var tag = new CompoundTag();
        source.saveWithoutId(tag);
        var type = BuiltInRegistries.ENTITY_TYPE.get(HOHLFRESSER_ID);
        var copy = (Hohlfresser) type.create(h.getLevel());
        copy.load(tag);
        h.assertTrue(copy.getAdaptation(), "adaptation flag survives save and load");
        copy.setNoAi(true);
        copy.tickCount = 19;
        copy.tick();
        h.assertTrue(present(copy.getHolfParts()) == 10, "loaded adapted Hohlfresser rebuilds ten segments: " + present(copy.getHolfParts()));
        h.succeed();
    }
}
