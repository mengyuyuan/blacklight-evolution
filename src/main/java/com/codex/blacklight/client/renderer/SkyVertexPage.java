package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Render-thread staging for the Forge 1.20 POSITION_TEX_COLOR format. The legacy
 * BufferBuilder re-selects its format element after every attribute. Submit pages
 * of whole quads through Forge's bulk API and keep the regular path for other layouts.
 */
final class SkyVertexPage {
    static final int VERTICES = 2048;
    private static final int STRIDE = 24;
    private static final boolean PACKED = supportsLayout();
    private final ByteBuffer page = ByteBuffer.allocate(VERTICES * STRIDE).order(ByteOrder.nativeOrder());
    private final Vector3f point = new Vector3f();

    private static boolean supportsLayout() {
        var f = DefaultVertexFormat.POSITION_TEX_COLOR;
        var elements = f.getElements();
        return ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN && f.getVertexSize() == STRIDE
                && elements.size() == 3 && elements.get(0) == DefaultVertexFormat.ELEMENT_POSITION
                && elements.get(1) == DefaultVertexFormat.ELEMENT_UV0
                && elements.get(2) == DefaultVertexFormat.ELEMENT_COLOR
                && f.getOffset(0) == 0 && f.getOffset(1) == 12 && f.getOffset(2) == 20;
    }

    void begin() { page.clear(); }

    void vertex(BufferBuilder builder, Matrix4f transform, float x, float y, float z, float u, float v, int argb) {
        if (!PACKED) {
            builder.vertex(transform,x,y,z).uv(u,v).color(argb).endVertex();
            return;
        }
        if (!page.hasRemaining()) submit(builder);
        transform.transformPosition(x,y,z,point);
        page.putFloat(point.x).putFloat(point.y).putFloat(point.z)
                .putFloat(u).putFloat(v).putInt(CrowdStream.abgr(argb));
    }

    void submit(BufferBuilder builder) {
        if (page.position() == 0) return;
        page.flip();
        builder.putBulkData(page);
        page.clear();
    }
}
