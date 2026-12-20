package com.codex.blacklight.client.screen;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.item.SurvivalManualItem;
import net.minecraft.resources.ResourceLocation;

/** Keep the reader independent of Patchouli. Use its public client API only on an explicit click. */
final class PatchouliGuide {
    private PatchouliGuide() {}
    static boolean available() {
        return net.neoforged.fml.ModList.get().isLoaded("patchouli");
    }
    static boolean show(String entry) {
        if (!available()) return false;
        try {
            Object instance = Class.forName("vazkii.patchouli.api.PatchouliAPI").getMethod("get").invoke(null);
            Class<?> api = Class.forName("vazkii.patchouli.api.PatchouliAPI$IPatchouliAPI");
            if (entry.matches("[a-z0-9_]+")) {
                api.getMethod("openBookEntry", ResourceLocation.class, ResourceLocation.class, int.class)
                        .invoke(instance, SurvivalManualItem.BOOK, ResourceLocation.fromNamespaceAndPath("blacklight", entry), 0);
            } else {
                api.getMethod("openBookGUI", ResourceLocation.class).invoke(instance, SurvivalManualItem.BOOK);
            }
            return SurvivalManualItem.BOOK.equals(api.getMethod("getOpenBookGui").invoke(instance));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            BlacklightNeoMod.LOGGER.warn("Could not open Patchouli survival manual", error);
            return false;
        }
    }
}
