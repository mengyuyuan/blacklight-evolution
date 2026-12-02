package com.codex.blacklight.client.renderer;

import com.codex.blacklight.military.aircraft.*;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;

/** Authored in block metres; the tactical plan views are projected from these same exterior faces. */
public final class WingRenderer extends EntityRenderer<WingAircraft> {
    private record Face(float[] uv,float[] xyz,Vector3f normal,int leg){}
    // Inclusive authored face ranges: left, right, nose, including tires, links and struts.
    private static int leg(Airframe frame,int index){
        int[] start=switch(frame){case F35A,F35C->F35;case A10->WARTHOG;case F18E->HORNET;};
        for(int i=0;i<3;i++)if(index>=start[i]&&index<start[i]+(i==2?40:48))return i+1;
        return 0;
    }
    private static final int[] F35={177,316,400},WARTHOG={206,374,422},HORNET={223,408,456};
    private static final ResourceLocation SKIN=ResourceLocation.fromNamespaceAndPath("blacklight","textures/entity/airframe_finishes.png");
    private static final Map<Airframe,List<Face>> HULLS=load();
    private static Map<Airframe,List<Face>> load(){var out=new EnumMap<Airframe,List<Face>>(Airframe.class);
        try(var in=new InputStreamReader(Objects.requireNonNull(WingRenderer.class.getResourceAsStream("/assets/blacklight/military/airframe-exteriors.json")),StandardCharsets.UTF_8)){
            var doc=JsonParser.parseReader(in).getAsJsonObject();for(var frame:Airframe.values()){var faces=new ArrayList<Face>();int index=0;
                for(var raw:doc.getAsJsonArray(frame.name())){int group=leg(frame,index++);var a=raw.getAsJsonArray();float[] v=new float[12];for(int i=0;i<12;i++)v[i]=a.get(i+1).getAsFloat();
                    var n=new Vector3f();for(int i=0;i<4;i++){int j=i*3,k=(i+1)%4*3;n.add((v[j+1]-v[k+1])*(v[j+2]+v[k+2]),(v[j+2]-v[k+2])*(v[j]+v[k]),(v[j]-v[k])*(v[j+1]+v[k+1]));}
                    if(n.lengthSquared()>1e-10f){n.normalize();var uv=new float[8];for(int i=0;i<4;i++){double x=v[3*i]/frame.span+.5,y=v[3*i+1]/frame.height,z=v[3*i+2]/frame.length+.5;
                        boolean top=Math.abs(n.y)>=Math.max(Math.abs(n.x),Math.abs(n.z));double u=top||Math.abs(n.z)>Math.abs(n.x)?x:z;
                        uv[i*2]=(a.get(0).getAsInt()+(float)Math.clamp(u,.005,.995))/16;uv[i*2+1]=(float)Math.clamp(top?z:1-y,.005,.995);}faces.add(new Face(uv,v,n,group));}}out.put(frame,List.copyOf(faces));}
        }catch(java.io.IOException e){throw new IllegalStateException(e);}return out;}
    public WingRenderer(EntityRendererProvider.Context ctx,boolean fighter){super(ctx);shadowRadius=5.0F*com.codex.blacklight.military.vehicle.VehicleDisplayScale.WING_JET;}
    @Override public ResourceLocation getTextureLocation(WingAircraft plane){return SKIN;}
    @Override public void render(WingAircraft plane,float yaw,float partial,PoseStack ps,MultiBufferSource buffers,int light){
        float s=com.codex.blacklight.military.vehicle.VehicleDisplayScale.WING_JET;
        ps.pushPose();ps.mulPose(Axis.YP.rotationDegrees(-yaw));ps.scale(s,s,s);
        var frame=plane.airframe();var b=buffers.getBuffer(RenderType.entityCutoutNoCull(SKIN));float extension=plane.gear(partial);
        for(int leg=0;leg<=3;leg++){
            if(leg!=0&&extension<=0)continue;
            ps.pushPose();
            if(leg!=0&&extension<1){float fold=(1-extension)*89;
                double x=leg==3?0:(leg==1?-1:1)*frame.span*.12,y=frame.height*(leg==3?.35:.39),z=frame.length*(leg==3?.27:-.06);
                ps.translate(x,y,z);ps.mulPose((leg==3?Axis.XP:Axis.ZP).rotationDegrees(leg==2?-fold:fold));ps.translate(-x,-y,-z);
            }
            var pose=ps.last();for(var face:HULLS.get(frame))if(face.leg==leg)for(int i=0;i<12;i+=3){var v=face.xyz;var n=face.normal;
            int j=i/3*2;b.addVertex(pose.pose(),v[i],v[i+1],v[i+2]).setColor(-1).setUv(face.uv[j],face.uv[j+1]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose,n.x,n.y,n.z);}
            ps.popPose();
        }
        ps.popPose();super.render(plane,yaw,partial,ps,buffers,light);}
}
