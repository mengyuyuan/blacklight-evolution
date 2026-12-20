package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TissueBoxMeshTest {
    private static final int[][] CORNERS={{0,4,6,2},{1,3,7,5},{0,1,5,4},{2,6,7,3},{0,2,3,1},{4,5,7,6}};

    @Test void packedAndVanillaSubmitIdenticalFaces() throws Exception {
        var stack = new PoseStack();
        stack.translate(-.341F,1.34F,22F);
        stack.scale(-1.02F,.82F,1.17F);
        var data = new ArrayList<Object[]>();
        VertexConsumer out=(VertexConsumer)Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{VertexConsumer.class},(proxy,method,args)->{data.add(args);return null;});
        var mesh = new TissueBoxMesh();
        var ctor = ShaderQuads.class.getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        var writer = (ShaderQuads)ctor.newInstance(null,null);
        var target=ShaderQuads.class.getDeclaredField("target");target.setAccessible(true);target.set(writer,out);
        var active=ShaderQuads.class.getDeclaredField("active");active.setAccessible(true);
        var storage=ShaderQuads.class.getDeclaredField("page");storage.setAccessible(true);
        var used=ShaderQuads.class.getDeclaredField("used");used.setAccessible(true);
        int[] raw=(int[])storage.get(writer);
        assertNull(active.get(null));
        for(boolean cull : new boolean[]{false,true})for(int rgb : new int[]{0x123456,0xff3528,0x77606a}) {
            mesh.cull=cull;
            data.clear();
            mesh.draw(stack.last(),out,123,456,153,3,4,5,2,4,6,.15F,.29F,-.35F,rgb);
            assertFalse(data.isEmpty());
            int start=used.getInt(writer);
            try {
                active.set(null,writer);
                mesh.draw(stack.last(),out,123,456,153,3,4,5,2,4,6,.15F,.29F,-.35F,rgb);
            } finally {
                active.set(null,null);
            }
            assertEquals(start+data.size(),used.getInt(writer));
            int i=start*9;
            for(var v:data) {
                for(int axis=0;axis<3;axis++)assertEquals(Float.floatToRawIntBits((float)v[axis]),raw[i++]);
                assertEquals(CrowdStream.rgba((float)v[3],(float)v[4],(float)v[5],(float)v[6]),raw[i++]);
                int end=v.length;
                assertEquals(Float.floatToRawIntBits((float)v[end-7]),raw[i++]);
                assertEquals(Float.floatToRawIntBits((float)v[end-6]),raw[i++]);
                assertEquals((int)v[end-5],raw[i++]);assertEquals((int)v[end-4],raw[i++]);
                assertEquals(CrowdStream.packNormal((float)v[end-3],(float)v[end-2],(float)v[end-1]),raw[i++]);
            }
        }
    }

    @Test void keepsWindingPositionsNormalsAndColorsUnderMirroring(){
        var stack=new PoseStack();
        stack.translate(.6F,-.8F,1F);
        stack.scale(-.73F,1.27F,.86F);
        var model=stack.last();
        var before=new org.joml.Matrix4f(model.pose());
        var data=new ArrayList<Object[]>();
        VertexConsumer out=(VertexConsumer)Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{VertexConsumer.class},(proxy,method,args)->{data.add(args);return null;});
        var mesh=new TissueBoxMesh();
        for(float factor:new float[]{1,0,-1}){
            data.clear();
            mesh.draw(model,out,123,456,153,3,4,5,2,4,6,.15F*factor,.29F*factor,-.35F*factor,0x123456);
            assertSame(model,stack.last());
            assertEquals(before,model.pose());
            assertEquals(24,data.size());
            stack.pushPose();
            stack.translate(3F,4F,5F);
            stack.mulPose(new Quaternionf().rotationYXZ(.29F*factor,.15F*factor,-.35F*factor));
            for(int f=0;f<6;f++){
                var n=new Vector3f().setComponent(f/2,f%2==0?-1F:1F);
                stack.last().normal().transform(n);
                for(int i=0;i<4;i++){
                    int c=CORNERS[f][i];
                    var p=stack.last().pose().transformPosition((c&1)==0?-1F:1F,(c&2)==0?-2F:2F,(c&4)==0?-3F:3F,new Vector3f());
                    var v=data.get(f*4+i);
                    assertEquals(p.x,(float)v[0],1e-5F);
                    assertEquals(p.y,(float)v[1],1e-5F);
                    assertEquals(p.z,(float)v[2],1e-5F);
                    assertEquals(n.x,(float)v[v.length-3],1e-5F);
                    assertEquals(n.y,(float)v[v.length-2],1e-5F);
                    assertEquals(n.z,(float)v[v.length-1],1e-5F);
                    assertEquals(123,v[v.length-5]);
                    assertEquals(456,v[v.length-4]);
                    assertEquals(18/255F,(float)v[3]);
                    assertEquals(52/255F,(float)v[4]);
                    assertEquals(86/255F,(float)v[5]);
                    assertEquals(153/255F,(float)v[6]);
                }
            }
            stack.popPose();
        }
    }

    @Test void glowingEyesKeepConstantUvAndFullLight(){
        var mesh=new TissueBoxMesh();
        var data=new ArrayList<Object[]>();
        VertexConsumer out=(VertexConsumer)Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{VertexConsumer.class},(proxy,method,args)->{data.add(args);return null;});
        mesh.draw(new PoseStack().last(),out,0,1,255,0,0,0,.1F,.1F,.1F,0,0,0,0xff3528);
        assertEquals(24,data.size());
        for(var v:data){
            assertEquals(.016F,(float)v[v.length-7]);
            assertEquals(.016F,(float)v[v.length-6]);
            assertEquals(0xf000f0,v[v.length-4]);
        }
    }

    @Test void uvAtlasMatchesProceduralOffsetsAtEveryTileAndSize(){
        var mesh=new TissueBoxMesh();
        var pose=new PoseStack().last();
        var data=new ArrayList<Object[]>();
        VertexConsumer out=(VertexConsumer)Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{VertexConsumer.class},(proxy,method,args)->{data.add(args);return null;});
        int[] colors={0x221922,0x392f3f,0x9c756a,0x5f505e,0x77606a,0xd63747,0x701c31,0xe9cba9,0x75fff3};
        int[] tiles={0,0,0,1,1,2,2,3,0};
        for(int t=0;t<colors.length;t++)for(int n=1;n<=16;n++){
            int sx=n,sy=17-n,sz=n%16+1;
            int tile=tiles[t],rgb=colors[t];
            data.clear();
            mesh.draw(pose,out,0,1,255,0,0,0,sx/2.42F,sy/2.42F,sz/2.42F,0,0,0,rgb);
            assertEquals(24,data.size());
            for(int face=0;face<6;face++){
                int w=face<2?sz:sx,h=(face==2||face==3)?sz:sy;
                float x=(tile&1)*16+((rgb+face*5)&7)%(17-w);
                float y=(tile>>1)*16+((rgb/17+face*3)&7)%(17-h);
                for(int i=0;i<4;i++){
                    int corner=CORNERS[face][i];
                    var v=data.get(face*4+i);
                    float u=(x+((corner&(face<2?4:1))!=0?w-.02F:.02F))/32F;
                    // The vertical texture origin is at the top of the face.
                    float v0=(y+((corner&(face==2||face==3?4:2))!=0?.02F:h-.02F))/32F;
                    assertEquals(rgb==0x75fff3?.016F:u,(float)v[v.length-7]);
                    assertEquals(rgb==0x75fff3?.016F:v0,(float)v[v.length-6]);
                }
            }
        }
    }
}
