package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class InfectedSkinPageTest {
    @Test void keepsTheOriginalGlowAndShadesOnlyTheBase() throws Exception {
        var glowColors = new ArrayList<Integer>();
        VertexConsumer glow = (VertexConsumer)Proxy.newProxyInstance(VertexConsumer.class.getClassLoader(),
                new Class<?>[]{VertexConsumer.class}, (proxy, method, args) -> {
                    assertEquals(14,args.length);
                    glowColors.add(CrowdStream.rgba((float)args[3],(float)args[4],(float)args[5],(float)args[6]));
                    return null;
                });
        for (float darken:new float[]{0F,.3F,1F}) {
            glowColors.clear();
            var result = new TestShaderPages();
            try (var page=result.batch()) {
                var skin = new InfectedSkinBuffers.Skin(null,glow,darken,page);
                for (int i=0;i<4;i++)
                    skin.vertex(i,2,3,.9F,.6F,.4F,1,.25F,.75F,32,64,0,1,0);
            }
            assertEquals(4,glowColors.size());
            assertEquals(1,result.received.size());
            int[] words=result.received.get(0);
            assertEquals(36,words.length);
            for (int i=0;i<4;i++) {
                assertEquals(CrowdStream.rgba(.9F,.6F,.4F,1),glowColors.get(i).intValue());
                assertEquals((float)i,Float.intBitsToFloat(words[i*9]));
                assertEquals(CrowdStream.rgba(.9F*(1-darken*.64F),.6F*(1-darken*.74F),.4F*(1-darken*.70F),1),words[i*9+3]);
                assertEquals(.75F,Float.intBitsToFloat(words[i*9+5]));
                assertEquals(32,words[i*9+6]);
                assertEquals(64,words[i*9+7]);
                assertEquals(CrowdStream.packNormal(0,1,0),words[i*9+8]);
            }
        }
    }
}
