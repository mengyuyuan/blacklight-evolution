import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;

/** Generates only build outputs. Verification reopens the final loader-specific archive. */
public final class CompactAssetPacker {
    public static void main(String[] args) throws Exception {
        if (args.length == 3 && "--verify".equals(args[0])) {
            try (var archive = new ZipFile(args[1])) {
                run(Path.of(args[2]).toRealPath(), null, archive);
            }
            return;
        }
        if (args.length != 2) throw new IllegalArgumentException("resources outputDirectory");
        Path source = Path.of(args[0]).toRealPath();
        Path output = Path.of(args[1]).toAbsolutePath().normalize();
        if (source.startsWith(output) || output.startsWith(source)) throw new IOException("Separate generated resources required");
        Files.createDirectories(output);
        run(source, output, null);
        // A recording removed from the source profile must disappear from incremental builds too.
        Path tutorials = output.resolve("assets/blacklight/tutorials");
        try (var paths = Files.list(tutorials)) {
            for (Path p : paths.filter(Files::isRegularFile).toList()) {
                String name = p.getFileName().toString();
                if (name.endsWith(".blt") && !Files.isRegularFile(source.resolve("assets/blacklight/tutorials/")
                        .resolve(name.substring(0, name.length() - 4) + ".gif"))) Files.delete(p);
            }
        }
    }

    private static void run(Path source, Path output, ZipFile archive) throws IOException {
        CompactTutorialPacker.run(source, output, archive);
        CompactGeometryPacker.run(source, output, archive);
        CompactRigPacker.run(source, output, archive);
    }
}
