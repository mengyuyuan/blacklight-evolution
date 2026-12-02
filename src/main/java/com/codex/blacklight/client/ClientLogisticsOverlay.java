package com.codex.blacklight.client;

import com.codex.blacklight.network.LogisticsMapOverlayPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

/** Client-side cache of the latest R14.1 theater logistics, power-grid & macro-horde map overlay snapshot. */
@EventBusSubscriber(modid = "blacklight", value = Dist.CLIENT)
public final class ClientLogisticsOverlay {
    private static volatile LogisticsMapOverlayPayload latest;

    private ClientLogisticsOverlay() {}

    public static void accept(LogisticsMapOverlayPayload payload) {
        latest = payload;
    }

    public static LogisticsMapOverlayPayload current(ResourceLocation dimension) {
        LogisticsMapOverlayPayload p = latest;
        if (p == null) return null;
        if (dimension != null && !dimension.equals(p.dimension())) return null;
        return p;
    }

    public static LogisticsMapOverlayPayload latestAny() {
        return latest;
    }

    @SubscribeEvent
    public static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        latest = null;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        latest = null;
    }
}
