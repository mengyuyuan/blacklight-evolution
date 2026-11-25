package com.codex.blacklight.city;

import java.util.Locale;
import java.util.function.Supplier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** Civil freight commodity types supporting rations, medical supplies and utility repair parts. */
public enum CivicCommodity {
    BREAD("bread", () -> Items.BREAD),
    MEDICAL("medical", () -> Items.HONEY_BOTTLE),
    PARTS("parts", () -> Items.IRON_INGOT);

    public final String id;
    private final Supplier<Item> itemSupplier;

    CivicCommodity(String id, Supplier<Item> itemSupplier) {
        this.id = id;
        this.itemSupplier = itemSupplier;
    }

    public Item item() { return itemSupplier.get(); }

    public static CivicCommodity byId(String raw) {
        if (raw == null || raw.isEmpty()) return BREAD;
        String lower = raw.toLowerCase(Locale.ROOT);
        for (var value : values()) if (value.id.equals(lower)) return value;
        return BREAD;
    }
}
