package com.codex.blacklight.client.animation;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.combat.HeavyConsumeMove;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/** Local opt-in. Resolve and prepare both roles together before the first world opens. */
@Mod.EventBusSubscriber(modid="blacklight", value=Dist.CLIENT, bus=Mod.EventBusSubscriber.Bus.MOD)
public final class LocalConsumeTracks {
    private LocalConsumeTracks() {}
    private static volatile Map<HeavyConsumeMove, ConsumePairTrack> tracks = Map.of();

    @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
        try {
            Path folder = inputRoot();
            if (folder == null) return;
            long before = System.nanoTime();
            tracks = load(folder);
            BlacklightNeoMod.LOGGER.info("Local large consumes: {}/8 pairs {} ({} ms)",
                    tracks.size(), tracks.keySet(), (System.nanoTime() - before) / 1_000_000);
        } catch (RuntimeException | IOException exception) {
            BlacklightNeoMod.LOGGER.warn("Unable to open local consume settings. Keeping bundled poses.", exception);
        }
    }

    private static Path inputRoot() throws IOException {
        String value = System.getProperty("blacklight.consumeRoot");
        if (value == null) {
            Path pointer = Path.of("config", "blacklight-consume-root.txt");
            if (!Files.isRegularFile(pointer))
                pointer = Path.of(System.getProperty("user.home"), ".blacklight", "consume-root.txt");
            if (!Files.isRegularFile(pointer)) return null;
            try (var in = Files.newInputStream(pointer)) {
                byte[] data = in.readNBytes(4097);
                if (data.length > 4096) throw new IOException("Consume path too long");
                value = new String(data, StandardCharsets.UTF_8);
            }
        }
        value = value.replace("\ufeff", "").strip();
        if (value.isEmpty() || value.equalsIgnoreCase("off")) return null;
        Path path = Path.of(value);
        if (!path.isAbsolute()) throw new IOException("Expected absolute local motion directory");
        return path.normalize();
    }

    static ConsumePairTrack get(HeavyConsumeMove move) { return tracks.get(move); }

    static Map<HeavyConsumeMove, ConsumePairTrack> load(Path root) {
        var result = new EnumMap<HeavyConsumeMove, ConsumePairTrack>(HeavyConsumeMove.class);
        var first = root.resolve("p1/input");
        var second = root.resolve("p2/input/p2");
        try {
            var actor = SkeletalArchive.open(first.resolve("alex.p3d.rz")).rig("alex_reg_body_skeleton");
            var receiver = SkeletalArchive.open(first.resolve("comparison/StripedLeaderHunter.p3d.rz"))
                    .rig("striped_leader_hunter_skeleton");
            var archive = SkeletalArchive.open(first.resolve("comparison/LeaderHunter.p3d.rz"));
            add(result, archive, actor, receiver, HeavyConsumeMove.VAULT, "alex_grap_leader_consume");
        } catch (IOException | RuntimeException ex) {
            unavailable("vault", ex);
        }
        List<SkeletalArchive.Joint> actor;
        try {
            actor = SkeletalArchive.open(second.resolve("alex_regular.p3d")).rig("alex_regular_skeleton");
        } catch (IOException | RuntimeException ex) {
            unavailable("actor", ex);
            return Map.copyOf(result);
        }
        try {
            var archive = SkeletalArchive.open(second.resolve("infected3.p3d"));
            var receiver = archive.rig("infected3_hammerer_skeleton");
            add(result, archive, actor, receiver, HeavyConsumeMove.KNEE, "heller_bare_consume_infected3");
            add(result, archive, actor, receiver, HeavyConsumeMove.FLURRY, "alex_tendril_consume_infected_3");
        } catch (IOException | RuntimeException ex) {
            unavailable("infected receiver", ex);
        }
        try {
            var archive = SkeletalArchive.open(second.resolve("supersoldier.p3d"));
            var receiver = SkeletalArchive.open(second.resolve("orion_supersoldier.p3d"))
                    .rig("supersoldier_orion_skeleton");
            add(result, archive, actor, receiver, HeavyConsumeMove.PRESS, "heller_bare_ssoldier_consume");
            add(result, archive, actor, receiver, HeavyConsumeMove.RAKE, "heller_claws_ssoldier_consume");
            add(result, archive, actor, receiver, HeavyConsumeMove.CRUSH, "heller_hammerfist_ssoldier_consume");
            add(result, archive, actor, receiver, HeavyConsumeMove.LASH, "heller_whipfist_ssoldier_consume");
            add(result, archive, actor, receiver, HeavyConsumeMove.BIND, "heller_tendril_ssoldier_consume");
        } catch (IOException | RuntimeException ex) {
            unavailable("upright receiver", ex);
        }
        return Map.copyOf(result);
    }

    private static void unavailable(String part, Exception reason) {
        BlacklightNeoMod.LOGGER.warn("Keeping bundled consume for {} ({})", part, reason.toString());
    }

    private static void add(Map<HeavyConsumeMove, ConsumePairTrack> out, SkeletalArchive archive,
                            List<SkeletalArchive.Joint> performer, List<SkeletalArchive.Joint> target,
                            HeavyConsumeMove move, String name) {
        try {
            var actor = archive.motion(name + (move == HeavyConsumeMove.KNEE ? "_gvr" : "_gv"), performer);
            var receiver = archive.motion(name + "_rcv", target);
            out.put(move, new ConsumePairTrack(move, actor, receiver));
            BlacklightNeoMod.LOGGER.debug("Consume {}: {} ({}f), {} ({}f)", move,
                    actor.name, actor.end, receiver.name, receiver.end);
        } catch (RuntimeException ex) {
            unavailable(move.name(), ex);
        }
    }
}
