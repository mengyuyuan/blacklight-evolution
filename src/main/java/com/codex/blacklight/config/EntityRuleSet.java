package com.codex.blacklight.config;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;

/** The same config text may refer to different tag members after /reload or a world change. */
final class EntityRuleSet {
    private static final EntityRuleSet EMPTY = new EntityRuleSet(List.of());
    private final List<String> source;
    private final Set<ResourceLocation> ids;
    private final Set<String> namespaces;
    private final List<TagKey<EntityType<?>>> tags;

    private EntityRuleSet(List<? extends String> rules) {
        source = List.copyOf(rules);
        var exact = new HashSet<ResourceLocation>();
        var wildcard = new HashSet<String>();
        var keys = new ArrayList<TagKey<EntityType<?>>>();
        for (String raw : source) {
            String rule = raw.trim();
            if (rule.startsWith("#")) {
                var tag = ResourceLocation.tryParse(rule.substring(1));
                if (tag != null) keys.add(TagKey.create(Registries.ENTITY_TYPE, tag));
            } else if (rule.endsWith(":*")) {
                wildcard.add(rule.substring(0, rule.length() - 2));
            } else if (rule.indexOf(':') > 0) {
                // Exact matches have always required a fully qualified id.
                var id = ResourceLocation.tryParse(rule);
                if (id != null) exact.add(id);
            }
        }
        ids = Set.copyOf(exact);
        namespaces = Set.copyOf(wildcard);
        tags = List.copyOf(keys);
    }

    boolean matches(ResourceLocation id, EntityType<?> type) {
        return this != EMPTY && matches(id, type::is);
    }

    boolean matches(ResourceLocation id, Predicate<TagKey<EntityType<?>>> inTag) {
        if (ids.contains(id) || namespaces.contains(id.getNamespace())) return true;
        for (int i = 0; i < tags.size(); i++) {
            if (inTag.test(tags.get(i))) return true;
        }
        return false;
    }

    /** Only immutable rule syntax is shared between threads. Never retain a world or a match result. */
    static final class Cache {
        private volatile EntityRuleSet current = EMPTY;

        EntityRuleSet resolve(List<? extends String> rules) {
            var snapshot = current;
            if (rules.isEmpty()) {
                if (snapshot != EMPTY) current = EMPTY;
                return EMPTY;
            }
            if (!snapshot.source.equals(rules)) {
                snapshot = new EntityRuleSet(rules);
                current = snapshot;
            }
            return snapshot;
        }

        boolean matches(EntityType<?> type, List<? extends String> rules) {
            var compiled = resolve(rules);
            return compiled != EMPTY && compiled.matches(
                    BuiltInRegistries.ENTITY_TYPE.getKey(type), type);
        }
    }
}
