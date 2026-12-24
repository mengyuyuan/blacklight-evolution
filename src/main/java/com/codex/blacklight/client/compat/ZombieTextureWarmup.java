package com.codex.blacklight.client.compat;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import com.codex.blacklight.BlacklightNeoMod;

/**
 * Large numbered zombie packs can make ETF probe thousands of files on the
 * first visible zombie. Fill ETF's own directory and texture caches while the
 * loading screen is up. Never retain a pack, a renderer, a world or ETF state.
 */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class ZombieTextureWarmup {
    private static final String ETF = "traben.entity_texture_features.";
    private static final String DIRECTORY = "optifine/random/entity/zombie/zombie";
    private static boolean reloadPending;

    private ZombieTextureWarmup() {}

    @SubscribeEvent
    public static void login(ClientPlayerNetworkEvent.LoggingIn event) {
        reloadPending = false;
        prepare();
    }

    @EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class ReloadEvents {
        @SubscribeEvent
        public static void register(RegisterClientReloadListenersEvent event) {
            if (!enabled()) return;
            // ETF resets its manager at finishReload, *after* listeners run.
            event.registerReloadListener((ResourceManagerReloadListener) manager ->
                    reloadPending = Minecraft.getInstance().level != null);
        }
    }

    @SubscribeEvent
    public static void afterReload(TickEvent.ClientTickEvent event) {
        if (!reloadPending || event.phase != TickEvent.Phase.END) return;
        Minecraft client = Minecraft.getInstance();
        if (client.getOverlay() != null) return;
        reloadPending = false;
        if (client.level != null) prepare();
    }

    private static boolean enabled() {
        return !Boolean.getBoolean("blacklight.disableZombieTextureWarmup")
                && ModList.get().isLoaded("entity_texture_features");
    }

    private static ResourceLocation vanilla(String path) {
        return new ResourceLocation("minecraft", path);
    }

    private static void prepare() {
        if (!enabled()) return;
        Minecraft client = Minecraft.getInstance();
        if (!client.isSameThread()) return;
        try {
            var resources = client.getResourceManager();
            if (resources.getResource(vanilla(DIRECTORY + "512.png")).isEmpty()
                    || resources.getResource(vanilla(DIRECTORY + "2.png")).isEmpty()) return;
            // Optional dependency. Use public entry points only. The real entity
            // still chooses its own variant, properties, emissives and overlays.
            Object config = Class.forName(ETF + "ETFApi").getMethod("getETFConfigObject").invoke(null);
            if (config == null || !config.getClass().getField("enableCustomTextures").getBoolean(config)) return;
            var factory = Class.forName(ETF + "features.texture_handlers.ETFTextureVariator")
                    .getMethod("of", ResourceLocation.class);
            long start = System.nanoTime();
            factory.invoke(null, vanilla("textures/entity/zombie/zombie.png"));
            BlacklightNeoMod.LOGGER.info("Prepared ETF zombie texture lookups during loading in {} ms",
                    (System.nanoTime() - start) / 1_000_000L);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            BlacklightNeoMod.LOGGER.debug("Skipping optional ETF texture preparation", ex);
        }
    }
}
