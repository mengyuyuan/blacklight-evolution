package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.nio.ByteOrder;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SkyVertexPageTest {
    @Test
    void bulkStreamMatchesTheVanillaBuilderAcrossPageAndDrawBoundaries() {
        var page=new SkyVertexPage();
        var reference=new BufferBuilder(65536);
        var packed=new BufferBuilder(65536);
        var transform=new Matrix4f().translate(2.75F,-1.5F,3F).rotateXYZ(.2F,1.54F,-.17F);
        for (int n : new int[]{SkyVertexPage.VERTICES+8,4,SkyVertexPage.VERTICES}) {
            page.begin();
            packed.begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_TEX_COLOR);
            reference.begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_TEX_COLOR);
            for (int i=0;i<n;i++) {
                float x=(i%17-7)*.91F, y=(i%13)*4.11F, z=(i%23-15)*.32F;
                float u=i%2, v=(i%4)*.25F;
                int tint=i*0x1c1906bd;
                page.vertex(packed,transform,x,y,z,u,v,tint);
                reference.vertex(transform,x,y,z).uv(u,v).color(tint).endVertex();
            }
            page.submit(packed);
            page.submit(packed);
            var a=reference.end();
            var b=packed.end();
            try {
                var expected=a.vertexBuffer().order(ByteOrder.nativeOrder());
                var actual=b.vertexBuffer().order(ByteOrder.nativeOrder());
                assertEquals(24*n,actual.remaining());
                for (int i=0;i<n;i++) {
                    for (int k=0;k<3;k++) assertEquals(expected.getFloat(),actual.getFloat(),.00002F);
                    assertEquals(expected.getFloat(),actual.getFloat());
                    assertEquals(expected.getFloat(),actual.getFloat());
                    assertEquals(expected.getInt(),actual.getInt());
                }
            } finally {
                a.release();
                b.release();
            }
        }
    }
}
