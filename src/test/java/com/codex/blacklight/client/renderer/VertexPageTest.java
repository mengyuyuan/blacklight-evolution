package com.codex.blacklight.client.renderer;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VertexPageTest {
    @Test void growthAndProjectionPreserveAttributesAndBoneOwnership() {
        var page = VertexPage.acquire();
        try {
            var inverse = new Matrix4f().translate(.16F, .36F, -.25F).rotateXYZ(.14F, -.1F, .24F);
            var normals = new Matrix3f(inverse);
            var origin = new Vec3(6_000_000, 73, -123.312);
            var scratch = new Vector3f();
            Object key = new Object(), owner = new Object();
            for (int i = 0; i < 1100; i++) {
                page.add((i & 1) == 0 ? key : null, i * .11f, i * -.02f, i * .05f,
                        i * .03f, i * .002f, i * -.01f, i * .001f, 1 - i * .001f, -i, i + 50, 520 + i);
            }
            assertTrue(page.bound());
            assertEquals(1100, page.size());
            for (int i = 0; i < page.size(); i++) {
                var v = page.original(null, i);
                assertSame((i & 1) == 0 ? key : null, v.key);
                assertSame(v.key, page.owner(i));
                assertEquals(new Vec3(i * .11f, i * -.02f, i * .05f), v.p);
                assertEquals(new Vec3(i * .03f, i * .002f, i * -.01f), v.n);
                var w = page.project(null, i, owner, inverse, normals, origin, scratch);
                assertNotNull(w);
                assertSame(owner, w.key);
                assertEquals(new Vec3(inverse.transformPosition(v.p.toVector3f())).add(origin), w.p);
                assertEquals(new Vec3(normals.transform(v.n.toVector3f())).normalize(), w.n);
                assertEquals(i * .001f, w.u);
                assertEquals(1 - i * .001f, w.v);
                assertEquals(-i, w.color);
                assertEquals(i + 50, w.overlay);
                assertEquals(i + 520, w.light);
            }
        } finally {
            page.release();
        }
    }

    @Test void invalidDataAndNestedRenderingDoNotLeakBones() {
        var outer = VertexPage.acquire();
        var inner = VertexPage.acquire();
        try {
            assertNotSame(outer, inner);
            Object key = new Object();
            for (float x : new float[]{Float.NaN, 257, Float.POSITIVE_INFINITY}) {
                outer.add(key, x, 0, 0, 0, 1, 0, 0, 0, -1, 0, 15);
                assertNull(outer.project(null, outer.size() - 1, key, new Matrix4f(),
                        new Matrix3f(), Vec3.ZERO, new Vector3f()));
            }
            assertEquals(0, inner.size());
            assertFalse(inner.bound());
            assertSame(key, outer.original(null, 1).key);
            outer.clear();
            assertFalse(outer.bound());
            assertNull(outer.owner(1));
            outer.add(null, 1, 2, 3, 1, 0, 0, 0, 0, -1, 0, 15);
            assertEquals(1, outer.size());
            assertFalse(outer.bound());
            assertNull(outer.owner(0));
        } finally {
            inner.release();
            outer.release();
        }
    }

    @Test void indexedPoseMatchesTheFullCaptureAfterSourcePagesReturnToThePool(){
        var origin=new Vec3(20_000_000,45,-152.25);
        var inverse=new Matrix4f().rotateXYZ(.42F,-.4F,.02F).translate(.5F,.25F,.98F);
        var normal=new Matrix3f(inverse).scale(.4F,.6F,.88F);
        var pose=new VertexPage.NativePose();
        var refs=new java.util.ArrayList<AdaptiveRagdoll.Vertex>();
        var aliases=new java.util.IdentityHashMap<Object,Object>();
        Object whole=new Object(),bone=new Object(),owner=new Object();
        aliases.put(bone,owner);
        pose.reset(4096,inverse,normal,origin);
        var r=new java.util.Random(5976);
        for(int layer=0;layer<4;layer++){
            var page=VertexPage.acquire();
            try{
                for(int i=0;i<1024;i++){
                    Object key=i%11==0?whole:bone;
                    page.add(key,r.nextFloat(),r.nextFloat(),r.nextFloat(),i%3==0?0:r.nextFloat(),
                            i%3==0?0:r.nextFloat(),i%3==0?0:r.nextFloat(),
                            r.nextFloat(),r.nextFloat(),r.nextInt(),r.nextInt(),r.nextInt());
                    refs.add(page.project(null,i,aliases.getOrDefault(key,key),inverse,normal,origin,new Vector3f()));
                }
                assertTrue(pose.append(page,null,true,aliases,whole));
            }finally{page.release();}
        }
        assertEquals(refs.size(),pose.size());
        for(int i=0;i<refs.size();i++){
            var expected=refs.get(i);
            var v=pose.get(i);
            assertEquals(expected.p,v.p);
            assertEquals(expected.n,v.n);
            assertSame(expected.key,v.key);
            assertEquals(expected.color,v.color);
            assertEquals(expected.overlay,v.overlay);
            assertEquals(expected.light,v.light);
            assertEquals(expected.u,v.u);
            assertEquals(expected.v,v.v);
        }
        pose.reset(1,inverse,normal,origin);
        assertTrue(pose.isEmpty());
        assertThrows(IndexOutOfBoundsException.class,()->pose.get(0));
        var page=VertexPage.acquire();
        try{
            page.add(null,0,0,0,0,0,0,0,0,0,0,0);
            assertTrue(page.unbound());
            assertFalse(page.bound());
            assertFalse(pose.append(page,null,true,aliases,whole));
            assertTrue(pose.append(page,null,false,aliases,whole));
            assertSame(whole,pose.get(0).key);
            page.clear();
            page.add(owner,Float.NaN,0,0,0,0,0,0,0,0,0,0);
            assertFalse(page.unbound());
            assertTrue(page.bound());
            assertFalse(pose.append(page,null,true,aliases,whole));
        }finally{page.release();}
    }
}
