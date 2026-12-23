package com.codex.blacklight.client.renderer;

import com.codex.blacklight.firearms.ThermobaricWave;
import com.codex.blacklight.network.GunplayFeedbackPayload;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import static com.codex.blacklight.client.renderer.ArmorBlast.*;
import static com.codex.blacklight.client.renderer.GunplayGeometry.*;

/** Shared distances for the visible pressure front, billowing fire and grit swept up behind it.
 * Clip spokes once per receipt. Never use visual cover to decide gameplay damage. */
final class ThermalCloud {
    private static final int SECTORS=40;
    private static final Vec3[] RADIAL=new Vec3[SECTORS];
    static {
        for(int i=0;i<SECTORS;i++){
            double a=Math.PI*2*i/SECTORS;
            RADIAL[i]=new Vec3(Math.cos(a),0,Math.sin(a));
        }
    }
    private final double[] clearance=new double[SECTORS];
    private final Vec3 center;
    private final boolean wet;
    private final long seed;
    private final double angle;
    private final boolean clearToViewer;

    ThermalCloud(GunplayFeedbackPayload packet){
        var mc=Minecraft.getInstance();
        center=new Vec3(packet.x(),packet.y(),packet.z());
        wet=packet.impact()==0;
        seed=packet.seed();angle=rand(seed,83)*6.28;
        Vec3 view=mc.gameRenderer.getMainCamera().getPosition();
        boolean close=view.distanceToSqr(center)<108*108;
        clearToViewer=close&&open(center,view).getType()==HitResult.Type.MISS;
        var base=center.add(0,.18,0);
        for(int i=0;i<SECTORS;i++){
            if(!close){clearance[i]=ThermobaricWave.LIMIT+1;continue;}
            var hit=open(base,base.add(RADIAL[i].scale(ThermobaricWave.LIMIT+1)));
            clearance[i]=base.distanceTo(hit.getLocation());
        }
    }
    private static HitResult open(Vec3 from,Vec3 to){
        var mc=Minecraft.getInstance();
        return mc.level.clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mc.player));
    }
    private static double radius(double age){
        if(age<1)return 1.1+age*(ThermobaricWave.front(1)-1.1);
        return ThermobaricWave.front(age);
    }
    double cameraPulse(Vec3 eye,double age){
        if(!clearToViewer||age<0||age>12)return 0;
        double distance=eye.distanceTo(center);
        if(distance>ThermobaricWave.LIMIT)return 0;
        double lag=Math.max(0,age-ThermobaricWave.DURATION);
        double delta=Math.abs(distance-radius(age))+lag*1.6;
        return (.22+.36*ThermobaricWave.heat(distance))*unit(1-delta/2.4);
    }
    void pressure(PoseStack pose,VertexConsumer out,Vec3 camera,double age,boolean detailed){
        if(age<0||age>=36)return;
        double r=radius(age),distance=camera.distanceToSqr(center);
        if(!wet&&clearToViewer&&detailed)SpiderPainEffect.heat(center,r,age,distance);
        if(age>18||!detailed&&age>6)return;
        // Dust gives the front a material edge. Never draw a solid outline over the refracted view.
        if(wet||!detailed||distance>90*90)return;
        double t=age/20;
        for(int i=0;i<16;i++){
            double a=i*2.4+angle;
            int side=(int)(a*SECTORS/(Math.PI*2))%SECTORS;
            double travel=(2.7+rand(seed,26+i)*10)*(1-Math.exp(-age*.14));
            if(travel>clearance[side])continue;
            double height=.18+(3.5+7.1*rand(seed,i+151))*t-7.3*t*t;
            if(height<0)continue;
            var head=center.add(Math.cos(a)*travel,height,Math.sin(a)*travel);
            var dir=new Vec3(Math.cos(a),.65-1.5*t,Math.sin(a));
            double fade=unit(1-age/(15+rand(seed,i+178)*10));
            if(fade>0)rod(pose,out,head.subtract(dir.scale(.61*fade)),head,.011,.035*fade,alpha(i%3==0?0xffefbc:0xff7720,fade),LIT);
        }
    }
    void gas(ArmorCloud gas,Vec3 camera,double age){
        var origin=center.subtract(camera);
        boolean near=origin.lengthSqr()<80*80;
        if(age<0||age>40)return;
        double r=radius(age),flash=unit(1-age/2.8);
        if(flash>0){
            gas.sprite(origin.add(0,.48,0),7.5+5*flash,.79,angle,28,wet?0xdbf9ff:0xffaa43,.92*flash,false);
            gas.sprite(origin.add(0,.4,0),3+age*1.2,1,angle,29,0xfff0c1,.91*flash,false);
        }
        // Keep the sight line transparent: a low veil of dust and a short flash, then rising heat.
        if(age<13){
            double life=unit(1-age/13);
            int stride=near?2:4;
            for(int i=0;i<SECTORS;i+=stride){
                double local=r-.42-.96*rand(seed,i+25);
                if(local>clearance[i])continue;
                double size=1.45+1.62*rand(seed,i+73)+age*.05;
                var base=origin.add(RADIAL[i].scale(local));
                gas.sprite(base.add(0,.1+.14*rand(seed,i),0),size*1.64,.24,0,30,
                        wet?0xb4e5f7:0xffdbad,(wet?.82:.48)*life,false);
                if(!wet&&i%6==0&&age<5){
                    gas.sprite(base.add(0,.33,0),size*.94,.43,angle+i*.31+age*.16,
                            3+(int)(age*2.5),0xffc789,.56*unit(1-age/5),false);
                }
            }
        }
        int lobes=near?13:7;
        for(int i=0;i<lobes;i++){
            double u=rand(seed,i+221),v=rand(seed,i+301),delay=i==0?0:3*u;
            double t=age-delay,life=(wet?19:30)+v*9;
            if(t<0||t>=life)continue;
            double x=t/life,swirl=(1-Math.exp(-t*.24)),section=2.4*i+angle;
            int index=(int)(section*SECTORS/(Math.PI*2))%SECTORS;
            double travel=Math.min(clearance[index]*.79,(i%3==0?1.45:4.35)*(.33+.72*v)*swirl);
            double lift=.13+(.51+u*1.55)*swirl+t*.046+(i%3==0?x*1.8:0);
            var pos=origin.add(Math.cos(section)*travel+1.5*x*x,lift,Math.sin(section)*travel);
            double scale=(.48+swirl*2.01+x*1.32)*(.68+.6*v);
            double roll=section+(.72+u*1.3)*x;
            double heat=unit(t/(6+4.5*u));
            if(!wet&&heat<1)gas.sprite(pos,scale*1.12,1+.32*v,roll,(int)(heat*23),0xffe0af,.72*unit(3*(1-heat)),false);
            if(wet||heat>.44)gas.sprite(pos,scale*1.24,1.1+u*.26,roll,24+(i&3),
                    wet?0xbbe6ed:i%3==0?0x908b87:0xb79d88,(wet?.55:.38*unit((heat-.44)*2.8)*unit(1-t/19))*unit(1-x)*unit(3*(1-x)),false);
        }
    }
}
