package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;

/** Screen-space detail for opaque world passes only. Capture consumers, portraits,
 * nearby actors and zoomed views retain their original geometry. */
public final class CrowdDetail {
    private static final boolean FULL=Boolean.getBoolean("blacklight.fullCrowdDetail");
    private CrowdDetail(){}

    // In 1.21 the world pose is camera-relative, but its axes are still world axes.
    // Take the Z row of view * pose. A raw -pose.m32() changes sign when turning south.
    static float eyeDepth(Matrix4f view,Matrix4f pose){
        return -(view.m02()*pose.m30()+view.m12()*pose.m31()+view.m22()*pose.m32()+view.m32());
    }
    static float eyeDepth(Matrix4f pose){
        return eyeDepth(RenderSystem.getModelViewMatrix(),pose);
    }

    public static boolean distant(VertexConsumer out,Matrix4f pose){
        if(FULL||!(out instanceof BufferBuilder)||(!BattleFrames.inWorld()&&!BattleFrames.shaderView()))return false;
        float depth=eyeDepth(pose);
        if(!(depth>13F))return false;
        Matrix4f p=RenderSystem.getProjectionMatrix();
        if(p.m23()!=-1F||p.m33()!=0F)return false;
        float scale2=Math.max(axis(pose.m00(),pose.m01(),pose.m02()),Math.max(
                axis(pose.m10(),pose.m11(),pose.m12()),axis(pose.m20(),pose.m21(),pose.m22())));
        return small(depth,scale2,p.m11(),Minecraft.getInstance().getWindow().getHeight());
    }

    private static float axis(float x,float y,float z){return x*x+y*y+z*z;}

    static boolean small(float depth,float scaleSquared,float focal,int height){
        if(!(depth>13&&Float.isFinite(depth)&&scaleSquared>0&&focal>0&&height>0))return false;
        // The model unit is 1/16 of a block. Project its largest scaled axis.
        float projection=height*focal;
        float limit=depth*32*1.65F;
        return projection*projection*scaleSquared < limit*limit;
    }
    /** One rigid part per draw. Only exact axis normals may share a result.
     * A transformed child and a new pass start a new group, including on the shadow map. */
    public static final class RigidFaces {
        private final Vector3f[] normals=new Vector3f[6];
        private final int[] packed=new int[6];
        private int seen;
        public RigidFaces(){
            for(int i=0;i<6;i++)normals[i]=new Vector3f();
        }
        public void begin(){seen=0;}
        static int axis(Vector3f n){
            if(n.y==0 && n.z==0 && Math.abs(n.x)==1)return n.x>0?0:1;
            if(n.x==0 && n.z==0 && Math.abs(n.y)==1)return n.y>0?2:3;
            if(n.x==0 && n.y==0 && Math.abs(n.z)==1)return n.z>0?4:5;
            return -1;
        }
        Vector3f normal(PoseStack.Pose pose,int axis,Vector3f source){
            if((seen & (1<<axis))==0) {
                var result=normals[axis];
                pose.transformNormal(source,result);
                packed[axis]=CrowdStream.packNormal(result.x,result.y,result.z);
                seen|=1<<axis;
            }
            return normals[axis];
        }
    }

    /** A rigid, closed trim or uniform box. Never hold a buffer or actor between draws. */
    public static final class Box {
        private final AuthoredInfectionParts.Face[] faces;
        private final Vector3f scratchNormal=new Vector3f();
        private final byte[] axes=new byte[6];
        private final Vector3f[] local,posed;
        private final int[] indices=new int[24];
        private final QuadUv[] uv=new QuadUv[6];
        private boolean solid;
        public boolean opaque(){return solid;}

        // A cutout uniform can have holes. Light may pass through those holes
        // to the opposite face, so only filter boxes proven solid by this pack.
        public boolean checkCoverage(com.mojang.blaze3d.platform.NativeImage texture){
            solid=false;
            if(texture==null)return false;
            for(var face:faces){
                float u0=1,v0=1,u1=0,v1=0;
                for(int i=0;i<4;i++){
                    u0=Math.min(u0,face.u()[i]);u1=Math.max(u1,face.u()[i]);
                    v0=Math.min(v0,face.v()[i]);v1=Math.max(v1,face.v()[i]);
                }
                if(!covered(texture,u0,v0,u1,v1))return false;
            }
            solid=true;
            return true;
        }

        static boolean covered(com.mojang.blaze3d.platform.NativeImage texture,float u0,float v0,float u1,float v1){
            if(!(u0>=0&&u1<=1&&v0>=0&&v1<=1&&u1>u0&&v1>v0))return false;
            int width=texture.getWidth(),height=texture.getHeight();
            int left=(int)(u0*width),right=(int)Math.ceil(u1*width);
            int top=(int)(v0*height),bottom=(int)Math.ceil(v1*height);
            if(left>=right||top>=bottom||(right-left)*(bottom-top)>16384)return false;
            for(int y=top;y<bottom;y++)for(int x=left;x<right;x++)
                if((texture.getPixelRGBA(x,y)>>>24)!=255)return false;
            return true;
        }

        private Box(java.util.List<AuthoredInfectionParts.Face> source){
            faces=source.toArray(AuthoredInfectionParts.Face[]::new);
            for(int f=0;f<faces.length;f++){
                uv[f]=QuadUv.face(faces[f].u(),faces[f].v());
                axes[f]=(byte)RigidFaces.axis(faces[f].normal());
            }
            // Positions can be shared across faces. UVs and normals cannot.
            var corners=new java.util.ArrayList<Vector3f>(8);
            int slot=0;
            for(var face:faces)for(var vertex:face.positions()){
                int index=corners.indexOf(vertex);
                if(index<0){
                    index=corners.size();
                    corners.add(vertex);
                }
                indices[slot++]=index;
            }
            local=new Vector3f[corners.size()];
            posed=new Vector3f[corners.size()];
            for(int i=0;i<local.length;i++){
                local[i]=new Vector3f(corners.get(i)).mul(1F/16);
                posed[i]=new Vector3f();
            }
        }
        public static Box bake(ModelPart.Cube cube){
            if(cube.minX>=cube.maxX||cube.minY>=cube.maxY||cube.minZ>=cube.maxZ)return null;
            var source=AuthoredInfectionParts.captureFaces(cube);
            return source.size()==6?new Box(source):null;
        }
        public void draw(PoseStack.Pose pose,VertexConsumer out,int light,int overlay,float r,float g,float b,float a){
            draw(pose,out,light,overlay,r,g,b,a,true);
        }
        public void draw(PoseStack.Pose pose,VertexConsumer out,int light,int overlay,float r,float g,float b,float a,boolean cull){
            draw(pose,out,light,overlay,r,g,b,a,cull,false);
        }
        public void draw(PoseStack.Pose pose,VertexConsumer out,int light,int overlay,float r,float g,float b,float a,boolean cull,boolean sun){
            draw(pose,out,light,overlay,r,g,b,a,cull,sun,null);
        }
        public void draw(PoseStack.Pose pose,VertexConsumer out,int light,int overlay,float r,float g,float b,float a,
                         boolean cull,boolean sun,RigidFaces group){
            var stream=ShaderQuads.sink(out);
            int color=CrowdStream.argb(r,g,b,a);
            int tint=stream!=null?CrowdStream.abgr(color):0;
            var matrix=pose.pose();
            for(int i=0;i<local.length;i++)matrix.transformPosition(local[i],posed[i]);
            // The vehicle material has a white multiplier. Preserve the
            // consumer's version-specific tint rounding for other colours.
            if(out instanceof com.codex.blacklight.client.vehicle.VehicleDentMesh dent
                    && r==1 && g==1 && b==1 && a==1) {
                stream=dent.undamagedBox(posed);
                if(stream!=null)tint=-1;
            }
            for(int f=0;f<faces.length;f++){
                var face=faces[f];
                int axis=group==null?-1:axes[f];
                var normal=axis>=0 ? group.normal(pose,axis,face.normal())
                        : pose.transformNormal(face.normal(),scratchNormal);
                if(sun&&solid&&normal.z<-.0001F)continue;
                if(cull){
                    var first=posed[indices[f*4]];
                    if(backFacing(normal.x,normal.y,normal.z,first.x,first.y,first.z))continue;
                }
                int base=f*4;
                float[] u=face.u(),v=face.v();
                if(stream!=null){
                    stream.quad(posed[indices[base]],posed[indices[base+1]],posed[indices[base+2]],posed[indices[base+3]],
                            tint,overlay,light,axis>=0?group.packed[axis]:CrowdStream.packNormal(normal.x,normal.y,normal.z),
                            u[0],v[0],u[1],v[1],u[2],v[2],u[3],v[3]);
                    if(stream instanceof ShaderQuads page)page.authored(uv[f]);
                    continue;
                }
                for(int i=0;i<4;i++){
                    var position=posed[indices[base+i]];
                    out.addVertex(position.x,position.y,position.z,color,u[i],v[i],
                            overlay,light,normal.x,normal.y,normal.z);
                }
            }
        }
    }

    // Only a closed lineage rendered with entityCutout (GPU back-face culling).
    // Do not use the camera's direction for light maps, no-cull skins or portals.
    public static boolean opaqueView(VertexConsumer out,Matrix4f matrix){
        if(FULL||!(out instanceof BufferBuilder)||!BattleFrames.shaderView())return false;
        var view=RenderSystem.getModelViewMatrix();
        // A pure camera rotation preserves dot(normal,position). Other passes must keep all faces.
        return view.m30()==0F&&view.m31()==0F&&view.m32()==0F&&view.determinant3x3()>0F
                &&ordinaryPerspective(matrix,RenderSystem.getProjectionMatrix(),eyeDepth(view,matrix));
    }
    static boolean ordinaryPerspective(Matrix4f model,Matrix4f projection,float depth){
        return depth>4F&&Float.isFinite(depth)&&model.determinant3x3()>0F&&projection.m23()==-1F
                &&projection.m33()==0&&projection.m00()>0&&projection.m11()>0
                &&projection.m20()==0F&&projection.m21()==0F;
    }

    public static boolean sunlight(Matrix4f model,Matrix4f projection){
        // Orthographic shadow camera looking down -Z. Reject perspective,
        // oblique, flipped and reversed-depth passes.
        return model.determinant3x3()>0F&&projection.m33()==1F&&projection.m23()==0F
                &&projection.m00()>0&&projection.m11()>0&&projection.m22()<0
                &&projection.m02()==0F&&projection.m12()==0F
                &&projection.m20()==0F&&projection.m21()==0F
                &&projection.m03()==0F&&projection.m13()==0F
                &&projection.m01()==0F&&projection.m10()==0F;
    }

    static boolean backFacing(float nx,float ny,float nz,float x,float y,float z){
        // Leave grazing faces intact. Coordinates and normals are both in view space.
        return nx*x+ny*y+nz*z>.025F;
    }
}
