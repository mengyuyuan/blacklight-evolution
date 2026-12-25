package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.core.Direction;
import java.lang.reflect.Proxy;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.cache.object.GeoVertex;
import software.bernie.geckolib.cache.object.GeoCube;
import software.bernie.geckolib.cache.object.GeoQuad;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CrowdDetailTest {
    private static boolean perspectiveFromIdentity(org.joml.Matrix4f pose,org.joml.Matrix4f projection){
        return CrowdDetail.ordinaryPerspective(pose,projection,CrowdDetail.eyeDepth(new org.joml.Matrix4f(),pose));
    }

    @Test void worldPoseDepthFollowsTheCameraOnEveryHeading(){
        var pose=new org.joml.Matrix4f();
        var view=new org.joml.Matrix4f();
        var composed=new org.joml.Matrix4f();
        for(int yaw=0;yaw<360;yaw+=45){
            for(int pitch:new int[]{-32,0,27,62}){
                view.rotationX((float)Math.toRadians(pitch)).rotateY((float)Math.toRadians(yaw));
                pose.set(view).invert().translate(2,1,-28).scale(1.15F);
                float depth=CrowdDetail.eyeDepth(view,pose);
                assertEquals(28F,depth,.0001F);
                assertEquals(-view.mul(pose,composed).m32(),depth,.0001F);
                assertTrue(CrowdSkin.small(depth,1.6F,1.07F,1080));
                pose.set(view).invert().translate(0,0,-11);
                assertFalse(CrowdSkin.small(CrowdDetail.eyeDepth(view,pose),1,1,1080));
                pose.set(view).invert().translate(0,0,28);
                assertFalse(CrowdSkin.small(CrowdDetail.eyeDepth(view,pose),1,1,1080));
            }
        }
    }

    @Test void southFacingCrowdIncludesCameraPitchAndTranslation(){
        var view=new org.joml.Matrix4f().rotationX((float)Math.toRadians(27)).rotateY((float)Math.PI);
        var pose=new org.joml.Matrix4f().translation(-1.06F,-16.62F,23);
        assertEquals(28.03847F,CrowdDetail.eyeDepth(view,pose),.001F);
        assertEquals(26.03847F,CrowdDetail.eyeDepth(view.m32(2),pose),.001F);
        assertFalse(CrowdDetail.small(Float.POSITIVE_INFINITY,1,1,1080));
        assertFalse(CrowdDetail.small(Float.NaN,1,1,1080));
    }

    @Test void extraShadowDetailTierLeavesSmallGroupsAlone(){
        assertFalse(BattleFrames.massed(false,64));
        assertFalse(BattleFrames.massed(false,95));
        assertTrue(BattleFrames.massed(false,96));
        assertTrue(BattleFrames.massed(true,80));
        assertFalse(BattleFrames.massed(true,79));
    }

    @Test void onlyAnOrdinaryParallelShadowCanUseLightSpaceNormals(){
        var pose=new org.joml.Matrix4f().translation(32,56,100);
        var p=new org.joml.Matrix4f().ortho(-30,30,-30,30,-100,100);
        assertTrue(CrowdDetail.sunlight(pose,p));
        assertFalse(CrowdDetail.sunlight(pose,new org.joml.Matrix4f().perspective(1F,1.6F,.05F,100)));
        assertFalse(CrowdDetail.sunlight(pose,new org.joml.Matrix4f(p).m20(.2F)));
        assertFalse(CrowdDetail.sunlight(pose,new org.joml.Matrix4f(p).m22(.01F)));
        assertFalse(CrowdDetail.sunlight(pose.scale(-1,1,1),p));
    }

    @Test void parallelSunlightDoesNotDependOnCameraPosition(){
        for(int sign:new int[]{1,-1}){
            var stack=new PoseStack();
            stack.translate(sign*40,sign*40,sign*40);
            var vertices=new ArrayList<Object[]>();
            var mesh=new TissueBoxMesh();
            mesh.sunlight=true;
            mesh.draw(stack.last(),capture(vertices),0,0,255,0,0,0,1,1,1,0,0,0,0xffffff);
            assertEquals(20,vertices.size());
            assertTrue(vertices.stream().allMatch(v->(float)v[10]>=0));
        }
    }

    @Test void fullSizePacksDoNotFillTheSourcePixelCache(){
        assertTrue(InfectedWoundTextures.keepSource(128,128));
        assertTrue(InfectedWoundTextures.keepSource(256,64));
        assertFalse(InfectedWoundTextures.keepSource(128,129));
        assertFalse(InfectedWoundTextures.keepSource(0,32));
        assertFalse(InfectedWoundTextures.keepSource(Integer.MAX_VALUE,2));
    }
    @Test void closeCullingRequiresARegularPerspectiveAndAnUnmirroredBody(){
        var model=new org.joml.Matrix4f().translation(0,0,-6);
        var perspective=new org.joml.Matrix4f().perspective(1F,1.6F,.05F,600F);
        assertTrue(perspectiveFromIdentity(model,perspective));
        assertFalse(perspectiveFromIdentity(model,new org.joml.Matrix4f().ortho(-20,20,-20,20,.05F,500)));
        assertFalse(perspectiveFromIdentity(new org.joml.Matrix4f(model).scale(-1,1,1),perspective));
        assertFalse(perspectiveFromIdentity(new org.joml.Matrix4f().translation(0,0,-2),perspective));
        assertFalse(perspectiveFromIdentity(model,new org.joml.Matrix4f(perspective).m20(.05F)));
    }

    @Test void tinyShadowFilterKeepsLongClawsAndInvalidGeometry(){
        assertTrue(TissueBoxMesh.tiny(.003F,1,1,1));
        assertFalse(TissueBoxMesh.tiny(.003F,1,1,5));
        assertFalse(TissueBoxMesh.tiny(.003F,5,1,1));
        assertFalse(TissueBoxMesh.tiny(.003F,1,5,1));
        assertFalse(TissueBoxMesh.tiny(.003F,1,0,1));
        assertFalse(TissueBoxMesh.tiny(Float.NaN,1,1,1));
        assertFalse(TissueBoxMesh.tiny(1,1,1,1));
    }
    @Test void mixedNativeBoneFallsBackWithoutWritingPartialGeometry(){
        var bone=new GeoBone(null,"body",false,0D,false,false);
        var points=new GeoVertex[]{new GeoVertex(0,0,0),new GeoVertex(1,0,0),new GeoVertex(1,1,0),new GeoVertex(0,1,0)};
        var faces=new GeoQuad[6];
        for(int i=0;i<6;i++)faces[i]=new GeoQuad(points,new org.joml.Vector3f(0,0,1),Direction.SOUTH);
        bone.getCubes().add(new GeoCube(faces,Vec3.ZERO,Vec3.ZERO,new Vec3(16,16,16),0,false));
        var stack=new PoseStack();
        var actual=new ArrayList<Object[]>();
        var solid=RigidGeoParts.bake(bone,null);
        assertTrue(solid.draw(stack.last(),capture(actual),12,1,1,1,1,false,false));
        assertEquals(24,actual.size());
        actual.clear();
        // A flat fin after a solid cube must send the entire bone back to GeckoLib.
        bone.getCubes().add(new GeoCube(faces,Vec3.ZERO,Vec3.ZERO,new Vec3(16,16,0),0,false));
        var mixed=RigidGeoParts.bake(bone,null);
        assertFalse(mixed.draw(stack.last(),capture(actual),12,1,1,1,1,false,false));
        assertTrue(actual.isEmpty());
    }

    @Test void sharedRigidCornersAreReposedForEveryPass(){
        var bone=new GeoBone(null,"test",false,0D,false,false);
        var points=new GeoVertex[]{new GeoVertex(0,0,0),new GeoVertex(1,0,0),new GeoVertex(1,1,0),new GeoVertex(0,1,0)};
        var faces=new GeoQuad[6];
        for(int i=0;i<6;i++)faces[i]=new GeoQuad(points,new org.joml.Vector3f(0,0,1),Direction.SOUTH);
        bone.getCubes().add(new GeoCube(faces,Vec3.ZERO,Vec3.ZERO,new Vec3(16,16,16),0,false));
        var mesh=RigidGeoParts.bake(bone,new RigidGeoParts.Mask(1,1,null));
        var stack=new PoseStack();
        for(int pass=0;pass<3;pass++){
            stack.translate(1,0,0);
            var actual=new ArrayList<Object[]>();
            assertTrue(mesh.draw(stack.last(),capture(actual),12,1,1,1,1,pass==1,false));
            assertEquals(24,actual.size());
            for(int i=0;i<6;i++){
                assertEquals(pass+1F,(float)actual.get(i*4)[0]);
                assertEquals(pass+2F,(float)actual.get(i*4+1)[0]);
                assertEquals(1F,(float)actual.get(i*4+2)[1]);
                assertEquals(1F,(float)actual.get(i*4+3)[10]);
            }
        }
        var empty=RigidGeoParts.bake(bone,new RigidGeoParts.Mask(2,2,new java.util.BitSet()));
        var vertices=new ArrayList<Object[]>();
        assertTrue(empty.draw(stack.last(),capture(vertices),12,1,1,1,1,true,false));
        assertTrue(vertices.isEmpty());
    }

    @Test void firstCrowdFrameDoesNotNeedToMissTheBudgetFirst(){
        var density=new BattleFrames.Density();
        for(int i=1;i<48;i++)density.observe(i);
        assertFalse(density.dense());
        density.observe(48);
        assertTrue(density.dense());
        density.update(67);
        for(int i=0;i<50;i++)density.update(35);
        assertTrue(density.dense());
        for(int i=1;i<12;i++)density.update(0);
        assertTrue(density.dense());
        density.update(0);
        assertFalse(density.dense());
        density.update(120);
        density.reset();
        assertFalse(density.dense());
    }

    @Test void woundAtlasOnlyForSmallDistantActorsAtNormalZoom(){
        assertTrue(CrowdSkin.small(24,2,1.2F,1080));
        assertFalse(CrowdSkin.small(12,.7F,1.2F,1080));
        assertFalse(CrowdSkin.small(24,2.5F,1.2F,2160));
        assertFalse(CrowdSkin.small(52,2,2,1080));
        assertFalse(CrowdSkin.small(52,5,1.1F,1080));
        assertFalse(CrowdSkin.small(30,2,Float.NaN,1080));
        assertFalse(CrowdSkin.small(Float.POSITIVE_INFINITY,2,1,1080));
    }

    @Test void emissivePassKeepsLampEdgesAndUnknownUvs(){
        var pixels=new java.util.BitSet(256);
        pixels.set(12+16*4);
        var mask=new RigidGeoParts.Mask(16,16,pixels);
        assertFalse(mask.overlaps(new float[]{.1F,.1F,.3F,.2F}));
        assertTrue(mask.overlaps(new float[]{.7F,.25F,.69F,.19F}));
        assertTrue(mask.overlaps(new float[]{.5F,.125F,.85F,.33F}));
        assertTrue(mask.overlaps(new float[]{Float.NaN,.1F}));
        assertTrue(mask.overlaps(new float[]{-.1F,.1F}));
        assertTrue(new RigidGeoParts.Mask(0,0,null).overlaps(new float[]{0,0}));
    }

    @Test void rigidPackingPreservesAlphaAndSignedNormals(){
        assertEquals(0x3380ff00,CrowdStream.rgba(0,1,128/255F,.2F));
        assertEquals(0x007f0081,CrowdStream.packNormal(-1,0,1));
    }

    @Test void keepsNearbyLargeAndZoomedInSubjects(){
        assertFalse(CrowdDetail.small(12,1,1,720));
        assertTrue(CrowdDetail.small(24,1,1,720));
        assertFalse(CrowdDetail.small(24,4,1,720));
        assertFalse(CrowdDetail.small(24,1,2,720));
        assertFalse(CrowdDetail.small(24,1,1,2160));
    }
    @Test void closedSkinsAcceptMirroredCubesButRejectOpenGeometry() throws Exception {
        var cover=Class.forName(AuthoredInfectionParts.class.getName()+"$Cover");
        var bake=cover.getDeclaredMethod("bake",net.minecraft.client.model.geom.ModelPart.Cube.class);
        bake.setAccessible(true);
        for(boolean mirror:new boolean[]{false,true}){
            var sides=java.util.EnumSet.allOf(net.minecraft.core.Direction.class);
            var complete=new net.minecraft.client.model.geom.ModelPart.Cube(1,4,2,0,-1,4,7,3,0,0,0,mirror,64,64,sides);
            assertNotNull(bake.invoke(null,complete));
            sides.remove(net.minecraft.core.Direction.DOWN);
            var open=new net.minecraft.client.model.geom.ModelPart.Cube(1,4,2,0,-1,4,7,3,0,0,0,mirror,64,64,sides);
            assertNull(bake.invoke(null,open));
            assertNull(CrowdDetail.Box.bake(open));
        }
    }
    private static VertexConsumer capture(List<Object[]> vertices){
        return (VertexConsumer)Proxy.newProxyInstance(VertexConsumer.class.getClassLoader(),
                new Class<?>[]{VertexConsumer.class},(proxy,method,args)->{
                    if(!method.getName().equals("addVertex")||args.length!=11)
                        throw new AssertionError(method);
                    vertices.add(args);
                    return null;
                });
    }

    @Test void rigidEquipmentKeepsEveryVisibleVertexAndAttribute(){
        var pose=new PoseStack();
        pose.translate(0,0,-30);
        pose.mulPose(Axis.XP.rotationDegrees(-20));
        pose.mulPose(Axis.YP.rotationDegrees(35));
        for(boolean mirror:new boolean[]{false,true}){
            var cube=new ModelPart.Cube(1,4,-2,-2,-2,4,4,4,0,0,0,mirror,64,64,EnumSet.allOf(Direction.class));
            var box=CrowdDetail.Box.bake(cube);
            assertNotNull(box);
            List<Object[]> expected=new ArrayList<>(),actual=new ArrayList<>();
            cube.compile(pose.last(),capture(expected),123,456,CrowdStream.argb(1F,.5F,.7F,1F));
            box.draw(pose.last(),capture(actual),123,456,1F,.5F,.7F,1F);
            assertEquals(24,expected.size());
            expected.removeIf(v->(float)v[8]*(float)v[0]+(float)v[9]*(float)v[1]+(float)v[10]*(float)v[2]>0);
            assertEquals(12,expected.size());
            assertEquals(expected.size(),actual.size());
            for(int i=0;i<expected.size();i++)assertArrayEquals(expected.get(i),actual.get(i));
        }
    }

    @Test void shaderOwnsItsBuffersEvenDuringCrowds(){
        assertTrue(BattleFrames.privateBatches(true,false,false));
        assertFalse(BattleFrames.privateBatches(true,true,false));
        assertFalse(BattleFrames.privateBatches(false,false,false));
        assertFalse(BattleFrames.privateBatches(true,false,true));
        var custom=capture(new ArrayList<>());
        assertNull(ShaderQuads.begin(custom));
        assertNull(ShaderQuads.sink(custom));
        assertFalse(ShaderQuads.writing(custom));
        ShaderQuads.beforeVanilla(custom);
    }

    @Test void shadowPassIncludesRearFacesWithOriginalUvsAndNormals(){
        var pose=new PoseStack();
        pose.translate(-3,2,-20);
        pose.mulPose(Axis.YP.rotationDegrees(42));
        for(boolean mirror:new boolean[]{false,true}){
            var cube=new ModelPart.Cube(3,1,-2,-4,-3,4,8,6,0,0,0,mirror,64,64,EnumSet.allOf(Direction.class));
            var box=CrowdDetail.Box.bake(cube);
            assertNotNull(box);
            List<Object[]> expected=new ArrayList<>(),actual=new ArrayList<>();
            cube.compile(pose.last(),capture(expected),754,321,CrowdStream.argb(.5F,1F,.7F,.8F));
            box.draw(pose.last(),capture(actual),754,321,.5F,1F,.7F,.8F,false);
            assertEquals(24,actual.size());
            for(int i=0;i<24;i++)assertArrayEquals(expected.get(i),actual.get(i));
        }
    }

    @Test void groundMarksKeepTheSameFanWindingAndSurfaceNormal() throws Exception {
        var expected=new TestShaderPages();
        var actual=new TestShaderPages();
        var stack=new com.mojang.blaze3d.vertex.PoseStack();
        stack.mulPose(new org.joml.Quaternionf().rotationZYX(.52F,.7F,.2F));
        stack.scale(.9F,1.1F,.6F);
        var pose=stack.last();
        var center=new net.minecraft.world.phys.Vec3(12.20,-2.1,14.875);
        var up=new net.minecraft.world.phys.Vec3(0,1,0);
        var normal=pose.transformNormal(0,1,0,new org.joml.Vector3f());
        var rim=new ArrayList<net.minecraft.world.phys.Vec3>();
        for (int i=0; i<8; i++)
            rim.add(new net.minecraft.world.phys.Vec3(Math.cos(i*.77),0,Math.sin(i*.77)));
        int tint=0xcf680910;
        try (var old=expected.batch(); var page=actual.batch()) {
            for (int tier=0; tier<3; tier++) {
                page.imprint(pose,center.x,center.y,center.z,up,rim,.83F,tint,234,tier==2,tier==0?1:2);
                int[] fan=tier==2 ? new int[]{0,2,4,6} : tier==1 ? new int[]{-1,0,2,4,-1,4,6,0}
                        : new int[]{-1,0,1,2,-1,2,3,4,-1,4,5,6,-1,6,7,0};
                for (int i:fan) {
                    var p=i<0?center:center.add(rim.get(i).scale(.83F));
                    var v=pose.pose().transformPosition((float)p.x,(float)p.y,(float)p.z,new org.joml.Vector3f());
                    old.vertex(v.x,v.y,v.z,tint,.5F,.5F,net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,
                            234,normal.x,normal.y,normal.z);
                }
            }
        }
        assertArrayEquals(expected.received.get(0),actual.received.get(0));
    }

    @Test void bakedWeaponFacesMatchIndividualTrianglesAcrossPages() throws Exception {
        var original = new TestShaderPages();
        var batched = new TestShaderPages();
        var pose = new com.mojang.blaze3d.vertex.PoseStack();
        pose.mulPose(new org.joml.Quaternionf().rotationZYX(.2F,-.3F,.5F));
        pose.scale(-.7F,1.2F,.93F);
        int faces = 521;
        int[] records = new int[10*faces], indices={0,3,6};
        float[] normals = new float[3*faces], xyz={.1F,1.2F,3,4,5,6,-1,-3,.7F};
        float[][] uv={{.8F,.1F},{.5F,.4F},{.88F,.3F}};
        try (var one = original.batch(); var many = batched.batch()) {
            for (var page : new ShaderQuads[]{one,many})
                page.triangle(xyz,indices,0,-1,uv,9,21,0,1,0);
            var normal = new org.joml.Vector3f();
            for (int i=0;i<faces;i++) {
                int color=0xEF040107+i*77;
                for (int v=0;v<3;v++) {
                    records[10*i+3*v]=indices[v];
                    records[10*i+3*v+1]=Float.floatToRawIntBits(uv[v][0]);
                    records[10*i+3*v+2]=Float.floatToRawIntBits(uv[v][1]);
                }
                records[10*i+9]=CrowdStream.abgr(color);
                normal.set(normals[i*3]=i*.003F,normals[i*3+1]=-.7F,normals[i*3+2]=.5F);
                pose.last().transformNormal(normal,normal);
                one.triangle(xyz,indices,0,color,uv,34,120,normal.x,normal.y,normal.z);
            }
            many.surface(xyz,records,normals,pose.last(),34,120);
            for (var page : new ShaderQuads[]{one,many})
                page.triangle(xyz,indices,0,0xFF117733,uv,11,230,1,0,0);
        }
        assertEquals(3,original.received.size());
        assertEquals(original.received.size(),batched.received.size());
        for (int i=0;i<original.received.size();i++)
            assertArrayEquals(original.received.get(i),batched.received.get(i));
    }

    @Test void indexedPoseKeepsEveryAttributeAcrossPageBoundaries() throws Exception {
        var a = new TestShaderPages();
        var b = new TestShaderPages();
        int[] corners = new int[1040 * 4];
        float[] xyz = {1.25F,1.5F,2,-1,2,3};
        int[] normals = {ShaderQuads.normal(1,0,0),ShaderQuads.normal(0,-1,0)};
        try (var direct=a.batch(); var indexed=b.batch()) {
            for (int i=0; i<1040; i++) {
                int p=i%2*3;
                int n=i/2%2;
                float u=i/1040F,v=.125F;
                direct.vertex(xyz[p],xyz[p+1],xyz[p+2],0xF7112345,u,v,32,61,n==0?1:0,n==1?-1:0,0);
                corners[4*i]=p;
                corners[4*i+1]=n;
                corners[4*i+2]=Float.floatToRawIntBits(u);
                corners[4*i+3]=Float.floatToRawIntBits(v);
            }
            indexed.skin(xyz,normals,corners,0xF7112345,32,61);
        }
        assertEquals(2,a.received.size());
        assertEquals(a.received.size(),b.received.size());
        for (int i=0;i<a.received.size();i++) assertArrayEquals(a.received.get(i),b.received.get(i));
    }

    @Test void separatedWreckPiecesKeepNormalsFadeAndDrawOrderAcrossPageBoundaries() throws Exception {
        var pieces=new ArrayList<ModelPart.Cube>();
        for(int i=0;i<23;i++)pieces.add(new ModelPart.Cube(3,1,-2,-3,i-4,4,6,4,0,0,0,
                i%2==0,64,64,EnumSet.allOf(Direction.class)));
        var surface=WreckSurface.bake(new ModelPart(pieces,java.util.Map.of()));
        var reference=new TestShaderPages();
        var actual=new TestShaderPages();
        var pose=new PoseStack();
        try(var page=actual.batch();var expected=reference.batch()){
            for(int i=0;i<7;i++){
                pose.translate(i*.03,.41,-2.2);
                pose.mulPose(new org.joml.Quaternionf().rotationXYZ(.14F,.041F,-.55F));
                var corners=new ArrayList<Object[]>();
                int alpha=255-i*36;
                assertTrue(surface.draw(pose.last(),capture(corners),null,993+i,31,(alpha<<24)|0xca6f53));
                assertEquals(23*24,corners.size());
                for(var v:corners){
                    expected.vertex((float)v[0],(float)v[1],(float)v[2],(int)v[3],
                            (float)v[4],(float)v[5],(int)v[6],(int)v[7],(float)v[8],(float)v[9],(float)v[10]);
                }
                assertTrue(surface.draw(pose.last(),null,page,993+i,31,(alpha<<24)|0xca6f53));
            }
        }
        assertTrue(actual.received.size()>2);
        assertEquals(reference.received.size(),actual.received.size());
        for(int i=0;i<actual.received.size();i++)assertArrayEquals(reference.received.get(i),actual.received.get(i));
    }

    @Test void rigidWreckSurfaceMatchesEachArticulatedPartBeforeAndAfterRotation() {
        var cubes=new ArrayList<ModelPart.Cube>();
        for (int i=0;i<21;i++) cubes.add(new ModelPart.Cube(3,1,-2,-4,-3+i,4,8,6,0,0,0,
                i%2==0,64,64,EnumSet.allOf(Direction.class)));
        var part=new ModelPart(cubes,java.util.Map.of());
        part.setPos(4,1,6);
        part.setRotation(.6F,1.23F,-.45F);
        var hidden=new ModelPart(cubes,java.util.Map.of());
        hidden.visible=false;
        var mesh=new ModelPart(List.of(),java.util.Map.of("live",part,"hidden",hidden));
        var surface=WreckSurface.bake(mesh);
        assertEquals(21*24,surface.vertices());
        var stack=new PoseStack();
        for(int frame=0;frame<3;frame++) {
            stack.translate(1.3,-4,2);
            stack.mulPose(new org.joml.Quaternionf().rotationXYZ(.11F,-.13F,.86F));
            List<Object[]> expected=new ArrayList<>(),actual=new ArrayList<>();
            mesh.render(stack,capture(expected),900+frame,31,0xE0B5A423);
            assertTrue(surface.draw(stack.last(),capture(actual),null,900+frame,31,0xE0B5A423));
            assertEquals(expected.size(),actual.size());
            for (int i=0;i<expected.size();i++) {
                Object[] a=expected.get(i), b=actual.get(i);
                assertEquals(a.length,b.length);
                for (int j=0;j<a.length;j++) {
                    if (a[j] instanceof Float value) assertEquals(value,(Float)b[j],.00001F);
                    else assertEquals(a[j],b[j]);
                }
            }
        }
    }

    @Test void serializerReceivesCompleteQuadsWithNativeModelLayout() throws Exception {
        var pages=new TestShaderPages();
        try(var batch=pages.batch()){
            for(int i=0;i<1028;i++)
                batch.vertex(i,2,-1,0x804080fe,.25F,.75F,0x10002,0xf000e0,-1,0,1);
        }
        assertEquals(2,pages.received.size());
        int index=0;
        for(var words:pages.received){
            assertEquals(index==0?1024*9:4*9,words.length);
            for(int j=0;j<words.length;j+=9){
                assertArrayEquals(new int[]{Float.floatToRawIntBits(index++),0x40000000,0xbf800000,0x80fe8040,
                        0x3e800000,0x3f400000,0x10002,0xf000e0,0x7f0081},java.util.Arrays.copyOfRange(words,j,j+9));
            }
        }
        assertEquals(1028,index);
    }

    @Test void wrapperChunkingDoesNotLeakIntoTheNextDirectSubmission() throws Exception {
        var pages = new TestShaderPages();
        var batch = pages.batch();
        var api = com.mojang.blaze3d.vertex.VertexConsumer.class;
        var target = java.lang.reflect.Proxy.newProxyInstance(api.getClassLoader(), new Class<?>[]{api},
                (obj, method, args) -> { throw new AssertionError(method.getName()); });
        var bind = ShaderQuads.class.getDeclaredMethod("bindTarget", api);
        bind.setAccessible(true);
        bind.invoke(batch, target);
        for (int i = 0; i < 260; i++) batch.vertex(i,0,0,-1,0,0,0,0,0,0,1);
        batch.close();
        assertEquals(java.util.List.of(128,128,4), pages.received.stream().map(a -> a.length / 9).toList());
        int at = 0;
        for (var words : pages.received) for (int j = 0; j < words.length; j += 9)
            assertEquals(Float.floatToRawIntBits(at++), words[j]);
        pages.received.clear();
        for (int i = 0; i < 260; i++) batch.vertex(i,0,0,-1,0,0,0,0,0,0,1);
        batch.close();
        assertEquals(1, pages.received.size());
        assertEquals(260 * 9, pages.received.get(0).length);
    }

    @Test void partialPageCannotContaminateNextSubmission() throws Exception {
        var pages=new TestShaderPages();
        var batch=pages.batch();
        batch.packed(0,0,0,0,0,0,0,0,0);
        assertThrows(IllegalStateException.class,batch::close);
        assertTrue(pages.received.isEmpty());
        for(int i=0;i<4;i++)batch.packed(1,0,0,0,0,0,0,0,0);
        batch.close();
        assertEquals(36,pages.received.get(0).length);
    }

    @Test void onlyRecognisedVehicleConsumersCanUseTheDualWriter(){
        var main=capture(new ArrayList<>());
        var outline=capture(new ArrayList<>());
        assertFalse(ShaderQuads.vehicleConsumer(main));
        assertFalse(ShaderQuads.vehicleConsumer(null));
        var combined=com.mojang.blaze3d.vertex.VertexMultiConsumer.create(main,outline);
        assertTrue(ShaderQuads.vehicleConsumer(combined));
        assertNull(ShaderQuads.beginModel(combined),"No optional writer on the plain unit-test classpath");
    }

    @Test void sharedHullDirectionsMatchIndependentBoxesThroughMirrorsAndNewPasses(){
        var group=new CrowdDetail.RigidFaces();
        var pose=new PoseStack();
        for(int pass=0;pass<6;pass++){
            pose.pushPose();
            pose.translate(1.25,-2,-15);
            pose.mulPose(Axis.YP.rotationDegrees(37*pass));
            pose.scale(1+.15F*pass,(pass&1)==0?1F:-1F,1F+.07F*pass);
            group.begin();
            for(int j=0;j<7;j++){
                var cube=new ModelPart.Cube(j,1,-3+j,-4,-1,6,8,2,.15F,.16F,.07F,
                        (j&1)==0,64,64,EnumSet.allOf(Direction.class));
                var box=CrowdDetail.Box.bake(cube);
                List<Object[]> old=new ArrayList<>(),batch=new ArrayList<>();
                boolean cull=(pass&2)!=0;
                box.draw(pose.last(),capture(old),420,8,1F,.4F,.5F,1F,cull,false);
                box.draw(pose.last(),capture(batch),420,8,1F,.4F,.5F,1F,cull,false,group);
                assertEquals(old.size(),batch.size());
                for(int i=0;i<old.size();i++)for(int k=0;k<old.get(i).length;k++){
                    var value=old.get(i)[k];
                    if(value instanceof Float f)assertEquals(f.floatValue(),(float)batch.get(i)[k],0F);
                    else assertEquals(value,batch.get(i)[k]);
                }
            }
            pose.popPose();
        }
        assertEquals(-1,CrowdDetail.RigidFaces.axis(new org.joml.Vector3f(.9F,.1F,0)));
    }

    @Test void repeatedDrawReusesLocalCornersButNeverTheLastPose(){
        var stack=new PoseStack();
        var cube=new ModelPart.Cube(3,7,-3,-4,-1,6,8,2,.15F,.18F,.09F,true,64,32,EnumSet.allOf(Direction.class));
        var box=CrowdDetail.Box.bake(cube);
        assertNotNull(box);
        for(int step=0;step<7;step++){
            stack.pushPose();
            stack.translate(step*.71,step*-.025,-15-step);
            stack.mulPose(Axis.ZP.rotationDegrees(13*step));
            stack.scale(1+step*.05F,-1,.75F);
            List<Object[]> vanilla=new ArrayList<>(),batch=new ArrayList<>();
            cube.compile(stack.last(),capture(vanilla),420,8,CrowdStream.argb(1F,.4F,.5F,1F));
            box.draw(stack.last(),capture(batch),420,8,1F,.4F,.5F,1F,false);
            assertEquals(24,batch.size());
            assertEquals(vanilla.size(),batch.size());
            for(int i=0;i<24;i++){
                var expected=vanilla.get(i);
                var actual=batch.get(i);
                for(int field=0;field<8;field++)assertEquals(expected[field],actual[field]);
                // Capturing a mirrored face through an identity matrix can change
                // the sign of zero. Compare normals numerically without a tolerance.
                for(int field=8;field<11;field++){
                    float value=(float)actual[field];
                    assertTrue(Float.isFinite(value));
                    assertEquals((float)expected[field],value,0F);
                }
            }
            stack.popPose();
        }
    }

    @Test void flatEquipmentNeverDropsItsRearFace(){
        var sheet=new ModelPart.Cube(0,0,-2,-2,0,4,4,0,0,0,0,false,64,64,EnumSet.allOf(Direction.class));
        assertNull(CrowdDetail.Box.bake(sheet));
    }

    @Test void pressureHasHysteresisAndClearsBetweenWorlds(){
        var load=new BattleFrames.Pressure();
        for(int i=0;i<20;i++)assertEquals(0,load.update(4,28_000_000));
        for(int i=0;i<3;i++)assertEquals(0,load.update(60,23_000_000));
        assertEquals(1,load.update(60,23_000_000));
        for(int i=0;i<10;i++)load.update(60,21_000_000);
        assertEquals(2,load.update(60,10_000_000));
        for(int i=0;i<60;i++)load.update(60,9_000_000);
        assertEquals(0,load.update(60,15_000_000));
        load.reset();
        assertEquals(0,load.update(60,1_000_000_000L));
    }

    @Test void projectionCoversAllCornersOnBothSidesOfTheWall(){
        for(int sign:new int[]{1,-1}){
            assertTrue(CrowdOcclusion.between(8*sign,sign>0?12:-20,sign>0?20:-12));
            assertFalse(CrowdOcclusion.between(16*sign,sign>0?12:-20,sign>0?20:-12));
            assertFalse(CrowdOcclusion.between(-8*sign,sign>0?12:-20,sign>0?20:-12));
        }
        assertEquals(-4,CrowdOcclusion.low(1,-5,.4,2D/3));
        assertEquals(5,CrowdOcclusion.high(1,7,2D/3,.4));
        assertEquals(-1,CrowdOcclusion.low(0,0,.4,.6));
    }

    @Test void nativeSkinAndPackedSkinUseTheSameChannelsAndRounding(){
        for(int a:new int[]{0,1,183,255})for(int c=0;c<256;c++){
            int base=(a<<24)|(c<<16)|((255-c)<<8)|127;
            assertEquals(base,CrowdStream.abgr(CrowdStream.abgr(base)));
            assertEquals((a<<24)|(127<<16)|((255-c)<<8)|c,InfectedSkinBuffers.packColor(null,base));
            assertEquals(base,InfectedSkinBuffers.shade(base,0));
            int shaded=InfectedSkinBuffers.shade(base,.5F);
            assertEquals(a,shaded>>>24);
            assertEquals(Math.round(c*.68F),shaded>>>16&255);
            assertEquals(Math.round((255-c)*.63F),shaded>>>8&255);
            assertEquals(Math.round(127*.65F),shaded&255);
        }
    }

    @Test void nativeAndPackedVerticesAgreeAcrossPages(){
        var mode=com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS;
        var format=com.mojang.blaze3d.vertex.DefaultVertexFormat.NEW_ENTITY;
        try(var bytes=new com.mojang.blaze3d.vertex.ByteBufferBuilder(64)){
            var writer=new com.mojang.blaze3d.vertex.BufferBuilder(bytes,mode,format);
            for(int i=0;i<4120;i++){
                int argb=CrowdStream.argb((i&255)/255F,.28F,.903F,1);
                writer.addVertex(i*.1F,-i*.7F,.32F,argb,.1F,.8F,0xABCD0000|i,
                        0x00f000e0,-.8F,.46F,1.26F);
            }
            try(var mesh=writer.buildOrThrow()){
                var original=mesh.vertexBuffer().order(java.nio.ByteOrder.LITTLE_ENDIAN);
                assertEquals(4120*36,original.remaining());
                for(int i=0;i<4120;i++){
                    int pos=i*36;
                    assertEquals(CrowdStream.rgba((i&255)/255F,.28F,.903F,1),original.getInt(pos+12));
                    assertEquals(0xABCD0000|i,original.getInt(pos+24));
                    assertEquals(0x00f000e0,original.getInt(pos+28));
                    assertEquals(CrowdStream.packNormal(-.8F,.46F,1.26F),original.getInt(pos+32)&0xffffff);
                }
            }
        }
    }
    @Test void invalidProjectionsStayDetailed(){
        assertFalse(CrowdDetail.small(-50,1,1,720));
        assertFalse(CrowdDetail.small(25,Float.NaN,1,720));
        assertFalse(CrowdDetail.small(25,1,0,720));
        assertFalse(CrowdDetail.small(25,1,1,0));
    }
    @Test void keepsFrontAndEdgeFacesOnRotatedCubes(){
        assertFalse(CrowdDetail.backFacing(0,0,1,0,0,-10));
        assertTrue(CrowdDetail.backFacing(0,0,-1,0,0,-10));
        assertFalse(CrowdDetail.backFacing(1,0,0,.01F,1,-10));
        assertTrue(CrowdDetail.backFacing(1,0,0,3,1,-10));
        assertFalse(CrowdDetail.backFacing(-1,0,0,3,1,-10));
    }

    @Test void onlyVerifiedOpaqueUniformsMayDiscardRearShadowFaces(){
        var stack=new PoseStack();
        stack.mulPose(Axis.YP.rotationDegrees(27));
        stack.mulPose(Axis.XP.rotationDegrees(14));
        try(var texture=new com.mojang.blaze3d.platform.NativeImage(64,64,false)){
            for(boolean mirror:new boolean[]{false,true}){
                for(int y=0;y<64;y++)for(int x=0;x<64;x++)texture.setPixelRGBA(x,y,0xffffffff);
                var cube=new ModelPart.Cube(3,1,-2,-4,-3,4,8,6,0,0,0,mirror,64,64,EnumSet.allOf(Direction.class));
                var box=CrowdDetail.Box.bake(cube);
                assertNotNull(box);
                List<Object[]> full=new ArrayList<>(),drawn=new ArrayList<>();
                cube.compile(stack.last(),capture(full),754,321,CrowdStream.argb(.5F,1F,.7F,1F));
                box.draw(stack.last(),capture(drawn),754,321,.5F,1F,.7F,1F,false,true);
                assertEquals(24,drawn.size());
                assertTrue(box.checkCoverage(texture));
                drawn.clear();
                box.draw(stack.last(),capture(drawn),754,321,.5F,1F,.7F,1F,false,true);
                assertEquals(12,drawn.size());
                var visible=full.stream().filter(v->(float)v[10]>=-.0001F).toList();
                assertEquals(visible.size(),drawn.size());
                for(int i=0;i<visible.size();i++)assertArrayEquals(visible.get(i),drawn.get(i));

                // The top face starts at texel (9,1). Even partial alpha invalidates coverage.
                texture.setPixelRGBA(10,3,0xfeffffff);
                assertFalse(box.checkCoverage(texture));
                drawn.clear();
                box.draw(stack.last(),capture(drawn),754,321,.5F,1F,.7F,1F,false,true);
                assertEquals(24,drawn.size());
                for(int i=0;i<24;i++)assertArrayEquals(full.get(i),drawn.get(i));
                texture.setPixelRGBA(10,3,0xffffffff);
                assertTrue(box.checkCoverage(texture));
                assertFalse(box.checkCoverage(null));
                drawn.clear();
                box.draw(stack.last(),capture(drawn),754,321,.5F,1F,.7F,1F,false,true);
                assertEquals(24,drawn.size());
            }
            assertFalse(CrowdDetail.Box.covered(texture,Float.NaN,0,1,1));
            assertFalse(CrowdDetail.Box.covered(texture,0,0,1.01F,1));
            assertFalse(CrowdDetail.Box.covered(texture,.5F,0,.5F,1));
            assertTrue(CrowdDetail.Box.covered(texture,0,0,1,1));
            texture.setPixelRGBA(63,63,0);
            assertFalse(CrowdDetail.Box.covered(texture,0,0,1,1));
        }
    }
}
