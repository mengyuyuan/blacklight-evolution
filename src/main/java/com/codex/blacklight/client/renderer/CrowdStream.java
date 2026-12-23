package com.codex.blacklight.client.renderer;

import com.codex.blacklight.mixin.client.PrivateBatchCount;
import com.mojang.blaze3d.vertex.*;
import java.nio.ByteOrder;
import org.lwjgl.system.MemoryUtil;

/** NEW_ENTITY colours use ARGB at the 1.21 native bulk vertex API and ABGR
 * in the little-endian shader writer. Keep conversions out of the per-corner loop. */
final class CrowdStream extends BufferBuilder implements PackedFaces {
    private static final int WORDS = 9;
    private final int[] page;
    private final ByteBufferBuilder storage;
    private int cursor;

    static boolean accepts(VertexFormat.Mode mode, VertexFormat format) {
        return mode == VertexFormat.Mode.QUADS && format == DefaultVertexFormat.NEW_ENTITY
                && format.getVertexSize() == WORDS * Integer.BYTES && ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    }

    static boolean available() {
        if (Boolean.getBoolean("blacklight.disableCrowdStream")
                || !PrivateBatchCount.class.isAssignableFrom(BufferBuilder.class)) return false;
        var mods = net.neoforged.fml.ModList.get();
        return mods != null && !mods.isLoaded("sodium") && !mods.isLoaded("embeddium")
                && !mods.isLoaded("iris") && !mods.isLoaded("oculus")
                && BattleFrames.class.getClassLoader().getResource("net/optifine/Config.class") == null;
    }

    CrowdStream(ByteBufferBuilder storage, int[] page) {
        super(storage, VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
        if (page.length == 0 || page.length % (WORDS * 4) != 0) throw new IllegalArgumentException("Expected whole quads");
        this.storage = storage;
        this.page = page;
    }

    @Override public void packed(float x, float y, float z, int tint, float u, float v,
                                 int overlay, int light, int normal) {
        if (cursor == page.length) submit();
        int at = cursor;
        page[at] = Float.floatToRawIntBits(x);
        page[at + 1] = Float.floatToRawIntBits(y);
        page[at + 2] = Float.floatToRawIntBits(z);
        page[at + 3] = tint;
        page[at + 4] = Float.floatToRawIntBits(u);
        page[at + 5] = Float.floatToRawIntBits(v);
        page[at + 6] = overlay;
        page[at + 7] = light;
        page[at + 8] = normal;
        cursor = at + WORDS;
    }

    @Override public void addVertex(float x, float y, float z, int color, float u, float v,
                                     int overlay, int light, float nx, float ny, float nz) {
        packed(x, y, z, abgr(color), u, v, overlay, light, packNormal(nx, ny, nz));
    }

    // Attribute-by-attribute vertices are still assembled and validated by Minecraft.
    @Override public VertexConsumer addVertex(float x, float y, float z) {
        submit();
        return super.addVertex(x, y, z);
    }

    private void submit() {
        if (cursor == 0) return;
        var count = (PrivateBatchCount)(Object)this;
        if (count.blacklight$pendingElements() != 0) throw new IllegalStateException("Incomplete entity vertex");
        int total = Math.addExact(count.blacklight$vertexCount(), cursor / WORDS);
        // reserve can relocate the backing store. Never keep a pointer or view between appends.
        append(storage, page, cursor);
        count.blacklight$vertexCount(total);
        cursor = 0;
    }

    static void append(ByteBufferBuilder storage, int[] page, int words) {
        if (words <= 0 || words > page.length || words % WORDS != 0) throw new IllegalArgumentException("Invalid vertex count");
        long start = storage.reserve(Math.multiplyExact(words, Integer.BYTES));
        MemoryUtil.memIntBuffer(start, words).put(page, 0, words);
    }

    @Override public MeshData build() {
        submit();
        return super.build();
    }

    static int argb(float r,float g,float b,float a){
        return ((int)(a*255)<<24)|(((int)(r*255)&255)<<16)|(((int)(g*255)&255)<<8)|((int)(b*255)&255);
    }
    static int abgr(int argb){
        return (argb & 0xff00ff00) | ((argb & 255)<<16) | ((argb>>>16)&255);
    }
    static int rgba(float r,float g,float b,float a){
        return ((int)(r*255)&255)|(((int)(g*255)&255)<<8)|(((int)(b*255)&255)<<16)|((int)(a*255)<<24);
    }
    static int packNormal(float nx,float ny,float nz){
        return normal(nx)|(normal(ny)<<8)|(normal(nz)<<16);
    }
    private static int normal(float v){return (int)(Math.clamp(v,-1F,1F)*127F)&255;}
}
