package com.codex.blacklight.config;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EntityRuleSetTest {
    @org.junit.jupiter.api.BeforeAll
    static void bootstrapMinecraft() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    private static final ResourceLocation COW = ResourceLocation.tryParse("minecraft:cow");
    private static final ResourceLocation FOREIGN = ResourceLocation.tryParse("example:creature");

    @Test void reloadedTagsAreLiveForPositiveAndNegativeMatches() {
        var cache = new EntityRuleSet.Cache();
        var rules = List.of("#pack:first", " #pack:second ");
        var members = new HashSet<ResourceLocation>();
        var compiled = cache.resolve(rules);
        assertFalse(compiled.matches(COW, tag -> members.contains(tag.location())));
        members.add(ResourceLocation.tryParse("pack:second"));
        assertSame(compiled, cache.resolve(rules));
        assertTrue(compiled.matches(COW, tag -> members.contains(tag.location())));
        members.clear();
        assertFalse(compiled.matches(COW, tag -> members.contains(tag.location())));
    }

    @Test void clearThenRestoreSameTextReadsNewMembership() {
        var cache = new EntityRuleSet.Cache();
        var rules = List.of("#example:protected");
        assertFalse(cache.resolve(rules).matches(COW, tag -> false));
        assertFalse(cache.resolve(List.of()).matches(COW, tag -> true));
        assertTrue(cache.resolve(rules).matches(COW, tag -> true));
        assertFalse(cache.resolve(List.of()).matches(COW, tag -> true));
        assertFalse(cache.resolve(rules).matches(COW, tag -> false));
    }

    @Test void exactIdsAndNamespaceWildcardsDoNotNeedTagLookups() {
        var rules = new EntityRuleSet.Cache().resolve(List.of(" minecraft:cow ", "example:*", "#pack:cattle"));
        assertTrue(rules.matches(COW, tag -> fail("unexpected tag lookup")));
        assertTrue(rules.matches(FOREIGN, tag -> fail("unexpected tag lookup")));
        assertFalse(rules.matches(ResourceLocation.tryParse("examples:creature"), tag -> false));
    }

    @Test void mutableConfigAndSeparateListsCannotLeakAcrossPolicies() {
        var immunity = new EntityRuleSet.Cache();
        var preserve = new EntityRuleSet.Cache();
        var list = new ArrayList<>(List.of("minecraft:cow"));
        var original = immunity.resolve(list);
        list.set(0, "example:*");
        assertTrue(original.matches(COW, tag -> false));
        assertFalse(immunity.resolve(list).matches(COW, tag -> false));
        assertTrue(immunity.resolve(list).matches(FOREIGN, tag -> false));
        assertFalse(preserve.resolve(List.of()).matches(FOREIGN, tag -> true));
        assertTrue(preserve.resolve(List.of("minecraft:cow")).matches(COW, tag -> false));
    }

    @Test void malformedOrUnqualifiedIdsDoNotExpandTheAllowlist() {
        var rules = new EntityRuleSet.Cache().resolve(List.of("cow", ":cow", "*", "invalid id", "#bad space"));
        assertFalse(rules.matches(COW, tag -> true));
        assertFalse(rules.matches(FOREIGN, tag -> true));
    }
}
