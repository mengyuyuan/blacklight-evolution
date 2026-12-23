package com.codex.blacklight.client.renderer;

import com.codex.blacklight.military.vehicle.VehicleDestruction.Chassis;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.phys.Vec3;

import static com.codex.blacklight.client.renderer.GunplayGeometry.*;

/** Short-lived volume effects. Each lobe keeps the same bearing, speed and
 * roll over its lifetime, including when the view or frame rate changes. */
final class ArmorBlast {
    static final int LIT=LightTexture.FULL_BRIGHT;
    private static final Vec3 UP=new Vec3(0,1,0),X=new Vec3(1,0,0);
    private ArmorBlast(){}
    static double unit(double v){return Math.min(1,Math.max(0,v));}
    static Vec3 cross(Vec3 a){return Math.abs(a.y)>.93?X:a.cross(UP).normalize();}
    static double rand(long seed,int i){
        long v=seed+0x9e3779b97f4a7c15L*(i+1);
        v=(v^(v>>>30))*0xbf58476d1ce4e5b9L;
        v=(v^(v>>>27))*0x94d049bb133111ebL;
        return ((v^(v>>>31))>>>11)*0x1.0p-53;
    }
    /** Full-size fragments and turret collision are handled by VehicleWreck.
     * This layer has no entities, damage, random ticks or network traffic. */
    static void wreck(PoseStack p,VertexConsumer out,Vec3 center,Vec3 axis,Vec3 foot,
                      Chassis kind,long seed,double age,boolean near,int light){
        if(age<0||age>=40)return;
        plume(p,out,center,axis,age,scale(kind),height(kind),seed,near&&kind!=Chassis.UAV,light,kind==Chassis.UAV?12:36);
    }
    static double scale(Chassis kind){
        return switch(kind){
            case TANK -> 2.02;case APC -> 1.64;case TRUCK -> 1.52;case HELICOPTER -> 2.28;case UAV -> .52;
        };
    }
    static double height(Chassis kind){
        return switch(kind){case TANK -> 1.94;case APC -> 1.42;case TRUCK -> 1.33;default -> 1.1;};
    }
    static void plume(PoseStack p,VertexConsumer out,Vec3 origin,Vec3 axis,double age,
                              double size,double height,long seed,boolean near,int light,double life){
        if(age<0||age>=life)return;
        var side=cross(axis);var up=axis.cross(side).normalize();
        if(age<3.6){
            double v=unit((age+.45)*.85)*(1-age/3.6);
            var tip=origin.add(axis.scale(size*height*v));
            rod(p,out,origin,tip,size*.84*v,size*.61*v,alpha(0xffb23b,.89*v),LIT);
            box(p,out,tip,size*v,size*.94*v,size*v,alpha(0xfff0a2,v),LIT);
        }
        if(age<13)for(int i=0;i<(near?17:7);i++){
            double a=i*2.39996+rand(seed,60)*6,r=rand(seed,i+51);
            Vec3 travel=side.scale(Math.sin(a)).add(up.scale(Math.cos(a))).scale(.44+.52*r)
                    .add(axis.scale(height*(.21+.77*rand(seed,i+63)))).add(0,.29,0);
            double t=age+.06,speed=size*(.19+.17*r);
            Vec3 end=origin.add(travel.scale(t*speed)).add(0,-.022*t*t,0);
            double fade=unit(1-t/(7+6*r));
            if(fade<=0)continue;
            Vec3 tail=end.subtract(travel.scale((1.32*fade+.28)*speed)).add(0,.045*t,0);
            rod(p,out,tail,end,size*.012*fade,size*.038*fade,alpha(i%2==0?0xffdc77:0xff7628,fade),LIT);
        }
    }
    /** Start at the animated muzzle. The cloud and hot debris detach into
     * world space at the receipt origin as the barrel returns to battery. */
    static void muzzle(PoseStack p,VertexConsumer out,Vec3 at,Vec3 release,Vec3 axis,int weapon,
                       double age,long seed,boolean near){
        boolean shell=weapon==10||weapon==11;
        boolean rocket=weapon==9;
        double life=shell?13:rocket?10:5;
        if(age<0||age>=life||axis.lengthSqr()<.9)return;
        double size=shell?1.04:rocket?.69:weapon==8?.48:.26;
        double flash=unit(1-age/(shell?2.38:1.55));
        Vec3 side=cross(axis),up=axis.cross(side).normalize();
        if(flash>0){
            double width=size*(.42+flash*.55);
            Vec3 throat=at.add(axis.scale(size*.86));
            Vec3 tip=at.add(axis.scale(size*(1.68+flash*2.17)));
            rod(p,out,at,throat,width*.21,width*.60,alpha(0xfff4b4,flash),LIT);
            rod(p,out,throat,tip,width*.59,.005,alpha(0xffa628,.82*flash),LIT);
            rod(p,out,throat,throat.lerp(tip,.76),width*.44,.01,alpha(0xffffde,flash),LIT);
            for(int i=0;i<(shell?7:4);i++){
                double a=i*(shell?.897598:Math.PI*.5)+.7*rand(seed,i);
                var radial=side.scale(Math.sin(a)).add(up.scale(Math.cos(a)));
                var head=throat.add(radial.scale(width*(.67+.62*rand(seed,i+10))))
                        .add(axis.scale(size*(.19+1.24*rand(seed,i+24))));
                rod(p,out,throat,head,width*.25,.004,alpha(i%2==0?0xffec92:0xff8924,flash),LIT);
            }
        }
    }
    static void shellHit(PoseStack p,VertexConsumer out,Vec3 at,Vec3 normal,int weapon,double age,
                         long seed,boolean near){
        if(weapon==11){
            // AP throws a tight cone of bright spall, distinct from the HE plume.
            plume(p,out,at,normal,age,.79,1.82,seed,false,0x00b00090,12);
        }else{
            boolean automatic=weapon==8;
            double strength=automatic?.78:weapon==9?1.42:1.92;
            plume(p,out,at,normal,age,strength,1.07,seed,near&&!automatic,0x00b00090,automatic?9:22);
        }
    }
}
