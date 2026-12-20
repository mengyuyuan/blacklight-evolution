package com.codex.blacklight.util;

import java.io.*;
import java.nio.ByteBuffer;
import java.util.zip.GZIPInputStream;

/** Reads ordinary gzip exports as well as the lossless byte-plane layout used in distribution jars. */
public final class PackedGeometry {
    public static final int MAGIC = 0x42475031; // BGP1
    public static final int MAX_BYTES = 32 * 1024 * 1024;
    public static final int DELTA = 1, SECOND = 2, SHORT_SECOND = 3, WING = 4;
    public static final int REFERENCE = 0x7fc00000; // impossible for a finite position
    private PackedGeometry() {}

    public record Run(int start, int rows, int columns, int mode) {
        public int width() { return mode == SHORT_SECOND ? 2 : 4; }
        public int stride() { return columns * width(); }
        public int end() { return start + stride() * rows; }
        public void validate(int previousEnd, int length) throws IOException {
            if (start < previousEnd || start > length || columns < 1 || columns > 8192
                    || rows < 1 || rows > (length - start) / stride()
                    || mode < DELTA || mode > WING || (mode == WING && columns != 10))
                throw new IOException("Invalid geometry range");
        }
    }

    public static byte[] read(InputStream source) throws IOException {
        if (source == null) throw new FileNotFoundException("Missing geometry");
        try (source; var input = new DataInputStream(new BufferedInputStream(
                new GZIPInputStream(source, 65536), 65536))) {
            input.mark(4);
            if (input.readInt() != MAGIC) {
                input.reset();
                var raw = input.readNBytes(MAX_BYTES + 1);
                if (raw.length > MAX_BYTES) throw new IOException("Geometry exceeds output budget");
                return raw;
            }
            int length = input.readInt(), count = input.readInt();
            if (length < 16 || length > MAX_BYTES || count < 1 || count > 4096)
                throw new IOException("Invalid geometry dimensions");
            Run[] runs = new Run[count];
            int at = 0;
            for (int i = 0; i < count; i++) {
                var run = new Run(input.readInt(), input.readInt(), input.readInt(), input.readInt());
                run.validate(at, length);
                at = run.end();
                runs[i] = run;
            }
            byte[] raw = new byte[length];
            at = 0;
            for (var run : runs) {
                input.readFully(raw, at, run.start() - at);
                at = run.end();
            }
            input.readFully(raw, at, length - at);
            var scratch = new byte[8192];
            var view = ByteBuffer.wrap(raw);
            for (var run : runs) {
                int stride = run.stride();
                for (int lane = 0; lane < run.width(); lane++) {
                    for (int c = lane; c < stride; c += run.width()) {
                        int pos = run.start() + c;
                        for (int remaining = run.rows(); remaining > 0;) {
                            int n = Math.min(remaining, scratch.length);
                            input.readFully(scratch, 0, n);
                            for (int i = 0; i < n; i++, pos += stride) raw[pos] = scratch[i];
                            remaining -= n;
                        }
                    }
                }
                if (run.mode() == WING) {
                    for (int p = run.start(); p < run.end(); p += stride) {
                        if (view.getInt(p) != REFERENCE) continue;
                        int from = view.getInt(p + 4);
                        if (from < 0 || from > p - 24) throw new IOException("Invalid shared vertex");
                        System.arraycopy(raw, from, raw, p, 24);
                    }
                } else {
                    restoreDeltas(view, run);
                }
            }
            if (input.read() != -1) throw new IOException("Trailing geometry data");
            return raw;
        }
    }

    private static void restoreDeltas(ByteBuffer raw, Run run) {
        boolean small = run.width() == 2;
        int stride = run.stride();
        int end = run.end();
        for (int p = run.start(); p < end; p += run.width()) {
            int bits = small ? Short.toUnsignedInt(raw.getShort(p)) : raw.getInt(p);
            int value = (bits >>> 1) ^ -(bits & 1);
            if (p >= run.start() + stride) {
                int previous = small ? raw.getShort(p - stride) : raw.getInt(p - stride);
                value += previous;
                if (run.mode() != DELTA && p >= run.start() + 2 * stride)
                    value += previous - (small ? raw.getShort(p - 2 * stride) : raw.getInt(p - 2 * stride));
            }
            if (small) raw.putShort(p, (short) value);
            else raw.putInt(p, value);
        }
    }
}
