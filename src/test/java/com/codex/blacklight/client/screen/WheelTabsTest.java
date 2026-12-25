package com.codex.blacklight.client.screen;

import com.codex.blacklight.power.PowerWheel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WheelTabsTest {
    @Test void pageButtonsDoNotTakeAWeaponOrOverlapTheDefaultHealthRail() {
        for (int[] size : new int[][] {{320,240},{360,240},{480,270},{640,360},{854,480},{1920,1080}}) {
            int w=size[0],h=size[1];
            var tabs=WheelTabs.layout(w,h);
            assertTrue(tabs.y()>=44 && tabs.y()+20<h);
            assertTrue(tabs.left()>=6 && tabs.right()+tabs.width()<=w-6 && tabs.width()>=50);
            for(int x:new int[] {tabs.left(),tabs.left()+tabs.width()-1,tabs.right(),tabs.right()+tabs.width()-1}){
                assertTrue(tabs.contains(x,tabs.y()));
                assertTrue(tabs.contains(x,tabs.y()+19));
                assertFalse(tabs.contains(x,tabs.y()+20));
                assertEquals(-1,PowerWheel.sector(x-w/2,tabs.y()+19-h/2,tabs.radius()*.38,tabs.radius()+12));
            }
            assertFalse(tabs.contains(w/2,h/2));
        }
    }
}
