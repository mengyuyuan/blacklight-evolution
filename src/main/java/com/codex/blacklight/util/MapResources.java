package com.codex.blacklight.util;

import java.io.*;
import java.util.zip.GZIPInputStream;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.nio.ByteBuffer;

/** Logical map names stay stable while build-time packing selects a smaller lossless encoding. */
public final class MapResources {
    public static final int MAXIMUM_BYTES=8*1024*1024;
    @FunctionalInterface public interface Opener {InputStream open(String name)throws IOException;}
    private MapResources(){}
    public static boolean supported(String name){
        String n=name.startsWith("/")?name.substring(1):name;
        return !n.contains("..")&&n.endsWith(".gz")&&(n.startsWith("data/blacklight/worldmap/")
                ||n.startsWith("data/blacklight/city/futian/")||n.startsWith("data/blacklight/city/los_angeles/"));
    }
    public static String compactName(String name){
        if(!supported(name))throw new IllegalArgumentException("Invalid logical map resource");
        return name.substring(0,name.length()-3)+".xz";
    }
    public static InputStream open(Class<?> owner,String name)throws IOException{
        return new ByteArrayInputStream(READERS.get(owner).read(name));
    }
    public static boolean isAtlasTile(String name) {
        String path = name.startsWith("/") ? name.substring(1) : name;
        return path.startsWith("data/blacklight/worldmap/") && path.endsWith(".json.gz");
    }
    // Small neighboring tiles share one XZ stream. Dense atlas tiles stay independent.
    public static final int REGION_LIMIT = 512 * 1024, SLOTS = 16, REGION_MAGIC = 0x424d5231;
    private static final ClassValue<Reader> READERS = new ClassValue<>() {
        @Override protected Reader computeValue(Class<?> owner) {
            return new Reader(owner::getResourceAsStream);
        }
    };
    public record Region(String name, int slot) {}

    public static Region region(String logical) {
        if (!supported(logical)) return null;
        boolean atlas = isAtlasTile(logical);
        if (atlas ? !logical.contains("/worldmap/shenzhen/") : !logical.endsWith(".bin.gz")) return null;
        int slash = logical.lastIndexOf('/'), separator = logical.indexOf('_', slash);
        if (separator < 0) return null;
        int end = logical.length() - (atlas ? 8 : 7);
        if (separator + 1 >= end) return null;
        try {
            int x = Integer.parseInt(logical, slash + 1, separator, 10);
            int z = Integer.parseInt(logical, separator + 1, end, 10);
            if (!logical.substring(slash + 1, end).equals(x + "_" + z)) return null;
            String path = logical.substring(0, slash + 1) + "region_" + Math.floorDiv(x, 4)
                    + "_" + Math.floorDiv(z, 4) + ".bmr";
            return new Region(path, (x & 3) + 4 * (z & 3));
        } catch (NumberFormatException invalidName) {
            return null;
        }
    }

    public static byte[] read(String name, Opener resources) throws IOException {
        return new Reader(resources).read(name);
    }

    public static final class Reader {
        private final Opener resources;
        private final LinkedHashMap<String, byte[]> regions = new LinkedHashMap<>(8, .75f, true);

        public Reader(Opener resources) { this.resources = resources; }

        public byte[] read(String name) throws IOException {
            if (!supported(name)) throw new IOException("Invalid logical map resource: " + name);
            var compact = resources.open(compactName(name));
            byte[] raw;
            if (compact != null) {
                raw = decode(compact, true);
            } else {
                var original = resources.open(name);
                if (original != null) return decode(original, false);
                Region key = region(name);
                if (key == null) throw new FileNotFoundException("Missing map resource: " + name);
                byte[] block = block(key.name());
                var buf = ByteBuffer.wrap(block);
                if (block.length < 4 + 4 * SLOTS || buf.getInt() != REGION_MAGIC)
                    throw new IOException("Invalid map region header");
                int at = 4 + 4 * SLOTS, start = 0, length = 0;
                for (int i = 0; i < SLOTS; i++) {
                    int size = buf.getInt();
                    if (size < 0 || size > block.length - at) throw new IOException("Invalid map region size");
                    if (i == key.slot()) { start = at; length = size; }
                    at += size;
                }
                if (at != block.length) throw new IOException("Trailing data in map region");
                if (length == 0) throw new FileNotFoundException("Missing tile: " + name);
                raw = Arrays.copyOfRange(block, start, start + length);
            }
            return isAtlasTile(name) ? AtlasTileCodec.restore(raw, MAXIMUM_BYTES) : raw;
        }

        private byte[] block(String name) throws IOException {
            synchronized (regions) {
                byte[] hit = regions.get(name);
                if (hit != null) return hit;
            }
            InputStream input = resources.open(name);
            if (input == null) throw new FileNotFoundException("Missing map region: " + name);
            byte[] raw = CompactStreams.read(input, REGION_LIMIT);
            synchronized (regions) {
                regions.put(name, raw);
                if (regions.size() > 8) regions.remove(regions.keySet().iterator().next());
            }
            return raw;
        }
    }
    public static byte[] decode(InputStream source,boolean xz)throws IOException{
        if(xz)return CompactStreams.read(source,MAXIMUM_BYTES);
        try(var input=new GZIPInputStream(source)){
            byte[] bytes=input.readNBytes(MAXIMUM_BYTES+1);
            if(bytes.length>MAXIMUM_BYTES||input.read()!=-1)throw new IOException("Map resource exceeds output budget");
            return bytes;
        }
    }
}
