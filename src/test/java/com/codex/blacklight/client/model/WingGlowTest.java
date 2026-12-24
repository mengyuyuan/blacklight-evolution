package com.codex.blacklight.client.model;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.*;

class WingGlowTest {
    private static int[] face(float u0,float v0,float u1,float v1){
        int[] f=new int[16];
        for(int v=0;v<4;v++){
            f[v*4]=v*6;f[v*4+1]=v;
            f[v*4+2]=Float.floatToRawIntBits(v==0||v==3?u0:u1);
            f[v*4+3]=Float.floatToRawIntBits(v<2?v0:v1);
        }
        return f;
    }
    @Test void customAtlasAndWrappedOrFilteredCoordinatesStayVisible(){
        var corners=face(.25F,.25F,.50F,.50F);
        assertSame(corners,WingGlow.FULL.select(corners));
        var black=new WingGlow(16,(x,y)->0xff000000);
        assertEquals(0,black.select(corners).length);
        var lit=new WingGlow(16,(x,y)->x==6&&y==3?0xff000010:0);
        assertSame(corners,lit.select(corners));
        int[] edge=face(0,.5F,.25F,1);
        assertSame(edge,black.select(edge));
        int[] uv=face(-.25F,0,1.25F,1);
        assertSame(uv,black.select(uv));
        assertSame(corners,new WingGlow(16,(x,y)->0xffff00).select(corners));
    }
    @Test void stockAtlasPreservesEveryLitFaceInOrder() throws Exception {
        try(var source=getClass().getResourceAsStream("/assets/blacklight/textures/sovereign_wings_emissive.png");
            var geo=getClass().getResourceAsStream("/assets/blacklight/wing_models/sovereign_wings.json")){
            var image=ImageIO.read(source);
            var mask=new WingGlow(image.getWidth(),image::getRGB);
            var model=new SovereignWingModel();
            var index=SovereignWingModel.class.getDeclaredField("corners");index.setAccessible(true);
            var corners=(int[])index.get(model);
            var filtered=mask.select(corners);
            var elements=JsonParser.parseReader(new InputStreamReader(geo,StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("elements");
            int at=0,kept=0;
            for(var element:elements){
                var mesh=element.getAsJsonObject();
                int count=mesh.getAsJsonObject("faces").size()*16;
                if(mesh.get("_material").getAsInt()==6){
                    assertArrayEquals(Arrays.copyOfRange(corners,at,at+count),Arrays.copyOfRange(filtered,kept,kept+count));
                    kept+=count;
                }
                at+=count;
            }
            assertEquals(corners.length,at);
            assertEquals(kept,filtered.length);
            assertTrue(kept>0 && kept<at/4);
        }
    }
}
