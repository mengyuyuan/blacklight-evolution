package com.codex.blacklight.client.renderer;

import com.codex.blacklight.military.vehicle.VehicleDestruction.Chassis;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

import static com.codex.blacklight.client.renderer.GunplayGeometry.alpha;
import static com.codex.blacklight.client.renderer.ArmorBlast.*;

/** The gas is advected in world space. Each billow has an independently
 * rolling, cooling noise field. All lobes share one small baked atlas. */
final class ArmorCloud {
    private static final ResourceLocation TEXTURE=ResourceLocation.fromNamespaceAndPath("blacklight","textures/effect/armor_cloud.png");
    private static final int WHITE=0xffffff;
    private final PoseStack pose;
    private final VertexConsumer out;
    private final Quaternionf facing;
    static void preload(){
        Minecraft.getInstance().getTextureManager().preload(TEXTURE,net.minecraft.Util.backgroundExecutor());
    }
    static RenderType pass(){
        // Some shader packs add an emissive bloom to every texel, including soot.
        return com.codex.blacklight.client.ShaderPackCompat.active()
                ?RenderType.entityTranslucent(TEXTURE):RenderType.entityTranslucentEmissive(TEXTURE);
    }
    private final float visibility;
    ArmorCloud(PoseStack stack,MultiBufferSource buffers){this(stack,buffers,1);}
    ArmorCloud(PoseStack stack,MultiBufferSource buffers,float visibility){
        this.visibility=visibility;
        pose=stack;out=buffers.getBuffer(pass());
        facing=Minecraft.getInstance().gameRenderer.getMainCamera().rotation();
    }
    private void vertex(float x,float y,float u,float v,int color){
        out.addVertex(pose.last(),x,y,0).setColor(color).setUv(u,v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LIT).setNormal(pose.last(),0,0,1);
    }
    /** Coordinates are relative to the camera. Avoid sheets passing through
     * the near plane for someone standing in a destroyed vehicle. */
    void sprite(Vec3 at,double size,double aspect,double angle,int frame,int rgb,double opacity,boolean ground){
        if(opacity<.025||size<.024||at.lengthSqr()<.09)return;
        double near=unit(at.lengthSqr()/(.15*size*size+.48));
        int color=alpha(rgb,opacity*near*visibility);
        pose.pushPose();
        pose.translate(at.x,at.y,at.z);
        pose.mulPose(ground?Axis.XP.rotationDegrees(-90):facing);
        pose.mulPose(Axis.ZP.rotation((float)angle));
        float u=(frame&7)*.125f,v=(frame>>3)*.25f,x=(float)size*.5f,y=(float)(x*aspect);
        vertex(-x,-y,u,v+.25f,color);vertex(x,-y,u+.125f,v+.25f,color);
        vertex(x,y,u+.125f,v,color);vertex(-x,y,u,v,color);
        pose.popPose();
    }
    void wash(Vec3 foot,double size,double age,long seed,boolean near){
        if(age<0||age>17)return;
        if(age<8){
            double t=age/8;
            sprite(foot,size*(5+2*t),1,0,28,0xffb874,.89*(1-t),true);
            sprite(foot.add(0,.04,0),size*(2.4+5.3*Math.sqrt(t)),1,0,31,0xffe5bb,.47*(1-t),true);
        }
        if(!near)return;
        double t=age/17;
        for(int i=0;i<15;i++){
            double a=(i+.4*rand(seed,i))*2*Math.PI/15;
            double r=size*(1.03+2.13*(1-Math.pow(1-t,3)))*(.91+.21*rand(seed,i+21));
            var pos=foot.add(Math.sin(a)*r,size*(.07+.18*t),Math.cos(a)*r);
            sprite(pos,size*(.38+1.04*t)*(.81+.51*rand(seed,i+51)),.33+.26*t,
                    Math.sin(a)*t*.72,30,0xe4ddd5,(1-t)*.83,false);
        }
    }
    void burst(Vec3 at,Vec3 axis,double age,double size,double length,long seed,boolean detailed,double life){
        if(age<0||age>=life)return;
        var side=cross(axis);var across=axis.cross(side).normalize();
        double spark=unit(1-age/Math.min(life*.38,6));
        double bearing=rand(seed,83)*Math.PI*2;
        if(spark>0){
            var hot=at.add(axis.scale(size*.44));
            sprite(hot,size*(3.1+1.5*spark),1,0,28,WHITE,.67*spark,false);
            sprite(hot,size*(1.6+1.87*spark),1,bearing,29,WHITE,spark,false);
        }
        int n=detailed?14:7;
        for(int i=0;i<n;i++){
            double a=i*2.39996+bearing;
            double q=rand(seed,i+25),r=rand(seed,i),delay=i==0?0:r*Math.min(5,life*.19);
            double t=age-delay;
            if(t<0)continue;
            double u=unit(t/(life*(.63+.37*r))),push=1-Math.exp(-t*.32);
            if(u>=1)continue;
            var radial=side.scale(Math.cos(a)).add(across.scale(Math.sin(a)));
            double speed=(.25+q*.88)*push;
            Vec3 path=radial.scale(speed*(1+u*.65)).add(axis.scale(length*(.1+r*.89)*push))
                    .add(0,.029*t+.48*u*u,0);
            Vec3 pos=at.add(path.scale(size));
            double span=size*(1.13+.77*r)*(.22+push*.78+.54*u);
            double burn=unit(t/(life*(.31+.29*q)));
            int cell=Math.min(23,(int)(burn*24));
            double roll=(i%2==0?1:-1)*(a+.026*t);
            double vanish=unit((1-u)*1.7);
            // Hot pockets roll through the column before the soot cools.
            if(burn<1)sprite(pos,span,1+.18*q,roll,cell,WHITE,vanish*unit((1-burn)*4),false);
            if(burn>.61)sprite(pos,span*1.08,1+.18*q,roll,24+(i&3),0xbfbaba,
                    vanish*unit((burn-.61)*2.56)*.91,false);
        }
        // Brief incandescent fragments leave distinct curved smoke fingers.
        if(detailed&&age<19){
            for(int i=0;i<7;i++){
                double a=i*2.4+bearing,q=rand(seed,i+51);
                var direction=side.scale(Math.sin(a)).add(across.scale(Math.cos(a))).scale(.44+.52*q)
                        .add(axis.scale(length*(.21+.77*rand(seed,i+63)))).add(0,.29,0);
                for(int k=0;k<5;k++){
                    double t=Math.min(age,9+q*3)-k*1.13;
                    if(t<.26)break;
                    Vec3 pos=at.add(direction.scale(t*size*(.19+.17*q))).add(0,-.022*t*t+.038*(age-t),0);
                    double shade=unit(1-(age-t)/8);
                    if(k==0&&age<10)sprite(pos,size*.35,1,a,28,WHITE,.85*shade,false);
                    sprite(pos,size*(.15+.058*(age-t)),1,a+t*.06,24+(i&3),0xefe4db,shade*.62,false);
                }
            }
        }
    }
    /** Small oil fires at the actual openings bridge the flash to the
     * descending embers. No repeated explosion and no placed fire blocks. */
    void vent(Vec3 at,double size,long seed,double age,double flame,boolean main){
        double shift=rand(seed,70)*6.28;
        if(main){
            double smoke=unit(age/8)*unit((134-age)/35);
            for(int i=0;i<9;i++){
                double u=((age*.027+i/9.0)%1);
                double lift=(.46+4.5*u)*size;
                double drift=size*u*(.5+u*.7);
                var center=at.add(drift+Math.sin(shift+u*6)*.33*size,lift,Math.sin(shift)*drift);
                double opacity=smoke*unit(u*6)*(1-u)*.91;
                sprite(center,size*(1.3+u*1.93),1.04,shift+u*1.62,24+(i&3),0xa59c95,opacity,false);
            }
        }
        if(flame<.02)return;
        double oxygen=(.91+.11*Math.sin(shift+age*.69))*flame;
        sprite(at.add(0,size*.35,0),size*2,1,0,28,0xff8b3d,oxygen*.76,false);
        int n=main?8:5;
        for(int i=0;i<n;i++){
            double roll=shift+i*2.4;
            double t=(age*(.089+.016*rand(seed,i))+i/(double)n)%1;
            double scale=size*(.49+.68*flame);
            double radius=size*(.09+.41*rand(seed,14+i))*(1-.69*t);
            var tip=at.add(Math.cos(roll)*radius+scale*.21*t*t,scale*(.15+t*(.89+.47*rand(seed,i+28))),
                    Math.sin(roll)*radius);
            double span=scale*(.43+.5*(1-t))*(.73+rand(seed,i+38)*.43);
            double fade=unit(t*9+.12)*unit((1-t)*3.7);
            sprite(tip,span,1.25+t*.83,.24*Math.sin(roll+3*t),
                    3+(int)(t*15),0xffd394,fade*flame,false);
        }
    }
    void wreck(Vec3 at,Vec3 axis,Vec3 foot,Chassis kind,long seed,double age,boolean near){
        boolean drone=kind==Chassis.UAV;
        double size=scale(kind);
        if(!drone&&kind!=Chassis.HELICOPTER)wash(foot,size,age,seed,near);
        burst(at,axis,age,size,height(kind),seed,near&&!drone,drone?13:38);
    }
    void rear(Vec3 at,Vec3 axis,long seed,double age){
        burst(at,axis,age,1.15,1.43,seed,false,20);
    }
    void shell(Vec3 at,Vec3 normal,int weapon,double age,long seed){
        boolean ap=weapon==11,rapid=weapon==8;
        double power=ap?.94:rapid?.78:weapon==9?1.52:2.10;
        boolean near=at.lengthSqr()<56*56;
        burst(at,normal,age,power,ap?1.82:1.09,seed,near&&!rapid&&!ap,ap?12:rapid?9:23);
        if(!rapid&&!ap&&normal.y>.68)wash(at.add(0,.068,0),power,age,seed,near);
    }
    void muzzle(Vec3 at,Vec3 axis,int weapon,double age,long seed){
        if(weapon==12||at.lengthSqr()>56*56||age<0||axis.lengthSqr()<.9)return;
        boolean tank=weapon==10||weapon==11,rocket=weapon==9;
        double t=age/(tank?14:rocket?9:5);
        if(t>=1)return;
        double size=tank?1.32:rocket?.86:.56,flash=unit(1-age/(tank?3.18:1.92));
        var side=cross(axis);var up=axis.cross(side).normalize();
        var mouth=at.add(axis.scale(size*.97));
        sprite(mouth,size*3.9,1,0,28,WHITE,.6*flash,false);
        sprite(mouth,size*2.5,1,rand(seed,51)*6,29,WHITE,.93*flash,false);
        for(int i=0;i<(tank?11:4);i++){
            double a=i*2.4+rand(seed,i),r=rand(seed,i+15);
            double radius=size*(.57+t*1.65)*(.71+.42*r);
            var pos=at.add(side.scale(radius*Math.sin(a))).add(up.scale(radius*Math.cos(a)))
                    .add(axis.scale(size*(.48+r+t*(1.25+r)))).add(0,age*.041,0);
            double span=size*(.65+1.33*t)*(.77+r*.48);
            sprite(pos,span,1,a+t*.55,30,0xd4cfcc,unit(1-t)*.58,false);
            if(flash>0)sprite(pos,span*1.36,1,a,2+i%8,WHITE,.91*flash,false);
        }
    }
}
