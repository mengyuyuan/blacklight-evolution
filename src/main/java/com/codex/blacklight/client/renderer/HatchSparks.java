package com.codex.blacklight.client.renderer;

import com.codex.blacklight.military.vehicle.BoardingPath;
import com.codex.blacklight.military.vehicle.VehicleBoarding;
import com.codex.blacklight.military.vehicle.VehicleFeedbackMotion;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;

/** The two catch pins shear at the lid. Sample the boarding clock even when a
 * frame is rendered twice (e.g. shadow passes). No spawned entities or packets. */
final class HatchSparks {
    private HatchSparks() {}

    static void render(PoseStack stack,MultiBufferSource buffers,int light,VehicleFeedbackMotion.Pose body,
                       VehicleBoarding b,float time){
        float age=time-b.impact();
        if(age<=0||age>=6||b.departing())return;
        int count=switch(net.minecraft.client.Minecraft.getInstance().options.particles().get()){
            case MINIMAL -> 0;
            case DECREASED -> 2;
            default -> (b.tank()?b.late():b.early())>=0?5:4;
        };
        if(count==0)return;
        stack.pushPose();
        try {
            // Aircraft already supply their banking and heave transform.
            if(body!=null){
                stack.translate(0,body.heave(),0);
                stack.mulPose(Axis.ZP.rotationDegrees((float)body.roll()));
                stack.mulPose(Axis.XP.rotationDegrees((float)body.pitch()));
            }
            stack.translate(b.port().x,b.port().y,b.port().z);
            if(b.roof())stack.mulPose(Axis.YP.rotation(BoardingPath.hatchYaw(b)));
            var out=buffers.getBuffer(RenderType.entityCutout(ConsumedMobVisuals.WHITE));
            for(int side=-1;side<=1;side+=2){
                // A cold steel tab turns end over end as it falls clear of the hands.
                if(!b.roof()&&side!=b.side())continue;
                double t=age-(side==b.side()?.10:0);
                if(t<=0)continue;
                var pin=b.air()?new Vec3(side*.111,.652,.259):
                        b.cab()?new Vec3(side*.089,1.19,-.438):
                        b.tank()?new Vec3(side*.296,.157,.321):new Vec3(side*.276,.094,.21);
                var tab=pin.add(side*.104*t,.159*t-.035*t*t,(b.cab()?-.115:.118)*t);
                if(tab.y>0){
                    var edge=new Vec3(.057,0,0).zRot((float)(side*t*1.39)).xRot((float)(t*.75));
                    GunplayGeometry.rod(stack,out,tab.subtract(edge),tab.add(edge),.021,.027,0xff839199,light);
                }
                for(int i=0;i<count;i++){
                    double u=t-.085*i,life=3.35+.34*(i%3);
                    if(u<=0||u>=life)continue;
                    double up=.09+.049*((i*3+(side==1?2:1))%5);
                    double outwards=side*(.063+.049*i)*(b.roof()?1:.81);
                    double along=.203-.081*((i*2)%5);
                    double prev=Math.max(0,u-.67);
                    var a=pin.add(outwards*prev,up*prev-.035*prev*prev,along*prev);
                    var z=pin.add(outwards*u,up*u-.035*u*u,along*u);
                    double r=(b.roof()?.018:.014)*(1-u/life);
                    if(z.y>0)GunplayGeometry.rod(stack,out,a,z,.18*r,r,
                            u<1.1?0xffffecaa:u<2.6?0xffffad4b:0xffd86327,LightTexture.FULL_BRIGHT);
                }
            }
        } finally {stack.popPose();}
    }
}
