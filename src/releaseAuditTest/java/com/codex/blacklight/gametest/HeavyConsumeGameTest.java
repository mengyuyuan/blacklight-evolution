package com.codex.blacklight.gametest;

import com.codex.blacklight.combat.HeavyConsumeMove;

import com.codex.blacklight.combat.ConsumeSequence;
import com.codex.blacklight.combat.ConsumeSystem;
import com.codex.blacklight.combat.ConsumeVisual;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class HeavyConsumeGameTest {
    private static void tick(ServerPlayer actor) {
        actor.tickCount++;
        ConsumeSystem.tick(new net.minecraftforge.event.TickEvent.PlayerTickEvent(net.minecraftforge.event.TickEvent.Phase.END, actor));
    }

    @GameTest(template = "wall_test", batch = "brood_flank", timeoutTicks = 40)
    public static void stayOnTheApproachSideWhenTheCameraTurns(GameTestHelper h) {
        inLoadedArena(h, () -> check(h, 90, 0, PowerForm.BLADE, false));
    }

    @GameTest(template = "wall_test", batch = "brood_ledge", timeoutTicks = 40)
    public static void useTheFloorUnderThePlayerOnSteps(GameTestHelper h) {
        inLoadedArena(h, () -> check(h, 180, 1, PowerForm.BLADE, false));
    }

    @GameTest(template = "wall_test", batch = "brood_backstep", timeoutTicks = 40)
    public static void backingIntoAWallStopsAtTheSurface(GameTestHelper h) {
        inLoadedArena(h, () -> check(h, 90, 0, PowerForm.HAMMERFISTS, true));
    }

    @GameTest(template = "wall_test", batch = "brood_forms", timeoutTicks = 40)
    public static void onePairedScenePreservesEveryEquippedWeapon(GameTestHelper h) {
        inLoadedArena(h, () -> {
            check(h, 0, 0, PowerForm.BLADE, false);
            check(h, 180, 0, PowerForm.NONE, false);
            for (var form : new PowerForm[]{PowerForm.NONE, PowerForm.CLAWS, PowerForm.HAMMERFISTS,
                    PowerForm.MUSCLE_MASS, PowerForm.WHIPFIST, PowerForm.BLADE, PowerForm.TENDRILS}) {
                check(h, 90, 0, form, false);
            }
        });
    }

    @GameTest(template = "wall_test", batch = "brood_health", timeoutTicks = 40)
    public static void pairedFinishUsesHealthAtCommit(GameTestHelper h) {
        // Fourteen percent is inside the unupgraded grab window but above the
        // critical finish threshold. The one-HP cases run in brood_forms.
        inLoadedArena(h, () -> {
            checkAtHealth(h, 180, 0, PowerForm.NONE, false, .14F, HeavyConsumeMove.KNEE);
            checkAtHealth(h, 90, 0, PowerForm.MUSCLE_MASS, false, .14F, HeavyConsumeMove.KNEE);
        });
    }

    // GameTest may provide blocks in the next batch before that chunk is
    // visible to entity queries. Wait before spawning, never retry a grab.
    private static void inLoadedArena(GameTestHelper h, Runnable test) {
        var target = h.absolutePos(new net.minecraft.core.BlockPos(3, 2, 6));
        h.startSequence().thenWaitUntil(() -> h.assertTrue(
                h.getLevel().isPositionEntityTicking(target), "Broodmother site must be entity ticking"))
                .thenExecute(test).thenSucceed();
    }

    private static void check(GameTestHelper h, float yaw, int rise, PowerForm form, boolean wall) {
        var expected = switch (form) {
            case BLADE -> yaw == 180 ? HeavyConsumeMove.ORIGINAL : yaw == 0 ? HeavyConsumeMove.VAULT : HeavyConsumeMove.PRESS;
            case NONE, MUSCLE_MASS -> HeavyConsumeMove.PRESS;
            case CLAWS -> HeavyConsumeMove.RAKE;
            case HAMMERFISTS -> HeavyConsumeMove.CRUSH;
            case WHIPFIST -> HeavyConsumeMove.LASH;
            case TENDRILS -> HeavyConsumeMove.FLURRY;
            default -> throw new AssertionError(form);
        };
        checkAtHealth(h, yaw, rise, form, wall, 0F, expected);
    }

    private static void checkAtHealth(GameTestHelper h, float yaw, int rise, PowerForm form, boolean wall,
                                      float fraction, HeavyConsumeMove expected) {
        for (int x = 1; x < 7; x++) for (int z = 1; z < 9; z++) {
            h.setBlock(x, 1, z, Blocks.STONE);
            for (int y = 2; y < 7; y++) h.setBlock(x, y, z, Blocks.AIR);
            if (rise > 0 && z >= 5) h.setBlock(x, 2, z, Blocks.STONE);
        }
        Vec3 start = h.absoluteVec(new Vec3(3.5, 2, 3.5));
        var victim = ModEntities.BLACKLIGHT_BROODMOTHER.get().create(h.getLevel());
        victim.setPos(start.add(0, rise, 2.5));
        ConsumeSequence.mountFacing(victim, yaw);
        h.getLevel().addFreshEntity(victim);
        victim.setHealth(fraction == 0F ? 1F : victim.getMaxHealth() * fraction);
        var p = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.randomUUID(), "brood-grab"));
        p.setPos(start);
        p.setYRot(0);
        p.setXRot(0);
        p.setOnGround(true);
        p.tickCount = 100;
        var state = ModAttachments.getData(p, ModAttachments.PLAYER_STATE);
        state.infect();
        state.setPrototypeMode(true);
        if (form != PowerForm.NONE) state.unlock(form);
        h.assertTrue(state.activate(form) && state.getActivePower() == form, "Unable to equip " + form);
        ModAttachments.setData(p, ModAttachments.PLAYER_STATE, state);
        try {
            ConsumeSystem.request(p);
            for (int i = 0; i < 12; i++) tick(p);
            h.assertTrue(ModAttachments.getData(p, ModAttachments.GRAB_STAGE) == ConsumeVisual.MOUNT_HOLD, "Failed to brace");
            Vec3 hold = p.position();
            h.assertTrue(Math.abs(hold.y - start.y) < .001 && hold.z < victim.getZ() - .8, "Wrong side or floor");
            if (wall) {
                h.setBlock(3, 2, 3, Blocks.STONE);
                h.setBlock(3, 3, 3, Blocks.STONE);
            }
            p.setYRot(127);
            int paid = ModAttachments.getData(p, ModAttachments.GROWTH).absorbed();
            ConsumeSystem.consume(p);
            var scene = ModAttachments.getData(victim, ModAttachments.CONSUME_VISUAL);
            h.assertTrue(scene.stage() == ConsumeVisual.HUNTER_CONSUME && scene.duration() == 71
                    && scene.form() == PowerForm.NONE.ordinal(), "Wrong clip for " + form);
            h.assertTrue(scene.heavyMove() == expected, "Wrong heavy pair " + form + " at " + victim.getHealth()
                    + "/" + victim.getMaxHealth() + " HP, expected " + expected + ", got " + scene.heavyMove());
            float health = victim.getHealth();
            for (int i = 1; i < 50; i++) {
                tick(p);
                h.assertTrue(victim.isAlive() && ModAttachments.getData(p, ModAttachments.GRAB_STAGE) == ConsumeVisual.HUNTER_CONSUME,
                        "Early release at " + i);
                h.assertTrue(Math.abs(p.getYRot()) < .01 && Math.abs(p.getY() - hold.y) < .001, "Lost the approach");
                if (i <= 44) h.assertTrue(p.position().distanceTo(hold) < .01, "Drift at tick " + i);
                if (i == 13 || i == 30) h.assertTrue(victim.getHealth() < health, "Missing hit at " + i);
                else h.assertTrue(victim.getHealth() == health, "Extra hit at " + i);
                health = victim.getHealth();
            }
            h.assertTrue(ModAttachments.getData(p, ModAttachments.GROWTH).absorbed() == paid, "Early payment");
            tick(p);
            h.assertTrue(victim.isRemoved() && ModAttachments.getData(p, ModAttachments.GRAB_STAGE) == ConsumeVisual.NONE,
                    "Frame 75 did not detach the victim");
            var recovery = ModAttachments.getData(p, ModAttachments.CONSUME_RECOVERY);
            h.assertTrue(recovery.stage() == ConsumeVisual.HUNTER_CONSUME && recovery.heavyMove() == expected,
                    "Missing follow-through");
            if (wall) {
                h.assertTrue(Math.abs(p.getZ() - (start.z + .5 + p.getBbWidth() / 2)) < .002,
                        "Backstep went through a wall or stopped short");
            } else {
                h.assertTrue(Math.abs(hold.z - p.getZ() - .49219) < .002 &&
                        Math.abs(hold.x - p.getX() - .03199) < .002, "Wrong separation at detach");
            }
            tick(p);
            h.assertTrue(ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getActivePower() == form, "Changed weapon " + form);
            h.assertTrue(ModAttachments.getData(p, ModAttachments.GROWTH).absorbed() == paid + 1, "Expected one payment");
        } finally {
            ConsumeSystem.cancel(p);
            victim.discard();
        }
    }
}
