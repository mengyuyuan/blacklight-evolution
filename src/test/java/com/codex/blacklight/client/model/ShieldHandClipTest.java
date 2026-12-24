package com.codex.blacklight.client.model;

import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;
import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.*;

class ShieldHandClipTest {
    @Test void rejectOnlyACommonOutsidePlane(){
        var mask=new BlockShieldModel.HandClip();
        var projection=new Matrix4f().perspective((float)Math.PI/2,1,.05F,100);
        var view=new Matrix4f();
        float[] xyz={2,0,-1, 3,0,-1, 3,1,-1, 2,1,-1};
        int[] corners={0,0,0,0, 3,0,0,0, 6,0,0,0, 9,0,0,0};
        assertFalse(mask.project(xyz,new Matrix4f(),view));
        assertFalse(mask.project(xyz,projection,new Matrix4f().m01(Float.NaN)));
        assertTrue(mask.project(xyz,projection,view));
        assertEquals(0,mask.select(corners));
        xyz[0]=1.05F;
        mask.project(xyz,projection,view);
        assertEquals(16,mask.select(corners),"guard band");
        xyz[0]=-2;
        mask.project(xyz,projection,view);
        assertEquals(16,mask.select(corners),"all points outside, but the face crosses the viewport");
        xyz[0]=2;xyz[2]=1;
        mask.project(xyz,projection,view);
        assertEquals(16,mask.select(corners),"eye plane");
        assertEquals(0,mask.select(new int[0]));
    }
    @Test void nativeItemKeepsAllPotentiallyVisibleFacesAndEmissionInOrder(){
        var mask=new BlockShieldModel.HandClip();
        for(boolean dual:new boolean[]{false,true}){
            var shield=new BlockShieldModel("/assets/blacklight/models/"+(dual?"shield_heller_spiked":"shield_block")+".json");
            var shell=shield.fixedShell(0);
            for(float fov:new float[]{40,70,92,110})for(int side=0;side<2;side++){
                var stack=new PoseStack();
                var frame=stack.last().pose();
                if(side==1)frame.scale(-1,1,1);
                if(dual)frame.translate(-.161F,.143F,-.116F).scale(.82F);
                else frame.translate(-.043F,.129F,-.04F);
                frame.translate(-.56F,-.52F,-.72F).translate(-10F/16,0,-10F/16)
                        .rotateY((float)Math.toRadians(-180)).rotateZ((float)Math.toRadians(-5)).scale(1.25F)
                        .translate(-.5F,-.5F,-.5F).scale(1,-1,-1).mul(shield.itemFrame());
                var lens=new Matrix4f().perspective((float)Math.toRadians(fov),16F/9,.05F,100);
                var view=new Matrix4f().rotateY(.036F).translate(.006F,.002F,0);
                shell.project(stack.last(),1,new Vector3f());
                assertTrue(mask.project(shell.xyz,lens,view));
                for(var source:new int[][]{shell.base[side],shell.glow[side]}){
                    int count=mask.select(source),dst=0;
                    for(int i=0;i<source.length;i+=16){
                        if(dst<count&&Arrays.equals(source,i,i+16,mask.visible,dst,dst+16)){
                            dst+=16;continue;
                        }
                        int planes=15;
                        for(int j=0;j<16;j+=4){
                            int pos=source[i+j];
                            var v=new Vector4f(shell.xyz[pos],shell.xyz[pos+1],shell.xyz[pos+2],1);
                            lens.transform(view.transform(v));
                            assertTrue(v.w>0);
                            planes&=(v.x < -v.w?1:v.x>v.w?2:0) | (v.y < -v.w?4:v.y>v.w?8:0);
                        }
                        assertNotEquals(0,planes);
                    }
                    assertEquals(dst,count);
                    if(fov==70 && source==shell.base[side]){
                        assertTrue(count>0);
                        assertTrue(count<source.length*.8);
                    }
                }
            }
        }
    }
}
