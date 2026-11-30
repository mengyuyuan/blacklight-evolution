package com.codex.blacklight.client;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.registry.EncounterEntities;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterColorHandlersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

@EventBusSubscriber(modid = BlacklightNeoMod.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class GreeneSpawnEggClientColors {
    private GreeneSpawnEggClientColors() {}

    @SubscribeEvent
    public static void registerColors(RegisterColorHandlersEvent.Item event) {
        event.register((stack, layer) -> ((SpawnEggItem) stack.getItem()).getColor(layer),
                EncounterEntities.GREENE_SPIDER_EGG.get(),
                EncounterEntities.GREENE_GODDESS_EGG.get());
    }
}
