package com.codex.blacklight.gametest;

import com.codex.blacklight.combat.ClawCombatSystem;
import com.codex.blacklight.combat.ConsumeControl;
import com.codex.blacklight.combat.ConsumeSystem;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.combat.GrappleMotion;
import com.codex.blacklight.movement.PrototypeMovementSystem;
import com.codex.blacklight.movement.WaterRunning;
import com.codex.blacklight.network.ClawActionPayload.Action;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.authlib.GameProfile;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.event.TickEvent;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class WaterCarryGameTest {
    // The swim input requests travel immediately. The hand closes at tick 10
    // in this unobstructed fixture, well before the idle pickup settles.
    private static final int CAPTURE = 10;

    @GameTest(template = "wall_test", batch = "water_carry", timeoutTicks = 78)
    public static void swimUpRunOnWaterAndReleaseWithGrab(GameTestHelper h) {
        new Pool(h, 24).start(false);
    }

    @GameTest(template = "wall_test", batch = "water_carry", timeoutTicks = 78)
    public static void confirmedConsumeStillOwnsMovementUnderwater(GameTestHelper h) {
        new Pool(h, 40).start(true);
    }

    @GameTest(template = "wall_test", batch = "water_carry", timeoutTicks = 30)
    public static void dryAirStillRejectsAnOtherwiseEligibleGrab(GameTestHelper h) {
        var scene = new Pool(h, 56);
        try {
            for (int z = -1; z <= 3; z++) scene.place(0, 0, z, Blocks.STONE.defaultBlockState());
            scene.spawn();
            var p = scene.p;
            h.assertTrue(!p.isInWater() && !p.onGround(), "fixture is airborne above solid land");
            ClawCombatSystem.handle(p, Action.GRAB);
            h.assertTrue(!ConsumeSystem.active(p) && !scene.visual().active(), "no ordinary open-air capture");
            // Control for range, form and target eligibility with the very same two entities.
            p.move(MoverType.SELF, new Vec3(0, -2, 0));
            scene.body.move(MoverType.SELF, new Vec3(0, -2, 0));
            h.assertTrue(p.onGround(), "player landed through real collision");
            ConsumeSystem.request(p);
            scene.checkStage(ConsumeVisual.CAPTURE);
        } finally {
            scene.close();
        }
        h.succeed();
    }

    @GameTest(template = "wall_test", batch = "water_carry", timeoutTicks = 30)
    public static void surfaceRunnerCanReachSubmergedEyesButNotThroughStone(GameTestHelper h) {
        var scene = new Pool(h, 72);
        try {
            scene.fill(5);
            scene.spawn();
            var p = scene.p;
            var body = scene.body;
            p.setPos(p.getX(), scene.surface + .18, p.getZ());
            body.setPos(p.getX(), scene.surface - body.getEyeHeight() - .30, p.getZ() + 2);
            body.baseTick();
            p.baseTick();
            PrototypeMovementSystem.acceptInput(p, false, false, 1, 0, true, false);
            p.move(MoverType.SELF, new Vec3(0, -.35, 0));
            p.baseTick();
            var sight = body.getEyePosition().subtract(p.getEyePosition());
            p.setXRot((float) -Math.toDegrees(Math.atan2(sight.y, sight.horizontalDistance())));
            h.assertTrue(p.onGround() && !p.isInWater() && WaterRunning.onSurface(p)
                    && body.isInWater() && body.getEyeY() < scene.surface && sight.length() < 3,
                    "actual surface support and an in-range submerged eye, feet=" + p.position()
                    + " target=" + body.getEyePosition() + " sight=" + sight.length());
            scene.place(0, 6, 1, Blocks.STONE.defaultBlockState());
            ConsumeSystem.request(p);
            h.assertTrue(!ConsumeSystem.active(p) && !scene.visual().active(), "a solid wall blocks the same ray");
            scene.place(0, 6, 1, Blocks.AIR.defaultBlockState());
            h.assertTrue(WaterRunning.onSurface(p), "support is still active when taking the unobstructed grab");
            ClawCombatSystem.handle(p, Action.GRAB);
            scene.checkStage(ConsumeVisual.CAPTURE);
        } finally {
            scene.close();
        }
        h.succeed();
    }

    @GameTest(template = "wall_test", batch = "water_carry", timeoutTicks = 30)
    public static void waterGrabHonorsPvpAndPicksPlayerBeforePoolFloor(GameTestHelper h) {
        var level = h.getLevel();
        var other = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "CarryTargetQA"));
        // FakePlayer always vetoes PvP. Allow only this pair and leave server policy to MultiplayerRules.
        var p = new net.minecraftforge.common.util.FakePlayer(level, new GameProfile(UUID.randomUUID(), "CarryPvpQA")) {
            @Override public boolean canHarmPlayer(net.minecraft.world.entity.player.Player target) {
                return target == other;
            }
        };
        var scene = new Pool(h, 88, p);
        var server = level.getServer();
        boolean allowed = server.isPvpAllowed();
        try {
            scene.fill(5);
            scene.spawn();
            scene.body.discard();
            var state = ModAttachments.getData(p, ModAttachments.PLAYER_STATE);
            state.unlock(PowerForm.MUSCLE_MASS);
            state.activate(PowerForm.MUSCLE_MASS);
            p.setPos(p.getX(), scene.floor.getY() + 1.35, p.getZ());
            p.setXRot(45);
            p.baseTick();
            other.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            other.setPos(p.position().add(0, -.3, 1.8));
            other.setHealth(2);
            level.addNewPlayer(other);
            other.baseTick();
            h.assertTrue(p.isInWater() && other.isInWater() && !p.onGround(), "both players submerged");
            server.setPvpAllowed(false);
            ConsumeSystem.request(p);
            h.assertTrue(!ConsumeSystem.active(p) && !ModAttachments.getData(other, ModAttachments.CONSUME_VISUAL).active(), "PvP off must protect swimmer");
            com.codex.blacklight.combat.TerrainGrabSelection.cancel(p);
            server.setPvpAllowed(true);
            h.assertTrue(com.codex.blacklight.combat.MultiplayerRules.canPvpGrab(p, other), "eligible PvP target");
            ConsumeSystem.request(p);
            h.assertTrue(ConsumeSystem.active(p) && ModAttachments.getData(other, ModAttachments.CONSUME_VISUAL).consumerId() == p.getId(),
                    "muscle grab should claim the swimmer in front of the pool floor");
        } finally {
            server.setPvpAllowed(allowed);
            com.codex.blacklight.combat.TerrainGrabSelection.cancel(p);
            scene.close();
            level.removePlayerImmediately(other, net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
        }
        h.succeed();
    }

    private static final class Pool {
        final GameTestHelper h;
        final BlockPos floor;
        final ServerPlayer p;
        final Mob body;
        final Map<BlockPos, BlockState> before = new LinkedHashMap<>();
        int tick, supported;
        double surface, firstSupport;
        Vec3 heldAt;

        Pool(GameTestHelper h, int height) {
            this(h, height, FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.randomUUID(), "CarryWaterQA")));
        }

        Pool(GameTestHelper h, int height, ServerPlayer actor) {
            this.h = h;
            floor = h.absolutePos(new BlockPos(5, height, 4));
            p = actor;
            body = EntityType.COW.create(h.getLevel());
        }

        void place(int x, int y, int z, BlockState state) {
            var pos = floor.offset(x, y, z);
            before.putIfAbsent(pos, h.getLevel().getBlockState(pos));
            h.getLevel().setBlock(pos, state, 2);
        }

        void spawn() {
            var state = ModAttachments.getData(p, ModAttachments.PLAYER_STATE);
            state.infect();
            state.setPrototypeMode(true);
            state.unlock(PowerForm.CLAWS);
            state.activate(PowerForm.CLAWS);
            p.tickCount = 100;
            p.setPos(Vec3.atCenterOf(floor).add(0, 1.81, 0));
            p.setYRot(0);
            p.setXRot(0);
            p.baseTick();
            body.setPos(p.position().add(0, 0, 1.8));
            h.assertTrue(h.getLevel().addFreshEntity(body) && ConsumeSystem.smallDirectReceiver(body),
                    "spawn a full-health small direct receiver");
        }

        void fill(int end) {
            for (int x = -3; x <= 3; x++) for (int z = -2; z <= end; z++) for (int y = 0; y <= 5; y++) {
                boolean shell = y == 0 || Math.abs(x) == 3 || z == -2 || z == end;
                place(x, y, z, (shell ? Blocks.STONE : Blocks.WATER).defaultBlockState());
            }
            var top = floor.above(5);
            surface = (double) top.getY() + h.getLevel().getFluidState(top).getHeight(h.getLevel(), top);
        }

        void start(boolean confirm) {
            try {
                fill(confirm ? 5 : 18);
                spawn();
                h.assertTrue(p.isInWater() && !p.onGround() && p.getEyeY() < surface, "submerged start");
                ClawCombatSystem.handle(p, Action.GRAB);
                checkStage(ConsumeVisual.CAPTURE);
                // Use world time for the visual tracks and the real four-tick input debounce.
                for (int i = 1; i <= CAPTURE + 36; i++) h.runAfterDelay(i, () -> step(confirm));
            } catch (RuntimeException | Error e) {
                close();
                throw e;
            }
        }

        ConsumeVisual visual() { return ModAttachments.getData(body, ModAttachments.CONSUME_VISUAL); }

        void checkStage(int stage) {
            var v = visual();
            h.assertTrue(ConsumeSystem.active(p) && ModAttachments.getData(p, ModAttachments.CONSUMING)
                    && ModAttachments.getData(p, ModAttachments.GRAB_STAGE) == stage && v.consumerId() == p.getId() && v.stage() == stage,
                    "tick " + tick + " expected stage " + stage + " got " + v.stage() + " at " + p.position());
        }

        void step(boolean confirm) {
            try {
                tick++;
                p.tickCount++;
                p.baseTick();
                var post = new TickEvent.PlayerTickEvent(TickEvent.Phase.END, p);
                PrototypeMovementSystem.acceptInput(p, false, false, 1, 0, true, false);
                PrototypeMovementSystem.onPlayerTick(post);
                if (tick <= CAPTURE) {
                    h.assertTrue(!WaterRunning.riseToSurface(p) && !WaterRunning.canRun(p)
                            && p.getDeltaMovement().y <= 0, "capture must not start a water sprint");
                    ConsumeSystem.tick(post);
                    checkStage(tick == CAPTURE ? ConsumeVisual.HOLD : ConsumeVisual.CAPTURE);
                    if (tick == CAPTURE) {
                        heldAt = body.position();
                        if (confirm) confirmConsume();
                    }
                    return;
                }

                var velocity = p.getDeltaMovement();
                if (p.getY() < surface - .12) {
                    h.assertTrue(!p.onGround() && !WaterRunning.canRun(p) && !WaterRunning.onSurface(p)
                            && velocity.y > 0 && velocity.z > 0, "swim up without a phantom floor at " + p.position()
                            + " velocity=" + velocity);
                }
                // The test player has no network travel loop. Move by the actual server impulse.
                // Once clear, a downward step must be clipped by the liquid collision shape.
                p.move(MoverType.SELF, velocity);
                if (p.getY() >= surface && WaterRunning.onSurface(p)) {
                    p.move(MoverType.SELF, new Vec3(0, -.10, 0));
                    h.assertTrue(p.onGround() && Math.abs(p.getY() - surface) < .01 && p.isSprinting(),
                            "sprint must have real contact with the measured waterline, y=" + p.getY());
                    if (supported++ == 0) firstSupport = p.getZ();
                } else {
                    h.assertTrue(supported == 0, "lost water support during forward sprint");
                }
                ConsumeSystem.tick(post);
                checkStage(ConsumeVisual.HOLD);
                var anchor = GrappleMotion.carryAnchor(p, body, visual(), p.position(), p.getYRot(), 0).orElseThrow();
                h.assertTrue(body.position().distanceTo(anchor) < .08 && ConsumeControl.ownsMotion(body),
                        "receiver must follow the grip at tick " + tick + " body=" + body.position() + " grip=" + anchor);
                if (supported >= 5) release();
                else h.assertTrue(tick < CAPTURE + 36, "never sustained a surface run, feet=" + p.position());
            } catch (RuntimeException | Error e) {
                close();
                throw e;
            }
        }

        void confirmConsume() {
            PrototypeMovementSystem.acceptInput(p, false, false, 1, 0, true, false);
            ClawCombatSystem.handle(p, Action.CONSUME);
            checkStage(ConsumeVisual.CONSUME);
            h.assertTrue(!WaterRunning.riseToSurface(p), "confirmed scene rejects the pending swim impulse");
            PrototypeMovementSystem.acceptInput(p, false, false, 1, 0, true, true);
            PrototypeMovementSystem.onPlayerTick(new TickEvent.PlayerTickEvent(TickEvent.Phase.END, p));
            checkStage(ConsumeVisual.CONSUME);
            h.assertTrue(ConsumeSystem.committed(p) && ConsumeControl.ownsMotion(p)
                    && ConsumeControl.ownsMotion(body) && p.getDeltaMovement().lengthSqr() < 1e-8,
                    "detach and sprint must not interrupt committed consumption");
            close();
            h.succeed();
        }

        void release() {
            h.assertTrue(p.getZ() > firstSupport + .5 && body.getZ() > heldAt.z + 1 && body.getY() > heldAt.y + 2,
                    "carrier and receiver travelled up and forward together");
            ClawCombatSystem.handle(p, Action.GRAB);
            h.assertTrue(!ConsumeSystem.active(p) && !ModAttachments.getData(p, ModAttachments.CONSUMING)
                    && ModAttachments.getData(p, ModAttachments.GRAB_STAGE) == ConsumeVisual.NONE && !visual().active()
                    && body.isAlive() && !ConsumeControl.protectedEntity(body) && !ConsumeControl.protectedEntity(p),
                    "second grab releases both participants alive");
            h.assertTrue(WaterRunning.onSurface(p), "release preserves ordinary surface running");
            p.setShiftKeyDown(true);
            h.assertTrue(!WaterRunning.canRun(p), "sneaking disables surface support");
            p.move(MoverType.SELF, new Vec3(0, -.25, 0));
            p.baseTick();
            h.assertTrue(p.isInWater() && !p.onGround() && p.getY() < surface - .2
                    && !WaterRunning.riseToSurface(p), "crouch re-enters water without auto-rise");
            close();
            h.succeed();
        }

        void close() {
            ConsumeSystem.cancel(p);
            body.discard();
            before.forEach((pos, state) -> h.getLevel().setBlock(pos, state, 2));
        }
    }
}
