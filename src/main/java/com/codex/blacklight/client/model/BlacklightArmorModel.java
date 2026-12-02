package com.codex.blacklight.client.model;

import com.codex.blacklight.animation.BlacklightPose;
import com.codex.blacklight.animation.PlayerMotionController;
import com.codex.blacklight.client.renderer.BlacklightBoneRendering;
import com.codex.blacklight.client.renderer.ConsumeAnatomy;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import org.joml.Matrix4f;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import java.util.ArrayList;
import java.util.List;

/** Vanilla armour geometry/UVs, skinned with the same continuous field as the player.
 * HumanoidArmorLayer still owns equipment slots, dye, trims, textures and glint. */
public final class BlacklightArmorModel extends HumanoidModel<AbstractClientPlayer> {
    private record RawVertex(Vector3f point,Vector3f normal,float u,float v) {}
    private record Vertex(float px,float py,float pz,float nx,float ny,float nz,float u,float v,int first,int second,float secondWeight) {}
    private record Surface(ModelPart part,int region,List<Vertex> vertices) {}
    private final BlacklightPlayerModel player;
    private final List<Surface> surfaces=new ArrayList<>();
    private final Matrix4f[] bindInverse;
    private final Matrix4f[] skin;
    private final Matrix3f[] normals;
    private final Vector3f tmpP=new Vector3f(), tmpOther=new Vector3f(), tmpN=new Vector3f(), tmpNOther=new Vector3f();
    public BlacklightArmorModel(ModelPart root,BlacklightPlayerModel player) {
        super(root);this.player=player;
        bindInverse=PlayerMotionController.skeleton().getPoseMatrices(new BlacklightPose());
        for(var m:bindInverse)m.invert();
        skin=new Matrix4f[bindInverse.length];
        normals=new Matrix3f[bindInverse.length];
        for(int i=0;i<bindInverse.length;i++){skin[i]=new Matrix4f();normals[i]=new Matrix3f();}
        capture(head,ConsumeAnatomy.HEAD);capture(hat,ConsumeAnatomy.HEAD);capture(body,ConsumeAnatomy.BODY);
        capture(rightArm,ConsumeAnatomy.RIGHT_ARM);capture(leftArm,ConsumeAnatomy.LEFT_ARM);
        capture(rightLeg,ConsumeAnatomy.RIGHT_LEG);capture(leftLeg,ConsumeAnatomy.LEFT_LEG);
    }
    private void capture(ModelPart part,int region) {
        var capture=new Capture();part.render(new PoseStack(),capture,0,0,1,1,1,1);
        surfaces.add(new Surface(part,region,tessellate(capture.vertices,region)));
    }
    private static List<Vertex> tessellate(List<RawVertex> input,int region) {
        var rig=PlayerMotionController.skeleton();
        var out=new ArrayList<Vertex>();
        for(int i=0;i+3<input.size();i+=4) {
            var a=input.get(i);var b=input.get(i+1);var c=input.get(i+2);var d=input.get(i+3);
            int columns=region==ConsumeAnatomy.HEAD?1:Math.max(1,(int)Math.ceil(Math.abs(b.point.y-a.point.y)*16));
            int rows=region==ConsumeAnatomy.HEAD?1:Math.max(1,(int)Math.ceil(Math.abs(d.point.y-a.point.y)*16));
            for(int y=0;y<rows;y++)for(int x=0;x<columns;x++) {
                float u=x/(float)columns,v=y/(float)rows,un=(x+1)/(float)columns,vn=(y+1)/(float)rows;
                out.add(interpolate(rig,region,a,b,c,d,u,v));out.add(interpolate(rig,region,a,b,c,d,un,v));
                out.add(interpolate(rig,region,a,b,c,d,un,vn));out.add(interpolate(rig,region,a,b,c,d,u,vn));
            }
        }
        return List.copyOf(out);
    }
    private static Vertex interpolate(com.codex.blacklight.animation.BlacklightSkeleton rig,int region,RawVertex a,RawVertex b,RawVertex c,RawVertex d,float u,float v) {
        float px=lerp(lerp(a.point.x,b.point.x,u),lerp(d.point.x,c.point.x,u),v);
        float py=lerp(lerp(a.point.y,b.point.y,u),lerp(d.point.y,c.point.y,u),v);
        float pz=lerp(lerp(a.point.z,b.point.z,u),lerp(d.point.z,c.point.z,u),v);
        var weight=BlacklightSkinWeights.sample(region,skinY(region,py*16),false);
        int first=rig.searchJointByName(weight.first()).getId(),second=rig.searchJointByName(weight.second()).getId();
        return new Vertex(-px,1.501F-py,pz,-a.normal.x,-a.normal.y,a.normal.z,
                lerp(lerp(a.u,b.u,u),lerp(d.u,c.u,u),v),lerp(lerp(a.v,b.v,u),lerp(d.v,c.v,u),v),
                first,second,weight.secondWeight());
    }
    private static float lerp(float a,float b,float t){return a+(b-a)*t;}
    private boolean covered(int region) {
        return switch(region) {
            case ConsumeAnatomy.HEAD->!player.head.visible;
            case ConsumeAnatomy.BODY->!player.body.visible;
            case ConsumeAnatomy.RIGHT_ARM->!player.rightArm.visible;
            case ConsumeAnatomy.LEFT_ARM->!player.leftArm.visible;
            case ConsumeAnatomy.RIGHT_LEG->!player.rightLeg.visible;
            case ConsumeAnatomy.LEFT_LEG->!player.leftLeg.visible;
            default->false;
        };
    }
    static float skinY(int region,float y) {
        return switch(region) {
            case ConsumeAnatomy.BODY,ConsumeAnatomy.RIGHT_ARM,ConsumeAnatomy.LEFT_ARM->net.minecraft.util.Mth.clamp(y,0,12);
            case ConsumeAnatomy.RIGHT_LEG,ConsumeAnatomy.LEFT_LEG->net.minecraft.util.Mth.clamp(y,12,24);
            default->y;
        };
    }
    @Override public void renderToBuffer(PoseStack stack,VertexConsumer out,int light,int overlay,float red,float green,float blue,float alpha) {
        var pose=player.matrices();if(pose==null){super.renderToBuffer(stack,out,light,overlay,red,green,blue,alpha);return;}
        for(int i=0;i<skin.length;i++){skin[i].set(pose[i]).mul(bindInverse[i]);normals[i].set(skin[i]).invert().transpose();}
        stack.pushPose();BlacklightBoneRendering.skeletonFrame(stack);
        var last=stack.last();
        var pm=last.pose();
        var nm=last.normal();
        float m00=pm.m00(),m10=pm.m10(),m20=pm.m20(),m30=pm.m30();
        float m01=pm.m01(),m11=pm.m11(),m21=pm.m21(),m31=pm.m31();
        float m02=pm.m02(),m12=pm.m12(),m22=pm.m22(),m32=pm.m32();
        float n00=nm.m00(),n10=nm.m10(),n20=nm.m20();
        float n01=nm.m01(),n11=nm.m11(),n21=nm.m21();
        float n02=nm.m02(),n12=nm.m12(),n22=nm.m22();
        try {
            for(var surface:surfaces) {
                if(!surface.part.visible||surface.part.skipDraw||covered(surface.region))continue;
                for(var vertex:surface.vertices) {
                    tmpP.set(vertex.px,vertex.py,vertex.pz);tmpOther.set(tmpP);
                    skin[vertex.first].transformPosition(tmpP).lerp(skin[vertex.second].transformPosition(tmpOther),vertex.secondWeight);
                    tmpN.set(vertex.nx,vertex.ny,vertex.nz);tmpNOther.set(tmpN);
                    normals[vertex.first].transform(tmpN).lerp(normals[vertex.second].transform(tmpNOther),vertex.secondWeight);
                    float lenSq=tmpN.lengthSquared();
                    if(lenSq<1e-8F){tmpN.set(0,1,0);}else{tmpN.mul((float)(1.0/Math.sqrt(lenSq)));}
                    float px=Math.fma(m00,tmpP.x,Math.fma(m10,tmpP.y,Math.fma(m20,tmpP.z,m30)));
                    float py=Math.fma(m01,tmpP.x,Math.fma(m11,tmpP.y,Math.fma(m21,tmpP.z,m31)));
                    float pz=Math.fma(m02,tmpP.x,Math.fma(m12,tmpP.y,Math.fma(m22,tmpP.z,m32)));
                    float nx=Math.fma(n00,tmpN.x,Math.fma(n10,tmpN.y,n20*tmpN.z));
                    float ny=Math.fma(n01,tmpN.x,Math.fma(n11,tmpN.y,n21*tmpN.z));
                    float nz=Math.fma(n02,tmpN.x,Math.fma(n12,tmpN.y,n22*tmpN.z));
                    out.vertex(px,py,pz,red,green,blue,alpha,vertex.u,vertex.v,overlay,light,nx,ny,nz);
                }
            }
        }finally{stack.popPose();}
    }
    private static final class Capture implements VertexConsumer {
        final List<RawVertex> vertices=new ArrayList<>();RawVertex current;
        public void endVertex(){}public void defaultColor(int r,int g,int b,int a){}public void unsetDefaultColor(){}
        public VertexConsumer vertex(double x,double y,double z){current=new RawVertex(new Vector3f((float)x,(float)y,(float)z),new Vector3f(),0,0);vertices.add(current);return this;}
        public VertexConsumer color(int r,int g,int b,int a){return this;}
        public VertexConsumer uv(float u,float v){current=new RawVertex(current.point,current.normal,u,v);vertices.set(vertices.size()-1,current);return this;}
        public VertexConsumer overlayCoords(int u,int v){return this;}public VertexConsumer uv2(int u,int v){return this;}
        public VertexConsumer normal(float x,float y,float z){current.normal.set(x,y,z);return this;}
    }
}
