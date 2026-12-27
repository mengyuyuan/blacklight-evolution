package com.codex.blacklight.client.renderer;

import com.codex.blacklight.network.GunplayFeedbackPayload;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.phys.Vec3;
import com.codex.blacklight.firearms.HelicopterCannonTrace;
import static com.codex.blacklight.client.renderer.ArmorBlast.*;
import static com.codex.blacklight.client.renderer.GunplayGeometry.*;

/** Seeded visual profiles shared by first-person and world-space muzzle effects. */
public final class BallisticVisuals {
    private BallisticVisuals(){}
    private static int tint(int id){
        return switch(id){
            case 0 -> 0xffb452;
            case 1 -> 0xffde86;
            case 2,12 -> 0xff8e36;
            case 3 -> 0xffad5f;
            case 5,13,15 -> 0xffe6ad;
            case 6 -> 0xff6e1c;
            case 7 -> 0xd93d57;
            default -> 0xff9f42;
        };
    }
    public static double kick(int id){
        return switch(id){case 0->.36;case 1->.23;case 2,12->.47;case 3->.65;case 6->1.07;case 7->.44;default->.78;};
    }
    public static void flash(PoseStack pose,VertexConsumer out,Vec3 at,Vec3 axis,int weapon,
                             double t,long seed,boolean firstPerson){
        if(t<0||t>=1||axis.lengthSqr()<.7)return;
        double life=unit(1-t),bright=life*life;
        double span=switch(weapon){case 0->.60;case 1->.40;case 2,12->.81;case 3,7->.39;case 15->1.6;default->.93;};
        double r=span*(firstPerson?.88:1.11)*(.53+.47*life);
        double width=r*(weapon==3||weapon==7?.36:weapon==6?.245:.195);
        var core=at.add(axis.scale(.34*r));
        var tip=at.add(axis.scale(r));
        var u=cross(axis);var v=axis.cross(u);
        int rgb=tint(weapon);
        rod(pose,out,at,core,width*.25,width*.81,alpha(rgb,life),LIT);
        rod(pose,out,core,tip,width*.93,0,alpha(rgb,.91*life),LIT);
        rod(pose,out,at,core.lerp(tip,.42),width*.37,.004,alpha(weapon==7?0xffc1b9:0xfff8d9,life),LIT);
        if(firstPerson&&t<.61){
            // Short bright core and a split crown. Keep the middle of the screen clear on burst fire.
            rod(pose,out,core.subtract(u.scale(width*.84)),core.add(u.scale(width*.84)),
                    width*.28,width*.31,alpha(weapon==7?0xff7189:0xffe8a1,.93*bright),LIT);
        }
        if(t>.78)return;
        int n=weapon==1||weapon==3?3:weapon==2||weapon==15?6:4;
        for(int i=0;i<n;i++){
            double a=6.283*i/n+rand(seed,0)*3.14+t*.36;
            var side=u.scale(Math.cos(a)).add(v.scale(Math.sin(a)));
            Vec3 jet=core.add(side.scale(width*(.94+rand(seed,i+1))*life)).add(axis.scale(r*rand(seed,i+10)*.48));
            rod(pose,out,core,jet,width*.28,0,alpha(rgb,bright),LIT);
        }
    }
    static double flightTime(int weapon,double length){
        return HelicopterCannonTrace.travel(weapon,length);
    }
    static void tracer(PoseStack pose,VertexConsumer out,Vec3 start,Vec3 end,Vec3 axis,
                       int weapon,double age,Vec3 camera){
        double length=start.distanceTo(end);
        if(length<.04)return;
        double head=HelicopterCannonTrace.head(weapon,age,length);
        double tail=Math.max(.24,HelicopterCannonTrace.tail(weapon,age,length));
        if(head<=tail)return;
        Vec3 from=start.add(axis.scale(tail)),to=start.add(axis.scale(head));
        double range=Math.sqrt(to.distanceToSqr(camera));
        double size=(weapon==1?.013:weapon==15?.050:weapon==0?.022:.028)*(1+Math.min(2.4,range/58));
        int color=tint(weapon);
        // A bright sky clips a pale tracer to white. Preserve the hot centre but
        // give the outer taper its own saturated colour and minimum angular size.
        if(com.codex.blacklight.client.ShaderPackCompat.active()){
            double edge=Math.max(size,Math.min(.135,range*.0019));
            rod(pose,out,from,to,edge*.84,edge*1.95,alpha(weapon==1?0xe66c0d:0xd44b0b,.88),LIT);
            rod(pose,out,from.lerp(to,.24),to,edge*.23,edge*.63,0xffffd576,LIT);
            return;
        }
        rod(pose,out,from,to,size*.48,size*1.6,alpha(color,.45),LIT);
        rod(pose,out,from.lerp(to,.24),to,size*.27,size*.64,0xffffedb7,LIT);
    }
    static void detonation(ArmorCloud gas,Vec3 at,Vec3 normal,GunplayFeedbackPayload p,double age){
        int id=p.weapon();
        boolean near=at.lengthSqr()<64*64;
        if(id>=8&&id<=11){gas.shell(at,normal,id,age,p.seed());return;}
        if(id==7){
            if(age>=36)return;
            double t=age/36;
            if(age<5){
                gas.sprite(at.add(0,.45,0),5.4,.88,.07,28,0xec4659,.72*(1-age/5),false);
                gas.sprite(at.add(0,.24,0),3+age*1.33,.37,0,29,0xff7183,.9*(1-age/5),false);
            }
            int count=near?20:10;
            for(int i=0;i<count;i++){
                double u=rand(p.seed(),i),a=i*2.4;
                double r=(1-Math.exp(-age*.27))*(.55+4.35*u);
                var pos=at.add(Math.cos(a)*r,.17+t*(.95+u*2.94),Math.sin(a)*r);
                double fade=unit((1-t)*1.65);
                // Soot cells alone are too dark at night. Backlight the rolling, low red mist.
                gas.sprite(pos,1.98+u+2.15*t,.94+.48*t,a+1.1*t,30,
                        i%4==0?0xff4b59:0xb91436,fade*.91,false);
                if((i&1)==0)gas.sprite(pos.add(0,.23,0),1.65+u+1.8*t,.92+.51*t,a+.8*t,
                        24+i%4,i%3==0?0xe26073:0xac7185,fade*.83,false);
            }
            return;
        }
        boolean grenade=id==3,rocket=id==4,missile=id==5,hellfire=id==13,rapid=id==14;
        double strength=grenade?1.45:rocket?1.88:missile?2.27:hellfire?2.52:1.29;
        double life=grenade?21:rocket?24:missile?31:hellfire?40:19;
        if(age>=life)return;
        if(age<6){
            double t=age/6;
            gas.sprite(at.add(normal.scale(.35+strength*.28)),strength*(3.7+t*2.8),.53,0,29,
                    missile?0xffe1be:grenade?0xffcc75:0xffaf53,.95*(1-t),false);
        }
        gas.burst(at,normal,age,strength,rocket?1.96:grenade?1.05:1.36,p.seed(),near&&!rapid,life);
        if(grenade&&near&&age<13){
            for(int i=0;i<13;i++){
                double a=i*2.4+rand(p.seed(),5)*6,r=(2.6+1.9*rand(p.seed(),i))*(1-Math.exp(-age*.4));
                var lobe=at.add(Math.cos(a)*r,.16+age*.035,Math.sin(a)*r);
                gas.sprite(lobe,.58+.14*age,.5,.12*Math.sin(a),30,0xeac393,.81*(1-age/13),false);
            }
        }
        if(normal.y>.6&&!rapid)gas.wash(at.add(0,.06,0),strength,age,p.seed(),near);
        if((missile||hellfire)&&age>2)gas.burst(at.add(0,1.35,0),new Vec3(0,1,0),age-2,
                1.24,2.18,p.seed()^0x7914L,false,life-2);
    }
    static void fragments(PoseStack pose,VertexConsumer out,Vec3 at,Vec3 normal,int weapon,double age,long seed,boolean near){
        boolean infection=weapon==7;
        if(weapon>=8&&weapon<=11){
            ArmorBlast.shellHit(pose,out,at,normal,weapon,age,seed,near);
            return;
        }
        if(age>=(infection?26:17))return;
        var side=cross(normal);var up=normal.cross(side);
        double t=age/20;
        int n=near?(weapon==3?23:infection?16:weapon==14?9:17):6;
        for(int i=0;i<n;i++){
            double a=i*2.399+rand(seed,1)*3.14,u=rand(seed,i+80);
            Vec3 radial=side.scale(Math.cos(a)).add(up.scale(Math.sin(a)));
            double speed=(weapon==3?13:weapon==14?9:14)*(.37+.63*u);
            var axis=radial.scale(.88).add(normal.scale(.18+.73*rand(seed,i+3))).normalize();
            var head=at.add(axis.scale(.06+speed*t/(1+t*.6))).add(0,-5.7*t*t+.33*t,0);
            double fade=unit(1-age/((infection?18:11)+u*(infection?8:6)));
            if(fade<=0)continue;
            if(infection){
                double width=(.05+.08*u)*fade;
                rod(pose,out,head.subtract(axis.scale(.48*fade)),head,width*.17,width,alpha(0x921328,fade),0x00b00080);
                box(pose,out,head,width*2,width*1.4,width,alpha(i%2==0?0x301522:0x631021,fade),0x00b00080);
            }else if(i%3==0){
                double size=(.09+u*.10)*fade;
                box(pose,out,head,size,size*.64,size*.76,alpha(i%2==0?0x574d40:0x80756b,fade),0x00b00090);
            }else rod(pose,out,head.subtract(axis.scale((.52+u*1.23)*fade)),head,.013,.055*fade,
                    alpha(i%2==0?0xffd074:0xff8228,fade),LIT);
        }
    }
}
