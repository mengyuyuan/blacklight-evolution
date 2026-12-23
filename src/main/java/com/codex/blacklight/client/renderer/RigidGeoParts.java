package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.util.RenderUtil;
import java.util.ArrayList;
import java.util.BitSet;

/** A rigid bone can share local face positions across the squad. The animated parent
 * matrix, including the spinning rotor and the selected lamp, is live on every draw. */
final class RigidGeoParts {
    private static final class Face {
        final Vector3f[] positions;
        final float[] uv;
        Direction normal;

        Face(Vector3f normal,Vector3f[] positions,float[] uv) {
            this.normal = new Direction(normal);
            this.positions = positions;
            this.uv = uv;
        }
    }

    private static final class Direction {
        final Vector3f local, posed = new Vector3f();
        int packed;
        Direction(Vector3f local) { this.local = local; }
    }
    private record Corner(Vector3f local,Vector3f posed){}
    private final Face[] faces,lit;
    private final Corner[] corners,litCorners;
    private final Direction[] directions, litDirections;
    private RigidGeoParts(Face[] faces,Face[] lit){
        this.faces=faces;this.lit=lit;
        if(faces==null){corners=litCorners=null;directions=litDirections=null;return;}
        // Canonicalize positions once in bone space. Each face still owns its UV and
        // normal. Keep the emissive pass sparse even on a large multi-cube rotor.
        var all=new java.util.LinkedHashMap<Vector3f,Corner>();
        var emissive=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Corner,Boolean>());
        var axes=new java.util.LinkedHashMap<Vector3f,Direction>();
        var lamps=new java.util.LinkedHashSet<Direction>();
        int nextLit=0;
        for(var face:faces){
            boolean lamp=nextLit<lit.length&&face==lit[nextLit];
            // Many separate cuboids in this bone point the same way.
            // Only local space is shared. Refresh lighting for every pose.
            face.normal=axes.computeIfAbsent(face.normal.local,Direction::new);
            if(lamp){
                lamps.add(face.normal);
                nextLit++;
            }
            for(int i=0;i<4;i++){
                var corner=all.computeIfAbsent(face.positions[i],v->new Corner(v,new Vector3f()));
                if(lamp)emissive.add(corner);
                face.positions[i]=corner.posed;
            }
        }
        corners=all.values().toArray(Corner[]::new);
        litCorners=emissive.toArray(Corner[]::new);
        directions=axes.values().toArray(Direction[]::new);
        litDirections=lamps.toArray(Direction[]::new);
    }

    // Read the active pack's alpha, not a fixed list of lamp names. Retain faces
    // with invalid or wrapping UVs and expand by one texel for edge filtering.
    record Mask(int w,int h,BitSet opaque){
        boolean overlaps(float[] uv){
            if(opaque==null)return true;
            int x0=w,x1=0,y0=h,y1=0;
            for(int i=0;i<uv.length;i+=2){
                float u=uv[i],v=uv[i+1];
                if(!(u>=0&&u<=1&&v>=0&&v<=1))return true;
                int x=(int)(u*w),y=(int)(v*h);
                x0=Math.min(x0,x-1);x1=Math.max(x1,x+1);
                y0=Math.min(y0,y-1);y1=Math.max(y1,y+1);
            }
            for(int y=Math.max(0,y0);y<=Math.min(y1,h-1);y++){
                int next=opaque.nextSetBit(y*w+Math.max(0,x0));
                if(next>=0&&next<=y*w+Math.min(x1,w-1))return true;
            }
            return false;
        }
    }
    static Mask mask(ResourceLocation base){
        var path=base.withPath(p->p.replace(".png","_glowmask.png"));
        var resource=Minecraft.getInstance().getResourceManager().getResource(path);
        if(resource.isPresent()){
            try(var in=resource.get().open();var image=NativeImage.read(in)){
                int w=image.getWidth(),h=image.getHeight();
                if(w<=2048&&h<=2048){
                    var bits=new BitSet(w*h);
                    for(int y=0;y<h;y++)for(int x=0;x<w;x++)
                        if((image.getPixelRGBA(x,y)>>>24)!=0)bits.set(y*w+x);
                    return new Mask(w,h,bits);
                }
            }catch(java.io.IOException|RuntimeException ignored){}
        }
        return new Mask(0,0,null);
    }

    static RigidGeoParts bake(GeoBone bone,Mask mask){
        var all=new ArrayList<Face>();
        var lit=new ArrayList<Face>();
        var stack=new PoseStack();
        for(var cube:bone.getCubes()){
            var size=cube.size();
            if(size.x<=0||size.y<=0||size.z<=0||cube.inflate()<0||cube.quads().length!=6)
                return new RigidGeoParts(null,null);
            stack.pushPose();
            RenderUtil.translateToPivotPoint(stack,cube);
            RenderUtil.rotateMatrixAroundCube(stack,cube);
            RenderUtil.translateAwayFromPivotPoint(stack,cube);
            for(var quad:cube.quads()){
                if(quad==null||quad.vertices().length!=4)return new RigidGeoParts(null,null);
                var n=stack.last().normal().transform(quad.normal(),new Vector3f());
                var xyz=new Vector3f[4];
                float[] uv=new float[8];
                for(int i=0;i<4;i++){
                    var v=quad.vertices()[i];
                    xyz[i]=stack.last().pose().transformPosition(v.position(),new Vector3f());
                    uv[i*2]=v.texU();uv[i*2+1]=v.texV();
                }
                var f=new Face(n,xyz,uv);
                all.add(f);
                if(mask!=null&&mask.overlaps(uv))lit.add(f);
            }
            stack.popPose();
        }
        return new RigidGeoParts(all.toArray(Face[]::new),lit.toArray(Face[]::new));
    }

    boolean draw(PoseStack.Pose pose,VertexConsumer out,int light,int overlay,float r,float g,float b,boolean glow,boolean cull){
        return draw(pose,out,light,overlay,r,g,b,glow,cull,false);
    }
    boolean draw(PoseStack.Pose pose,VertexConsumer out,int light,int overlay,float r,float g,float b,boolean glow,boolean cull,boolean sun){
        if(faces==null)return false;
        var stream=ShaderQuads.sink(out);
        int color=CrowdStream.argb(r,g,b,1F);
        int tint=stream!=null?CrowdStream.abgr(color):0;
        for(var corner:glow?litCorners:corners)pose.pose().transformPosition(corner.local,corner.posed);
        for(var dir:glow?litDirections:directions){
            var v=dir.posed;
            pose.transformNormal(dir.local,v);
            if(stream!=null)dir.packed=CrowdStream.packNormal(v.x,v.y,v.z);
        }
        for(var face:glow?lit:faces){
            var normal=face.normal.posed;
            if(sun&&normal.z<-.0001F)continue;
            var p=face.positions;
            if(cull&&CrowdDetail.backFacing(normal.x,normal.y,normal.z,p[0].x,p[0].y,p[0].z))continue;
            if(stream!=null){
                float[] uv=face.uv;
                stream.quad(p[0],p[1],p[2],p[3],tint,overlay,light,face.normal.packed,
                        uv[0],uv[1],uv[2],uv[3],uv[4],uv[5],uv[6],uv[7]);
                continue;
            }
            for(int i=0;i<4;i++){
                var point=p[i];
                out.addVertex(point.x,point.y,point.z,color,face.uv[i*2],face.uv[i*2+1],overlay,light,normal.x,normal.y,normal.z);
            }
        }
        return true;
    }
}
