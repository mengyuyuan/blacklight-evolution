package com.codex.blacklight.util;
import org.junit.jupiter.api.Test;
import org.tukaani.xz.*;
import java.io.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class CompactStreamsTest {
    byte[] packed(byte[] data,int dictionary)throws Exception{
        var bytes=new ByteArrayOutputStream();var options=new LZMA2Options(3);options.setDictSize(dictionary);
        try(var out=new XZOutputStream(bytes,options)){out.write(data);}return bytes.toByteArray();
    }
    @Test void ChecksOutputBudgetChecksumAndTrailingBytes()throws Exception{
        byte[] raw=new byte[8192];new Random(17).nextBytes(raw);byte[] value=packed(raw,1024*1024);
        assertArrayEquals(raw,CompactStreams.read(new ByteArrayInputStream(value),raw.length));
        assertThrows(IOException.class,()->CompactStreams.read(new ByteArrayInputStream(value),raw.length-1));
        byte[] trailing=Arrays.copyOf(value,value.length+1);assertThrows(IOException.class,()->CompactStreams.read(new ByteArrayInputStream(trailing),raw.length));
        value[value.length/2]^=64;assertThrows(IOException.class,()->CompactStreams.read(new ByteArrayInputStream(value),raw.length));
    }
    @Test void RejectsDictionaryLargerThanTheRuntimeMemoryBudget()throws Exception{
        byte[] value=packed(new byte[10000],8*1024*1024);
        assertThrows(IOException.class,()->CompactStreams.read(new ByteArrayInputStream(value),10000));
    }
    private byte[] rig(byte[] body, int declared) throws IOException {
        var stream = new ByteArrayOutputStream();
        try (var header = new DataOutputStream(stream)) {
            header.writeInt(declared);
            try (var data = new XZOutputStream(header, new LZMA2Options(1))) { data.write(body); }
        }
        return stream.toByteArray();
    }
    @Test void rigsHaveExactBoundsAndNoTrailingStreams() throws Exception {
        byte[] raw = "1.0,-0.0,1e-37".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] good = rig(raw, raw.length);
        assertArrayEquals(raw, CompactStreams.readRig(new ByteArrayInputStream(good)));
        for (int n : new int[]{0, -1, raw.length - 1, raw.length + 1, CompactStreams.MAX_RIG_BYTES + 1}) {
            assertThrows(IOException.class, () -> CompactStreams.readRig(new ByteArrayInputStream(rig(raw, n))));
        }
        assertThrows(IOException.class, () -> CompactStreams.readRig(new ByteArrayInputStream(Arrays.copyOf(good, good.length + 1))));
        good[good.length - 5] ^= 8;
        assertThrows(IOException.class, () -> CompactStreams.readRig(new ByteArrayInputStream(good)));
    }
    private byte[] planes(byte[] raw, boolean packed, boolean trailing) throws Exception {
        var buffer = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(new java.util.zip.GZIPOutputStream(buffer))) {
            if (packed) out.writeInt(CompactStreams.PLANES_XZ);
            out.write(packed ? packed(raw, 1024 * 1024) : raw);
            if (trailing) out.write(0);
        }
        return buffer.toByteArray();
    }
    @Test void plainAndNestedResourcesUseTheSameBytePlanes() throws Exception {
        byte[] raw = new byte[131072];
        new Random(31).nextBytes(raw);
        for (boolean packed : new boolean[]{false,true}) {
            byte[] data = planes(raw, packed, false);
            assertArrayEquals(raw, PackedGeometry.read(new ByteArrayInputStream(data)));
            assertArrayEquals(raw, MoltAnimationData.read(new ByteArrayInputStream(data)));
        }
        var extra = planes(raw, true, true);
        assertThrows(IOException.class, () -> PackedGeometry.read(new ByteArrayInputStream(extra)));
        assertThrows(IOException.class, () -> MoltAnimationData.read(new ByteArrayInputStream(extra)));
    }
}
