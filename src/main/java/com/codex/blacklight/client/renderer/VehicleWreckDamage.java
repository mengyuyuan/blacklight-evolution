package com.codex.blacklight.client.renderer;

import com.codex.blacklight.military.vehicle.VehicleDestruction.Chassis;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.phys.Vec3;

import static com.codex.blacklight.client.renderer.GunplayGeometry.*;

/** Exposed mechanisms in chassis coordinates. Do not draw intact exterior plates twice. */
final class VehicleWreckDamage {
    private VehicleWreckDamage(){}
    static void draw(PoseStack p,VertexConsumer out,Chassis type,int s,float age,float fade,int light,float heat){
        int soot=alpha(0x171719,fade);
        int edge=alpha(0x564d46,fade);
        int steel=alpha(0x363237,fade);
        float hot=heat*heat*(.72f+.23f*(float)Math.sin(age*.84));
        int ember=alpha(0xf86826,hot);
        switch(type){
            case TANK -> {
                if(age<7)return;
                // Uneven tabs and fasteners ripped away from the turret race.
                for(int j=0;j<11;j++){
                    double r=j*.563+.117;
                    var radial=new Vec3(Math.cos(r),0,Math.sin(r));
                    var root=radial.scale(1.087).add(0,1.922,0);
                    var bent=root.add(radial.scale(.108+.049*(j%4))).add(0,j%3==1?.282:.115,.035*s);
                    rod(p,out,root,bent,.163,.087,j%2==0?steel:edge,light);
                    var scorch=new Vec3(s*(1.31+.083*(j%4)),1.869,-1.39+j*.249);
                    box(p,out,scorch,.31,.018,.297,soot,light);
                    if(j%3==1&&hot>0)rod(p,out,bent.add(-.04,.004,-.017),bent.add(.04,.034,.027),
                            .027,.018,ember,LightTexture.FULL_BRIGHT);
                }
                // Torn stub of the running gear, below the overhanging shoulder.
                for(int n=0;n<6;n++){
                    var at=new Vec3(1.89*s,1.47,-3.02+1.103*n);
                    rod(p,out,at,at.add(.136*s,-.26-n%3*.071,.15-.09*n),.066,.047,edge,light);
                }
            }
            case APC -> {
                // Window cut-outs and torn ribs are visible where each plate was lost.
                for(int i=0;i<3;i++){
                    if(age<4+i*2)continue;
                    double z=-.83-.906*i;
                    box(p,out,new Vec3(s*1.477,1.77,z),.04,.354,.8,soot,light);
                    for(int j=-1;j<=1;j++){
                        var root=new Vec3(s*1.512,1.635,z+j*.265);
                        rod(p,out,root,root.add(s*(j==0?.163:.089),.23+.073*j,.078*(i-1)),.07,.038,
                                j==0?edge:steel,light);
                    }
                    var torn=new Vec3(s*1.611,1.49,z-.17);
                    rod(p,out,torn,torn.add(.13*s,.23,.14),.124,.052,steel,light);
                }
            }
            case TRUCK -> {
                if(age<2)return;
                // Behind the grille, a twisted fan guard, torn hoses and the black radiator core.
                box(p,out,new Vec3(.05,1.55,3.655),1.42,.682,.051,soot,light);
                for(int i=0;i<8;i++){
                    double x=-.551+i*.161;
                    var base=new Vec3(x,1.27,3.69);
                    rod(p,out,base,base.add(.04*(i%3),.57-.061*(i%4),.11*Math.cos(i*.8)),.049,.061,
                            i%2==0?steel:edge,light);
                }
                var cap=new Vec3(.61*s,1.76,3.718);
                var bend=cap.add(.14*s,-.21,.236);
                rod(p,out,cap,bend,.086,.06,steel,light);
                rod(p,out,bend,bend.add(-.19*s,-.24,.027),.06,.043,soot,light);
            }
            case HELICOPTER -> {
                if(age<3)return;
                box(p,out,new Vec3(0,2.08,-2.683),1.43,.926,.089,soot,light);
                for(int i=0;i<6;i++){
                    var root=new Vec3(-.712+.279*i,1.68+(i%2)*.806,-2.704);
                    var twist=root.add(.071*i-.164,i%2==0?.145:-.172,-.43-.107*(i%3));
                    rod(p,out,root,twist,.101,.052,i%2==0?edge:steel,light);
                    if(i==1||i==4)rod(p,out,twist,twist.add(-.124,-.38,-.17),.047,.026,soot,light);
                }
                var pitch=new Vec3(.17*s,3.46,.65);
                rod(p,out,pitch,pitch.add(.327*s,.36,.14),.143,.074,steel,light);
            }
            case UAV -> {
                Vec3 at=new Vec3(.51*s,.47,-.55);
                rod(p,out,at,at.add(.217*s,.18,-.149),.075,.039,steel,light);
                rod(p,out,at,at.add(-.171*s,.19,.124),.037,.02,edge,light);
            }
        }
    }
}
