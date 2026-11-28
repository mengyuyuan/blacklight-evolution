package com.codex.blacklight.client;

import com.codex.blacklight.client.model.MilitaryVehicleModel;
import com.codex.blacklight.entity.MilitaryAttackUav;
import com.codex.blacklight.military.vehicle.FieldEquipment;
import com.codex.blacklight.military.vehicle.VehicleCatalog;
import com.codex.blacklight.network.FormationBook;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.netty.buffer.Unpooled;
import java.awt.image.BufferedImage;
import java.io.InputStreamReader;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * R10 Stage B headless verification:
 * 1) Real HMMWV exterior model loads cleanly, poses wheels/turret, resolves muzzle & leaves VehicleCatalog intact.
 * 2) FieldEquipment.RECON_HUMVEE supports autocannon fire on both ground and air targets.
 * 3) MilitaryAttackUav strike & loitering-munition ballistic/dive math is finite and monotonic.
 * 4) FormationBook 11-type codec round-trips up to 12 hulls (including trucks, humvees, guns, gunships & UAVs).
 * 5) support_profiles.png (256x768) has 6 cleanly populated Pentagon CAD rows.
 * 6) Zone B 5-role infantry breakdown conserves exact headcounts & dot-matrix bounds.
 * 7) Bilingual zh_cn / en_us i18n zero key drift for all Stage B keys.
 */
final class R10StageBTest {

    @Test
    void humveeModelLoadsPosesAndKeepsVehicleCatalogUnchanged() {
        var catalog = VehicleCatalog.loadDefault();
        assertEquals(java.util.Set.of("truck", "apc", "tank"), catalog.definitions().keySet());

        var humvee = new MilitaryVehicleModel("humvee");
        humvee.pose(45.0, -8.0, 12.5);
        var breech = humvee.anchorWorld("breech_primary", new Vec3(10, 64, 20), 0);
        var muzzle = humvee.anchorWorld("muzzle_primary", new Vec3(10, 64, 20), 0);
        assertTrue(muzzle.distanceTo(breech) > 1.5, "HMMWV roof M2 barrel must project forward from breech");

        var verts = new AtomicInteger();
        VertexConsumer collector = (VertexConsumer) Proxy.newProxyInstance(
                VertexConsumer.class.getClassLoader(),
                new Class<?>[]{VertexConsumer.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("addVertex") && args.length >= 3) {
                        verts.incrementAndGet();
                        assertTrue(Double.isFinite(((Number) args[0]).doubleValue()));
                        assertTrue(Double.isFinite(((Number) args[1]).doubleValue()));
                        assertTrue(Double.isFinite(((Number) args[2]).doubleValue()));
                    }
                    return method.getReturnType() == void.class ? null : proxy;
                });
        humvee.render(new PoseStack(), collector, 15728880, 0);
        assertTrue(verts.get() >= 40 * 24, "HMMWV mesh must emit full armored body + 4 wheels + turret geometry");

        assertTrue(FieldEquipment.RECON_HUMVEE.armed());
        assertEquals(FieldEquipment.RECON_HUMVEE, FieldEquipment.from(FieldEquipment.RECON_HUMVEE.ordinal()));
        assertTrue(FieldEquipment.RECON_HUMVEE.supports("autocannon"));
        assertFalse(FieldEquipment.RECON_HUMVEE.supports("tank_he"));
        assertTrue(FieldEquipment.RECON_HUMVEE.accepts(null));
        assertTrue(FormationCanvas.model(FormationBook.Type.STRIKE_UAV, false).startsWith("MQ-9"));
        assertTrue(FormationCanvas.model(FormationBook.Type.STRIKE_UAV, true).startsWith("Switchblade"));
    }

    @Test
    void attackAndLoiteringUavDamageAndDiveMathAreBoundedAndMonotonic() {
        assertTrue(MilitaryAttackUav.Ballistics.computeDirectDamage(MilitaryAttackUav.Mode.LOITER_MUNITION)
                > MilitaryAttackUav.Ballistics.computeDirectDamage(MilitaryAttackUav.Mode.STRIKE_UCAV));
        float nearStrike = MilitaryAttackUav.Ballistics.computeSplashDamage(MilitaryAttackUav.Mode.STRIKE_UCAV, 0.5, 4.5);
        float farStrike = MilitaryAttackUav.Ballistics.computeSplashDamage(MilitaryAttackUav.Mode.STRIKE_UCAV, 4.0, 4.5);
        float outside = MilitaryAttackUav.Ballistics.computeSplashDamage(MilitaryAttackUav.Mode.STRIKE_UCAV, 5.0, 4.5);
        assertTrue(nearStrike > farStrike && farStrike > 0.0F);
        assertEquals(0.0F, outside);

        Vec3 loiterDive = MilitaryAttackUav.Ballistics.computeDiveStep(new Vec3(0, 20, 0), new Vec3(0, 0, 0),
                MilitaryAttackUav.Mode.LOITER_MUNITION);
        Vec3 strikeStep = MilitaryAttackUav.Ballistics.computeDiveStep(new Vec3(0, 20, 0), new Vec3(0, 0, 0),
                MilitaryAttackUav.Mode.STRIKE_UCAV);
        assertTrue(loiterDive.length() > strikeStep.length(), "Loitering munition dive must outpace strike orbit");
        assertTrue(loiterDive.y < -0.8);
    }

    @Test
    void formationBookCodecRoundTripsAllElevenVehicleAndDroneTypes() {
        var hulls = new ArrayList<FormationBook.Hull>();
        int s = 0;
        for (var type : FormationBook.Type.values()) {
            hulls.add(new FormationBook.Hull(s++, type, FormationBook.Station.FIELD, 80, 100, 12, 2, UUID.randomUUID()));
        }
        assertEquals(11, hulls.size());
        var sent = new FormationBook(UUID.randomUUID(), 2, FormationBook.Kit.ARMOR, hulls, 420, 350, 1, -1);
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        FormationBook.CODEC.encode(buf, sent);
        var decoded = FormationBook.CODEC.decode(buf);
        assertEquals(11, decoded.hulls().size());
        assertEquals(FormationBook.Type.HUMVEE, decoded.hulls().get(6).kind());
        assertEquals(FormationBook.Type.RECON_UAV, decoded.hulls().get(9).kind());
        assertEquals(FormationBook.Type.STRIKE_UAV, decoded.hulls().get(10).kind());
    }

    @Test
    void supportProfilesSheetHasSixCrispPopulatedCadRows() throws Exception {
        try (var stream = getClass().getResourceAsStream("/assets/blacklight/textures/gui/support_profiles.png")) {
            assertNotNull(stream, "support_profiles.png must be bundled");
            BufferedImage img = ImageIO.read(stream);
            assertEquals(256, img.getWidth());
            assertEquals(768, img.getHeight());
            for (int row = 0; row < 6; row++) {
                int opaque = 0;
                for (int y = row * 128; y < (row + 1) * 128; y++) {
                    for (int x = 0; x < 256; x++) {
                        if (((img.getRGB(x, y) >>> 24) & 255) > 200) opaque++;
                    }
                }
                assertTrue(opaque > 2500, "Support blueprint row " + row + " must contain a rich silhouette");
            }
        }
    }

    @Test
    void infantryBreakdownConservesTotalAndStageBI18nHasZeroDrift() throws Exception {
        for (int strength : new int[]{0, 64, 512, 770, 4000}) {
            var b = FormationCanvas.computeInfantryBreakdown(strength, strength / 2, strength / 3, false);
            assertEquals(strength, b.rifle() + b.carbine() + b.heavy() + b.grenadier() + b.atRto());
            assertTrue(b.activeDots() + b.reserveDots() <= b.totalDots());
        }
        try (var zhIn = getClass().getResourceAsStream("/assets/blacklight/lang/zh_cn.json");
             var enIn = getClass().getResourceAsStream("/assets/blacklight/lang/en_us.json")) {
            var zh = JsonParser.parseReader(new InputStreamReader(zhIn, StandardCharsets.UTF_8)).getAsJsonObject();
            var en = JsonParser.parseReader(new InputStreamReader(enIn, StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals(zh.keySet(), en.keySet(), "zh_cn and en_us must remain at 0 key drift");
            for (String key : new String[]{
                    "entity.blacklight.military_humvee", "entity.blacklight.strike_uav", "entity.blacklight.loiter_uav",
                    "desk.blacklight.oob_infantry_zone", "desk.blacklight.oob_air_recon_strip",
                    "desk.blacklight.hull_recon_uav", "desk.blacklight.hull_strike_uav", "desk.blacklight.hull_loiter_uav"
            }) {
                assertTrue(zh.has(key) && en.has(key), "Missing Stage B lang key: " + key);
            }
        }
    }
}
