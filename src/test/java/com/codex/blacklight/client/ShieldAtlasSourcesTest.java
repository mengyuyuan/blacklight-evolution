package com.codex.blacklight.client;

import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.client.renderer.texture.atlas.sources.DirectoryLister;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ShieldAtlasSourcesTest {
    private static ResourceLocation id(String namespace, String path) {
        return ResourceLocation.fromNamespaceAndPath(namespace, path);
    }

    @Test void limitsOnlyTheVanillaShieldAtlasAndBundledArt() {
        assertTrue(ShieldAtlasSources.isShieldAtlas(id("minecraft", "shield_patterns")));
        assertFalse(ShieldAtlasSources.isShieldAtlas(id("minecraft", "blocks")));
        assertFalse(ShieldAtlasSources.isShieldAtlas(id("other", "shield_patterns")));
        assertTrue(ShieldAtlasSources.entityArt(id("blacklight", "entity/greene_spider_brood")));
        assertTrue(ShieldAtlasSources.entityArt(id("blacklight", "entity/military_vehicles_blackwatch")));
        assertFalse(ShieldAtlasSources.entityArt(id("other", "entity/military_vehicles_blackwatch")));
        assertFalse(ShieldAtlasSources.entityArt(id("blacklight", "entity/custom_shield")));
        assertFalse(ShieldAtlasSources.entityArt(id("blacklight", "entity/shield/base")));
        assertFalse(ShieldAtlasSources.entityArt(id("blacklight", "block/greene_spider_brood")));
    }

    @Test void reappliedScanIsNotWrappedTwice() {
        var original = new DirectoryLister("entity", "entity/");
        List<SpriteSource> sources = new ArrayList<>(List.of(original));
        ShieldAtlasSources.restrict(sources);
        var once = sources.get(0);
        assertNotSame(original,once);
        ShieldAtlasSources.restrict(sources);
        assertSame(once,sources.get(0));
        assertEquals(1,sources.size());
    }
}
