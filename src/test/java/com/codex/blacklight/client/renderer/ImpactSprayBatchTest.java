package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ImpactSprayBatchTest {
    private record Sample(Vector3f point, int color) {}

    @Test void packedDiscRetainsEveryPositionAlphaAndFeatheredQuad() {
        var stack=new PoseStack();
        stack.translate(2,-7,.37);
        stack.mulPose(new Quaternionf().rotationYXZ(.4F,-.3F,.12F));
        stack.scale(.81F,1.22F,.7F);
        var pose=stack.last();
        var n=pose.normal().transform(0F,0F,1F,new Vector3f());
        int normal=CrowdStream.packNormal(n.x,n.y,n.z);
        var ring=new ImpactSpray.PackedRing();
        for(int pass=0;pass<2;pass++){
            var vertices=new ArrayList<Sample>();
            var center=new Vec3(.18+pass,1.25,-.6);
            ring.emit((x,y,z,color,u,v,overlay,light,packedNormal)->{
                assertEquals(.5F,u); assertEquals(.5F,v);
                assertEquals(OverlayTexture.NO_OVERLAY,overlay); assertEquals(213,light);
                assertEquals(normal,packedNormal);
                vertices.add(new Sample(new Vector3f(x,y,z),color));
            },pose,center,new Vec3(0,0,1),new Vec3(1,0,0),new Vec3(0,1,0),
                    1,.3,0x1234ab,0xd9,0x7b,.82,213,97,false);
            assertEquals(64,vertices.size());
            for(int i=0;i<8;i++){
                int[] slots={-1,i,i+1,-1,i,i,i+1,i+1};
                int[] alpha={0xd9,0x7b,0x7b,0xd9,0x7b,0,0,0x7b};
                for(int j=0;j<8;j++){
                    double angle=slots[j]*Math.PI*2/8;
                    double radius=slots[j]<0?0:alpha[j]==0?1:.82;
                    double x=Math.cos(angle), y=Math.sin(angle);
                    var expected=pose.pose().transformPosition((float)(center.x+x*(x<0?1.25:.7)*radius),
                            (float)(center.y+y*.3*radius),(float)center.z,new Vector3f());
                    var v=vertices.get(i*8+j);
                    assertEquals(expected,v.point());
                    assertEquals(alpha[j]<<24|0xab3412,v.color());
                }
            }
        }
    }
}
