import com.codex.blacklight.util.PackedGeometry;
import static com.codex.blacklight.util.PackedGeometry.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Transpose repeated channels before DEFLATE. The four original binary formats stay unchanged on disk. */
final class CompactGeometryPacker {
    private static final List<String> PATHS = List.of("models/greene_fullbody.mesh.gz",
            "models/greene_outbreak_fullbody.mesh.gz", "models/greene_execution_strands.bin.gz",
            "wing_models/precision_rigid.bin.gz");

    private static final class Compressed extends GZIPOutputStream {
        Compressed(OutputStream out) throws IOException {
            super(out, 65536);
            def.setLevel(Deflater.BEST_COMPRESSION);
        }
    }

    private record Vertex(long positionXY, long positionZNormalX, long normalYZ) {}
    private static List<Run> layout(byte[] raw) throws IOException {
        ByteBuffer in = ByteBuffer.wrap(raw);
        var runs = new ArrayList<Run>();
        switch (in.getInt()) {
            case 0x47464d31 -> { // GFM1: rigid groups, seven transform channels
                int groups = in.getInt(), frames = in.getInt();
                in.getInt();
                for (int i = 0; i < groups; i++) {
                    int vertices = in.getInt();
                    var run = new Run(in.position(), frames, 7, SECOND);
                    run.validate(in.position(), raw.length);
                    runs.add(run);
                    in.position(Math.addExact(run.end(), Math.multiplyExact(vertices, 36)));
                }
            }
            case 0x47584632 -> { // GXF2: three sequences of signed short coordinates
                int frames = in.getInt(), strands = in.getInt(), stages = in.getInt();
                int rows = Math.multiplyExact(frames, stages);
                in.position(16 + 6 * strands);
                var run = new Run(in.position(), rows, in.remaining() / (2 * rows), SHORT_SECOND);
                run.validate(in.position(), raw.length);
                runs.add(run);
                in.position(run.end());
            }
            case 0x50574731 -> { // PWG1: finite positions and normals repeated across UV seams
                int groups = in.getInt();
                for (int i = 0; i < groups; i++) {
                    in.getInt();
                    for (int n = 0; n < 2; n++) {
                        int bytes = Short.toUnsignedInt(in.getShort());
                        in.position(in.position() + bytes);
                    }
                    int vertices = in.getInt(), indices = Math.addExact(in.getInt(), in.getInt());
                    var points = new Run(in.position(), vertices, 10, WING);
                    points.validate(in.position(), raw.length);
                    var faces = new Run(points.end(), indices, 1, DELTA);
                    faces.validate(points.end(), raw.length);
                    runs.add(points);
                    runs.add(faces);
                    in.position(faces.end());
                }
            }
            default -> throw new IOException("Unknown geometry format");
        }
        if (in.hasRemaining() || runs.isEmpty()) throw new IOException("Unexpected geometry extent");
        return runs;
    }

    private static void predict(ByteBuffer buffer, Run run, Map<Vertex, Integer> seen) throws IOException {
        int stride = run.stride();
        if (run.mode() == WING) {
            for (int p = run.start(); p < run.end(); p += stride) {
                if (!Float.isFinite(buffer.getFloat(p))) throw new IOException("Non-finite wing vertex");
                var vertex = new Vertex(buffer.getLong(p), buffer.getLong(p + 8), buffer.getLong(p + 16));
                Integer first = seen.putIfAbsent(vertex, p);
                if (first != null) {
                    buffer.putInt(p, REFERENCE);
                    buffer.putInt(p + 4, first);
                    buffer.putLong(p + 8, 0);
                    buffer.putLong(p + 16, 0);
                }
            }
            return;
        }
        boolean small = run.width() == 2;
        for (int p = run.end() - run.width(); p >= run.start(); p -= run.width()) {
            int value = small ? buffer.getShort(p) : buffer.getInt(p);
            if (p >= run.start() + stride) {
                int prev = small ? buffer.getShort(p - stride) : buffer.getInt(p - stride);
                value -= prev;
                if (run.mode() != DELTA && p >= run.start() + 2 * stride)
                    value -= prev - (small ? buffer.getShort(p - 2 * stride) : buffer.getInt(p - 2 * stride));
            }
            if (small) value = (short) value;
            int bits = (value << 1) ^ (value >> 31);
            if (small) buffer.putShort(p, (short) bits);
            else buffer.putInt(p, bits);
        }
    }

    private static byte[] encode(byte[] raw) throws IOException {
        var runs = layout(raw);
        var view = ByteBuffer.wrap(raw.clone());
        var dictionary = new HashMap<Vertex, Integer>();
        var output = new ByteArrayOutputStream();
        try (var gzip = new Compressed(output);
             var out = new DataOutputStream(new BufferedOutputStream(gzip, 65536))) {
            out.writeInt(MAGIC);
            out.writeInt(raw.length);
            out.writeInt(runs.size());
            for (var run : runs) {
                out.writeInt(run.start());
                out.writeInt(run.rows());
                out.writeInt(run.columns());
                out.writeInt(run.mode());
            }
            int at = 0;
            for (var run : runs) {
                out.write(raw, at, run.start() - at);
                at = run.end();
            }
            out.write(raw, at, raw.length - at);
            byte[] scratch = new byte[8192];
            for (var run : runs) {
                predict(view, run, dictionary);
                int stride = run.stride(), size = 0;
                for (int lane = 0; lane < run.width(); lane++) {
                    for (int c = lane; c < stride; c += run.width()) {
                        for (int pos = run.start() + c; pos < run.end(); pos += stride) {
                            scratch[size++] = view.get(pos);
                            if (size == scratch.length) {
                                out.write(scratch);
                                size = 0;
                            }
                        }
                    }
                }
                out.write(scratch, 0, size);
            }
        }
        return output.toByteArray();
    }

    static void run(Path source, Path destination, ZipFile archive) throws IOException {
        for (String name : PATHS) {
            String physical = "assets/blacklight/" + name;
            byte[] original = Files.readAllBytes(source.resolve(physical));
            byte[] raw = PackedGeometry.read(new ByteArrayInputStream(original));
            byte[] encoded;
            if (archive == null) {
                encoded = encode(raw);
                if (encoded.length >= original.length) encoded = original;
                Path output = destination.resolve(physical);
                Files.createDirectories(output.getParent());
                Files.write(output, encoded);
            } else {
                var member = archive.getEntry(physical);
                if (member == null) throw new IOException("Missing geometry: " + physical);
                try (var in = archive.getInputStream(member)) { encoded = in.readAllBytes(); }
            }
            if (!Arrays.equals(raw, PackedGeometry.read(new ByteArrayInputStream(encoded))))
                throw new IOException("Geometry changed: " + name);
            System.out.println("VERIFIED model=" + name + " raw=" + raw.length + " gzip=" + original.length + " packed=" + encoded.length);
        }
    }
}
