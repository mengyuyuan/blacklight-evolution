package com.codex.blacklight.util;

import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.*;

/** Lossless JSON token transform. Restores the original UTF-8 bytes, not a reserialized JSON tree. */
public final class CompactJson {
    private static final int MAGIC=0x424a4332; // BJC2
    private static final int BJC3 = 0x424a4333;
    private static final double SCALE = 100_000_000.0;
    private CompactJson(){}

    // The profile is mostly 4x4 transforms. Predict the next component from previous
    // frames or from this frame's axes. Predictions need not hold for scaled or
    // non-rigid poses: only the cost changes, never a bit of the reconstructed value.
    private static final class Predictor {
        private final double[] last = new double[16], older = new double[16];
        private int cursor;

        private double estimate(int slot, int mode) {
            if (mode == 0) return last[slot];
            if (mode == 1) return 2 * last[slot] - older[slot];
            double a = last[0], b = last[1], c = last[2];
            double d = last[4], e = last[5], f = last[6];
            double sign = mode == 2 ? 1 : -1;
            return switch (slot) {
                case 2 -> sign * Math.sqrt(Math.max(0, 1 - a * a - b * b));
                case 5 -> {
                    double q = b * b + c * c;
                    yield q == 0 ? 0 : (sign * c * Math.sqrt(Math.max(0, q - d * d)) - a * b * d) / q;
                }
                case 6 -> sign * Math.sqrt(Math.max(0, 1 - d * d - e * e));
                case 8 -> b * f - c * e;
                case 9 -> c * d - a * f;
                case 10 -> a * e - b * d;
                default -> 0;
            };
        }

        private static long key(double value, boolean fixed) {
            return fixed ? Math.round(value * SCALE) : Double.doubleToLongBits(value);
        }

        private void remember(int slot, double value) {
            older[slot] = last[slot];
            last[slot] = value;
            cursor = (slot + 1) & 15;
        }

        int encode(double value, int style, boolean first, ByteArrayOutputStream bytes) {
            int slot = first ? 0 : cursor;
            boolean fixed = Math.abs(value) < 40_000_000
                    && Double.doubleToLongBits(Math.round(value * SCALE) / SCALE) == Double.doubleToLongBits(value);
            long target = key(value, fixed);
            int modes = switch (slot) {
                case 2, 5, 6 -> 4;
                case 8, 9, 10 -> 3;
                default -> 2;
            };
            long best = 0;
            int predictor = 0, bits = 65;
            for (int mode = 0; mode < modes && bits != 0; mode++) {
                long delta = target - key(estimate(slot, mode), fixed);
                long code = (delta << 1) ^ (delta >> 63);
                int cost = 64 - Long.numberOfLeadingZeros(code);
                if (mode != 0 && cost + 2 >= bits) continue;
                predictor = mode;
                best = code;
                bits = cost;
            }
            int width = (bits + 7) / 8;
            for (int j = 0; j < width; j++) {
                bytes.write((int) best);
                best >>>= 8;
            }
            remember(slot, value);
            return 1 + width + 9 * (predictor + 4 * (fixed ? style + 3 : style));
        }

        double decode(int tag, boolean first, InputStream bytes) throws IOException {
            int slot = first ? 0 : cursor;
            int width = (tag - 1) % 9, kind = (tag - 1) / 9;
            if (kind >= 24 || width > bytes.available()) throw new IOException("Invalid JSON residual");
            long code = 0;
            for (int i = 0; i < width; i++) code |= (long) bytes.read() << (8 * i);
            boolean fixed = kind >= 12;
            long actual = key(estimate(slot, kind & 3), fixed) + ((code >>> 1) ^ -(code & 1));
            double number = fixed ? actual / SCALE : Double.longBitsToDouble(actual);
            remember(slot, number);
            return number;
        }
    }

    public static byte[] encode(byte[] source)throws IOException{
        var skeleton=new ByteArrayOutputStream(source.length);
        var tags=new ByteArrayOutputStream();var words=new ByteArrayOutputStream();var raw=new ByteArrayOutputStream();
        var predictor = new Predictor();
        var literals = new DataOutputStream(raw);
        boolean quoted=false,escaped=false;
        for(int at=0;at<source.length;){
            int b=source[at]&255;
            if(b==0)throw new IOException("NUL is not valid raw JSON");
            if(quoted){
                skeleton.write(b);at++;
                if(escaped)escaped=false;else if(b=='\\')escaped=true;else if(b=='\"')quoted=false;
                continue;
            }
            if(b=='\"'){quoted=true;skeleton.write(b);at++;continue;}
            if(b=='-'||b>='0'&&b<='9'){
                int begin=at++;
                while(at<source.length&&numeric(source[at]&255))at++;
                String token=new String(source,begin,at-begin,StandardCharsets.US_ASCII);
                double value;
                try {
                    value = Double.parseDouble(token);
                } catch (NumberFormatException notNumeric) {
                    value = Double.NaN;
                }
                int style = -1;
                // Java 17 and 21 can choose different shortest spellings at binary
                // boundaries and for very large integral doubles. Keep these literal.
                double magnitude = Math.abs(value);
                boolean boundary = magnitude > 0 && magnitude < 0.001
                        && (magnitude < Double.MIN_NORMAL
                        || (Double.doubleToRawLongBits(value) & 0x000f_ffff_ffff_ffffL) == 0);
                if (magnitude < 1e15 && !boundary) {
                    for (int candidate = 0; candidate < 3; candidate++) {
                        if (token.equals(format(value, candidate))) {
                            style = candidate;
                            break;
                        }
                    }
                }
                boolean first = begin > 0 && source[begin - 1] == '[';
                if (style >= 0) {
                    tags.write(predictor.encode(value, style, first, words));
                } else {
                    // A literal still occupies its matrix slot. Keep both histories aligned.
                    predictor.remember(first ? 0 : predictor.cursor, 0);
                    tags.write(0);
                    literals.writeInt(at - begin);
                    literals.write(source, begin, at - begin);
                }
                skeleton.write(0);
            }else{skeleton.write(b);at++;}
        }
        if(quoted)throw new IOException("Unterminated JSON string");
        var result=new ByteArrayOutputStream();var out=new DataOutputStream(result);
        out.writeInt(BJC3);out.writeInt(source.length);out.writeInt(skeleton.size());out.writeInt(tags.size());out.writeInt(words.size());out.writeInt(raw.size());
        out.write(sha(source));skeleton.writeTo(out);tags.writeTo(out);
        words.writeTo(out);
        raw.writeTo(out);out.flush();
        return result.toByteArray();
    }
    private static boolean numeric(int b){return b>='0'&&b<='9'||b=='-'||b=='+'||b=='.'||b=='e'||b=='E';}
    private static String format(double value,int style){
        if(style==2)return value>=Long.MIN_VALUE&&value<Long.MAX_VALUE&&value==Math.rint(value)?Long.toString((long)value):"";
        String text=Double.toString(value);
        if(style==0)return text;
        int e=text.indexOf('E');if(e<0)return text;
        double absolute=Math.abs(value);
        if(absolute>=1e-4&&absolute<1e16){
            String plain=BigDecimal.valueOf(value).toPlainString();return plain.indexOf('.')<0?plain+".0":plain;
        }
        String mantissa=text.substring(0,e);if(mantissa.endsWith(".0"))mantissa=mantissa.substring(0,mantissa.length()-2);
        int exponent=Integer.parseInt(text.substring(e+1)),size=Math.abs(exponent);
        return mantissa+"e"+(exponent<0?"-":"+")+(size<10?"0":"")+size;
    }
    public static byte[] decode(byte[] packed,int maximumBytes)throws IOException{
        if(maximumBytes<0)throw new IOException("Invalid JSON size limit");
        try(var in=new DataInputStream(new ByteArrayInputStream(packed))){
            int version = in.readInt();
            boolean modern = version == BJC3;
            if (!modern && version != MAGIC) throw new IOException("Unsupported compact JSON");
            int length = in.readInt(), skeletonLength = in.readInt(), tagCount = in.readInt();
            int valueCount = in.readInt(), rawLength = in.readInt();
            long wordBytes = modern ? valueCount : 8L * valueCount;
            if (length < 0 || length > maximumBytes || skeletonLength < 0 || skeletonLength > length
                    || tagCount < 0 || tagCount > skeletonLength || valueCount < 0 || wordBytes > 8L * tagCount
                    || rawLength < 0 || 56L + skeletonLength + tagCount + wordBytes + rawLength != packed.length)
                throw new IOException("Invalid compact JSON bounds");
            byte[] expected = in.readNBytes(32), skeleton = in.readNBytes(skeletonLength), tags = in.readNBytes(tagCount);
            int plane = 56 + skeletonLength + tagCount, rawOffset = plane + (int) wordBytes, tagAt = 0, valueAt = 0;
            var residuals = new ByteArrayInputStream(packed, plane, (int) wordBytes);
            var predictor = new Predictor();
            var literal=new DataInputStream(new ByteArrayInputStream(packed,rawOffset,rawLength));long[] history=new long[16];
            // The exact size is authenticated below. Decode directly into the final buffer
            // and avoid one stream call per punctuation byte and one array per literal.
            byte[] result = new byte[length];
            int at = 0;
            for (int i = 0; i < skeleton.length; i++) {
                byte next = skeleton[i];
                if (next != 0) {
                    if (at == length) throw new IOException("Compact JSON overflow");
                    result[at++] = next;
                    continue;
                }
                if (tagAt == tags.length) throw new IOException("Missing compact JSON tag");
                int tag = tags[tagAt++] & 255;
                boolean first = i > 0 && skeleton[i - 1] == '[';
                if (tag == 0) {
                    int size = literal.readInt();
                    if (size < 1 || size > length - at || size > literal.available()) throw new IOException("Invalid raw JSON number");
                    literal.readFully(result, at, size);
                    at += size;
                    if (modern) predictor.remember(first ? 0 : predictor.cursor, 0);
                    continue;
                }
                double number;
                int style;
                if (modern) {
                    number = predictor.decode(tag, first, residuals);
                    style = ((tag - 1) / 36) % 3;
                } else {
                    if (tag > 3 || valueAt == valueCount) throw new IOException("Invalid compact JSON number tag");
                    long delta = 0;
                    for (int lane = 0; lane < 8; lane++) delta = (delta << 8) | (packed[plane + lane * valueCount + valueAt] & 255L);
                    int old = valueAt++ & 15;
                    long bits = delta ^ history[old];
                    history[old] = bits;
                    number = Double.longBitsToDouble(bits);
                    style = tag - 1;
                }
                if (!Double.isFinite(number)) throw new IOException("Non-finite compact JSON number");
                // Matrices are dominated by exact zeros and unit axes. Preserve the sign
                // of floating zero and the original integer vs floating spelling.
                String value;
                if (number == 0) value = style == 2 ? "0" : Double.doubleToRawLongBits(number) < 0 ? "-0.0" : "0.0";
                else if (number == 1) value = style == 2 ? "1" : "1.0";
                else if (number == -1) value = style == 2 ? "-1" : "-1.0";
                else value = format(number, style);
                if (value.length() > length - at) throw new IOException("Compact JSON overflow");
                for (int j = 0; j < value.length(); j++) result[at++] = (byte) value.charAt(j);
            }
            if (tagAt != tagCount || (modern ? residuals.available() != 0 : valueAt != valueCount)
                    || literal.available() != 0 || at != length) throw new IOException("Truncated compact JSON");
            if (!MessageDigest.isEqual(expected, sha(result))) throw new IOException("Compact JSON identity mismatch");
            return result;
        }
    }
    private static byte[] sha(byte[] input){try{return MessageDigest.getInstance("SHA-256").digest(input);}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}}
}
