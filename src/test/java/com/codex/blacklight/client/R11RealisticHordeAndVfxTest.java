package com.codex.blacklight.client;

import java.awt.image.BufferedImage;
import java.io.InputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * R11 Stage C headless verification:
 * 1) All 5 baked R11 texture atlases + volumetric VFX .mcmeta exist on classpath with exact dimensions.
 * 2) MegaSiegeHordeRenderer 3-tier LOD band split, realistic desaturated clothing palette (zero bright red blocks),
 *    4x4 sprite atlas UV bounds, and releaseGpuResources() cleanup contract.
 * 3) BattlefieldSkylineRenderer 4x4 volumetric VFX atlas UV bounds & 4-frame explosion progression.
 */
final class R11RealisticHordeAndVfxTest {

    @Test
    void allFiveBakedR11TexturesAndVfxMcmetaExistWithExactDimensions() throws Exception {
        assertImageSize("/assets/blacklight/textures/gui/echelon_insignia.png", 224, 32);
        assertImageSize("/assets/blacklight/textures/gui/infantry_roles.png", 160, 32);
        assertImageSize("/assets/blacklight/textures/effect/mega_horde_atlas.png", 256, 256);
        assertImageSize("/assets/blacklight/textures/effect/corpse_ramp_tile.png", 128, 128);
        assertImageSize("/assets/blacklight/textures/effect/battlefield_vfx_atlas.png", 512, 512);
        try (InputStream mcmeta = getClass().getResourceAsStream("/assets/blacklight/textures/effect/battlefield_vfx_atlas.png.mcmeta")) {
            assertNotNull(mcmeta, "battlefield_vfx_atlas.png.mcmeta must exist for bilinear smoothing");
        }
    }

    @Test
    void megaSiegeHordeRendererEnforcesRealisticPaletteAndThreeTierLodBands() {
        // Strict exclusion below 56m (guaranteeing >=48m live-entity clearance across 8m hysteresis), 3D mid-range in [56..115m], sprite atlas in (115..460m]
        assertEquals(0, MegaSiegeHordeRenderer.classifyLodBand(47.0 * 47.0));
        assertEquals(0, MegaSiegeHordeRenderer.classifyLodBand(55.0 * 55.0));
        assertEquals(1, MegaSiegeHordeRenderer.classifyLodBand(58.0 * 58.0));
        assertEquals(1, MegaSiegeHordeRenderer.classifyLodBand(110.0 * 110.0));
        assertEquals(2, MegaSiegeHordeRenderer.classifyLodBand(125.0 * 125.0));
        assertEquals(2, MegaSiegeHordeRenderer.classifyLodBand(360.0 * 360.0));
        assertEquals(0, MegaSiegeHordeRenderer.classifyLodBand(500.0 * 500.0));

        // Realistic post-apocalyptic civilian palette must NEVER produce bright saturated red blocks (R - max(G,B) <= 35)
        for (int s = 0; s < 32; s++) {
            int col = MegaSiegeHordeRenderer.civilianTorsoColor(s);
            int r = (col >>> 16) & 255;
            int g = (col >>> 8) & 255;
            int b = col & 255;
            assertTrue(r - Math.max(g, b) <= 35,
                    "Mid-range horde torso must be realistic desaturated clothing, not red block: #" + Integer.toHexString(col));
        }

        // Verify all 4x4 sprite atlas UV cells stay strictly inside [0, 1] with non-zero area
        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < 4; c++) {
                float[] uv = MegaSiegeHordeRenderer.atlasCellUv(c, r);
                assertTrue(uv[0] > 0.0F && uv[2] < 1.0F && uv[0] < uv[2]);
                assertTrue(uv[1] > 0.0F && uv[3] < 1.0F && uv[1] < uv[3]);
            }
        }

        // Verify clean OFF release contract
        MegaSiegeHordeRenderer.releaseGpuResources();
        assertFalse(MegaSiegeHordeRenderer.hasAllocatedBuffer());
        assertEquals(0, MegaSiegeHordeRenderer.lastRenderedCount());
    }

    @Test
    void battlefieldSkylineRendererVolumetricVfxAtlasAndExplosionFramesAreValid() {
        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < 4; c++) {
                float[] uv = BattlefieldSkylineRenderer.vfxCellUv(c, r);
                assertTrue(uv[0] > 0.0F && uv[2] < 1.0F && uv[2] - uv[0] > 0.23F);
                assertTrue(uv[1] > 0.0F && uv[3] < 1.0F && uv[3] - uv[1] > 0.23F);
            }
        }
        assertEquals(0, BattlefieldSkylineRenderer.explosionFrame(0.0F));
        assertEquals(1, BattlefieldSkylineRenderer.explosionFrame(0.30F));
        assertEquals(2, BattlefieldSkylineRenderer.explosionFrame(0.60F));
        assertEquals(3, BattlefieldSkylineRenderer.explosionFrame(0.95F));
        assertEquals(11, BattlefieldSkylineRenderer.gunshipQuadCount());
        assertEquals(7, BattlefieldSkylineRenderer.strikeJetQuadCount());
        // Horizontal ground-quad near-plane guard rejects nearby wide shockwaves when looking horizontally
        assertFalse(BattlefieldSkylineRenderer.clearsNearPlaneGround(0.0F, -2.0F, 12.0F, 0.0F, 0.0F, 1.0F, 20.0F, 20.0F));
        assertTrue(BattlefieldSkylineRenderer.clearsNearPlaneGround(0.0F, -2.0F, 35.0F, 0.0F, 0.0F, 1.0F, 20.0F, 20.0F));
    }

    private static void assertImageSize(String path, int expectedW, int expectedH) throws Exception {
        try (InputStream in = R11RealisticHordeAndVfxTest.class.getResourceAsStream(path)) {
            assertNotNull(in, "Missing baked R11 texture resource: " + path);
            BufferedImage img = ImageIO.read(in);
            assertNotNull(img, "Unreadable PNG resource: " + path);
            assertEquals(expectedW, img.getWidth(), "Width mismatch for " + path);
            assertEquals(expectedH, img.getHeight(), "Height mismatch for " + path);
        }
    }
}
