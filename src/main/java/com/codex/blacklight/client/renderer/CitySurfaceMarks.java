package com.codex.blacklight.client.renderer;

import com.codex.blacklight.client.renderer.CityImpactVisuals.Material;
import com.codex.blacklight.client.renderer.CityImpactVisuals.Surface;
import com.codex.blacklight.client.renderer.CityImpactVisuals.Paper;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import static com.codex.blacklight.city.DistrictResponse.*;

/** Marks are born on the actual collision face. Build the branch mesh only once per contact. */
final class CitySurfaceMarks {
    private static final Vec3 UP=new Vec3(0,1,0),X=new Vec3(1,0,0),Z=new Vec3(0,0,1);
    private record Stroke(Vec3 a,Vec3 b,Vec3 side,int rgb,double start) {}
    record Mark(Surface surface,double born,int life,int stage,List<Stroke> strokes,AABB bounds) {
        Mark retiring(long tick){
            return new Mark(surface,born,(int)(tick-born)+21,stage,strokes,bounds);
        }
    }
    private CitySurfaceMarks(){}

    static Mark create(Surface s,double born,long seed,int stage){
        AABB bounds=new AABB(s.pos()).inflate(.75);
        if(s.material()==Material.WATER)return new Mark(s,born,17,0,List.of(),bounds);
        boolean growth=stage>0,glass=s.material()==Material.GLASS,soil=s.material()==Material.EARTH;
        Vec3 normal=Vec3.atLowerCornerOf(s.face().getNormal());
        Vec3 horizontal=s.face().getAxis()==Direction.Axis.X?Z:X;
        Vec3 vertical=s.face().getAxis()==Direction.Axis.Y?Z:UP;
        // Each pane arm, stair tread or slab has its own exposed rectangle.
        Vec3 local=s.at().subtract(Vec3.atLowerCornerOf(s.pos())).subtract(normal.scale(.008));
        var level=Minecraft.getInstance().level;
        AABB rect=null;
        for(var box:s.state().getCollisionShape(level,s.pos()).toAabbs()){
            if(box.inflate(.0005).contains(local) && !box.contains(local.add(normal.scale(.002)))){
                rect=box;break;
            }
        }
        if(rect==null)return null;
        int rays=growth?branches(stage):glass?7:soil?5:4;
        int color=growth?0x2c0c19:glass?0xc8f2fb:soil?0x3c2213:0x211d19;
        var lines=new ArrayList<Stroke>();
        for(int i=0;i<rays;i++){
            double angle=(variation(seed+13)+(i+variation(seed+41*i)*.52)/rays)*2*Math.PI;
            Vec3 prev=Vec3.ZERO;
            int count=growth?6:4;
            double length=(.66+.34*variation(seed+91*i))*(growth?.44:glass?.49:soil?.22:.37);
            for(int j=1;j<=count;j++){
                double t=j/(double)count;
                double a=angle+(.5-variation(seed+i*31+j))*(growth?.54:glass?.32:.22);
                Vec3 offset=horizontal.scale(Math.cos(a)*length*t).add(vertical.scale(Math.sin(a)*length*t));
                if(!insideFace(rect,s.face(),local.add(offset)))break;
                if(growth)offset=offset.add(0,.006+stage*.011*Math.sin(t*Math.PI),0);
                Vec3 tangent=offset.subtract(prev).normalize();
                Vec3 side=normal.cross(tangent).normalize().scale((1.15-.86*t)*(growth?.017+stage*.004:glass?.009:soil?.047:.017));
                double start=(j-1)/(double)count;
                lines.add(new Stroke(prev,offset,side,color,start));
                if(growth && stage>=2){
                    Vec3 lift=UP.scale(.002);
                    lines.add(new Stroke(prev.add(lift),offset.add(lift),side.scale(.27),0x9d2631,start));
                    if(j==count-1 && stage>=3){
                        Vec3 bud=offset.add(0,.032*stage,0).add(tangent.scale(.021));
                        lines.add(new Stroke(offset,bud,side.normalize().scale(.019),0x690d23,start+.1));
                        lines.add(new Stroke(offset,bud,tangent.scale(.016),0x952036,start+.1));
                    }
                }else if(glass && j==2){
                    Vec3 fork=offset.add(side.normalize().scale(.052)).add(tangent.scale(.041));
                    if(insideFace(rect,s.face(),local.add(fork)))lines.add(new Stroke(offset,fork,side.scale(.67),color,start+.2));
                }
                prev=offset;
            }
        }
        if(lines.isEmpty())return null;
        return new Mark(s,born,growth?245:glass?97:soil?86:136,stage,List.copyOf(lines),bounds);
    }

    private static boolean insideFace(AABB rect,Direction face,Vec3 point){
        return inFaceRange(point.x,rect.minX,rect.maxX,face.getStepX())
                && inFaceRange(point.y,rect.minY,rect.maxY,face.getStepY())
                && inFaceRange(point.z,rect.minZ,rect.maxZ,face.getStepZ());
    }

    static void draw(PoseStack pose,VertexConsumer out,Vec3 camera,Mark m,double now,float scale){
        Surface s=m.surface;
        Vec3 center=s.at().subtract(camera);
        double age=now-m.born;
        double distance=center.lengthSqr();
        if(distance>32*32 || age<0 || age>=m.life)return;
        int light=s.light();
        double alpha=scale*fade(age,m.life)*smooth((1024-distance)/440);
        if(s.material()==Material.WATER){
            for(int ring=0;ring<2;ring++){
                double t=(age-ring*3)/(m.life-3);
                if(t<=0 || t>1)continue;
                double radius=.04+.65*(1-(1-t)*(1-t));
                int color=rgba(0xc0eff9,alpha*170*(1-t));
                Vec3 prev=X.scale(radius);
                for(int i=1;i<=16;i++){
                    double a=i*Math.PI/8;
                    Vec3 next=new Vec3(Math.cos(a)*radius,0,Math.sin(a)*radius);
                    if((i+ring)%6!=0){
                        Vec3 edge=next.add(prev).normalize().scale(.017*(1-t));
                        strip(pose,out,center.add(prev),center.add(next),edge,edge,color,light);
                    }
                    prev=next;
                }
            }
            return;
        }
        boolean glass=s.material()==Material.GLASS,growth=m.stage>0;
        if(growth)alpha*=smooth(age/16);
        double front=age/(growth?46:glass?3:6);
        for(var stroke:m.strokes){
            if(stroke.start>=front)continue;
            double t=smooth((front-stroke.start)*(growth?6:4));
            boolean vein=growth && stroke.rgb!=0x2c0c19;
            double opacity=glass?130:growth?222:157;
            if(vein)opacity*=.69+.31*Math.sin(age*.18-5*stroke.start);
            double x=center.x+stroke.a.x,y=center.y+stroke.a.y,z=center.z+stroke.a.z;
            double ex=x+t*(stroke.b.x-stroke.a.x),ey=y+t*(stroke.b.y-stroke.a.y),ez=z+t*(stroke.b.z-stroke.a.z);
            Vec3 side=stroke.side;
            int color=rgba(stroke.rgb,opacity*alpha);
            vertex(pose,out,x+side.x,y+side.y,z+side.z,color,light);
            vertex(pose,out,ex+side.x*.74,ey+side.y*.74,ez+side.z*.74,color,light);
            vertex(pose,out,ex-side.x*.74,ey-side.y*.74,ez-side.z*.74,color,light);
            vertex(pose,out,x-side.x,y-side.y,z-side.z,color,light);
        }
    }

    static void paper(PoseStack pose,VertexConsumer out,Vec3 camera,Paper paper,double now,float scale){
        double age=now-paper.born(),t=age/27;
        if(t<0 || t>=1)return;
        double phase=variation(paper.seed()+25)*Math.PI*2;
        double lift=(.55+.32*variation(paper.seed()+21))*4*t*(1-t);
        Vec3 center=paper.at().subtract(camera).add(paper.drift().scale(age*(1-.41*t)))
                .add(.086*Math.sin(phase+age*.35),.06+lift,.095*Math.cos(phase+age*.38));
        if(center.lengthSqr()>25*25 || center.lengthSqr()<.42)return;
        double a=phase+age*.26,b=Math.sin(phase+age*.38)*1.4;
        Vec3 edge=new Vec3(Math.cos(a),0,Math.sin(a)).scale(.087);
        Vec3 flap=new Vec3(-Math.sin(a)*Math.cos(b),Math.sin(b),Math.cos(a)*Math.cos(b)).scale(.073);
        Vec3 crease=edge.cross(flap).normalize().scale(.016+.011*Math.sin(age*.32));
        Vec3 mid=center.add(crease);
        double alpha=225*scale*fade(age,27)*smooth(age/3);
        strip(pose,out,center.subtract(flap),mid,edge,edge,rgba(0xccc8b6,alpha),paper.light());
        strip(pose,out,mid,center.add(flap),edge,edge,rgba(0xe6dfcc,alpha),paper.light());
        Vec3 print=flap.subtract(crease);
        strip(pose,out,mid.add(print.scale(.44)),mid.add(print.scale(.61)),edge.scale(.66),edge.scale(.66),
                rgba(0x807867,.78*alpha),paper.light());
    }

    private static int rgba(int rgb,double opacity){return (int)opacity<<24|rgb;}

    private static void strip(PoseStack pose,VertexConsumer out,Vec3 a,Vec3 b,Vec3 left,Vec3 right,int color,int light){
        vertex(pose,out,a.add(left),color,light);
        vertex(pose,out,b.add(right),color,light);
        vertex(pose,out,b.subtract(right),color,light);
        vertex(pose,out,a.subtract(left),color,light);
    }

    private static void vertex(PoseStack pose,VertexConsumer out,Vec3 p,int color,int light){
        vertex(pose,out,p.x,p.y,p.z,color,light);
    }

    private static void vertex(PoseStack pose,VertexConsumer out,double x,double y,double z,int color,int light){
        out.vertex(pose.last().pose(),(float)x,(float)y,(float)z).color(color).uv(.5F,.5F)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(pose.last().normal(),0,1,0).endVertex();
    }
}
