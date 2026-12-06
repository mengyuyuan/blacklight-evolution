package com.codex.blacklight.client.renderer;

import com.codex.blacklight.infection.TissueCore;

/**
 * Procedural lighting for grown tissue. The atlas carries the fibre detail; this
 * adds the volume the flat tint lacked: underside occlusion, crease darkening,
 * a wet blood-dark rim on freshly emerging growth, a heartbeat on exposed flesh
 * and per-face value jitter so tiled plates do not read as repeated blocks.
 */
public final class TissueShading {
    /** QA/compat switch; false restores the previous flat tint. */
    public static boolean enabled = true;
    private TissueShading() { }

    static int shade(int alphaSource, int material, float ny, float inset, float reveal, float jitter, float beat) {
        return shade(alphaSource, material, ny, inset, reveal, jitter, beat, 0F, null);
    }

    /**
     * @param alphaSource colour whose alpha is preserved (fades/invisibility)
     * @param material    tissue material slot (2/5 flesh, 3/6 carapace, else hide)
     * @param ny          model-space normal Y (model space is Y-down)
     * @param inset       0 at face centre .. 1 at corners, used as crease proxy
     * @param reveal      growth reveal 0..1 for this face
     * @param jitter      per-face random 0..1
     * @param beat        heartbeat phase 0..1
     * @param charge      attack/organ exertion 0..1
     * @param core        native core lineage for subtle strain tinting (nullable)
     */
    static int shade(int alphaSource, int material, float ny, float inset, float reveal, float jitter, float beat, float charge, TissueCore core) {
        if (!enabled) return alphaSource | 0x00ffffff;
        float occlusion = .76F + .30F * (.5F - .5F * ny);
        float crease = 1 - .22F * inset * inset;
        float value = occlusion * crease * (.92F + .14F * jitter);
        float r = value, g = value, b = value;
        boolean flesh = material == 2 || material == 5;
        boolean carapace = material == 3 || material == 6;
        boolean armoredCore = core == TissueCore.CARAPACE || core == TissueCore.OSTEODERM || core == TissueCore.NACRE || core == TissueCore.CREST || core == TissueCore.HORN;
        boolean venomCore = core != null && (core.digestive() || core == TissueCore.CNIDOCYTE || core == TissueCore.EXTRAORAL || core == TissueCore.TONGUE || core == TissueCore.HYDROSTAT);
        if (flesh) {
            float pulse = .92F + .18F * beat + .12F * charge;
            r *= pulse * 1.12F; g *= pulse * .78F; b *= pulse * .82F;
            if (venomCore) { r *= .90F; b *= 1.16F; }
        } else if (carapace) {
            float sheen = Math.max(0, -ny) * (armoredCore ? .26F : .20F);
            float baseMul = armoredCore ? .72F : .78F;
            r = r * baseMul + sheen * .90F;
            g = g * baseMul + sheen * .96F;
            b = b * (baseMul + .09F) + sheen * 1.32F;
        }
        float fresh = 1 - Math.min(1, reveal);
        r *= 1 - .20F * fresh; g *= 1 - .62F * fresh; b *= 1 - .56F * fresh;
        int ir = clamp(r), ig = clamp(g), ib = clamp(b);
        return (alphaSource & 0xff000000) | ir << 16 | ig << 8 | ib;
    }

    /** Multiplies an existing tint (keeps its hue) by the same occlusion/crease/pulse model. */
    static int modulate(int color, boolean flesh, float ny, float inset, float jitter, float beat) {
        if (!enabled) return color;
        float occlusion = .74F + .32F * (.5F - .5F * ny);
        float value = occlusion * (1 - .20F * inset * inset) * (.94F + .12F * jitter);
        float r = value, g = value, b = value;
        if (flesh) { float pulse = .90F + .22F * beat; r *= pulse * 1.10F; g *= pulse * .80F; b *= pulse * .84F; }
        else { float sheen = Math.max(0, -ny) * .22F; r = r * .84F + sheen; g = g * .85F + sheen * 1.02F; b = b * .92F + sheen * 1.42F; }
        int cr = color >> 16 & 255, cg = color >> 8 & 255, cb = color & 255;
        return (color & 0xff000000) | clamp(cr / 255F * r) << 16 | clamp(cg / 255F * g) << 8 | clamp(cb / 255F * b);
    }

    /** Molten-crimson emissive colour for exposed flesh veins, fresh rupture seams and attacking weapon edges. Returns 0 if unlit. */
    static int emissive(int alphaSource, int material, float reveal, float jitter, float beat, float charge, boolean weapon, TissueCore core) {
        if (!enabled) return 0;
        int baseAlpha = (alphaSource >>> 24) & 255;
        if (baseAlpha < 8) return 0;
        boolean flesh = material == 2 || material == 5;
        float seam = (reveal > .04F && reveal < .92F) ? (1F - Math.abs(reveal - .48F) / .48F) : 0F;
        float strength = 0F;
        if (flesh) strength = (.16F + .42F * beat + .40F * charge) * (.75F + .25F * jitter);
        else if (weapon) strength = (.14F * beat + .58F * charge) * (.80F + .20F * jitter);
        strength = Math.max(strength, seam * (.52F + .36F * beat));
        if (strength < .12F) return 0;
        int alpha = Math.min(225, Math.round(strength * 215F * (baseAlpha / 255F)));
        if (alpha < 12) return 0;
        boolean armoredCore = core == TissueCore.CARAPACE || core == TissueCore.OSTEODERM || core == TissueCore.NACRE || core == TissueCore.CREST || core == TissueCore.HORN;
        boolean venomCore = core != null && (core.digestive() || core == TissueCore.CNIDOCYTE || core == TissueCore.EXTRAORAL || core == TissueCore.TONGUE || core == TissueCore.HYDROSTAT);
        float r = .92F + .08F * charge;
        float g = .09F + .16F * charge + .08F * seam + (armoredCore ? .06F : 0F);
        float b = .13F + .06F * beat + (venomCore ? .12F : 0F);
        return (alpha << 24) | (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
    }

    static float heartbeat(double ticks, float seed) {
        double t = (ticks / 20.0 * 1.15 + seed) % 1.0;
        // Lub-dub: two short peaks then rest.
        double a = Math.exp(-Math.pow((t - .08) / .045, 2)), c = Math.exp(-Math.pow((t - .26) / .06, 2)) * .6;
        return (float) Math.min(1, a + c);
    }

    private static int clamp(float v) { return Math.max(0, Math.min(255, Math.round(v * 255))); }
}
