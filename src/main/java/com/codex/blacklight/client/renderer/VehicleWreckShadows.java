package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.model.VehicleWreck;
import com.codex.blacklight.client.vehicle.VehicleBreakup.Piece;
import com.codex.blacklight.client.vehicle.VehicleWreckPhysics;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Client wrecks are not entities and have no vanilla blob shadow. Project a faint,
 * fitted contact patch only where loaded collision surfaces really exist. */
final class VehicleWreckShadows {
    private record Patch(Vec3 a,Vec3 b,Vec3 c,Vec3 d,float aa,float ab,float ac,float ad) {}
    private final List<Patch> patches=new ArrayList<>();
    private boolean settled;

    void sample(VehicleWreck wreck,VehicleWreckPhysics.Terrain terrain){
        if(settled && wreck.age()%12!=0)return;
        patches.clear();
        settled=true;
        for(var piece:wreck.components()){
            var body=piece.body();
            if(!body.free())continue;
            if(!body.sleeping())settled=false;
            if(piece.id()==Piece.HULL){
                switch(wreck.breakup().type()){
                    case TRUCK -> add(terrain,body,2,4.45,1.35,.53);
                    case TANK -> add(terrain,body,2.56,4.63,1.08,.56);
                    case APC -> add(terrain,body,2.27,4.14,1.12,.56);
                    case HELICOPTER -> add(terrain,body,2.42,4.02,1.89,.46);
                    case UAV -> add(terrain,body,1.14,1.07,.68,.36);
                }
            }else if(piece.id()==Piece.TURRET)add(terrain,body,2.01,2.35,.86,.51);
            else {
                double r=Math.max(.52,Math.min(1.34,body.shape().radius*.69));
                add(terrain,body,r,r,.28,.34);
            }
        }
    }

    private void add(VehicleWreckPhysics.Terrain terrain,VehicleWreckPhysics b,double width,double length,double rise,double density){
        Vec3 p=b.position();
        var nose=VehicleWreckPhysics.rotated(b.orientation(1),new Vec3(0,0,1)).multiply(1,0,1).normalize();
        if(nose.lengthSqr()<.5)nose=new Vec3(0,0,1);
        double xExtent=Math.abs(nose.x)*length+Math.abs(nose.z)*width;
        double zExtent=Math.abs(nose.z)*length+Math.abs(nose.x)*width;
        int high=(int)Math.floor(p.y);
        for(int x=(int)Math.floor(p.x-xExtent);x<=p.x+xExtent;x++){
            for(int z=(int)Math.floor(p.z-zExtent);z<=p.z+zExtent;z++){
                if(width>1&&weight(x+.5,z+.5,p,nose,width+.73,length+.73)<=0)continue;
                for(int y=high;y>=high-4;y--){
                    var boxes=terrain.at(x,y,z);
                    if(boxes.isEmpty())continue;
                    var highest=boxes.get(0);
                    for(var box:boxes)if(box.maxY>highest.maxY)highest=box;
                    double top=y+highest.maxY;
                    if(top>p.y+.008)break;
                    float opacity=(float)(density*Math.max(0,1-Math.max(0,p.y-top-rise)*.49));
                    if(opacity<.022f)break;
                    double ax=x+highest.minX,bx=x+highest.maxX,az=z+highest.minZ,bz=z+highest.maxZ;
                    int n=width<1.22?2:1;
                    double dx=(bx-ax)/n,dz=(bz-az)/n;
                    for(int i=0;i<n;i++)for(int j=0;j<n;j++){
                        double a=ax+dx*i,c=az+dz*j;
                        float f0=weight(a,c,p,nose,width,length)*opacity;
                        float f1=weight(a,c+dz,p,nose,width,length)*opacity;
                        float f2=weight(a+dx,c+dz,p,nose,width,length)*opacity;
                        float f3=weight(a+dx,c,p,nose,width,length)*opacity;
                        if(f0+f1+f2+f3<.014)continue;
                        double h=top+.009;
                        patches.add(new Patch(new Vec3(a,h,c),new Vec3(a,h,c+dz),new Vec3(a+dx,h,c+dz),new Vec3(a+dx,h,c),f0,f1,f2,f3));
                    }
                    break;
                }
            }
        }
    }
    private static float weight(double x,double z,Vec3 p,Vec3 n,double w,double l){
        double side=((x-p.x)*n.z-(z-p.z)*n.x)/w;
        double front=((x-p.x)*n.x+(z-p.z)*n.z)/l;
        double d=side*side+front*front;
        return (float)Math.max(0,1-d*d);
    }
    void render(PoseStack pose,VertexConsumer out,Vec3 eye,float fade){
        if(patches.isEmpty())return;
        try(var page=ShaderQuads.beginModel(out)){
            for(var patch:patches){
                vertex(pose,out,patch.a,eye,patch.aa*fade);
                vertex(pose,out,patch.b,eye,patch.ab*fade);
                vertex(pose,out,patch.c,eye,patch.ac*fade);
                vertex(pose,out,patch.d,eye,patch.ad*fade);
            }
        }
    }
    private static void vertex(PoseStack pose,VertexConsumer out,Vec3 at,Vec3 eye,float alpha){
        ShaderQuads.effect(out,pose.last(),(float)(at.x-eye.x),(float)(at.y-eye.y),(float)(at.z-eye.z),
                GunplayGeometry.alpha(0x100f16,alpha),LightTexture.FULL_BRIGHT,0,1,0);
    }
}
