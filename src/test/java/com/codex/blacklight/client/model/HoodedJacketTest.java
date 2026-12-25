package com.codex.blacklight.client.model;

import com.codex.blacklight.client.renderer.ConsumeAnatomy;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HoodedJacketTest {
    @Test void allFirstPersonFabricsAreOpaqueAndMatchBothUpperArms(){
        for (var layer : HoodedJacket.SLEEVES) {
            assertEquals(255, layer.color() >>> 24);
            for (boolean slim : new boolean[]{false,true}) {
                for (int arm : new int[]{ConsumeAnatomy.LEFT_ARM, ConsumeAnatomy.RIGHT_ARM}) {
                    assertTrue(HoodedJacket.panels(slim).stream().anyMatch(p ->
                            p.anatomy()==arm && p.y()==layer.y() && p.rgb()==layer.color()));
                }
            }
        }
    }

    @Test void eachUpperArmHasTwoBandsThatStayAttachedInBothViews(){
        for(boolean slim:new boolean[]{true,false}){
            var panels=HoodedJacket.panels(slim);
            for(int arm:new int[]{ConsumeAnatomy.RIGHT_ARM,ConsumeAnatomy.LEFT_ARM}){
                var bands=panels.stream().filter(p->p.anatomy()==arm && p.rgb()==HoodedJacket.BAND).toList();
                assertEquals(2,bands.size());
                assertTrue(bands.get(0).y()+bands.get(0).h()<bands.get(1).y());
                for(var band:bands){
                    assertEquals(slim?3.95:4.95,band.w(),.001);
                    assertEquals(4.95,band.d(),.001);
                    assertTrue(HoodedJacket.Fit.LOWERED.accepts(band,true));
                    assertFalse(HoodedJacket.Fit.HOOD_ONLY.accepts(band,false));
                    for(float y:new float[]{band.y(),band.y()+band.h()}){
                        var blend=BlacklightSkinWeights.sample(arm,y,false);
                        assertTrue(blend.first().startsWith("Arm_"));
                        assertEquals(0,blend.secondWeight());
                    }
                    var hand=HoodedJacket.SLEEVES.stream().filter(s->s.y()==band.y()&&s.color()==band.rgb()).findFirst().orElseThrow();
                    for(float growth:new float[]{0,.35F,.64F,.67F,1}){
                        assertEquals(growth<.67F,hand.visible(growth,false));
                        assertEquals(hand.visible(growth,false),HoodedJacket.show(band,growth,false,false));
                    }
                }
                var cuff=panels.stream().filter(p->p.anatomy()==arm && p.rgb()==HoodedJacket.SHIRT).findFirst().orElseThrow();
                assertTrue(cuff.y()>10 && cuff.y()+cuff.h()<11);
                assertFalse(HoodedJacket.show(cuff,0,true,false));
                assertFalse(HoodedJacket.show(cuff,.12F,false,false));
            }
        }
    }

    @Test void bothArmWidthsLeaveHandsOpen(){
        for(boolean slim:new boolean[]{true,false}){
            var panels=HoodedJacket.panels(slim);
            for(int arm:new int[]{ConsumeAnatomy.RIGHT_ARM,ConsumeAnatomy.LEFT_ARM}){
                var sleeve=panels.stream().filter(p->p.anatomy()==arm).toList();
                assertFalse(sleeve.isEmpty());
                assertEquals(slim?3.96:4.96,sleeve.stream().mapToDouble(HoodedJacket.Panel::w).max().orElseThrow(),.001);
                assertTrue(sleeve.stream().allMatch(p->p.y()+p.h()<11));
            }
        }
    }
    @Test void hoodHasAForwardRidgeAndClearsTheEyesAfterDraping(){
        float[] ridge={0,-9F/16,-5F/16},temple={4F/16,-9F/16,-5F/16};
        HoodedJacket.drape(ridge);
        HoodedJacket.drape(temple);
        assertTrue(ridge[1]<temple[1] && ridge[2]<temple[2]);
        for(var p:HoodedJacket.panels(false)){
            if(p.anatomy()!=ConsumeAnatomy.HEAD)continue;
            for(float x:new float[]{p.x(),p.x()+p.w()})
                for(float y:new float[]{p.y(),p.y()+p.h()})
                    for(float z:new float[]{p.z(),p.z()+p.d()}){
                        float[] point={x/16,y/16,z/16};
                        HoodedJacket.drape(point);
                        assertTrue(point[1]*16<-6 || Math.abs(point[0])*16>3.75F || point[2]*16>4);
                    }
        }
    }
    @Test void skinReturnsAtTheFrameThatReleasesTheSleeve(){
        for(boolean slim:new boolean[]{true,false})for(int arm:new int[]{ConsumeAnatomy.LEFT_ARM,ConsumeAnatomy.RIGHT_ARM}){
            var sleeve=HoodedJacket.panels(slim).stream().filter(p->p.anatomy()==arm&&p.y()>5&&p.y()<6&&p.d()>4).findFirst().orElseThrow();
            for(float growth:new float[]{0,.12F,.35F,.36F,.52F,1}){
                assertEquals(growth<.36F,HoodedJacket.coversForearm(growth));
                assertEquals(HoodedJacket.coversForearm(growth),HoodedJacket.show(sleeve,growth,true,false));
            }
        }
    }
    @Test void embroideryOnlyShowsOnAnExposedJacketBack(){
        for(int choice:new int[]{1,2,4,5}){
            int cut=com.codex.blacklight.client.tuning.JacketPreference.jacketCut(choice);
            for(boolean helmet:new boolean[]{true,false}){
                assertTrue(HoodedJacket.Fit.of(cut,helmet,false,false).showBackPrint(false));
                assertFalse(HoodedJacket.Fit.of(cut,helmet,true,false).showBackPrint(false));
                assertFalse(HoodedJacket.Fit.of(cut,helmet,false,true).showBackPrint(false));
                assertFalse(HoodedJacket.Fit.of(cut,helmet,false,false).showBackPrint(true));
            }
        }
        assertFalse(HoodedJacket.Fit.NONE.showBackPrint(false));
    }

    @Test void bothDragonHeadsFitBelowTheFoldAndAboveTheHem() throws java.io.IOException {
        var shell=HoodedJacket.SHELL;
        for(boolean slim:new boolean[]{true,false})assertTrue(HoodedJacket.panels(slim).contains(shell));
        try(var stream=getClass().getResourceAsStream("/assets/blacklight/textures/entity/twin_dragon.png")){
            assertNotNull(stream);
            var print=javax.imageio.ImageIO.read(stream);
            int left=0,right=0;
            for(int v=0;v<print.getHeight();v++)for(int u=0;u<print.getWidth();u++){
                int color=print.getRGB(u,v);
                if((color>>>24)==0)continue;
                float y=shell.y()+(v+.5F)*shell.h()/print.getHeight();
                float x=shell.x()+(u+.5F)*shell.w()/print.getWidth();
                assertTrue(y>3.52F && y<10.86F);
                assertTrue(Math.abs(x)<3.65F);
                int r=(color>>>16)&255,g=(color>>>8)&255,b=color&255;
                assertTrue(r>g*2 && r>b*2,"The twin dragon print must stay red");
                if(y<6.5F && r>140){
                    if(x<-.6F)left++;
                    if(x>.6F)right++;
                }
            }
            assertTrue(left>100 && right>100);
        }
    }

    @Test void openVisorAndFoldedHood(){
        var panels=HoodedJacket.panels(false);
        assertTrue(panels.stream().anyMatch(p->p.hood()==HoodedJacket.DOWN));
        for(var p:panels){
            if(p.anatomy()==ConsumeAnatomy.HEAD){
                assertEquals(HoodedJacket.UP,p.hood());
                assertTrue(p.y()+p.h()<-6 || p.x()>3.75 || p.x()+p.w()<-3.75 || p.z()>4);
            }
        }
    }
}
