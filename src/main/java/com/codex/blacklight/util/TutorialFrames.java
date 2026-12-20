package com.codex.blacklight.util;

import java.io.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;

/** One selected tutorial. The packaged form stores the same composited ARGB pixels and frame times. */
public record TutorialFrames(int width, int height, List<int[]> pixels, int[] ends, int duration) {
    private static final int MAGIC = 0x424c5431; // BLT1
    public static final int MAX_BYTES = 16 * 1024 * 1024;

    private static void checkDimensions(int w, int h, int count) throws IOException {
        if (count < 2 || count > 180 || w < 1 || h < 1 || w > 640 || h > 360
                || (long) count * w * h > 16_000_000) throw new IOException("Invalid tutorial dimensions");
    }

    public static TutorialFrames gif(byte[] bytes,BooleanSupplier cancelled)throws IOException {
        if(cancelled.getAsBoolean())throw new java.util.concurrent.CancellationException();
        try(var input=ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))){
            var reader=ImageIO.getImageReadersByFormatName("gif").next();
            try {
                reader.setInput(input);int count=reader.getNumImages(true),w=reader.getWidth(0),h=reader.getHeight(0);
                checkDimensions(w, h, count);
                var pixels=new ArrayList<int[]>();int[] ends=new int[count];int clock=0;
                // Bundled clips contain complete opaque frames. Composite offsets also
                // support GIF optimizers that store only the changed rectangle.
                var canvas=new java.awt.image.BufferedImage(w,h,java.awt.image.BufferedImage.TYPE_INT_ARGB);
                for(int i=0;i<count;i++){
                    if(cancelled.getAsBoolean())throw new java.util.concurrent.CancellationException();
                    // An optimized GIF may change frame dimensions. Validate each
                    // descriptor before ImageIO allocates that frame's raster.
                    if(reader.getWidth(i)>w||reader.getHeight(i)>h)
                        throw new IllegalArgumentException("Tutorial frame exceeds canvas");
                    var meta=reader.getImageMetadata(i).getAsTree("javax_imageio_gif_image_1.0");
                    int delay=67,x=0,y=0;
                    for(var node=meta.getFirstChild();node!=null;node=node.getNextSibling()){
                        var a=node.getAttributes();
                        if(node.getNodeName().equals("GraphicControlExtension"))delay=Math.max(20,Integer.parseInt(a.getNamedItem("delayTime").getNodeValue())*10);
                        if(node.getNodeName().equals("ImageDescriptor")){x=Integer.parseInt(a.getNamedItem("imageLeftPosition").getNodeValue());y=Integer.parseInt(a.getNamedItem("imageTopPosition").getNodeValue());}
                    }
                    var g=canvas.createGraphics();try{g.drawImage(reader.read(i),x,y,null);}finally{g.dispose();}
                    pixels.add(canvas.getRGB(0,0,w,h,null,0,w));clock+=delay;ends[i]=clock;
                }
                return new TutorialFrames(w,h,List.copyOf(pixels),ends,clock);
            }finally{reader.dispose();}
        }
    }

    public static TutorialFrames unpack(byte[] body, BooleanSupplier cancelled) throws IOException {
        if (cancelled.getAsBoolean()) throw new CancellationException();
        if (body.length < 24 || body.length > MAX_BYTES) throw new IOException("Invalid tutorial size");
        var in = new DataInputStream(new ByteArrayInputStream(body));
        if (in.readInt() != MAGIC) throw new IOException("Unsupported tutorial version");
        int expected = in.readInt();
        var crc = new CRC32();
        crc.update(body, 8, body.length - 8);
        if ((int) crc.getValue() != expected) throw new IOException("Corrupt tutorial");
        int w = in.readUnsignedShort(), h = in.readUnsignedShort();
        int count = in.readUnsignedShort(), colors = in.readUnsignedShort();
        checkDimensions(w, h, count);
        if (colors < 1 || colors > 256) throw new IOException("Invalid tutorial palette");
        int[] palette = new int[colors], ends = new int[count];
        for (int i = 0; i < colors; i++) palette[i] = in.readInt();
        int duration = 0;
        for (int i = 0; i < count; i++) {
            ends[i] = in.readInt();
            if (ends[i] <= duration || ends[i] - duration > 655350) throw new IOException("Invalid frame time");
            duration = ends[i];
        }
        var decoder = new Coder(in, null);
        int[] current = new int[w * h], previous = null;
        var frames = new ArrayList<int[]>(count);
        for (int i = 0; i < count; i++) {
            if (cancelled.getAsBoolean()) throw new CancellationException();
            decoder.frame(current, previous, w);
            int[] dst = new int[current.length];
            for (int j = 0; j < dst.length; j++) {
                if (current[j] >= colors) throw new IOException("Unknown tutorial color");
                dst[j] = palette[current[j]];
            }
            frames.add(dst);
            int[] tmp = previous;
            previous = current;
            current = tmp == null ? new int[w * h] : tmp;
        }
        if (in.available() != 0 || decoder.code != decoder.low) throw new IOException("Invalid tutorial ending");
        return new TutorialFrames(w, h, List.copyOf(frames), ends, duration);
    }

    // Used by the build and equality tests. No color quantization, frame drops or resampling.
    public byte[] pack() throws IOException {
        checkDimensions(width, height, pixels.size());
        var indices = new TreeMap<Integer, Integer>();
        for (int[] frame : pixels) {
            if (frame.length != width * height) throw new IOException("Invalid tutorial raster size");
            for (int argb : frame) {
                indices.putIfAbsent(argb, 0);
                if (indices.size() > 256) throw new IOException("More than 256 tutorial colors");
            }
        }
        var bytes = new ByteArrayOutputStream();
        var out = new DataOutputStream(bytes);
        out.writeInt(MAGIC);
        out.writeInt(0);
        out.writeShort(width);
        out.writeShort(height);
        out.writeShort(pixels.size());
        out.writeShort(indices.size());
        int id = 0;
        for (var entry : indices.entrySet()) {
            entry.setValue(id++);
            out.writeInt(entry.getKey());
        }
        for (int end : ends) out.writeInt(end);
        var encoder = new Coder(null, out);
        int[] previous = null;
        for (int[] frame : pixels) {
            int[] current = new int[frame.length];
            for (int j = 0; j < frame.length; j++) current[j] = indices.get(frame[j]);
            encoder.frame(current, previous, width);
            previous = current;
        }
        out.writeInt((int) encoder.low);
        var result = bytes.toByteArray();
        var crc = new CRC32();
        crc.update(result, 8, result.length - 8);
        java.nio.ByteBuffer.wrap(result).putInt(4, (int) crc.getValue());
        return result;
    }

    /** Binary range coding, conditioned on edges in the current and previous frames.
     * The encoder and decoder use the exact same traversal and adaptive probabilities. */
    private static final class Coder {
        private static final int NONE = 256;
        private static final long MASK = 0xffff_ffffL;
        private final DataInputStream in;
        private final DataOutputStream out;
        private final int[] probability = new int[5 * 1024 + 257 * 256];
        private long low, high = MASK, code;

        Coder(DataInputStream in, DataOutputStream out) throws IOException {
            this.in = in;
            this.out = out;
            if (in != null) code = in.readInt() & MASK;
            Arrays.fill(probability, 2048);
        }

        private boolean bit(int context, boolean yes) throws IOException {
            int p = probability[context];
            long split = low + (((high - low) * p) >>> 12);
            if (in != null) yes = code <= split;
            if (yes) {
                high = split;
                probability[context] = p + ((4096 - p) >>> 5);
            } else {
                low = split + 1;
                probability[context] = p - (p >>> 5);
            }
            while ((low ^ high) < 0x0100_0000L) {
                if (in == null) out.write((int) (low >>> 24));
                else code = ((code << 8) & MASK) | in.readUnsignedByte();
                low = (low << 8) & MASK;
                high = ((high << 8) & MASK) | 255;
            }
            return yes;
        }

        void frame(int[] current, int[] previous, int width) throws IOException {
            for (int y = 0; y < current.length; y += width) {
                int left = NONE, diagonal = NONE, prevLeft = NONE;
                for (int x = 0; x < width; x++) {
                    int i = y + x;
                    int above = y == 0 ? NONE : current[i - width];
                    int right = y == 0 || x + 1 == width ? NONE : current[i - width + 1];
                    int prev = previous == null ? NONE : previous[i];
                    int prevTop = previous == null || y == 0 ? NONE : previous[i - width];
                    int ctx = (left == above ? 1 : 0) | (left == diagonal ? 2 : 0) | (above == diagonal ? 4 : 0)
                            | (above == right ? 8 : 0) | (left == prevLeft ? 16 : 0) | (above == prevTop ? 32 : 0)
                            | (left == prev ? 64 : 0) | (above == prev ? 128 : 0)
                            | (prev == prevLeft ? 256 : 0) | (prev == prevTop ? 512 : 0);
                    int value = in == null ? current[i] : 0;
                    if (left != NONE && bit(ctx, value == left)) value = left;
                    else if (above != NONE && above != left && bit(1024 + ctx, value == above)) value = above;
                    else if (prev != NONE && prev != left && prev != above && bit(2048 + ctx, value == prev)) value = prev;
                    else if (diagonal != NONE && diagonal != left && diagonal != above && diagonal != prev
                            && bit(3072 + ctx, value == diagonal)) value = diagonal;
                    else if (right != NONE && right != left && right != above && right != diagonal && right != prev
                            && bit(4096 + ctx, value == right)) value = right;
                    else {
                        int base = 5120 + (left << 8);
                        int node = 1;
                        for (int mask = 128; mask != 0; mask >>>= 1) {
                            node = (node << 1) | (bit(base + node, (value & mask) != 0) ? 1 : 0);
                        }
                        value = node & 255;
                    }
                    current[i] = value;
                    left = value;
                    diagonal = above;
                    prevLeft = prev;
                }
            }
        }
    }
}
