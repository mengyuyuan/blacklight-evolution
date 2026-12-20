package com.codex.blacklight.client.model;

import com.codex.blacklight.client.renderer.ConsumeAnatomy;
import com.codex.blacklight.client.tuning.JacketPreference;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import static com.codex.blacklight.client.model.HoodedJacket.Fit.*;
import static org.junit.jupiter.api.Assertions.*;

class JacketVisibilityTest {
    @Test void legacyPreferencesMigrateWithoutSharingOrLosingOtherSettings(){
        var p=new Properties();
        assertEquals(JacketPreference.DEFAULT,JacketPreference.read(p));
        p.setProperty("mercer","true");
        p.setProperty("other","77");
        p.setProperty("jacket","0");
        assertEquals(JacketPreference.DEFAULT,JacketPreference.read(p));
        p.setProperty("jacket","1");
        assertEquals(0,JacketPreference.read(p).outfit());
        p.setProperty("outfit","3");
        p.setProperty("shareJacket","true");
        p.setProperty("showJackets","false");
        var retired=JacketPreference.read(p);
        assertEquals(0,retired.outfit());
        assertTrue(retired.share());
        assertFalse(retired.showOthers());
        assertEquals(0,retired.publicChoice());
        retired.write(p);
        assertEquals("0",p.getProperty("outfit"));
        assertEquals("77",p.getProperty("other"));
        assertFalse(p.containsKey("mercer"));
        p.remove("outfit");p.remove("shareJacket");p.remove("showJackets");
        p.setProperty("mercer","false");
        p.setProperty("jacket","2");
        assertEquals(new JacketPreference(2,false,true),JacketPreference.read(p));
        p.setProperty("outfit","1");
        p.setProperty("mercer","true");
        assertEquals(1,JacketPreference.read(p).outfit());
        var v=new JacketPreference(1,true,false);
        v.write(p);
        assertEquals(v,JacketPreference.read(p));
        assertEquals("77",p.getProperty("other"));
        p.setProperty("outfit","99");
        assertEquals(0,JacketPreference.read(p).publicChoice());
    }
    @Test void savedOutfitIdsStayStableAcrossRetirement(){
        for(int id:new int[]{-1,0,1,2,3,4,5,6,100}){
            var v=new JacketPreference(id,true,true);
            var p=new Properties();
            v.write(p);
            assertEquals(id==1||id==2||id==4||id==5?id:0,v.outfit());
            assertEquals(v,JacketPreference.read(p));
        }
    }
    @Test void bothEndsControlVisibilityAndLocalOutfitsNeverLeaveThisClient(){
        for(int choice=-1;choice<=5;choice++){
            var local=new JacketPreference(choice,false,true);
            var publicLook=new JacketPreference(choice,true,false);
            int expected=choice==1||choice==2?choice:0;
            assertEquals(0,local.publicChoice());
            assertEquals(expected,publicLook.publicChoice());
            assertEquals(0,publicLook.remoteChoice(choice));
            assertEquals(expected,local.remoteChoice(choice));
        }
    }
    @Test void onlyThreeWireStatesAreValid(){
        for(int i=-1;i<=256;i++)assertEquals(i>=0&&i<=2,com.codex.blacklight.network.JacketPayload.valid(i));
    }
    @Test void helmetFoldsHoodAndChestOnlyKeepsAnUncoveredHead(){
        assertSame(RAISED,of(1,false,false,false));
        assertSame(LOWERED,of(1,true,false,false));
        assertSame(NONE,of(1,true,true,false));
        assertSame(HOOD_ONLY,of(1,false,true,false));
        assertSame(NONE,of(2,false,true,false));
        assertSame(NONE,of(3,false,false,false));
        assertSame(LOWERED_CLEAR,of(1,true,false,true));
        for(boolean slim:new boolean[]{true,false}){
            for(var panel:HoodedJacket.panels(slim)){
                assertEquals(panel.anatomy()==ConsumeAnatomy.HEAD,HOOD_ONLY.accepts(panel,false));
                if(panel.anatomy()==ConsumeAnatomy.HEAD)assertFalse(LOWERED.accepts(panel,false));
                if(panel.anatomy()==ConsumeAnatomy.BODY && panel.z()>1.5F){
                    assertFalse(LOWERED_CLEAR.accepts(panel,false));
                    assertFalse(RAISED_CLEAR.accepts(panel,false));
                }
            }
        }
    }
    @Test void distantCoatKeepsBothArmsBodyAndHoodWithLessDetail(){
        for(boolean slim:new boolean[]{true,false})for(var fit:new HoodedJacket.Fit[]{RAISED,LOWERED}){
            var panels=HoodedJacket.panels(slim);
            long near=panels.stream().filter(p->fit.accepts(p,false)).count();
            var far=panels.stream().filter(p->fit.accepts(p,true)).toList();
            assertTrue(far.size()<near*.62);
            for(int part:new int[]{ConsumeAnatomy.BODY,ConsumeAnatomy.RIGHT_ARM,ConsumeAnatomy.LEFT_ARM})
                assertTrue(far.stream().anyMatch(p->p.anatomy()==part));
            assertTrue(far.stream().anyMatch(p->p.hood()==(fit.up?HoodedJacket.UP:HoodedJacket.DOWN)));
        }
    }
    @Test void completeSetsKeepLocalIdsAndRestoreTheirHoodCut(){
        for(int i:new int[]{4,5}){
            var preference=new JacketPreference(i,true,true);
            var values=new Properties();
            preference.write(values);
            assertEquals(preference,JacketPreference.read(values));
            assertEquals(i-3,JacketPreference.jacketCut(i));
            assertEquals("0",values.getProperty("jacket"));
            assertEquals(0,preference.publicChoice());
            assertEquals(0,preference.remoteChoice(i));
        }
        assertEquals(0,JacketPreference.jacketCut(3));
        assertEquals(0,JacketPreference.jacketCut(6));
        assertEquals(JacketPreference.DEFAULT,new JacketPreference(6,false,true));
    }
    @Test void eachArmorSlotOnlyDisplacesItsOwnLowerLayer(){
        var panels=HoodedJacket.panels(false);
        for(int choice:new int[]{4,5})for(boolean pants:new boolean[]{true,false})for(boolean boots:new boolean[]{true,false}){
            var wear=HoodedJacket.Legwear.of(choice,pants,boots);
            for(int part:new int[]{ConsumeAnatomy.LEFT_LEG,ConsumeAnatomy.RIGHT_LEG}){
                var leg=panels.stream().filter(p->p.anatomy()==part).toList();
                for(boolean far:new boolean[]{true,false}){
                    assertEquals(!pants,leg.stream().anyMatch(p->wear.accepts(p,far)&&p.y()<16));
                    assertEquals(!boots,leg.stream().anyMatch(p->wear.accepts(p,far)&&p.y()+p.h()>=24));
                }
            }
        }
    }
    @Test void jacketOnlyAndLegacyChoicesNeverCoverThePlayersLegs(){
        for(int i=0;i<=3;i++)assertSame(HoodedJacket.Legwear.NONE,HoodedJacket.Legwear.of(i,false,false));
        for(var p:HoodedJacket.panels(true)){
            if(p.anatomy()==ConsumeAnatomy.LEFT_LEG||p.anatomy()==ConsumeAnatomy.RIGHT_LEG){
                for(var fit:HoodedJacket.Fit.values())assertFalse(fit.accepts(p,false));
                assertTrue(p.y()>=11.8F && p.y()+p.h()<=24.1F);
                assertEquals(p.rgb(),HoodedJacket.weave(p,.73F,1));
            }else assertFalse(HoodedJacket.Legwear.BOTH.accepts(p,false));
        }
    }
    @Test void bothSetsRetainTheHoodAndBackClearances(){
        for(boolean slim:new boolean[]{false,true})for(int choice:new int[]{4,5}){
            int cut=JacketPreference.jacketCut(choice);
            assertSame(LOWERED,of(cut,true,false,false));
            assertSame(choice==4?HOOD_ONLY:NONE,of(cut,false,true,false));
            var fit=of(cut,false,false,true);
            for(var p:HoodedJacket.panels(slim)){
                assertTrue(p.w()>0 && p.h()>0 && p.d()>0);
                if(p.anatomy()==ConsumeAnatomy.BODY && p.z()>=1.5F)assertFalse(fit.accepts(p,false));
            }
        }
    }
    @Test void firstAndThirdPersonCuffsRetractAtTheSameTime(){
        for(boolean slim:new boolean[]{true,false})for(boolean guard:new boolean[]{true,false})
            for(float value:new float[]{0,.11F,.12F,.3F,.42F,.71F}){
                var cuff=HoodedJacket.panels(slim).stream().filter(p->p.anatomy()==ConsumeAnatomy.RIGHT_ARM&&p.y()>=9).findFirst().orElseThrow();
                assertEquals(HoodedJacket.showCuff(value,guard),HoodedJacket.show(cuff,value,guard,false));
                assertEquals(!guard&&value<.12F,HoodedJacket.showCuff(value,guard));
            }
    }
}
