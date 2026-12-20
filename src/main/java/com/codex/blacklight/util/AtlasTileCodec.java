package com.codex.blacklight.util;

import java.io.IOException;
import java.nio.ByteBuffer;

/** Reinstates the original numeric spelling and punctuation of a filtered geographic tile. */
public final class AtlasTileCodec {
    public static final int MAGIC = 0x41544631; // ATF1 inside the existing XZ container
    public static final int GRID = 33;
    public static final byte HEIGHTS = 0, COORDINATES = 1;
    public static final int MAGIC2 = 0x41544632;
    public static final byte FIELD_ID = 2, FIELD_Y = 3, FIELD_H = 4;
    // Lanes 0..2 are feature ID, altitude and height. Keep like residuals together for XZ.
    public static final int ELEVATION = 3, LENGTHS = 4, ORIGINS = 5, EDGES = 6, ERRORS = 7, LANES = 8;
    private static final int HEADER = 12;

    /** Predict a right-angle turn using the previously decoded edge. All errors are stored. */
    public static int turn(boolean vertical, int dx, int dz, int major) {
        int divisor = vertical ? dx : dz;
        return divisor == 0 ? 0 : (int) Math.round(-(double) major * (vertical ? dz : dx) / divisor);
    }

    /** Project the remaining displacement onto the first edge, to estimate the closing corner. */
    public static int closing(boolean vertical, int x, int z, int rx, int rz) {
        double norm = (double) x * x + (double) z * z;
        if (norm == 0) return 0;
        return (int) Math.round(((double) x * rx + (double) z * rz) * (vertical ? z : x) / norm);
    }

    private AtlasTileCodec() {}

    public static int predict(int[] heights, int at) {
        if (at < GRID) return at == 0 ? 0 : heights[at - 1];
        if (at % GRID == 0) return heights[at - GRID];
        return heights[at - 1] + heights[at - GRID] - heights[at - GRID - 1];
    }

    public static byte[] restore(byte[] tile, int limit) throws IOException {
        ByteBuffer input = ByteBuffer.wrap(tile);
        if (input.remaining() < 4) return tile;
        int magic = input.getInt();
        if (magic != MAGIC && magic != MAGIC2) return tile; // plain JSON in older XZ files
        if (tile.length < HEADER) throw new IOException("Truncated geographic tile header");
        int length = input.getInt();
        int skeleton = input.getInt();
        if (length < 1 || length > limit || skeleton < 1 || skeleton > length || skeleton > input.remaining())
            throw new IOException("Invalid geographic tile size");
        input.position(HEADER + skeleton);
        var lanes = new ByteBuffer[LANES];
        boolean modern = magic == MAGIC2;
        if (modern) {
            for (int j = 0; j < LANES; j++) {
                if (input.remaining() < 4) throw new IOException("Missing geographic lane");
                int size = input.getInt();
                if (size < 0 || size > input.remaining()) throw new IOException("Invalid geographic lane");
                lanes[j] = input.slice().limit(size);
                input.position(input.position() + size);
            }
        }
        Output out = new Output(length);
        int[] fields = new int[3];
        int startX = 0, startZ = 0;
        int[] heights = new int[GRID * GRID];
        int from = HEADER;
        for (int i = HEADER; i < HEADER + skeleton; i++) {
            byte token = tile[i];
            if (token < 0 || token > (modern ? FIELD_H : COORDINATES)) continue;
            out.copy(tile, from, i - from);
            from = i + 1;
            if (token >= FIELD_ID) {
                int key = token - FIELD_ID;
                fields[key] += signed(lanes[key]);
                if (fields[key] < 0) throw new IOException("Invalid geographic field");
                out.number(fields[key], false);
                continue;
            }
            out.write('[');
            if (token == HEIGHTS) {
                for (int j = 0; j < heights.length; j++) {
                    long value = predict(heights, j) + (long) signed(modern ? lanes[ELEVATION] : input);
                    if (value < Short.MIN_VALUE || value > Short.MAX_VALUE) throw new IOException("Invalid elevation");
                    heights[j] = (int) value;
                    if (j != 0) out.write(',');
                    out.number((int) value, false);
                }
            } else if (modern) {
                int code = varInt(lanes[LENGTHS]), n = code & ~1;
                boolean closed = (code & 1) != 0;
                if (n < (closed ? 6 : 2) || n > length / 3) throw new IOException("Invalid polygon length");
                startX = checked(startX, signed(lanes[ORIGINS]));
                startZ = checked(startZ, signed(lanes[ORIGINS]));
                int x = startX, z = startZ, firstX = 0, firstZ = 0, dx = 0, dz = 0;
                out.pair(x, z);
                for (int j = 2; j < n; j += 2) {
                    if (!closed || j == 2) {
                        dx = firstX = signed(lanes[EDGES]);
                        dz = firstZ = signed(lanes[EDGES]);
                    } else if (n == 8 && j == 6) {
                        dx = signed(lanes[ERRORS]) - firstX;
                        dz = signed(lanes[ERRORS]) - firstZ;
                    } else {
                        boolean vertical = Math.abs(dx) >= Math.abs(dz);
                        boolean last = (n & 3) == 0 && j == n - 2;
                        int base = last ? closing(vertical, firstX, firstZ, startX - x, startZ - z) : 0;
                        int major = base + signed(lanes[last ? ERRORS : EDGES]);
                        int minor = turn(vertical, dx, dz, major) + signed(lanes[ERRORS]);
                        dx = vertical ? minor : major;
                        dz = vertical ? major : minor;
                    }
                    x = checked(x, dx);
                    z = checked(z, dz);
                    out.write(',');
                    out.pair(x, z);
                }
                if (closed) {
                    out.write(',');
                    out.pair(startX, startZ);
                }
            } else {
                int count = varInt(input);
                if (count < 2 || (count & 1) != 0 || count > input.remaining()) throw new IOException("Invalid coordinate count");
                int[] previous = {0, 0};
                for (int j = 0; j < count; j++) {
                    long value = previous[j & 1] + (long) signed(input);
                    if (Math.abs(value) > Integer.MAX_VALUE) throw new IOException("Coordinate overflow");
                    previous[j & 1] = (int) value;
                    if (j != 0) out.write(',');
                    out.number((int) value, true);
                }
            }
            out.write(']');
        }
        out.copy(tile, from, HEADER + skeleton - from);
        if (input.hasRemaining() || out.at != length) throw new IOException("Geographic tile length mismatch");
        if (modern) for (var lane : lanes)
            if (lane.hasRemaining()) throw new IOException("Trailing geographic data");
        return out.data;
    }

    private static int checked(int base, int delta) throws IOException {
        long result = (long) base + delta;
        if (Math.abs(result) > Integer.MAX_VALUE / 2) throw new IOException("Coordinate outside the tile codec range");
        return (int) result;
    }

    private static int signed(ByteBuffer input) throws IOException {
        int bits = varInt(input);
        return (bits >>> 1) ^ -(bits & 1);
    }

    private static int varInt(ByteBuffer input) throws IOException {
        int value = 0;
        for (int shift = 0; shift <= 28 && input.hasRemaining(); shift += 7) {
            int next = input.get() & 255;
            if (shift == 28 && next > 15) break;
            value |= (next & 127) << shift;
            if (next < 128) return value;
        }
        throw new IOException("Invalid geographic tile integer");
    }

    private static final class Output {
        final byte[] data;
        int at;
        Output(int size) { data = new byte[size]; }
        void copy(byte[] source, int offset, int length) throws IOException {
            if (length > data.length - at) throw new IOException("Geographic tile overflow");
            System.arraycopy(source, offset, data, at, length);
            at += length;
        }
        void write(int value) throws IOException {
            if (at == data.length) throw new IOException("Geographic tile overflow");
            data[at++] = (byte) value;
        }
        void pair(int x, int z) throws IOException {
            number(x, true);
            write(',');
            number(z, true);
        }
        void number(int value, boolean tenths) throws IOException {
            if (value < 0) { write('-'); value = -value; }
            int number = tenths ? value / 10 : value;
            int start = at;
            do {
                write('0' + number % 10);
                number /= 10;
            } while (number != 0);
            for (int left = start, right = at - 1; left < right; left++, right--) {
                byte digit = data[left]; data[left] = data[right]; data[right] = digit;
            }
            if (tenths) { write('.'); write('0' + value % 10); }
        }
    }
}
