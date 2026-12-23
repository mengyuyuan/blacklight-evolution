package com.codex.blacklight.client;

import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.client.renderer.texture.atlas.SpriteSourceType;
import net.minecraft.client.renderer.texture.atlas.sources.DirectoryLister;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

import java.util.List;
import java.util.function.Predicate;

/**
 * Some shield packs enumerate all of textures/entity. Our mobs, clothes and vehicles
 * would be decoded a second time, mipmapped and uploaded to the shield atlas.
 * Limit only directory scans in that atlas. Single sprites, modded shield patterns,
 * overrides with their own IDs and the actual entity texture manager are unaffected.
 */
public final class ShieldAtlasSources {
    private ShieldAtlasSources() {}

    public static boolean isShieldAtlas(ResourceLocation id) {
        return id.getNamespace().equals("minecraft") && id.getPath().equals("shield_patterns");
    }

    public static void restrict(List<SpriteSource> sources) {
        for (int i = 0; i < sources.size(); i++) {
            if (sources.get(i) instanceof DirectoryLister directory)
                sources.set(i, new ShieldDirectory(directory));
        }
    }

    static boolean entityArt(ResourceLocation id) {
        String path = id.getPath();
        if (!id.getNamespace().equals("blacklight") || !path.startsWith("entity/")
                || path.startsWith("entity/shield/") || path.startsWith("entity/banner/")) return false;
        // Leave additional shield art supplied by resource packs alone.
        return ShieldAtlasSources.class.getResource("/assets/blacklight/textures/" + path + ".png") != null;
    }

    private record ShieldDirectory(DirectoryLister original) implements SpriteSource {
        @Override public SpriteSourceType type() { return original.type(); }

        @Override public void run(ResourceManager manager, Output output) {
            original.run(manager, new Output() {
                @Override public void add(ResourceLocation id, SpriteSupplier sprite) {
                    if (entityArt(id)) sprite.discard();
                    else output.add(id, sprite);
                }

                @Override public void removeAll(Predicate<ResourceLocation> test) {
                    output.removeAll(test);
                }
            });
        }
    }
}
