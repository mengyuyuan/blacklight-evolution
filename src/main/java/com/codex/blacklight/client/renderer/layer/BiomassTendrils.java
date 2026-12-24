package com.codex.blacklight.client.renderer.layer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.OverlayTexture;

/** Temporary strands wrapping the arm during growth and retraction. Joint local, no world lag. */
public final class BiomassTendrils {
    private BiomassTendrils() {}
    public static void charge(PoseStack stack,VertexConsumer out,int light,float intensity,float length,float time){
        // Draw the complete set with one material writer. ConsumedMobVisuals.tube
        // detects this scope and retains its native fallback on other consumers.
        double radius=.135+.018*intensity;
        double width=.012+.013*intensity;
        try(var page=com.codex.blacklight.client.renderer.ShaderQuads.beginModel(out)){
            for(int strand=0;strand<3;strand++){
                int color=strand==1?0xff65251f:0xff201c20;
                double shift=strand*Math.PI*2/3;
                double phase=shift-time*.10;
                var from=new net.minecraft.world.phys.Vec3(Math.cos(phase)*radius,0,Math.sin(phase)*radius);
                for(int i=1;i<=24;i++){
                    double u=i/24.;
                    double b=u*Math.PI*3+shift-time*.10;
                    var to=new net.minecraft.world.phys.Vec3(Math.cos(b)*radius,u*length,Math.sin(b)*radius);
                    com.codex.blacklight.client.renderer.ConsumedMobVisuals.tube(stack,out,light,from,to,width,color);
                    from=to;
                }
            }
        }
    }
    public static void render(PoseStack stack,VertexConsumer out,int light,float progress,float length,float time) {
        if(progress<=.001F||progress>=.999F)return;
        float envelope=(float)Math.sin(Math.PI*progress);
        var pose=stack.last();
        for(int strand=0;strand<3;strand++) {
            int color=strand==1?0xff892b27:0xff262525;
            float radius=.127F+.047F*envelope;
            for(int segment=0;segment<18;segment++) {
                float t=segment/18F,nt=(segment+1)/18F;
                float a=t*9+strand*2.094F+time*.07F,b=nt*9+strand*2.094F+time*.07F;
                float x=(float)Math.cos(a)*radius,z=(float)Math.sin(a)*radius;
                float nx=(float)Math.cos(b)*radius,nz=(float)Math.sin(b)*radius;
                float y=t*length*progress,ny=nt*length*progress;
                float w=.016F*envelope*(1-.65F*t);
                for(int k=0;k<6;k++) {
                    double u=k*Math.PI/3,v=(k+1)*Math.PI/3;
                    vertex(out,pose,x+w*(float)Math.cos(u),y,z+w*(float)Math.sin(u),color,light);
                    vertex(out,pose,nx+w*(float)Math.cos(u),ny,nz+w*(float)Math.sin(u),color,light);
                    vertex(out,pose,nx+w*(float)Math.cos(v),ny,nz+w*(float)Math.sin(v),color,light);
                    vertex(out,pose,x+w*(float)Math.cos(v),y,z+w*(float)Math.sin(v),color,light);
                }
            }
        }
    }
    private static void vertex(VertexConsumer out,PoseStack.Pose pose,float x,float y,float z,int color,int light) {
        float len=(float)Math.sqrt(x*x+z*z);
        out.vertex((pose).pose(),x,y,z).color(color).uv(.5F,.5F).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                .normal((pose).normal(),x/len,0,z/len).endVertex();
    }
}
