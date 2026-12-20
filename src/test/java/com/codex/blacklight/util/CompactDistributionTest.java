package com.codex.blacklight.util;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;
import org.tukaani.xz.*;
import static org.junit.jupiter.api.Assertions.*;

final class CompactDistributionTest {
    private static byte[] compress(byte[] bytes, boolean gzip) throws IOException {
        var out = new ByteArrayOutputStream();
        var xz = new LZMA2Options(2);
        xz.setDictSize(65536);
        try (OutputStream encoder = gzip ? new GZIPOutputStream(out) : new XZOutputStream(out, xz)) {
            encoder.write(bytes);
        }
        return out.toByteArray();
    }

    @Test void sparseRegionsUseFloorDivisionAndRespectIndividualOverrides() throws IOException {
        String base = "/data/blacklight/worldmap/shenzhen/";
        var first = MapResources.region(base + "-4_-4.json.gz");
        var last = MapResources.region(base + "-1_-1.json.gz");
        assertEquals(base + "region_-1_-1.bmr", first.name());
        assertEquals(0, first.slot());
        assertEquals(first.name(), last.name());
        assertEquals(15, last.slot());
        assertNull(MapResources.region(base + "-0_-1.json.gz"));
        assertNull(MapResources.region(base + "0_0_1.json.gz"));
        assertNull(MapResources.region(base + "index.json.gz"));

        var bytes = ByteBuffer.allocate(4 + 4 * MapResources.SLOTS + 4);
        bytes.putInt(MapResources.REGION_MAGIC);
        for (int i = 0; i < MapResources.SLOTS; i++) bytes.putInt(i == 0 || i == 15 ? 2 : 0);
        bytes.put(new byte[]{'[',']','{','}'});
        var compact = compress(bytes.array(), false);
        var reads = new AtomicInteger();
        var reader = new MapResources.Reader(path -> {
            if (path.equals(first.name())) { reads.incrementAndGet(); return new ByteArrayInputStream(compact); }
            if (path.equals(base + "-2_-2.json.gz"))
                return new ByteArrayInputStream(compress(new byte[]{42}, true));
            return null;
        });
        assertArrayEquals(new byte[]{'[',']'}, reader.read(base + "-4_-4.json.gz"));
        assertArrayEquals(new byte[]{'{','}'}, reader.read(base + "-1_-1.json.gz"));
        assertArrayEquals(new byte[]{42}, reader.read(base + "-2_-2.json.gz"));
        assertThrows(FileNotFoundException.class, () -> reader.read(base + "-3_-1.json.gz"));
        assertEquals(1, reads.get());
        bytes.putInt(4, Integer.MAX_VALUE);
        assertThrows(IOException.class, () -> MapResources.read(base + "-4_-4.json.gz", path ->
                path.endsWith(".bmr") ? new ByteArrayInputStream(compress(bytes.array(), false)) : null));
    }

    @Test void geographicLanesAreBoundedAndRequireAllBytes() {
        var block = ByteBuffer.allocate(12 + 1 + 4 * AtlasTileCodec.LANES);
        block.putInt(AtlasTileCodec.MAGIC2).putInt(1).putInt(1).put((byte)'x');
        assertArrayEquals(new byte[]{'x'}, assertDoesNotThrow(() -> AtlasTileCodec.restore(block.array(), 1)));
        block.put(12, AtlasTileCodec.COORDINATES);
        assertThrows(IOException.class, () -> AtlasTileCodec.restore(block.array(), 1));
        block.putInt(13, Integer.MAX_VALUE);
        assertThrows(IOException.class, () -> AtlasTileCodec.restore(block.array(), 1));
    }

    @Test void keepsLiteralBoundariesAndScaledTransformComponentsInSync() throws IOException {
        String row = "[0.91208894,0.38785672,0.13289442,4.336808689942018e-19,"
                + "0.1147657,0.06965175,-0.99094776,-2.168404344971009e-19,"
                + "-0.39360207,0.91908422,0.01901595,6900796365961124900,0.0,-0.0,0,1]";
        var source = ("[" + row + "," + row + "," + row + "]").getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(source, CompactJson.decode(CompactJson.encode(source), source.length));
    }

    @Test void restoresEveryPaletteEntryAndDelayAndHonorsCancellation() throws IOException {
        int[] first = new int[256], second = new int[256];
        for (int i = 0; i < first.length; i++) {
            first[i] = 0x01010101 * i;
            second[first.length - i - 1] = first[i];
        }
        var frames = new TutorialFrames(16, 16, List.of(first, second, first), new int[]{20, 180, 330}, 330);
        var encoded = frames.pack();
        var restored = TutorialFrames.unpack(encoded, () -> false);
        assertArrayEquals(first, restored.pixels().get(0));
        assertArrayEquals(second, restored.pixels().get(1));
        assertArrayEquals(first, restored.pixels().get(2));
        assertArrayEquals(frames.ends(), restored.ends());
        assertEquals(frames.duration(), restored.duration());
        var stop = new AtomicInteger();
        assertThrows(CancellationException.class, () -> TutorialFrames.unpack(encoded, () -> stop.incrementAndGet() == 3));
        encoded[encoded.length - 1] ^= 1;
        assertThrows(IOException.class, () -> TutorialFrames.unpack(encoded, () -> false));
        assertThrows(IOException.class, () -> TutorialFrames.unpack(new byte[4], () -> false));
    }

    @Test void ordinaryResourcePacksStillWorkAndInvalidGeometryIsRejected() throws IOException {
        byte[] original = {71, 70, 77, 49, 0, 0, 0, 1};
        assertArrayEquals(original, PackedGeometry.read(new ByteArrayInputStream(compress(original, true))));
        var block = ByteBuffer.allocate(28).putInt(PackedGeometry.MAGIC).putInt(64).putInt(1)
                .putInt(0).putInt(Integer.MAX_VALUE).putInt(10).putInt(PackedGeometry.WING);
        assertThrows(IOException.class, () -> PackedGeometry.read(new ByteArrayInputStream(compress(block.array(), true))));
        block.putInt(16, 1);
        assertThrows(IOException.class, () -> PackedGeometry.read(new ByteArrayInputStream(compress(block.array(), true))));
        block.putInt(4, PackedGeometry.MAX_BYTES + 1);
        assertThrows(IOException.class, () -> PackedGeometry.read(new ByteArrayInputStream(compress(block.array(), true))));
    }
}
