package com.codex.blacklight.client;

import static org.junit.jupiter.api.Assertions.*;

import com.codex.blacklight.military.MilitaryRtsServer;
import com.codex.blacklight.network.DroneReconPayload;
import com.codex.blacklight.network.FlyerProjectionPayload;
import com.codex.blacklight.network.MilitaryRtsOrderPayload;
import com.codex.blacklight.swarm.FlyerProjectionServer;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

final class R12RtsAndCameraTest {

    @Test
    void combinedArmsFormationPlacesArmorFrontInfantryMidSupportRear() {
        BlockPos start = new BlockPos(0, 64, 0);
        BlockPos end = new BlockPos(20, 64, 0);
        var slots = MilitaryRtsServer.planCombinedArmsLine(start, end, List.of(1, 2), List.of(10, 11, 12), List.of(20));
        assertEquals(6, slots.size());
        double armorZ = slots.stream().filter(s -> s.echelon() == MilitaryRtsServer.Echelon.ARMOR_FRONT).mapToInt(s -> s.pos().getZ()).average().orElse(0);
        double infZ = slots.stream().filter(s -> s.echelon() == MilitaryRtsServer.Echelon.INFANTRY_MID).mapToInt(s -> s.pos().getZ()).average().orElse(0);
        double supZ = slots.stream().filter(s -> s.echelon() == MilitaryRtsServer.Echelon.SUPPORT_REAR).mapToInt(s -> s.pos().getZ()).average().orElse(0);
        assertTrue(armorZ > infZ && infZ > supZ, "Armor must lead Infantry, which must lead Support/SPG/AA rear line");
    }

    @Test
    void flyerProjectionVelocityAndCameraSmoothingAreBoundedAndFinite() {
        var vel = FlyerProjectionServer.computeFlightVelocity(45.0F, 15.0F, 1.0F, 1.0F, 1.0F);
        assertTrue(Double.isFinite(vel.length()));
        assertTrue(vel.length() <= FlyerProjectionServer.MAX_FLIGHT_SPEED + 1e-6);
        assertEquals(0.0, FlyerProjectionServer.computeFlightVelocity(Float.NaN, 0F, 1F, 0F, 0F).length(), 1e-6);

        float f1 = TacticalCameraController.smoothFactor(0.016, 14.0);
        float f2 = TacticalCameraController.smoothFactor(0.050, 14.0);
        assertTrue(f1 > 0.05F && f1 < f2 && f2 <= 1.0F);
        assertEquals("S", TacticalCameraController.cardinalHeading(0.0F));
        assertEquals("N", TacticalCameraController.cardinalHeading(180.0F));
        assertEquals("E", TacticalCameraController.cardinalHeading(270.0F));
        assertEquals("W", TacticalCameraController.cardinalHeading(90.0F));
    }

    @Test
    void scoreboardShareAndPayloadCodecsRoundTripCleanly() {
        assertEquals(0.5F, BattleScoreboardHud.militaryShare(0, 0), 1e-6F);
        assertEquals(0.95F, BattleScoreboardHud.militaryShare(1000, 1), 1e-6F);
        assertEquals(0.05F, BattleScoreboardHud.militaryShare(1, 1000), 1e-6F);

        var rts = new MilitaryRtsOrderPayload("build_site", new BlockPos(10, 64, 20), new BlockPos(30, 64, 20), -1, 3, List.of(7, 8, 9));
        var buf1 = new FriendlyByteBuf(Unpooled.buffer());
        MilitaryRtsOrderPayload.STREAM_CODEC.encode(buf1, rts);
        assertEquals(rts, MilitaryRtsOrderPayload.STREAM_CODEC.decode(buf1));

        var flyer = new FlyerProjectionPayload("steer", 90F, 20F, 1F, -0.5F, 0.25F, 42, new BlockPos(5, 70, 5));
        var buf2 = new FriendlyByteBuf(Unpooled.buffer());
        FlyerProjectionPayload.STREAM_CODEC.encode(buf2, flyer);
        assertEquals(flyer, FlyerProjectionPayload.STREAM_CODEC.decode(buf2));

        var drone = new DroneReconPayload("laser_designate", DroneReconPayload.STRIKE_A10, 99, new BlockPos(100, 64, 200));
        var buf3 = new FriendlyByteBuf(Unpooled.buffer());
        DroneReconPayload.STREAM_CODEC.encode(buf3, drone);
        assertEquals(drone, DroneReconPayload.STREAM_CODEC.decode(buf3));
    }
}
