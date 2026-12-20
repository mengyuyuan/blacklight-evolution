package com.codex.blacklight.client.animation;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.DeflaterOutputStream;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Tiny artificial two-joint rig, independent of optional local game data. */
class SkeletalArchiveTest {
    private static ByteBuffer bytes(int size) { return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN); }
    private static byte[] chunk(int id, byte[] header, byte[]... children) {
        int n = 12 + header.length;
        int size = n;
        for (var c : children) size += c.length;
        var data = bytes(size).putInt(id).putInt(n).putInt(size).put(header);
        for (var c : children) data.put(c);
        return data.array();
    }
    private static byte[] group(String name, boolean external) {
        var header = bytes(5 + name.length()).putInt(0).put((byte)name.length())
                .put(name.getBytes(StandardCharsets.US_ASCII)).array();
        var track = bytes(external ? 12 : 18).putInt(0).putInt(0x00544f52);
        byte[] rot;
        if (external) {
            var link = bytes(13).putInt(1).putInt(1).putInt(0).put((byte)1);
            rot = chunk(0x121112, track.putInt(0).array(), chunk(0x121121, link.array()));
        } else {
            // Two keys with opposite quaternion signs along the same axis.
            var v = bytes(22).putInt(0).putInt(0x00544f52).putInt(2)
                    .putShort((short)0).putShort((short)2)
                    .put(new byte[]{0,0,126,0,0,-126});
            rot = chunk(0x121114, v.array());
        }
        return chunk(0x121001, header, rot);
    }
    private static byte[] deflate(byte[] input) throws Exception {
        var out = new ByteArrayOutputStream();
        try (var stream = new DeflaterOutputStream(out)) { stream.write(input); }
        return out.toByteArray();
    }
    private static byte[] sample() throws Exception {
        var clip = bytes(22).putInt(0).put((byte)1).put((byte)'a').putInt(0)
                .putFloat(2).putFloat(30).putInt(0);
        var packed = deflate(new byte[16]);
        var block = bytes(16 + packed.length).putInt(1).putInt(0x42494c5a).putInt(16)
                .putInt(packed.length).put(packed);
        return chunk(0xff443350, new byte[0],
                chunk(0x121000, clip.array(), group("Pelvis", false), group("Head", true),
                        chunk(0x2f00000, block.array())));
    }
    @Test void packedAndInlineKeysUseShortArcAndFixedBoneLengths() throws Exception {
        byte[] source = sample(), packed = deflate(source);
        var archive = bytes(16 + packed.length).putInt(0x5a52).putInt(0).putInt(source.length)
                .putInt(0).put(packed).array();
        var rig = List.of(new SkeletalArchive.Joint("Pelvis", -1, new Vector3f(), new Quaternionf()),
                new SkeletalArchive.Joint("Head", 0, new Vector3f(0, 1, 0), new Quaternionf()));
        for (var input : List.of(source, archive)) {
            var motion = new SkeletalArchive(input).motion("a", rig);
            motion.at(1);
            assertEquals(-1, motion.point("Head").y, .0001F);
            for (int t = -1; t < 5; t++) {
                motion.at(t);
                assertEquals(1, motion.point("Head").distance(motion.point("Pelvis")), .0001F);
                assertTrue(motion.orientation("Head").isFinite());
            }
        }
    }
    @Test void rejectBadLengthsBeforeReadingOrInflating() throws Exception {
        var source = sample();
        for (int bad : List.of(0, 8, 11, Integer.MAX_VALUE)) {
            var copy = ByteBuffer.wrap(source.clone()).order(ByteOrder.LITTLE_ENDIAN).putInt(16, bad).array();
            assertThrows(IllegalArgumentException.class, () -> new SkeletalArchive(copy));
        }
        var bomb = bytes(17).putInt(0x5a52).putInt(0).putInt(Integer.MAX_VALUE).array();
        assertThrows(IllegalArgumentException.class, () -> new SkeletalArchive(bomb));
        assertThrows(IllegalArgumentException.class, () -> new SkeletalArchive(new byte[0]));
    }
    @Test void translationsReadTheFullFiniteHalfRange() {
        assertEquals(-.5F, SkeletalArchive.half((short)0xb800));
        assertEquals(65504F, SkeletalArchive.half((short)0x7bff));
        assertEquals(Math.scalb(1F, -24), SkeletalArchive.half((short)1));
        assertThrows(IllegalArgumentException.class, () -> SkeletalArchive.half((short)0x7c00));
    }
}
