package com.codex.blacklight.client.audio;

import java.util.List;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.sounds.Weighted;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;

/** One small shuffle bag per eligible client sound event. Replaced on resource reload. */
public final class CueShuffle {
    private static final int LIMIT = 16;
    private int checked = -1, remaining, previous = -1;
    private int[] order;

    public static boolean supports(ResourceLocation event) {
        if (event == null || !"blacklight".equals(event.getNamespace())) return false;
        String path = event.getPath();
        return path.equals("impact.ram") || path.startsWith("weapon.") || path.startsWith("consume.") || path.startsWith("defense.")
                || path.startsWith("move.") || path.startsWith("focus.") || path.startsWith("sense.")
                || path.startsWith("greene.molt.") || path.startsWith("greene.spider.")
                || path.startsWith("hydra.") && !path.equals("hydra.death_debris")
                || path.startsWith("infection.") || path.startsWith("firearm.") || path.startsWith("skill.")
                || path.startsWith("feel.") && !path.equals("feel.wind")
                || switch (path) {
                    case "vehicle.boarding_grab", "vehicle.boarding_kick", "vehicle.boarding_ready",
                         "vehicle.coaxial", "vehicle.autocannon", "vehicle.cannon", "vehicle.rocket",
                         "vehicle.he_burst", "vehicle.ap_hit", "vehicle.auto_hit", "vehicle.turret_latch",
                         "vehicle.canopy_latch", "vehicle.boarding_plant", "vehicle.turret_load",
                         "vehicle.turret_strain", "vehicle.turret_close", "vehicle.hinge_stop",
                         "vehicle.breech_ready", "vehicle.turret_inside", "vehicle.gear_touch",
                         "vehicle.brake_air", "vehicle.brake_tread", "vehicle.strut", "vehicle.wreck_tank",
                         "vehicle.wreck_apc", "vehicle.wreck_truck", "vehicle.wreck_helicopter",
                         "vehicle.wreck_uav", "vehicle.wreck_water", "vehicle.helicopter_door" -> true;
                    default -> false;
                };
    }

    // Resource packs can add aliases, streams, intentional weighting or their own sounds.
    // Let the original picker handle all of those. Never re-resolve a nested event here.
    static boolean plain(List<Weighted<Sound>> entries) {
        if (entries.size() < 2 || entries.size() > LIMIT) return false;
        for (int i = 0; i < entries.size(); i++) {
            if (!(entries.get(i) instanceof Sound file) || file.getWeight() != 1 || file.shouldStream()
                    || file.getType() != Sound.Type.FILE || !"blacklight".equals(file.getLocation().getNamespace()))
                return false;
            for (int j = 0; j < i; j++)
                if (((Sound) entries.get(j)).getLocation().equals(file.getLocation())) return false;
        }
        return true;
    }

    public synchronized int select(List<Weighted<Sound>> entries, int vanilla, RandomSource random) {
        int size = entries.size();
        if (size != checked) {
            order = plain(entries) ? new int[size] : null;
            checked = size;
            previous = -1;
            remaining = 0;
        }
        if (order == null || vanilla < 0 || vanilla >= size) return vanilla;
        int pick;
        if (remaining == 0) {
            for (int i = 0; i < size; i++) order[i] = i;
            remaining = size;
            pick = vanilla;
            if (pick == previous) {
                pick = random.nextInt(size - 1);
                if (pick >= previous) pick++;
            }
        } else {
            pick = remaining == 1 ? 0 : random.nextInt(remaining);
        }
        previous = order[pick];
        order[pick] = order[--remaining];
        return previous;
    }
}
