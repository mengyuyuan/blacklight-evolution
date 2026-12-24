package com.codex.blacklight.movement;

import com.codex.blacklight.combat.CombatPursuit;
import com.codex.blacklight.network.MovementInputPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MovementAxisTest {
    @Test
    void signedAxesSurviveSprintReleaseAndCameraRelativePacketRoundTrip() {
        int[][] directions = {{0,-1}, {-1,0}, {0,1}, {1,0}, {1,1}, {-1,1}, {-1,-1}, {1,-1}, {0,0}};
        for (float view : new float[]{0, 90, -90, 179, -179, 355}) {
            for (int[] input : directions) {
                int forward = input[0], right = input[1];
                var state = new MovementState();
                state.acceptInput(false, false, 1, 0, true, false);
                boolean sprint = SprintIntent.resolve(false, forward > 0, true, true, true);
                var payload = new MovementInputPayload(false, false, forward, right, sprint, false, view);
                var bytes = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
                try {
                    MovementInputPayload.STREAM_CODEC.encode(bytes, payload);
                    var received = MovementInputPayload.STREAM_CODEC.decode(bytes);
                    assertEquals(0, bytes.readableBytes());
                    state.setCameraYaw(received.cameraYaw());
                    state.acceptInput(received.jumpHeld(), received.dashPressed(), received.forward(),
                            received.sideways(), received.sprinting(), received.detach());
                } finally {
                    bytes.release();
                }
                var keys = state.wallInput();
                assertEquals(forward, keys.forward());
                assertEquals(right, keys.sideways());
                assertEquals(forward > 0, state.forwardHeld());
                assertEquals(forward > 0, keys.sprint());
                if (forward == 0 && right == 0) continue;
                float camera = state.cameraYaw(view + 90);
                double angle = Math.toRadians(CombatPursuit.inputYaw(camera, keys.forward(), keys.sideways()) - view);
                double magnitude = Math.hypot(forward, right);
                assertEquals(forward / magnitude, Math.cos(angle), 1E-5);
                assertEquals(right / magnitude, Math.sin(angle), 1E-5);
            }
        }
    }
}
