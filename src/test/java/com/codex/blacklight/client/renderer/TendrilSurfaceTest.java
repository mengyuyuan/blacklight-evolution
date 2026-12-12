package com.codex.blacklight.client.renderer;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import javax.imageio.ImageIO;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class TendrilSurfaceTest {
    @Test void subdivisionPreservesStraightLinesAndCornersStaySoft() {
        Vec3 unit=new Vec3(1,0,0);
        Vec3 mid=BioBombSkin.mid(Vec3.ZERO,unit,unit.scale(2),unit.scale(3));
        assertEquals(0,mid.distanceTo(unit.scale(1.5)),1.e-6);
        Vec3 c=BioBombSkin.mid(Vec3.ZERO,unit,unit.add(0,1,0),unit.add(0,2,0));
        assertTrue(c.x>1 && c.x<1.10 && c.y>.4 && c.y<.5);
    }
    @Test void contractionHasAThinWakeAndNoLongUnbrokenBand() {
        assertEquals(1,BioBombSkin.pulse(.6,.6),1.e-8);
        assertEquals(.23,BioBombSkin.pulse(.45,.6),1.e-8);
        assertEquals(0,BioBombSkin.pulse(.75,.6),1.e-8);
        assertEquals(0,BioBombSkin.pulse(.6,.1),1.e-8);
    }
    @Test void frozenContactWillNotHideTheArmDuringAnimationBlendIn() {
        for(int start:new int[]{3,5,9}) {
            assertEquals(1,TendrilCastMesh.reach(TendrilCastMesh.contactClock(0,start,true),start,start+3),1.e-6);
            assertEquals(0,TendrilCastMesh.reach(TendrilCastMesh.contactClock(0,start,false),start,start+3),1.e-6);
            assertEquals(0,TendrilCastMesh.reach(TendrilCastMesh.contactClock(start+8,start,true),start,start+3),1.e-6);
        }
    }
    @Test void elbowTractsConvergeOnImpactAndPeelAwayOnTheReturn() {
        assertEquals(0,TendrilCastMesh.elbowRelease(-.1,.5,true),1.e-8);
        assertEquals(0,TendrilCastMesh.elbowRelease(1,1,true),1.e-8);
        assertTrue(TendrilCastMesh.elbowRelease(3,.5,true)>TendrilCastMesh.elbowRelease(3,.5,false));
    }
    @Test void surfaceRetainsDarkReliefAndASeparateWarmFilament() throws Exception {
        var im=ImageIO.read(Path.of("src/main/resources/assets/blacklight/textures/entity/sinew_field.png").toFile());
        assertEquals(256,im.getWidth());
        assertEquals(768,im.getHeight());
        int dark=0,light=0,warm=0;
        for(int j=0;j<760;j++)for(int i=0;i<256;i++){
            int rgb=im.getRGB(i,j),r=(rgb>>16)&255,g=(rgb>>8)&255;
            if(g<72) dark++;
            if(g>95) light++;
            if(r>149 && g<92) warm++;
        }
        assertTrue(dark>110000 && light>200 && warm>100 && warm<18000);
        assertEquals(0xf9f2ea,im.getRGB(75,755)&0xffffff);
        assertEquals(0xff913d,im.getRGB(75,764)&0xffffff);
    }
}
