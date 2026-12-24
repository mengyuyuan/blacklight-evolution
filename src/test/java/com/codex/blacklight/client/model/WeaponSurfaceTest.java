package com.codex.blacklight.client.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.lang.reflect.Proxy;
import java.util.Map;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Compare the submitted vertices to each authored triangle, independent of baked indices. */
class WeaponSurfaceTest {
    private static Object field(Object value, String name) throws ReflectiveOperationException {
        var f=value.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(value);
    }

    @Test void combinedDeformationMatchesIndependentPositionAndNormalSamples() {
        var shape=new com.codex.blacklight.combat.WeaponAttackScales.Shape(.85F,1.2F,.44F,1.9F,.55F,1.3F);
        var terms=new float[10];
        for(float y:new float[]{-.4F,0,.15F,.28F,.295F,.3F,.36F,.38F,.4F,.75F}){
            var point=new Vector3f(-.33F,y,.24F);
            var expected=shape.point(new Vector3f(point));
            var direction=new Vector3f(.9F,.54F,-.35F);
            var normal=shape.normal(point.x,y,point.z,new Vector3f(direction));
            shape.pointAndNormalTerms(point,terms,5);
            assertEquals(expected,point);
            assertEquals(normal,com.codex.blacklight.combat.WeaponAttackScales.Shape.normal(terms,5,direction));
        }
    }

    @Test void preservesTriangleWindingNormalsAndBothMaterials() throws Exception {
        PoseStack stack=new PoseStack();
        stack.translate(1.25,-.32,.71);
        stack.mulPose(new org.joml.Quaternionf().rotateXYZ(.52F,.04F,-.32F));
        stack.scale(.8F,1.1F,.9F);
        for(String asset : new String[]{"claw_blender","form_blade","form_whipfist","form_hammerfists",
                "form_muscle_mass","form_tendrils"}) {
            var model=new ClawArmModel(asset);
            boolean textured=(boolean)field(model,"textured");
            var joints=(Map<?,?>)field(model,"joints");
            assertFalse(joints.isEmpty(),asset);
            for(var joint : joints.entrySet()) for(boolean glow : new boolean[]{false,true}) {
                String name=(String)joint.getKey();
                var all=(Object[])joint.getValue();
                var pass=new java.util.ArrayList<Object>();
                for(Object face:all) if ((boolean)field(face,"emissive")==glow) pass.add(face);
                // Liquid motion samples only vertices referenced by this material.
                // Contact and whip masks still use the original joint-local face ID.
                assertEquals(!pass.isEmpty(),model.hasFaces(name,glow));
                var mesh=((Map<?,?>)field(model,"rest")).get(name);
                var batch=field(mesh,glow?"glow":"solid");
                var faceIds=(int[])field(batch,"faceIds");
                var vertexIds=(int[])field(batch,"vertexIds");
                var at=(int[])field(batch,"at");
                var referenced=new java.util.BitSet();
                assertEquals(pass.size(),faceIds.length);
                for(int f=0;f<pass.size();f++){
                    assertSame(pass.get(f),all[faceIds[f]]);
                    var ids=(int[])field(pass.get(f),"vertices");
                    for(int i=0;i<3;i++){
                        assertEquals(ids[i],vertexIds[at[f*3+i]/3]);
                        referenced.set(ids[i]);
                    }
                }
                assertEquals(referenced.cardinality(),vertexIds.length);
                float length=name.startsWith("Arm")?1F:1.23F;
                int[] count={0};
                var sink=(VertexConsumer)Proxy.newProxyInstance(getClass().getClassLoader(),
                        new Class<?>[]{VertexConsumer.class},(proxy, method, args) -> {
                            if(method.getReturnType()==boolean.class) return false;
                            if(method.getReturnType()!=void.class) return proxy;
                            int v=Math.min(2,count[0]%4);
                            Object face=pass.get(count[0]++/4);
                            var p=((float[][])field(face,"points"))[v];
                            float y=p[1]>.30F?.30F+(p[1]-.30F)*length:p[1];
                            var expected=stack.last().pose().transformPosition(new Vector3f(p[0],y,p[2]));
                            assertVertex(expected,args,0);
                            int color=textured?0xFFFFFFFF:(int)field(face,"color");
                            float[] rgba={((color>>>16)&255)/255F,((color>>>8)&255)/255F,(color&255)/255F,(color>>>24)/255F};
                            for(int i=0;i<4;i++)assertEquals(rgba[i],(float)args[3+i]);
                            int tex=7;
                            var uv=((float[][])field(face,"uv"))[v];
                            assertEquals(textured?uv[0]:.5F,(float)args[tex]);
                            assertEquals(textured?uv[1]:.5F,(float)args[tex+1]);
                            assertEquals(13,(int)args[tex+2]);
                            assertEquals(glow?0xF000F0:31,(int)args[tex+3]);
                            expected.set(((float[][])field(face,"normals"))[v]);
                            stack.last().normal().transform(expected);
                            assertVertex(expected,args,tex+4);
                            return null;
                        });
                model.renderJoint(name,stack,sink,31,13,1,length,null,Float.POSITIVE_INFINITY,null,null,0,glow);
                assertEquals(pass.size()*4,count[0],asset+" "+name);
            }
        }
    }

    private static void assertVertex(Vector3f expected,Object[] args,int at) {
        assertEquals(expected.x,(float)args[at],.000001F);
        assertEquals(expected.y,(float)args[at+1],.000001F);
        assertEquals(expected.z,(float)args[at+2],.000001F);
    }
}
