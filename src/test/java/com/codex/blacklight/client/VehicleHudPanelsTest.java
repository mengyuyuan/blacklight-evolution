package com.codex.blacklight.client;

import java.util.List;
import net.minecraft.client.StringSplitter;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VehicleHudPanelsTest {
    @Test void rotorAndGroundReadoutsClearBothBiomassRowsAndTheHotbar() {
        for(int width:new int[]{320,427,640,800,960})for(int top:new int[]{54,62})for(int rows:new int[]{3,5,8,11}){
            var box=VehicleHudPanels.details(width,240,rows,top);
            assertTrue(box.y()-4>=top);
            assertTrue(box.bottom(rows)+4<=160.01f);
            assertTrue(box.x()+box.width()*box.scale()+4<=width/2);
            assertTrue(box.scale()>=.75f&&box.scale()<=1);
            var panel=new HealthHudLayout.Bounds(box.x()-4,box.y()-4,
                    (int)Math.ceil(box.x()+box.width()*box.scale())+4,(int)Math.ceil(box.bottom(rows))+4);
            var meter=new HealthHudLayout.Position(10,10);
            assertEquals(meter,HealthHudLayout.avoid(meter,HealthHudLayout.meterWidth(width),top-16,240,List.of(panel)));
        }
    }

    @Test void movingTheMeterIntoTheCockpitColumnKeepsBothReadable() {
        var box=VehicleHudPanels.details(640,360,7,10);
        var panel=new HealthHudLayout.Bounds(box.x()-4,box.y()-4,box.x()+box.width()+4,(int)box.bottom(7)+4);
        var meter=HealthHudLayout.avoid(new HealthHudLayout.Position(15,38),180,47,360,List.of(panel));
        assertEquals(15,meter.x());
        assertFalse(panel.overlaps(meter.x(),meter.y(),180,47));
    }

    @Test void hatchIconLeavesReticleAndActionbarClearAtMinimumGuiScale() {
        for(int width:new int[]{320,427,640,800})for(boolean mouse:new boolean[]{true,false}){
            var p=VehicleHudPanels.hatchPrompt(width,240,1,mouse?89:248,11,mouse);
            assertTrue(p.x()>=7&&p.x()+p.width()<=width-7);
            assertTrue(p.y()>240/2+5&&p.y()+p.height()<=240-84);
            assertTrue(Math.abs(width-(2*p.x()+p.width()))<=1);
        }
    }

    @Test void bothBindingsAndTheirVerbsRemainWholeAfterTakeoverStarts() {
        var split=new StringSplitter((c,style)->c>=0x2E80?9:6);
        for(int screen:new int[]{320,427,800})for(String[] cue:new String[][]{
                {"Break in","Left Button · Strike",""},
                {"Assimilate","Left Shift · Detach",""},
                {"Hold tight","Right Button · Grab","Space · Jump away / Left Shift · Detach"},
                {"已抓稳","鼠标右键 · 劫持","空格 · 跳离 / 左 Shift · 脱离"},
                {"Hold tight","Release Extended Mouse Button Twelve, then press again","Space · Jump away"}}){
            int title=(int)split.stringWidth(cue[0]),action=(int)split.stringWidth(cue[1]),extra=(int)split.stringWidth(cue[2]);
            var prompt=VehicleHudPanels.prompt(screen,62,title,action,extra);
            assertTrue(prompt.y()-5>=62);
            assertTrue(prompt.x()+prompt.width()+6<=screen);
            assertEquals(title+action+9>prompt.width(),prompt.stacked());
            for(String text:cue)if(!text.isEmpty()){
                var lines=split.splitLines(FormattedText.of(text),prompt.width(),Style.EMPTY);
                for(var line:lines)assertTrue(split.stringWidth(line)<=prompt.width());
                assertEquals(text.replace(" ",""),lines.stream().map(FormattedText::getString)
                        .reduce("",String::concat).replace(" ",""));
            }
        }
    }
}
