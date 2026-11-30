package com.codex.blacklight.client;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.registry.EncounterEntities;
import net.minecraft.util.FastColor;
import net.minecraft.world.item.SpawnEggItem;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;

@EventBusSubscriber(modid = BlacklightNeoMod.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class GreeneSpawnEggClientColors {
    private GreeneSpawnEggClientColors() {}

    @SubscribeEvent
    public static void registerColors(RegisterColorHandlersEvent.Item event) {
        event.register((stack, layer) -> FastColor.ARGB32.opaque(((SpawnEggItem) stack.getItem()).getColor(layer)),
                EncounterEntities.GREENE_SPIDER_EGG.get(),
                EncounterEntities.GREENE_GODDESS_EGG.get());
    }
}
