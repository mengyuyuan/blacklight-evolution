package com.codex.blacklight.util;

import java.io.*;
import org.tukaani.xz.SingleXZInputStream;

/** No native libraries; both decoder dictionary and uncompressed output are bounded. */
public final class CompactStreams {
    public static final int MEMORY_LIMIT_KIB=4096;
    private CompactStreams(){}
    public static final int PLANES_XZ = 0x424c5831; // BLX1 inside the normal gzip envelope
    public static final String RIG_SUFFIX = ".blx";
    public static final int MAX_RIG_BYTES = 32 * 1024 * 1024;

    /** Private classpath files only. Resource-pack meshes use their normal resource path. */
    public static InputStream openRig(Class<?> owner, String logical) throws IOException {
        InputStream packed = owner.getResourceAsStream(logical + RIG_SUFFIX);
        if (packed != null) return new ByteArrayInputStream(readRig(packed));
        InputStream source = owner.getResourceAsStream(logical);
        if (source == null) throw new FileNotFoundException(logical);
        return source;
    }

    public static byte[] readRig(InputStream source) throws IOException {
        try (var header = new DataInputStream(new BufferedInputStream(source))) {
            int size = header.readInt();
            if (size <= 0 || size > MAX_RIG_BYTES) throw new IOException("Invalid packed rig length");
            try (var input = new DataInputStream(new SingleXZInputStream(header, MEMORY_LIMIT_KIB))) {
                byte[] raw = new byte[size];
                input.readFully(raw);
                if (input.read() != -1 || header.read() != -1) throw new IOException("Trailing packed rig data");
                return raw;
            }
        }
    }

    /** Support authored gzip, earlier plane layouts and the new single bounded XZ member.
     * The plane readers validate the layout size before allocating or traversing it. */
    public static DataInputStream planes(InputStream source) throws IOException {
        var gzip = new DataInputStream(new BufferedInputStream(new java.util.zip.GZIPInputStream(source, 65536), 65536));
        try {
            gzip.mark(4);
            if (gzip.readInt() != PLANES_XZ) {
                gzip.reset();
                return gzip;
            }
            var stream = new FilterInputStream(new SingleXZInputStream(gzip, MEMORY_LIMIT_KIB)) {
                @Override public int read(byte[] bytes, int offset, int length) throws IOException {
                    int count = super.read(bytes, offset, length);
                    if (count < 0 && gzip.read() != -1) throw new IOException("Trailing plane data");
                    return count;
                }
            };
            return new DataInputStream(new BufferedInputStream(stream, 65536));
        } catch (IOException | RuntimeException failure) {
            gzip.close();
            throw failure;
        }
    }

    public static byte[] read(InputStream source,int maximumBytes)throws IOException{
        if(maximumBytes<0||maximumBytes==Integer.MAX_VALUE)throw new IOException("Invalid compact resource size limit");
        try(var buffered=new BufferedInputStream(source);var input=new SingleXZInputStream(buffered,MEMORY_LIMIT_KIB)){
            byte[] result=input.readNBytes(maximumBytes+1);
            if(result.length>maximumBytes)throw new IOException("Compact resource exceeds output budget");
            if(buffered.read()!=-1)throw new IOException("Trailing compact resource bytes");
            return result;
        }
    }
}
