import com.codex.blacklight.util.AtlasTileCodec;
import static com.codex.blacklight.util.AtlasTileCodec.*;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;

/** Build-only reversible prefilter. Unrecognized arrays and optional fields retain their exact UTF-8 bytes. */
final class AtlasTileFilter {
    private final byte[] source;
    private int[] values = new int[AtlasTileCodec.GRID * AtlasTileCodec.GRID];
    private int count;

    private AtlasTileFilter(byte[] source) { this.source = source; }

    static byte[] encode(byte[] source) throws IOException {
        return new AtlasTileFilter(source).filter();
    }

    private byte[] filter() throws IOException {
        var skeleton = new ByteArrayOutputStream();
        var lanes = new ByteArrayOutputStream[LANES];
        for (int n = 0; n < LANES; n++) lanes[n] = new ByteArrayOutputStream();
        var fields = new int[3];
        int startX = 0, startZ = 0;
        int from = 0;
        boolean quoted = false, escaped = false;
        for (int i = 0; i < source.length; i++) {
            int ch = source[i];
            if (ch >= 0 && ch <= FIELD_H) return source;
            if (quoted) {
                if (escaped) escaped = false;
                else if (ch == '\\') escaped = true;
                else if (ch == '"') quoted = false;
                continue;
            }
            if (ch == '"') { quoted = true; continue; }
            if (ch == ':' && i >= 4 && source[i - 1] == '"') {
                int marker = source[i - 3] == '"' ? switch (source[i - 2]) {
                    case 'y' -> FIELD_Y;
                    case 'h' -> FIELD_H;
                    default -> -1;
                } : source[i - 4] == '"' && source[i - 3] == 'i' && source[i - 2] == 'd' ? FIELD_ID : -1;
                if (marker >= 0 && i + 1 < source.length && digit(source[i + 1])) {
                    int p = i + 1;
                    long v = 0;
                    while (p < source.length && digit(source[p]) && v <= Integer.MAX_VALUE)
                        v = v * 10 + source[p++] - '0';
                    if (v <= Integer.MAX_VALUE && (source[i + 1] != '0' || p == i + 2)
                            && p < source.length && (source[p] == ',' || source[p] == '}')) {
                        skeleton.write(source, from, i + 1 - from);
                        skeleton.write(marker);
                        int key = marker - FIELD_ID;
                        delta(lanes[key], (int) v - fields[key]);
                        fields[key] = (int) v;
                        i = p - 1;
                        from = p;
                    }
                }
                continue;
            }
            if (ch != '[') continue;
            boolean heights = i >= 4 && source[i - 4] == '"' && source[i - 3] == 'e'
                    && source[i - 2] == '"' && source[i - 1] == ':';
            int end = array(i + 1, heights);
            if (end < 0) continue;
            skeleton.write(source, from, i - from);
            skeleton.write(heights ? AtlasTileCodec.HEIGHTS : AtlasTileCodec.COORDINATES);
            if (heights) {
                for (int j = 0; j < count; j++)
                    delta(lanes[ELEVATION], values[j] - predict(values, j));
            } else {
                boolean closed = count >= 8 && values[0] == values[count-2] && values[1] == values[count-1];
                int n = closed ? count - 2 : count;
                varInt(lanes[LENGTHS], closed ? n + 1 : n);
                delta(lanes[ORIGINS], values[0] - startX);
                delta(lanes[ORIGINS], values[1] - startZ);
                startX = values[0];
                startZ = values[1];
                int firstX = 0, firstZ = 0, dx = 0, dz = 0;
                for (int j = 2; j < n; j += 2) {
                    int vx = values[j] - values[j-2], vz = values[j+1] - values[j-1];
                    if (!closed || j == 2) {
                        delta(lanes[EDGES], vx);
                        delta(lanes[EDGES], vz);
                        firstX = vx;
                        firstZ = vz;
                    } else if (n == 8 && j == 6) {
                        // The fourth corner of a quadrilateral often completes a parallelogram.
                        delta(lanes[ERRORS], vx + firstX);
                        delta(lanes[ERRORS], vz + firstZ);
                    } else {
                        boolean vertical = Math.abs(dx) >= Math.abs(dz);
                        int major = vertical ? vz : vx, minor = vertical ? vx : vz;
                        boolean last = (n & 3) == 0 && j == n - 2;
                        int base = last ? closing(vertical, firstX, firstZ,
                                startX - values[j-2], startZ - values[j-1]) : 0;
                        delta(lanes[last ? ERRORS : EDGES], major - base);
                        delta(lanes[ERRORS], minor - turn(vertical, dx, dz, major));
                    }
                    dx = vx;
                    dz = vz;
                }
            }
            i = end;
            from = i + 1;
        }
        if (from == 0) return source;
        skeleton.write(source, from, source.length - from);
        int size = 12 + skeleton.size() + 4 * LANES;
        for (var lane : lanes) size += lane.size();
        if (size >= source.length) return source;
        var packed = new ByteArrayOutputStream(size);
        var header = new DataOutputStream(packed);
        header.writeInt(MAGIC2);
        header.writeInt(source.length);
        header.writeInt(skeleton.size());
        skeleton.writeTo(packed);
        for (var lane : lanes) {
            header.writeInt(lane.size());
            lane.writeTo(packed);
        }
        return packed.toByteArray();
    }

    private static void delta(ByteArrayOutputStream out, int difference) {
        varInt(out, (difference << 1) ^ (difference >> 31));
    }

    // Accept only decimal spellings which our decoder will reproduce byte for byte.
    private int array(int at, boolean heights) {
        count = 0;
        while (at < source.length) {
            boolean negative = source[at] == '-';
            if (negative) at++;
            int begin = at;
            long value = 0;
            while (at < source.length && digit(source[at])) {
                value = value * 10 + source[at++] - '0';
                if (value > Integer.MAX_VALUE) return -1;
            }
            if (at == begin || (at > begin + 1 && source[begin] == '0')) return -1;
            if (!heights) {
                if (at + 1 >= source.length || source[at] != '.' || !digit(source[at + 1])) return -1;
                value = 10 * value + source[at + 1] - '0';
                at += 2;
                // With this bound the difference between two signed coordinates fits an int.
                if (value > Integer.MAX_VALUE / 2) return -1;
            }
            if (negative && value == 0) return -1; // preserve -0 and -0.0 through the literal path
            if (negative) value = -value;
            if (heights && (value < Short.MIN_VALUE || value > Short.MAX_VALUE)) return -1;
            if (count == values.length) values = Arrays.copyOf(values, count * 2);
            values[count++] = (int) value;
            if (at == source.length) return -1;
            if (source[at] == ']') {
                if (heights ? count != AtlasTileCodec.GRID * AtlasTileCodec.GRID : (count & 1) != 0) return -1;
                return at;
            }
            if (source[at++] != ',') return -1;
        }
        return -1;
    }

    private static boolean digit(byte b) { return b >= '0' && b <= '9'; }

    private static void varInt(ByteArrayOutputStream out, int bits) {
        while ((bits & ~127) != 0) {
            out.write((bits & 127) | 128);
            bits >>>= 7;
        }
        out.write(bits);
    }
}
