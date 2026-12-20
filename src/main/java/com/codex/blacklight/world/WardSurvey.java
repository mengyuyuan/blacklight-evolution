package com.codex.blacklight.world;

import com.codex.blacklight.infection.TerrainWards;
import com.codex.blacklight.infection.WardArea;
import java.util.WeakHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** Only server-side, short-lived selections. The scanner keeps its normal non-sneaking use. */
public final class WardSurvey {
    private static final int WINDOW = 20 * 60 * 5;
    private record Selection(TerrainWards.Field field, BlockPos first, long expires) {}
    private static final WeakHashMap<ServerPlayer, Selection> SELECTIONS = new WeakHashMap<>();
    private static final WeakHashMap<ServerPlayer, Long> LAST_PREVIEW = new WeakHashMap<>();

    private WardSurvey() {}

    private static void hint(ServerPlayer player, String key, Object... args) {
        player.displayClientMessage(Component.translatable("ward.blacklight." + key, args), true);
    }

    public static boolean cancel(ServerPlayer player) {
        if (SELECTIONS.remove(player) == null) return false;
        hint(player, "cancel");
        return true;
    }

    private static boolean mayAdjust(ServerPlayer player, TerrainWards.Field field) {
        return !player.isSpectator() && player.mayBuild()
                && (player.getUUID().equals(field.owner()) || player.hasPermissions(2))
                && player.serverLevel().mayInteract(player, field.source());
    }

    public static void mark(ServerPlayer player, BlockPos point) {
        var level = player.serverLevel();
        if (player.isSpectator() || !level.isInWorldBounds(point) || !level.hasChunkAt(point)
                || !level.getWorldBorder().isWithinBounds(point)) return;
        var wards = TerrainWards.get(level);
        long now = level.getGameTime();
        var control = InhibitorStation.control(level, point);
        if (control != null) {
            var field = InhibitorStation.inspect(level, control, null);
            if (!mayAdjust(player, field)) {
                hint(player, "locked");
                return;
            }
            SELECTIONS.put(player, new Selection(field, null, now + WINDOW));
            hint(player, "start", field.reach());
            return;
        }

        var selection = SELECTIONS.get(player);
        if (selection == null) {
            hint(player, wards.covers(point.getX(), point.getZ()) ? "inside" : "outside", point.getX(), point.getZ());
            return;
        }
        var field = selection.field();
        BlockPos source = field.source();
        if (now >= selection.expires() || wards.at(source) != field || !mayAdjust(player, field)) {
            SELECTIONS.remove(player);
            hint(player, "expired");
            return;
        }
        if (!WardArea.reachable(source.getX(), source.getZ(), point.getX(), point.getZ(), field.reach())) {
            hint(player, "far", field.reach());
            return;
        }
        var a = selection.first();
        if (a == null) {
            SELECTIONS.put(player, new Selection(field, point.immutable(), now + WINDOW));
            hint(player, "first", point.getX(), point.getZ());
            return;
        }
        if (a.equals(point)) {
            hint(player, "first", a.getX(), a.getZ());
            return;
        }
        var next = wards.calibrate(field, a, point);
        if (next == null) {
            hint(player, "miss", source.getX(), source.getZ());
            return;
        }
        SELECTIONS.remove(player);
        report(player, next);
    }

    static void report(ServerPlayer player, TerrainWards.Field field) {
        WardArea a = field.area();
        var text = Component.translatable(field.assembled() ? "ward.blacklight.station" : "ward.blacklight.area", a.width(), a.depth(),
                a.minX(), a.maxX(), a.minZ(), a.maxZ()).withStyle(ChatFormatting.AQUA);
        player.displayClientMessage(text, true);
        FieldNotes.record(player, text);
        var level = player.serverLevel();
        long now = level.getGameTime();
        Long last = LAST_PREVIEW.get(player);
        if (last != null && now >= last && now - last < 20) return;
        LAST_PREVIEW.put(player, now);
        // A single perimeter pulse, private to the operator. No background area scanning.
        double y = player.getY() + .65;
        int samples = Math.max(2, Math.min(16, (Math.max(a.width(), a.depth()) + 2) / 3));
        for (int i = 0; i < samples; i++) {
            double t = (double)i / samples;
            spark(level, player, a.minX() + t * a.width(), y, a.minZ());
            spark(level, player, a.maxX() + 1, y, a.minZ() + t * a.depth());
            spark(level, player, a.maxX() + 1 - t * a.width(), y, a.maxZ() + 1);
            spark(level, player, a.minX(), y, a.maxZ() + 1 - t * a.depth());
        }
    }

    private static void spark(ServerLevel level, ServerPlayer player, double x, double y, double z) {
        if (player.connection != null)
            level.sendParticles(player, ParticleTypes.END_ROD, true, x, y, z, 1, 0, 0, 0, .002);
    }
}
