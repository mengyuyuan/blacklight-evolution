package com.codex.blacklight.client.screen;

import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class InterfaceAtlasTest {
    @Test void menuSpritesArePresentAndNotBlank() throws Exception {
        try (var source = getClass().getResourceAsStream("/assets/blacklight/textures/gui/strain.png")) {
            assertNotNull(source);
            var image = ImageIO.read(source);
            assertEquals(512, image.getWidth());
            assertEquals(512, image.getHeight());
            for(int row=0;row<2;row++) for (int icon=0;icon<32;icon++) {
                int pixels=0;
                for (int y=0;y<16;y++) for(int x=0;x<16;x++)
                    if((image.getRGB(icon*16+x,192+row*16+y)>>>24)>0) pixels++;
                assertTrue(pixels>=10 && pixels<224, "icon "+icon+", row "+row);
            }
            assertNotEquals(image.getRGB(108,279),image.getRGB(420,279));
            assertEquals(0,image.getRGB(414,95)>>>24,"The outer wheel must not cover the hub");
        }
    }
}
