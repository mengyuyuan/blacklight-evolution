package com.codex.blacklight.client.renderer;

import com.codex.blacklight.combat.WeaponMove;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.phys.Vec3;

/** Thin sheets of displaced air. Only the last measured step determines their
 * direction and length. Nothing survives contact or a switch to another move. */
final class PlungeWake {
    private PlungeWake() {}

    static void draw(PoseStack stack,VertexConsumer out,Vec3 feet,Vec3 step,float yaw,
                     double time,WeaponMove move,float effects){
        double speed=step.length();
        double power=Math.min(1,(-step.y-.30)*.68);
        if (power<=0 || speed<.32) return;
        Vec3 backward=step.scale(-1/speed);
        Vec3 side=Vec3.directionFromRotation(0,yaw+90);
        Vec3 across=backward.cross(side).normalize();
        if(across.lengthSqr()<.9) return;
        side=across.cross(backward);
        double heavy=move==WeaponMove.HAMMER_DROP?1.17:move==WeaponMove.BLADE_DIVE?.89:1;
        int count=feet.lengthSqr()>22*22?4:8;
        for(int i=0;i<count;i++){
            double wave=Math.sin(time*.49+i*2.61);
            double a=(i+.036*wave)*2*Math.PI/count;
            Vec3 radial=side.scale(Math.cos(a)).add(across.scale(Math.sin(a)));
            double span=(.44+.22*power+.042*wave)*heavy;
            Vec3 head=feet.add(0,.53+.20*wave,0).add(radial.scale(span*.71));
            double length=(.60+Math.min(2.45,speed)*(.94+.18*wave))*((i&1)==0?1:.72);
            Vec3 mid=head.add(radial.scale(span*.34)).add(backward.scale(.29*length));
            Vec3 end=head.add(radial.scale(span*.66)).add(backward.scale(length));
            Vec3 width=backward.cross(mid).normalize().scale((.017+.032*power)*heavy);
            double alpha=(.28+.48*power)*effects;
            int tint=GunplayGeometry.alpha(0xe5f4ff,alpha);
            // One cool highlight and a smoky border stay legible over both
            // bright ground and shadow without adding a particle system.
            ribbon(stack,out,head,mid,end,width.scale(1.76),GunplayGeometry.alpha(0x293643,alpha*.59));
            ribbon(stack,out,head,mid,end,width,tint);
        }
    }

    private static void ribbon(PoseStack pose,VertexConsumer out,Vec3 head,Vec3 mid,Vec3 end,Vec3 width,int tint){
        Vec3 fine=width.scale(.07);
        Vec3 lo=mid.subtract(width),hi=mid.add(width);
        int clear=tint&0xffffff;
        vertex(pose,out,head.subtract(fine),clear);
        vertex(pose,out,head.add(fine),clear);
        vertex(pose,out,hi,tint);
        vertex(pose,out,lo,tint);
        vertex(pose,out,lo,tint);
        vertex(pose,out,hi,tint);
        vertex(pose,out,end.add(fine),clear);
        vertex(pose,out,end.subtract(fine),clear);
    }

    private static void vertex(PoseStack pose,VertexConsumer out,Vec3 v,int tint){
        ShaderQuads.effect(out,pose.last(),(float)v.x,(float)v.y,(float)v.z,tint,LightTexture.FULL_BRIGHT,0,1,0);
    }
}
