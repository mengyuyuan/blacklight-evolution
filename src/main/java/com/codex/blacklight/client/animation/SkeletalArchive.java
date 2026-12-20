package com.codex.blacklight.client.animation;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Read selected skeletal tracks from the player's own expanded archives.
 * Runs once on a client worker. No file is written, and no world or network
 * data participates in choosing the input files.
 */
final class SkeletalArchive {
    private static final int LIMIT = 16 * 1024 * 1024;
    private static final int SKELETON = 0x23000, JOINT = 0x23001;
    private static final int CLIP = 0x121000, GROUP = 0x121001, BLOB = 0x2f00000;
    private static final int ROT16 = 0x121112, ROT8 = 0x121114;
    private static final int HALF3 = 0x121119, HALF2 = 0x121118, FLOAT1 = 0x121102;
    private final Map<String, Chunk> clips = new HashMap<>();
    private final Map<String, Chunk> rigs = new HashMap<>();
    private final ByteBuffer file;

    private static void require(boolean ok) {
        if (!ok) throw new IllegalArgumentException("Invalid skeletal track");
    }

    static SkeletalArchive open(Path path) throws IOException {
        long length = Files.size(path);
        require(length > 16 && length <= LIMIT);
        try (InputStream stream = Files.newInputStream(path)) {
            byte[] bytes = stream.readNBytes((int)length);
            require(bytes.length == length);
            return new SkeletalArchive(bytes);
        }
    }

    SkeletalArchive(byte[] bytes) {
        require(bytes.length >= 16 && bytes.length <= LIMIT);
        var raw = wrap(bytes);
        if (raw.getShort(0) == 0x5A52) raw = inflate(raw.position(16), raw.getInt(8));
        require(raw.getInt(0) == 0xff443350 && raw.getInt(4) == 12);
        file = raw;
        visit(12, file.getInt(8), 0, chunk -> {
            if (chunk.kind == SKELETON) rigs.putIfAbsent(text(chunk.data()), chunk);
            if (chunk.kind == CLIP) clips.putIfAbsent(text(chunk.data().position(4)), chunk);
            // No mesh, texture or effect payload is needed.
            return chunk.kind != SKELETON && chunk.kind != CLIP;
        });
    }

    private static ByteBuffer wrap(byte[] bytes) {
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static ByteBuffer inflate(ByteBuffer input, int size) {
        require(size > 0 && size <= LIMIT);
        var inflater = new Inflater();
        try {
            inflater.setInput(input);
            byte[] out = new byte[size];
            require(inflater.inflate(out) == size && inflater.finished());
            return wrap(out);
        } catch (DataFormatException e) {
            throw new IllegalArgumentException("Compressed motion stream", e);
        } finally {
            inflater.end();
        }
    }

    private static String text(ByteBuffer input) {
        int length = Byte.toUnsignedInt(input.get());
        int start = input.position();
        input.position(start + length);
        int len = 0;
        while (len < length && input.get(start + len) != 0) len++;
        return new String(input.array(), input.arrayOffset() + start, len, StandardCharsets.US_ASCII);
    }

    private interface Visitor { boolean test(Chunk chunk); }

    private final class Chunk {
        final int kind, start, children, end;
        Chunk(int start, int limit) {
            require(start >= 0 && limit - start >= 12);
            this.start = start;
            kind = file.getInt(start);
            int head = file.getInt(start + 4), total = file.getInt(start + 8);
            require(head >= 12 && head <= total && total <= limit - start);
            children = start + head;
            end = start + total;
        }
        ByteBuffer data() {
            return file.slice(start + 12, children - start - 12).order(ByteOrder.LITTLE_ENDIAN);
        }
        void walk(Visitor visitor) { visit(children, end, 0, visitor); }
    }

    private void visit(int pos, int end, int depth, Visitor visitor) {
        require(pos <= end && end <= file.limit() && depth < 48);
        while (pos < end) {
            var node = new Chunk(pos, end);
            if (visitor.test(node) && node.children < node.end)
                visit(node.children, node.end, depth + 1, visitor);
            pos = node.end;
        }
    }

    record Joint(String name, int parent, Vector3f offset, Quaternionf rest) {}

    List<Joint> rig(String key) {
        var root = rigs.get(key);
        require(root != null);
        var joints = new ArrayList<Joint>();
        root.walk(node -> {
            if (node.kind != JOINT) return true;
            var data = node.data();
            String name = text(data);
            int parent = data.getInt();
            require(joints.size() < 256 && (joints.isEmpty() || parent >= 0 && parent < joints.size()));
            float[] matrix = new float[16];
            for (int i = 0; i < 15; i++) matrix[i] = data.getFloat();
            matrix[15] = 1;
            var rest = new Matrix4f().set(matrix);
            var rotation = rest.getUnnormalizedRotation(new Quaternionf()).normalize();
            var vector = rest.getTranslation(new Vector3f());
            require(rotation.isFinite() && vector.isFinite());
            joints.add(new Joint(name, parent, vector, rotation));
            return true;
        });
        require(!joints.isEmpty());
        return List.copyOf(joints);
    }

    private record Channel(String bone, String tag, int kind, int stride, int count,
                           int segment, int offset, int axis, Vector3f base, ByteBuffer inline) {
        int size() { return (4 * ((count + 1) / 2) + count * stride + 3) & ~3; }
    }

    private static Channel channel(Chunk node, String bone) {
        int stride = switch (node.kind) {
            case ROT16, HALF3 -> 6;
            case ROT8 -> 3;
            case HALF2, FLOAT1 -> 4;
            default -> 0;
        };
        if (stride == 0) return null;
        var p = node.data().position(4);
        byte[] code = new byte[4];
        p.get(code);
        String tag = new String(code, StandardCharsets.US_ASCII).replace("\0", "");
        if (tag.equals("LCPH")) return null;
        int axis = -1;
        Vector3f base = new Vector3f();
        if (node.kind == HALF2 || node.kind == FLOAT1) {
            axis = Short.toUnsignedInt(p.getShort());
            require(axis < 3);
            base.set(p.getFloat(), p.getFloat(), p.getFloat());
        }
        int count = p.getInt(), segment = -1, offset = 0;
        if (count == 0) {
            ByteBuffer[] ref = new ByteBuffer[1];
            node.walk(child -> {
                if (child.kind == 0x121120 || child.kind == 0x121121) ref[0] = child.data();
                return false;
            });
            var data = ref[0];
            require(data != null);
            count = data.getInt(4);
            offset = data.getInt(8);
            segment = data.limit() > 12 ? Byte.toUnsignedInt(data.get(12)) : 0;
        }
        require(count > 0 && count <= 2048 && offset >= 0 && offset <= LIMIT && segment < 64);
        return new Channel(bone, tag, node.kind, stride, count, segment, offset, axis, base, p);
    }

    // Half-precision translation keys. The 1.20.1 client still runs on Java 17.
    static float half(short bits) {
        int exponent = (bits >>> 10) & 31;
        int fraction = bits & 1023;
        require(exponent != 31);
        float value = exponent == 0 ? Math.scalb((float)fraction, -24)
                : Math.scalb((float)(1024 + fraction), exponent - 25);
        return bits < 0 ? -value : value;
    }

    private record Curve(int[] times, Vector3f[] positions, Quaternionf[] rotations) {
        int index(int frame) {
            int k = Arrays.binarySearch(times, frame);
            return k >= 0 ? k : Math.max(0, -k - 2);
        }
        float weight(int k, int frame) {
            return Math.max(0, frame - times[k]) / (float)(times[k + 1] - times[k]);
        }
        void position(int frame, Vector3f out) {
            int k = index(frame);
            out.set(positions[k]);
            if (k + 1 < times.length) out.lerp(positions[k + 1], weight(k, frame));
        }
        void rotate(int frame, Quaternionf out) {
            int k = index(frame);
            out.set(rotations[k]);
            if (k + 1 < times.length) out.slerp(rotations[k + 1], weight(k, frame));
        }
    }

    private static Curve decode(Channel c, ByteBuffer block, int[] offsets) {
        boolean external = c.segment >= 0;
        boolean rotation = c.kind == ROT16 || c.kind == ROT8;
        var data = external ? block.position(offsets[c.segment] + c.offset) : c.inline;
        int[] times = new int[c.count];
        for (int i = 0; i < times.length; i++) {
            times[i] = Short.toUnsignedInt(data.getShort());
            if (i > 0) require(times[i] > times[i - 1]);
        }
        if (external && (c.count & 1) != 0) data.getShort();
        Quaternionf[] rotations = rotation ? new Quaternionf[c.count] : null;
        Vector3f[] positions = rotation ? null : new Vector3f[c.count];
        for (int i = 0; i < c.count; i++) {
            if (rotation) {
                float x = component(c.kind, data), y = component(c.kind, data), z = component(c.kind, data);
                float w = (float)Math.sqrt(Math.max(0, 1 - x*x - y*y - z*z));
                rotations[i] = new Quaternionf(x, y, z, w).normalize();
            } else {
                var v = new Vector3f(c.base);
                if (c.kind == FLOAT1) v.setComponent(c.axis, data.getFloat());
                else for (int n = 0; n < 3; n++) if (n != c.axis) v.setComponent(n, half(data.getShort()));
                require(v.isFinite() && v.lengthSquared() < 65536);
                positions[i] = v;
            }
        }
        return new Curve(times, positions, rotations);
    }

    private static float component(int kind, ByteBuffer data) {
        return kind == ROT16 ? data.getShort() / 32767F : data.get() / 127F;
    }

    Motion motion(String key, List<Joint> rig) {
        var root = clips.get(key);
        require(root != null);
        var header = root.data().position(4);
        require(text(header).equals(key));
        header.getInt();
        float duration = header.getFloat();
        require(duration >= 1 && duration <= 600 && duration == (int)duration && header.getFloat() == 30);
        var channels = new ArrayList<Channel>();
        var blobs = new ArrayList<ByteBuffer>();
        root.walk(node -> {
            if (node.kind == GROUP) {
                String name = text(node.data().position(4));
                node.walk(child -> {
                    var c = channel(child, name);
                    if (c != null) channels.add(c);
                    require(channels.size() <= 512);
                    return false;
                });
                return false;
            }
            if (node.kind == BLOB) {
                require(blobs.isEmpty());
                var p = node.data();
                int compression = p.getInt(4), length = p.getInt(8);
                require(p.getInt(12) == p.limit() - 16 && length < 2 * 1024 * 1024);
                var body = p.position(16).slice().order(ByteOrder.LITTLE_ENDIAN);
                var block = compression == 0x42494c5a ? inflate(body, length) : body;
                require(block.remaining() == length);
                blobs.add(block);
                return false;
            }
            return true;
        });
        var block = blobs.isEmpty() ? null : blobs.get(0);
        int[] offsets = new int[64];
        for (var c : channels) if (c.segment >= 0) {
            offsets[c.segment] = Math.max(offsets[c.segment], c.offset + c.size());
        }
        int length = 0;
        for (int i = 0; i < offsets.length; i++) {
            int size = (offsets[i] + 15) & ~15;
            offsets[i] = length;
            length += size;
            require(length == 0 || block != null && length <= block.limit());
        }
        Map<String, Curve> translations = new HashMap<>(), rotations = new HashMap<>();
        for (var c : channels) {
            if (c.tag.equals("ROT")) rotations.put(c.bone, decode(c, block, offsets));
            if (c.tag.equals("TRAN")) translations.put(c.bone, decode(c, block, offsets));
        }
        require(rotations.containsKey("Pelvis") && rotations.containsKey("Head"));
        return new Motion(key, (int)duration, rig, translations, rotations);
    }

    /** Evaluate parent before child. Keep both roots since paired actions animate them independently. */
    static final class Motion {
        final String name;
        final int end;
        private final Joint[] rig;
        private final Curve[] translations, rotations;
        private final Map<String, Integer> index = new HashMap<>();
        private final Matrix4f[] world;
        private final Vector3f shift = new Vector3f();
        private final Quaternionf turn = new Quaternionf();
        Motion(String name, int end, List<Joint> bones, Map<String, Curve> trans, Map<String, Curve> rot) {
            this.name = name;
            this.end = end;
            rig = bones.toArray(Joint[]::new);
            world = new Matrix4f[rig.length];
            translations = new Curve[rig.length];
            rotations = new Curve[rig.length];
            for (int i = 0; i < rig.length; i++) {
                String joint = rig[i].name;
                world[i] = new Matrix4f();
                index.put(joint, i);
                translations[i] = trans.get(joint);
                rotations[i] = rot.get(joint);
            }
        }
        void at(int frame) {
            frame = Math.min(end, Math.max(0, frame));
            for (int i = 0; i < rig.length; i++) {
                var joint = rig[i];
                if (translations[i] == null) shift.set(joint.offset);
                else translations[i].position(frame, shift);
                if (rotations[i] == null) turn.set(joint.rest);
                else rotations[i].rotate(frame, turn);
                if (i == 0) world[i].translationRotate(shift, turn);
                else world[i].set(world[joint.parent]).translate(shift).rotate(turn);
            }
        }
        Vector3f point(String name) {
            var id = index.get(name);
            require(id != null);
            var result = world[id].getTranslation(new Vector3f());
            require(result.isFinite());
            return result;
        }
        Quaternionf orientation(String name) {
            var id = index.get(name);
            require(id != null);
            return world[id].getNormalizedRotation(new Quaternionf()).normalize();
        }
    }
}
