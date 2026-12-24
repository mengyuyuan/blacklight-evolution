import com.codex.blacklight.util.CompactStreams;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.tukaani.xz.*;

/** Build-only compression of the lossless byte planes and the private classpath rigs. */
final class CompactRigPacker {
    static final String ROOT = "assets/blacklight/";
    static final List<String> RIGS = List.of(
            "models/encounter_elizabeth_greene_source.json", "models/encounter_goliath_source.json",
            "models/encounter_flyer_source.json", "models/encounter_juggernaut_source.json",
            "models/encounter_leader_hunter_source.json", "models/greene_close_source.json",
            "models/hydra_motion.json", "models/supreme_hunter_block.json",
            "wing_models/sovereign_wings.json");

    private CompactRigPacker() {}

    private static OutputStream compress(OutputStream target) throws IOException {
        var options = new LZMA2Options(6);
        options.setDictSize(2 * 1024 * 1024);
        options.setPb(0);
        options.setNiceLen(128);
        return new XZOutputStream(target, options, XZ.CHECK_CRC64);
    }

    private static final class Envelope extends GZIPOutputStream {
        Envelope(OutputStream target) throws IOException {
            super(target, 65536);
            def.setLevel(Deflater.NO_COMPRESSION);
        }
    }

    /** Keep the same gzip resource path and distinguish original resource packs by magic. */
    static DataOutputStream planes(OutputStream target) throws IOException {
        try {
            var gzip = new Envelope(target);
            var header = new DataOutputStream(gzip);
            header.writeInt(CompactStreams.PLANES_XZ);
            return new DataOutputStream(new BufferedOutputStream(compress(header), 65536));
        } catch (IOException | RuntimeException failure) {
            target.close();
            throw failure;
        }
    }

    static void run(Path source, Path output, ZipFile archive) throws IOException {
        for (String rig : RIGS) {
            String logical = ROOT + rig;
            String packed = logical + CompactStreams.RIG_SUFFIX;
            byte[] raw = Files.readAllBytes(source.resolve(logical));
            if (raw.length == 0 || raw.length > CompactStreams.MAX_RIG_BYTES)
                throw new IOException("Invalid rig size: " + logical);
            if (archive == null) {
                Path file = output.resolve(packed);
                Files.createDirectories(file.getParent());
                try (var header = new DataOutputStream(Files.newOutputStream(file))) {
                    header.writeInt(raw.length);
                    try (var body = compress(header)) { body.write(raw); }
                }
            } else {
                var entry = archive.getEntry(packed);
                if (entry == null || archive.getEntry(logical) != null)
                    throw new IOException("Missing or duplicated rig: " + logical);
                try (var stream = archive.getInputStream(entry)) {
                    if (!Arrays.equals(raw, CompactStreams.readRig(stream)))
                        throw new IOException("Rig bytes differ: " + logical);
                }
                System.out.println("VERIFIED rig=" + rig + " raw=" + raw.length + " packed=" + entry.getCompressedSize());
            }
        }
    }
}
