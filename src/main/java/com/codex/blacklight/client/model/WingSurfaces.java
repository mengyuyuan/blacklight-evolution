package com.codex.blacklight.client.model;

import com.mojang.logging.LogUtils;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;

/**
 * The packed rigs come from the mod's classpath. Only the glow mask is pack-dependent.
 * Build the default rig on the reload worker, then reuse its pose scratch space on the
 * render thread. WingFlightEffects copies world positions before the next player's pose.
 */
public final class WingSurfaces extends SimplePreparableReloadListener<WingSurface> {
    public static final WingSurfaces INSTANCE = new WingSurfaces();
    private volatile WingSurface classic;
    private CompletableFuture<WingSurface> precision;

    WingSurfaces() {}

    @Override protected WingSurface prepare(ResourceManager manager, ProfilerFiller profiler) {
        var loaded = classic;
        if (loaded != null) return loaded;
        return new SovereignWingModel();
    }

    @Override protected void apply(WingSurface prepared, ResourceManager manager, ProfilerFiller profiler) {
        classic = prepared;
    }

    // The optional 154k-triangle appearance should not consume memory for everyone.
    // Start on preference sync, before takeoff. A remote player's first draw can also
    // request it. Never join the worker from the render thread or a shadow pass.
    public void requestPrecision() {
        if (precision != null) return;
        var client = Minecraft.getInstance();
        var worker = Util.backgroundExecutor();
        requestPrecision(worker, client, id -> client.getTextureManager().preload(id, worker));
    }

    void requestPrecision(Executor worker, Executor client,
                          Function<ResourceLocation, CompletableFuture<Void>> preload) {
        if (precision != null) return;
        // Register textures through Minecraft on its own thread. Decode one at a time
        // on workers so several large uploads do not pile up on one frame. The rig is
        // drawable only once its final material is ready (also applies to shadows).
        precision = CompletableFuture.supplyAsync(PrecisionWingModel::new, worker)
                .thenComposeAsync(model -> {
                    var loaded = CompletableFuture.<Void>completedFuture(null);
                    for (var id : model.textures()) {
                        loaded = loaded.thenComposeAsync(ignored -> preload.apply(id), client);
                    }
                    return loaded.<WingSurface>thenApply(ignored -> model);
                }, client)
                .exceptionally(error -> {
                    LogUtils.getLogger().warn("Could not prepare precision wings, using standard wings", error);
                    return null;
                });
    }

    public WingSurface get(boolean detailed) {
        if (!detailed) return classic;
        requestPrecision();
        var model = precision.getNow(null);
        return model != null ? model : classic;
    }
}
