package com.codex.blacklight.client;

import com.codex.blacklight.client.vehicle.VehicleCamera;
import com.codex.blacklight.entity.MilitaryVehicle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** White aim gates are where the mouse commands the sight. The moving
 * diamond follows the last replicated barrel and clips to cover. */
final class VehicleGunsight {
    private static final int WHITE=0xfff4f5de,GOLD=0xffffbc59,COOL=0xff99f3d9,RED=0xffff7451,SHADOW=0xb00b1014;
    private VehicleGunsight(){}
    private static void stroke(GuiGraphics g,int x,int y,int w,int h,int color){
        g.fill(x-1,y-1,x+w+1,y+h+1,SHADOW);g.fill(x,y,x+w,y+h,color);
    }
    private static void diamond(GuiGraphics g,int x,int y,int color){
        for(int shadow=1;shadow>=0;shadow--)for(int i=-4;i<=4;i++){
            int dy=4-Math.abs(i);
            for(int side=-1;side<=1;side+=2){
                int top=y+side*dy;
                g.fill(x+i-shadow,top-shadow,x+i+1+shadow,top+1+shadow,shadow==1?SHADOW:color);
            }
        }
    }
    static void draw(GuiGraphics g,Minecraft mc,MilitaryVehicle vehicle){
        if(mc.screen!=null||!VehicleCamera.armed(vehicle,mc.player))return;
        var solution=VehicleSight.current(vehicle);if(solution==null)return;
        int w=g.guiWidth(),h=g.guiHeight(),x=w/2,y=h/2;
        String weapon=solution.secondary()?vehicle.secondaryWeapon():vehicle.selectedPrimaryWeapon();
        var gun=vehicle.definition().weapons().get(weapon);
        if(gun==null)return;
        long left=Math.max(0,vehicle.cooldownUntil(weapon)-mc.level.getGameTime());
        boolean empty=vehicle.ammunition(gun.ammunitionId())<=0;
        boolean limited=solution.request().atLimit();
        boolean moving=solution.error()>.8f;
        int color=empty||solution.obstruction()||limited?RED:moving||left>0||solution.outOfRange()?GOLD:COOL;
        boolean zoom=VehicleCamera.magnification(1)>1.1;
        var clip=TargetLockHud.handTarget(solution.bore());
        if(clip!=null&&clip.isFinite()){
            var pt=WorldHudProjection.waypointBearing(clip);
            int edge=mc.options.getCameraType().isFirstPerson()?w/10+10:11;
            int pad=mc.options.getCameraType().isFirstPerson()?h/7+10:11;
            int bx=Mth.clamp(Math.round((1+pt.x)*w*.5f),edge,w-edge);
            int by=Mth.clamp(Math.round((1-pt.y)*h*.5f),pad,h-pad);
            if(Math.abs(bx-x)+Math.abs(by-y)>=4)diamond(g,bx,by,color);
        }
        if(!mc.options.getCameraType().isFirstPerson())stroke(g,x-1,y-1,3,3,WHITE);
        for(int s=-1;s<=1;s+=2){
            int a=x+10*s;
            stroke(g,a-(s<0?9:0),y,10,1,WHITE);
            stroke(g,a,y-3,1,7,WHITE);
            if(zoom)for(int i=1;i<5;i++)stroke(g,x+s*(20+7*i),y-1,1,i%2==0?5:3,WHITE);
        }
        // A short breech progress bar under the reticle never covers the target.
        int bar=y+14;
        g.fill(x-17,bar-1,x+17,bar+3,SHADOW);
        int ready=empty?0:Mth.clamp(Math.round(32*(1-left/(float)gun.cooldownTicks())),0,32);
        if(ready>0)g.fill(x-16,bar,x-16+ready,bar+2,color);
        String label=empty?"empty":solution.obstruction()?"blocked":limited?"limit":moving?"slew":solution.outOfRange()?"range":null;
        if(label!=null){
            var text=Component.translatable("hud.blacklight.sight."+label);
            g.drawCenteredString(mc.font,text,x,y+20,color);
        }else if(left>0&&gun.cooldownTicks()>8){
            long ds=(left+1)/2;
            g.drawCenteredString(mc.font,ds/10+"."+ds%10+" s",x,y+20,GOLD);
        }
        if(solution.measured()||zoom){
            String text=(solution.measured()?Math.round(solution.distance())+" m":"—")+(zoom?"  2×":"");
            g.drawString(mc.font,text,x+(zoom?55:25),y-4,WHITE,true);
        }
    }
}
