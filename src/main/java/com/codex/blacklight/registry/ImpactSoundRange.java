package com.codex.blacklight.registry;

/** Server delivery radii for the authored combat samples in assets/blacklight/sounds.json.
 * The default 16-block broadcast clips even the shortest unassisted groundspike (17.5).
 * Resolve at registration time, without changing playback gain or client attenuation.
 */
final class ImpactSoundRange {
    private ImpactSoundRange() {}
    static float weapon(String form, String cue) {
        if (form.equals("round") || cue.startsWith("scrape_") || cue.equals("soft")) return 18F;
        if (cue.equals("swing")) return 20F;
        if ((form.equals("backspines") || form.equals("tendrils"))
                && (cue.equals("hit") || cue.equals("heavy") || cue.equals("ground") || cue.equals("morph"))) return 20F;
        return 24F;
    }
    static float action(String group) {
        return switch (group) {
            case "skill" -> 38F;
            case "consume" -> 28F;
            default -> throw new IllegalArgumentException(group);
        };
    }
}
