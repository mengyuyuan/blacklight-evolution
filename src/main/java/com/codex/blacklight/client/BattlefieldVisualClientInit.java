package com.codex.blacklight.client;

import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

/** Client-only registration helper so dedicated servers never touch client Screen classes. */
public final class BattlefieldVisualClientInit {
    private BattlefieldVisualClientInit() {}

    public static void registerConfigScreen(ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class,
                (modContainer, parent) -> new BattlefieldVisualSettingsScreen(parent));
    }
}
