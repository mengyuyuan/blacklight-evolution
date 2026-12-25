package com.codex.blacklight.client.audio;

import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.sounds.Weighted;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import java.util.List;

/** One instance per active Blacklight combat bank, automatically reset by a resource reload. */
public final class CombatSamples {
    private ResourceLocation previous;

    public static boolean handles(ResourceLocation id) {
        if (!"blacklight".equals(id.getNamespace())) return false;
        String key = id.getPath();
        return key.startsWith("weapon.") || key.startsWith("defense.") ||
                key.startsWith("skill.") || key.startsWith("consume.");
    }

    /** Keep the game's weighted roll unless it repeats. Only resample concrete files.
     * Packs with a single sample or nested events keep their own selection logic. */
    public synchronized Sound choose(Sound rolled, List<Weighted<Sound>> files, RandomSource random) {
        if (rolled == null || files.size() < 2) return rolled;
        Sound picked = rolled;
        if (rolled.getLocation().equals(previous)) {
            int total = 0;
            for (var file : files) {
                if (!(file instanceof Sound sample)) return rolled;
                if (previous.equals(sample.getLocation())) continue;
                int weight = sample.getWeight();
                if (weight <= 0 || weight > Integer.MAX_VALUE - total) continue;
                total += weight;
                if (total == weight || random.nextInt(total) < weight) picked = sample;
            }
        }
        previous = picked.getLocation();
        return picked;
    }
}
