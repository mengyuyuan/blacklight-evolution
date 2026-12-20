import com.codex.blacklight.util.TutorialFrames;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;

/** Checks every composited pixel and delay against the original in-game capture. */
final class CompactTutorialPacker {
    private static final String ROOT = "assets/blacklight/tutorials/";

    static void run(Path source, Path destination, ZipFile archive) throws IOException {
        List<Path> files;
        try (var paths = Files.list(source.resolve(ROOT))) {
            files = paths.filter(p -> p.toString().endsWith(".gif")).sorted().toList();
        }
        if (files.isEmpty()) throw new IOException("Missing tutorial clips");
        long original = 0, selected = 0, frames = 0, pixels = 0, decodeNanos = 0;
        int clips = 0;
        for (Path file : files) {
            byte[] gif = Files.readAllBytes(file);
            var reference = TutorialFrames.gif(gif, () -> false);
            String physical = ROOT + file.getFileName().toString().replace(".gif", ".blt");
            byte[] encoded;
            if (archive == null) {
                encoded = reference.pack();
                Path output = destination.resolve(physical);
                Files.createDirectories(output.getParent());
                Files.write(output, encoded);
            } else {
                var entry = archive.getEntry(physical);
                if (entry == null || archive.getEntry(ROOT + file.getFileName()) != null)
                    throw new IOException("Missing or duplicate tutorial: " + physical);
                try (var in = archive.getInputStream(entry)) {
                    encoded = in.readNBytes(TutorialFrames.MAX_BYTES + 1);
                }
            }
            long start = System.nanoTime();
            var restored = TutorialFrames.unpack(encoded, () -> false);
            decodeNanos += System.nanoTime() - start;
            if (reference.height() != restored.height() || reference.width() != restored.width()
                    || !Arrays.equals(reference.ends(), restored.ends()) || reference.duration() != restored.duration())
                throw new IOException("Tutorial timing or size changed: " + physical);
            for (int i = 0; i < reference.pixels().size(); i++) {
                if (!Arrays.equals(reference.pixels().get(i), restored.pixels().get(i)))
                    throw new IOException("Changed pixels in " + physical + " at frame " + i);
                frames++;
                pixels += (long) restored.width() * restored.height();
            }
            original += gif.length;
            selected += encoded.length;
            clips++;
        }
        System.out.println("VERIFIED tutorials=" + clips + " frames=" + frames + " pixels=" + pixels
                + " original=" + original + " packed=" + selected + " decodeMs=" + decodeNanos / 1_000_000L);
    }
}
