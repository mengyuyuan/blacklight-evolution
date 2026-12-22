package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.vehicle.BoardingPose;
import com.codex.blacklight.military.vehicle.BoardingPath;
import com.codex.blacklight.military.vehicle.VehicleBoarding;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;

/** A single, phase-locked effect on the host. All points are in chassis axes. */
public final class BoardingAbsorption {
    private BoardingAbsorption() {}

    public static void operator(PoseStack pose,VehicleBoarding b,float t) {
        if(!b.air())return;
        float draw=b.draw(t);
        float width=1-.98f*draw;
        float height=1-.98f*VehicleBoarding.ease(draw,.17f,1);
        // Collapse around the cockpit contact.
        double collar=1.21;
        pose.translate(0,collar,0);
        pose.scale(width,height,width);
        pose.translate(0,-collar,0);
    }

    static void render(PoseStack pose,MultiBufferSource buffers,int light,VehicleBoarding b,long now,float partial){
        if(b==null||!b.air()||b.departing())return;
        float t=b.time(now,partial);
        float tissue=b.tissue(t);
        if(tissue<.001f)return;
        var out=buffers.getBuffer(RenderType.entityCutout(ConsumedMobVisuals.WHITE));
        var grip=BoardingPose.anchors(b,t);
        var operator=BoardingPath.driver(b,b.seat(),t).add(0,1.21,0);
        float draw=b.draw(t);
        float last=VehicleBoarding.ease(t,b.extract()-3,b.extract()+3);
        var center=operator.lerp(grip.left().lerp(grip.right(),.5),last);
        var mantle=center.lerp(grip.chest(),.85*last);
        float squeeze=VehicleBoarding.ease(t,b.wrench()+.5f,b.release()+1);
        // Different lengths, angles and phases keep the bundles from moving like parallel cables.
        double yaw=Math.toRadians(BoardingPath.yaw(b,t,true));
        // Use the player's shoulder line, including on a turret facing aft.
        var across=new Vec3(Math.cos(yaw),0,Math.sin(yaw));
        var outboard=across.cross(new Vec3(0,1,0));
        for(int hand=0;hand<2;hand++){
            var palm=hand==0?grip.left():grip.right();
            int sign=hand==0?1:-1;
            Vec3 start=mantle.add(across.scale(sign*.11*(1-draw)));
            for(int n=0;n<3;n++){
                double seed=hand*2.63+n*2.14;
                var bend=across.scale(sign*(.08+.025*n)).add(outboard.scale(.099*Math.cos(seed)))
                        .add(0,.14*Math.sin(seed+.36*t),0).scale(1-.56*draw);
                var wrist=palm.add(across.scale((n-1)*.047));
                bundle(pose,out,start,wrist,bend,light,seed,t,tissue*(n==0?.081:.053),n==1);
            }
            // The leading tendril climbs the outside of the shoulder, hooks over the
            // helmet and collapses with it. Keep the returning bundle above the arm.
            double wrap=VehicleBoarding.ease(t,b.wrench()-.8f+hand,b.release()-.5f+hand);
            double reach=(1-.91*draw)*(1-last);
            var hook=mantle.add(outboard.scale((.12+.072*wrap)*reach))
                    .add(across.scale(sign*(.21-.13*wrap)*reach)).add(0,(.035+.344*wrap)*reach,0);
            var curl=across.scale(sign*(.132+.084*wrap)*reach).add(0,.195*wrap*reach,0);
            var inset=across.scale(sign*.04*reach).add(0,.038*reach,0);
            bundle(pose,out,hook,palm,curl,light,hand*1.7,t,tissue*reach*(.039+.023*wrap),false);
            bundle(pose,out,hook.add(inset),palm,curl.add(inset.scale(.4)),light,
                    1.15+hand*2.2,t,tissue*reach*.023,true);
            var ridge=across.scale(sign*(.177+.055*draw)).add(0,.157,0);
            bundle(pose,out,palm,grip.chest(),ridge,light,hand*3.1,t,tissue*(.058+.035*squeeze),false);
            var vein=ridge.add(across.scale(.061*sign)).add(0,.039,0);
            bundle(pose,out,palm,grip.chest(),vein,light,.91+hand*2.4,t,tissue*(.025+.015*draw),true);
        }
        // Short ribs curl over the original soldier, then wind down into the palms.
        double volume=tissue*(1-last)*(.75+.25*squeeze);
        if(volume<.01)return;
        for(int i=0;i<5;i++){
            double offset=(i-2)*.133;
            double radius=(.34-.059*Math.abs(i-2))*(1-.68*draw);
            Vec3 at=mantle.add(0,offset*(1-draw)+.035,0);
            double size=volume*(.046+.033*squeeze);
            Vec3 previous=null;
            for(int j=0;j<=8;j++){
                double angle=j*Math.PI/4+.3*t+i*1.71;
                Vec3 point=at.add(across.scale(Math.cos(angle)*radius)).add(outboard.scale(Math.sin(angle)*radius*.91))
                        .add(0,(j-4)*.016+.043*Math.sin(angle+i),0);
                if(j!=0)GunplayGeometry.rod(pose,out,previous,point,size,size*.95,
                        j==4?0xff762225:(i+j)%3==1?0xff40212b:0xff1e131b,light);
                previous=point;
            }
        }
    }

    private static void bundle(PoseStack pose,VertexConsumer out,Vec3 start,Vec3 end,Vec3 bend,int light,
                               double seed,float t,double width,boolean vein){
        if(width<.002||start.distanceToSqr(end)<.0009)return;
        Vec3 previous=start;
        double last=width;
        double pulse=(t*.137+seed)%1;
        for(int i=1;i<=6;i++){
            double u=i/6.0;
            double lift=Math.sin(Math.PI*u);
            Vec3 point=start.lerp(end,u).add(bend.scale(lift)).add(0,.029*lift*Math.sin(seed+t*.74+u*5),0);
            double wave=Math.max(0,1-Math.abs(pulse-u)*4.7);
            double radius=width*(1+.46*wave-.27*u);
            int color=vein?wave>.39?0xffe15437:0xff952827:i%3==0?0xff44222c:0xff1c1019;
            GunplayGeometry.rod(pose,out,previous,point,last,radius,color,
                    vein&&wave>.39?LightTexture.FULL_BRIGHT:light);
            previous=point;last=radius;
        }
    }
}
