package com.codex.blacklight.client.model;

import com.google.gson.*;
import com.mojang.blaze3d.vertex.PoseStack;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ShieldFixedShellTest {
    @Test void plateAndSpikedShieldKeepBothWindingOrdersAtEveryDamageStage() throws Exception {
        for(String file:new String[]{"shield_block","shield_heller_spiked"}){
            String path="/assets/blacklight/models/"+file+".json";
            var model=new BlockShieldModel(path);
            try(var in=new InputStreamReader(getClass().getResourceAsStream(path),StandardCharsets.UTF_8)){
                var source=JsonParser.parseReader(in).getAsJsonObject();
                for(int stage=0;stage<3;stage++){
                    var mesh=model.fixedShell(stage);
                    assertSame(mesh,model.fixedShell(stage));
                    for(int side=0;side<2;side++)check(source,mesh,stage,side);
                }
            }
        }
    }
    private static Vector3f point(JsonArray values,int index){
        var xyz=values.get(index).getAsJsonArray();
        return new Vector3f(xyz.get(0).getAsFloat(),xyz.get(1).getAsFloat(),xyz.get(2).getAsFloat());
    }
    private static void check(JsonObject source,BlockShieldModel.FixedShell mesh,int stage,int side) {
        int at=0,light=0;
        var stack=new PoseStack();
        stack.translate(.35F,-.2F,-2);stack.scale(.8F,1F,.94F);
        float sign=side==0?1:-1;
        mesh.project(stack.last(),sign,new Vector3f());
        for(var entry:source.getAsJsonArray("parts")){
            var part=entry.getAsJsonObject();
            if(part.get("maxStage").getAsInt()<stage)continue;
            var points=part.getAsJsonArray("points");var uv=part.getAsJsonArray("uv");
            int f=0;
            for(var face:source.getAsJsonArray("faces")){
                if((part.get("mask").getAsInt()&(1<<f++))==0)continue;
                var indices=face.getAsJsonArray();
                var a=point(points,indices.get(0).getAsInt());
                var normal=point(points,indices.get(1).getAsInt()).sub(a)
                        .cross(point(points,indices.get(2).getAsInt()).sub(a)).normalize();
                for(int i=0;i<4;i++){
                    int v=side==0?i:3-i;
                    int[] corners=mesh.base[side];
                    int p=corners[at],n=corners[at+1];
                    var expected=point(points,indices.get(v).getAsInt());
                    assertEquals(expected,mesh.points[p/3]);
                    assertEquals(normal,mesh.normals[n]);
                    expected.x*=sign;stack.last().pose().transformPosition(expected);
                    assertEquals(expected.x,mesh.xyz[p]);assertEquals(expected.y,mesh.xyz[p+1]);assertEquals(expected.z,mesh.xyz[p+2]);
                    assertEquals(uv.get(v==1||v==2?2:0).getAsFloat(),Float.intBitsToFloat(corners[at+2]));
                    assertEquals(uv.get(v<2?1:3).getAsFloat(),Float.intBitsToFloat(corners[at+3]));
                    if(part.get("vein").getAsBoolean())for(int q=0;q<4;q++)assertEquals(corners[at+q],mesh.glow[side][light++]);
                    at+=4;
                }
            }
        }
        assertEquals(at,mesh.base[side].length);
        assertEquals(light,mesh.glow[side].length);
        assertTrue(mesh.points.length<at/4);
    }
}
