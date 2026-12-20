package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.codex.blacklight.infection.TissueDigestion;
import com.codex.blacklight.infection.TissueEvolution;
import com.codex.blacklight.infection.TissueVitals;
import com.codex.blacklight.infection.TissueMorphogenesis.Bone;
import com.codex.blacklight.infection.TissueMorphogenesis.Box;
import com.codex.blacklight.infection.TissueMorphogenesis.V;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TissueBattleMeshTest {
    private static Class<?> nested(String name) throws Exception {
        return Class.forName(AuthoredInfectionParts.class.getName()+"$"+name);
    }
    private static Object make(String name,Class<?>[] types,Object... args) throws Exception {
        var ctor=nested(name).getDeclaredConstructor(types);
        ctor.setAccessible(true);
        return ctor.newInstance(args);
    }
    private static Object writer() throws Exception {
        return make("TriangleWriter",new Class<?>[0]);
    }
    private static Object triangle(Vector3f a,Vector3f b,Vector3f c) throws Exception {
        var normal=new Vector3f(0,0,1);
        var face=make("Face",new Class<?>[]{Vector3f[].class,float[].class,float[].class,Vector3f.class},
                new Vector3f[]{a,b,new Vector3f(16,16,0),c},
                new float[]{.25F,.75F,.75F,.25F},new float[]{0,0,.5F,.5F},normal);
        return make("Triangle",new Class<?>[]{Vector3f.class,Vector3f.class,Vector3f.class,Vector3f.class,int.class,nested("Face")},
                a,b,c,normal,0x123456,face);
    }
    @Test void emittedCornersKeepSourceUVsLightAndMirroredNormals() throws Exception {
        var a=new Vector3f();var b=new Vector3f(16,0,0);var c=new Vector3f(0,16,0);
        Object face=triangle(a,b,c),writer=writer();
        var emit=nested("TriangleWriter").getDeclaredMethod("emit",nested("Triangle"),PoseStack.Pose.class,
                VertexConsumer.class,int.class,int.class,int.class,boolean.class,float.class,float.class);
        emit.setAccessible(true);
        var data=new ArrayList<Object[]>();
        var sink=(VertexConsumer)Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{VertexConsumer.class},(proxy,method,args)->{data.add(args);return null;});
        for(float scale:new float[]{-.75F,1.25F}){
            var pose=new PoseStack();
            pose.translate(1F,2F,3F);pose.scale(scale,2F,1.75F);
            var normal=new Vector3f(0,0,1);
            pose.last().normal().transform(normal);
            data.clear();
            emit.invoke(writer,face,pose.last(),sink,123,456,0x99123456,true,0F,0F);
            assertEquals(4,data.size());assertArrayEquals(data.get(2),data.get(3));
            for(int i=0;i<3;i++){
                Object[] v=data.get(i);
                assertEquals(i==1?1F+scale:1F,(float)v[0],1e-6F);
                assertEquals(i==2?4F:2F,(float)v[1],1e-6F);
                assertEquals(3F,(float)v[2],1e-6F);
                assertEquals(18/255F,(float)v[3]);assertEquals(52/255F,(float)v[4]);
                assertEquals(86/255F,(float)v[5]);assertEquals(153/255F,(float)v[6]);
                assertEquals(i==1?.75F:.25F,v[v.length-7]);assertEquals(i==2?.5F:0F,v[v.length-6]);
                assertEquals(456,v[v.length-5]);assertEquals(123,v[v.length-4]);
                assertEquals(normal.z,(float)v[v.length-1],1e-6F);
            }
        }
        assertEquals(new Vector3f(16,0,0),b);
    }

    @Test void grownSkinUsesTheRestPoseForTextureAndWoundCoverage() throws Exception {
        var source=triangle(new Vector3f(),new Vector3f(16,0,0),new Vector3f(0,16,0));
        var cube=new ModelPart.Cube(0,0,0,0,0,1,1,1,0,0,0,false,16,16,java.util.EnumSet.allOf(net.minecraft.core.Direction.class));
        var grow=nested("TriangleWriter").getDeclaredMethod("grow",nested("Triangle"),ModelPart.Cube.class,float.class);
        grow.setAccessible(true);
        var grown=grow.invoke(writer(),source,cube,.25F);
        Object[] coords=new Object[3];
        for(int i=0;i<3;i++){
            var uv=nested("Triangle").getDeclaredMethod("uv"+(char)('A'+i));
            uv.setAccessible(true);
            coords[i]=uv.invoke(source);
            assertNotNull(coords[i]);
            assertSame(coords[i],uv.invoke(grown));
        }
        var uv=nested("UV");
        var inside=AuthoredInfectionParts.class.getDeclaredMethod("inside",float.class,float.class,uv,uv,uv);
        inside.setAccessible(true);
        assertEquals(true,inside.invoke(null,.375F,.125F,coords[0],coords[1],coords[2]));
        assertEquals(false,inside.invoke(null,.7F,.4F,coords[0],coords[1],coords[2]));
    }

    @Test void sharedGeometryKeepsPerActorStateSeparate() throws Exception {
        var builder=make("GeometryBuilder",new Class<?>[0]);
        var finish=nested("GeometryBuilder").getDeclaredMethod("finish");
        finish.setAccessible(true);
        var geometry=finish.invoke(builder);
        var args=new Class<?>[]{nested("Geometry")};
        var first=(AuthoredInfectionParts.Binding)make("Binding",args,geometry);
        var second=(AuthoredInfectionParts.Binding)make("Binding",args,geometry);
        assertSame(first.wounds(),second.wounds());
        assertThrows(UnsupportedOperationException.class,()->first.wounds().add(new AuthoredInfectionParts.Wound(0,0,1,1)));
        first.evolution(24000L,.5F);
        assertEquals(0L,second.age());
        // Geometry and bindings never retain writable draw scratch. Nested passes need
        // distinct arrays even if a callback re-enters the same model.
        var type = AuthoredInfectionParts.TriangleWriter.class;
        for (var member : AuthoredInfectionParts.Binding.class.getDeclaredFields())
            assertNotEquals(type, member.getType(), "writer cannot outlive its pass");
        try (var one = AuthoredInfectionParts.TriangleWriter.acquire();
             var two = AuthoredInfectionParts.TriangleWriter.acquire()) {
            one.ensureCapacity(12);
            two.ensureCapacity(12);
            for (var name : new String[]{"local","posed","position","normal"}) {
                var field = type.getDeclaredField(name);
                field.setAccessible(true);
                assertNotSame(field.get(one), field.get(two), name);
            }
        }
        for(var name:new String[]{"pending","remodelBuf","vitalFields","replacedCubes"}){
            var field=AuthoredInfectionParts.Binding.class.getDeclaredField(name);
            field.setAccessible(true);
            assertNotSame(field.get(first),field.get(second),name);
        }
    }

    private static Object growthFace(Vector3f a,Vector3f b,Vector3f c,int color) throws Exception {
        var normal=new Vector3f(b).sub(a).cross(new Vector3f(c).sub(a)).normalize();
        return make("Triangle",new Class<?>[]{Vector3f.class,Vector3f.class,Vector3f.class,Vector3f.class,int.class,nested("Face")},
                a,b,c,normal,color,null);
    }

    // Compare each real triangle corner with the single-face path, including its packed
    // colour, UVs, overlay, light and normal. The only allowed difference is padding.
    private static int compareGrowth(float amount,int secondColor,float bend,boolean animate) throws Exception {
        var cube=new ModelPart.Cube(0,0,0,0,0,8,8,8,0,0,0,false,16,16,java.util.EnumSet.allOf(net.minecraft.core.Direction.class));
        var a=new Vector3f(-4,-4,12);var b=new Vector3f(12,-4,12);
        var c=new Vector3f(12,12,12);var d=new Vector3f(-4,12,12+bend);
        var source=java.util.List.of(growthFace(a,b,c,0x6b0e18),growthFace(new Vector3f(a),new Vector3f(c),d,secondColor));
        var bake=nested("GrowthMesh").getDeclaredMethod("bake",java.util.List.class);
        bake.setAccessible(true);
        Object mesh=bake.invoke(null,source);
        var points=nested("GrowthMesh").getDeclaredMethod("points");
        points.setAccessible(true);
        assertEquals(4,((Vector3f[])points.invoke(mesh)).length);
        var actor=new AuthoredInfectionParts.Binding();
        var pose=new PoseStack();
        pose.translate(2F,-3F,1F);pose.scale(-1.5F,1F,.75F);
        var bone=new Bone("body",0,new Box(new V(0,0,0),new V(8,8,8)),new V(0,-1,0),
                new V(0,0,-1),new V(1,0,0),new V(4,4,4));
        if(animate){
            actor.evolution(96000,.2F);
            var state=new net.minecraft.nbt.CompoundTag();
            state.putString("Route","AIR");state.putBoolean("Working",true);
            actor.digestion(new TissueDigestion.Profile(1,1,1,1,1,1,0),state,25F);
            actor.vitals(new TissueVitals.Profile(0,2,0,0,0,1,0,0),state,38F);
        }
        var pending=make("Binding$Pending",new Class<?>[]{PoseStack.Pose.class,int.class,int.class,int.class},
                pose.last(),123,456,0x99ffffff);
        var vertices=new ArrayList<Object[]>();
        var sink=(VertexConsumer)Proxy.newProxyInstance(VertexConsumer.class.getClassLoader(),
                new Class<?>[]{VertexConsumer.class},(proxy,method,args)->{vertices.add(args);return null;});
        var draw=nested("TriangleWriter").getDeclaredMethod("drawGrowth",nested("GrowthMesh"),ModelPart.Cube.class,
                float.class,AuthoredInfectionParts.Binding.class,Bone.class,nested("Binding$Pending"),VertexConsumer.class,float.class,float.class);
        draw.setAccessible(true);
        draw.invoke(writer(),mesh,cube,amount,actor,bone,pending,sink,.65F,.4F);
        var actual=new ArrayList<>(vertices);
        assertTrue(actual.size()==4||actual.size()==8);
        vertices.clear();
        var grow=nested("TriangleWriter").getDeclaredMethod("grow",nested("Triangle"),ModelPart.Cube.class,float.class);
        var develop=AuthoredInfectionParts.class.getDeclaredMethod("develop",nested("Triangle"),Bone.class,TissueEvolution.State.class);
        var remodel=AuthoredInfectionParts.Binding.class.getDeclaredMethod("remodel",nested("Triangle"),Bone.class);
        var emit=nested("TriangleWriter").getDeclaredMethod("emit",nested("Triangle"),PoseStack.Pose.class,
                VertexConsumer.class,int.class,int.class,int.class,boolean.class,float.class,float.class);
        for(var method:java.util.List.of(grow,develop,remodel,emit))method.setAccessible(true);
        var reference=writer();
        for(Object t:source){
            var grown=grow.invoke(reference,t,cube,amount);
            var developed=develop.invoke(null,grown,bone,actor.development());
            emit.invoke(reference,remodel.invoke(actor,developed,bone),pose.last(),sink,123,456,0x99ffffff,false,.65F,.4F);
        }
        int[] map=actual.size()==4?new int[]{0,1,2,2,0,2,3,3}:new int[]{0,1,2,3,4,5,6,7};
        for(int i=0;i<8;i++)assertArrayEquals(vertices.get(i),actual.get(map[i]),"corner "+i);
        assertEquals(new Vector3f(-4,-4,12),a);
        return actual.size();
    }

    @Test void flatGrowthUsesOneQuadEvenWhenMirroredOrPartiallyGrown() throws Exception {
        assertEquals(4,compareGrowth(1F,0x6b0e18,0,false));
        assertEquals(4,compareGrowth(.5F,0x6b0e18,0,false));
    }
    @Test void creasesAndEmissiveBoundariesStaySplit() throws Exception {
        assertEquals(8,compareGrowth(.65F,0x6b0e18,3F,false));
        assertEquals(8,compareGrowth(.5F,0xdc2232,0,false));
    }
    @Test void evolvedBreathingAndDigestionMatchIndividualFaces() throws Exception {
        compareGrowth(.62F,0x6b0e18,0,true);
        assertEquals(8,compareGrowth(.7F,0x6b0e18,4F,true));
    }

    @Test void packagedBlueprintRetainsParentPivotsAndShapeKeys() throws Exception {
        var parse=AnatomicalTissue.class.getDeclaredMethod("authoredRegions",com.google.gson.JsonObject.class,boolean.class);
        parse.setAccessible(true);
        var file=java.nio.file.Path.of("src/main/resources/assets/blacklight/tissue_blueprints/cow.json");
        var json=com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(file)).getAsJsonObject();
        for(boolean mirror:new boolean[]{false,true}){
            var specs=(java.util.List<?>)parse.invoke(null,json,mirror);
            assertEquals(json.getAsJsonArray("regions").size(),specs.size());
            int parents=0;
            for(int i=0;i<specs.size();i++){
                var input=json.getAsJsonArray("regions").get(i).getAsJsonObject();
                var spec=(ProceduralTissueBlueprint.RegionSpec)specs.get(i);
                var region=spec.data();
                assertEquals(input.get("part").getAsString(),region.part());
                assertEquals(input.getAsJsonArray("meshes").size(),region.meshes().size());
                for(int j=0;j<region.meshes().size();j++){
                    var raw=input.getAsJsonArray("meshes").get(j).getAsJsonObject();
                    var m=region.meshes().get(j);
                    assertEquals(raw.getAsJsonArray("stages").size(),m.stages().length);
                    assertEquals(raw.getAsJsonArray("faces").size(),m.faces().length);
                    boolean hasParent=raw.has("parentPivot")||raw.has("parentPivots");
                    assertEquals(hasParent,spec.parents().containsKey(m));
                    if(hasParent){
                        // A keyed parent track overrides the static fallback on the same mesh.
                        var track=raw.getAsJsonArray("parentPivots");
                        var expected=spec.parents().get(m);
                        assertEquals(track==null?3:track.size(),expected.length);
                        for(int key=0;key<expected.length;key++){
                            var p=track==null?raw.getAsJsonArray("parentPivot"):track.get(key).getAsJsonArray();
                            for(int v=0;v<3;v++)assertEquals(p.get(v).getAsFloat(),expected[key][v]);
                        }
                        parents++;
                    }
                }
            }
            assertTrue(parents>0);
            if(!mirror){
                // The second pass also exercises files that supply only a static parent.
                for(var r:json.getAsJsonArray("regions"))for(var item:r.getAsJsonObject().getAsJsonArray("meshes")){
                    var mesh=item.getAsJsonObject();
                    if(mesh.has("parentPivot"))mesh.remove("parentPivots");
                }
            }
        }
    }

    @Test void nestedGlowLayersLeaseSeparateStorageAndForgetPreviousOwners() throws Exception {
        var cl=Class.forName(InfectedMorphology.class.getName()+"$GlowMesh");
        var ctor=cl.getDeclaredConstructor();
        var release=cl.getDeclaredMethod("release");
        var vertex=cl.getDeclaredMethod("addVertex",float.class,float.class,float.class);
        var data=cl.getDeclaredField("f");
        var owners=cl.getDeclaredField("owners");
        ctor.setAccessible(true);release.setAccessible(true);vertex.setAccessible(true);
        data.setAccessible(true);owners.setAccessible(true);
        Object first=ctor.newInstance(),nested=ctor.newInstance(),next=ctor.newInstance();
        try{
            for(int i=0;i<520;i++)vertex.invoke(first,1F,2F,3F);
            vertex.invoke(nested,4F,5F,6F);
            var coords=(float[])data.get(first);
            var refs=(Object[])owners.get(first);
            assertNotSame(coords,data.get(nested));
            coords[3]=.75F;refs[0]=first;refs[519]=nested;
            release.invoke(first);
            assertNull(data.get(first));assertNull(refs[0]);assertNull(refs[519]);
            vertex.invoke(next,9F,8F,7F);
            assertSame(coords,data.get(next));
            assertArrayEquals(new float[]{9,8,7,0,0,0,1,0},java.util.Arrays.copyOf(coords,8));
            assertEquals(4F,((float[])data.get(nested))[0]);
        }finally{
            release.invoke(first);release.invoke(nested);release.invoke(next);
        }
    }

    @Test void glowReplayKeepsPackedAlphaUvsNormalsAndFullBrightness() throws Exception {
        var cl=Class.forName(InfectedMorphology.class.getName()+"$GlowMesh");
        var ctor=cl.getDeclaredConstructor();
        var vertex=cl.getDeclaredMethod("addVertex",float.class,float.class,float.class,int.class,
                float.class,float.class,int.class,int.class,float.class,float.class,float.class);
        var replay=cl.getDeclaredMethod("replay",VertexConsumer.class,float.class);
        var release=cl.getDeclaredMethod("release");
        ctor.setAccessible(true);vertex.setAccessible(true);replay.setAccessible(true);release.setAccessible(true);
        var mesh=ctor.newInstance();
        var emitted=new ArrayList<Object[]>();
        var sink=(VertexConsumer)Proxy.newProxyInstance(VertexConsumer.class.getClassLoader(),
                new Class<?>[]{VertexConsumer.class},(proxy,method,args)->{emitted.add(args);return null;});
        try{
            for(int i=0;i<4;i++)vertex.invoke(mesh,(float)i,2F,3F,0x99402010,.125F,.875F,45,67,-1F,0F,0F);
            replay.invoke(mesh,sink,.5F);
            assertEquals(4,emitted.size());
            for(int i=0;i<4;i++){
                var v=emitted.get(i);
                assertEquals((float)i,v[0]);
                assertEquals(32/255F,v[3]);assertEquals(16/255F,v[4]);
                assertEquals(8/255F,v[5]);assertEquals(153/255F,v[6]);
                assertEquals(.125F,v[v.length-7]);assertEquals(.875F,v[v.length-6]);
                assertEquals(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,v[v.length-5]);
                assertEquals(net.minecraft.client.renderer.LightTexture.FULL_BRIGHT,v[v.length-4]);
                assertEquals(-1F,v[v.length-3]);
            }
        }finally{release.invoke(mesh);}
    }

    @Test void nestedActorsDoNotShareGrowthVectorsOrMutateBakedGeometry() throws Exception {
        Object first=writer(),second=writer();
        var a=new Vector3f(-4,0,0);
        var face=triangle(a,new Vector3f(16,0,0),new Vector3f(0,16,0));
        var cube=new ModelPart.Cube(0,0,0,0,0,1,1,1,0,0,0,false,16,16,java.util.EnumSet.allOf(net.minecraft.core.Direction.class));
        var grow=nested("TriangleWriter").getDeclaredMethod("grow",nested("Triangle"),ModelPart.Cube.class,float.class);
        var corner=nested("Triangle").getDeclaredMethod("a");
        grow.setAccessible(true);corner.setAccessible(true);
        var half=grow.invoke(first,face,cube,.5F);
        var quarter=grow.invoke(second,face,cube,.25F);
        assertEquals(new Vector3f(-2,0,0),corner.invoke(half));
        assertEquals(new Vector3f(-1,0,0),corner.invoke(quarter));
        assertEquals(new Vector3f(-4,0,0),a);
        assertSame(face,grow.invoke(first,face,cube,1F));
    }

    @Test void surfaceSharesPositionsWithoutMergingUvSeamsOrBorrowingTheNextNormal() throws Exception {
        var a=new Vector3f();var b=new Vector3f(16,0,0);var c=new Vector3f(0,16,0);
        var source=java.util.List.of(triangle(a,b,c),triangle(b,a,c));
        var bake=nested("GrowthMesh").getDeclaredMethod("bake",java.util.List.class);
        bake.setAccessible(true);
        var mesh=bake.invoke(null,source);
        var actor=new AuthoredInfectionParts.Binding();
        var pose=new PoseStack();
        pose.translate(3F,1F,0F);
        pose.scale(-1F,2F,1F);
        var vertices=new ArrayList<Object[]>();
        var sink=(VertexConsumer)Proxy.newProxyInstance(VertexConsumer.class.getClassLoader(),
                new Class<?>[]{VertexConsumer.class},(proxy,method,args)->{vertices.add(args);return null;});
        var draw=nested("TriangleWriter").getDeclaredMethod("drawSkin",nested("GrowthMesh"),
                AuthoredInfectionParts.Binding.class,Bone.class,PoseStack.Pose.class,VertexConsumer.class,
                int.class,int.class,int.class);
        draw.setAccessible(true);
        var emit=nested("TriangleWriter").getDeclaredMethod("emit",nested("Triangle"),PoseStack.Pose.class,
                VertexConsumer.class,int.class,int.class,int.class,boolean.class,float.class,float.class);
        emit.setAccessible(true);
        var writer=writer();
        for(var face:source)emit.invoke(writer,face,pose.last(),sink,157,35,0x8fcad321,true,0F,0F);
        var expected=java.util.List.copyOf(vertices);
        vertices.clear();
        draw.invoke(writer,mesh,actor,null,pose.last(),sink,157,35,0x8fcad321);
        assertEquals(8,vertices.size());
        for(int i=0;i<vertices.size();i++)assertArrayEquals(expected.get(i),vertices.get(i));
        assertEquals(vertices.get(0)[0],vertices.get(5)[0]);
        assertNotEquals(vertices.get(0)[7],vertices.get(5)[7]);
        assertEquals(new Vector3f(16,0,0),b);
    }
}
