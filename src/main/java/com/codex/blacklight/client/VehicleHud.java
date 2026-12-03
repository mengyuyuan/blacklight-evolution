package com.codex.blacklight.client;

import com.codex.blacklight.entity.MilitaryVehicle;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import java.util.ArrayList;
import java.util.List;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class VehicleHud {
    private VehicleHud(){}
    public record Layout(int x,int y,int width,float scale) {
        public float lineY(int line){return y+line*10*scale;}
        public float bottom(int lines){return lineY(lines);}
    }
    /** GUI coordinates; leave vanilla's actionbar and hotbar unobstructed. */
    public static Layout layout(int width,int height,int lines){
        return new Layout(8,28,Math.min(260,(width-24)/2),Math.min(1,(height-112F)/(Math.max(1,lines)*10)));
    }
    /** Resolve live mappings each frame so remapping and unbound keys stay truthful. */
    public static Component controlHints(net.minecraft.client.KeyMapping[] mappings){
        return controlHints(mappings,true,true);
    }
    public static Component controlHints(net.minecraft.client.KeyMapping[] mappings,boolean driver,boolean weaponOperator){
        var hints=Component.empty();
        if(driver)hints.append(Component.translatable("hud.blacklight.vehicle_drive_controls",
                keyLabel(mappings,"key.forward"),keyLabel(mappings,"key.left"),keyLabel(mappings,"key.back"),
                keyLabel(mappings,"key.right"),keyLabel(mappings,"key.jump")));
        else hints.append(Component.translatable("hud.blacklight.vehicle_passenger_controls"));
        if(weaponOperator)hints.append(" · ").append(Component.translatable("hud.blacklight.vehicle_fire_controls",
                keyLabel(mappings,"key.attack"),keyLabel(mappings,"key.use"),keyLabel(mappings,"key.blacklight.vehicle_next_ammo")));
        return hints.append(" · ").append(Component.translatable("hud.blacklight.vehicle_seat_controls",
                keyLabel(mappings,"key.sneak"),keyLabel(mappings,"key.blacklight.vehicle_next_seat")));
    }
    private static Component keyLabel(net.minecraft.client.KeyMapping[] mappings,String name){
        for(var key:mappings)if(key.getName().equals(name)&&!key.isUnbound())return key.getTranslatedKeyMessage();
        return Component.translatable("tutorial.blacklight.unbound");
    }
    private record Row(FormattedCharSequence text,int color) {}
    private static void add(List<Row> rows,net.minecraft.client.gui.Font font,Component text,int width,int color){
        for(var line:font.split(text,width))rows.add(new Row(line,color));
    }
    @SubscribeEvent public static void viewport(RenderGuiEvent.Pre event){
        var mc=Minecraft.getInstance();
        if(mc.player==null||mc.options.hideGui||mc.screen!=null||TacticalCameraController.active()||!(mc.player.getVehicle() instanceof MilitaryVehicle vehicle))return;
        var g=event.getGuiGraphics();
        if(mc.options.getCameraType().isFirstPerson()&&!vehicle.chassisId().equals("truck")) {
            int w=g.guiWidth(),h=g.guiHeight(),side=w/10,top=h/7;
            g.fill(0,0,w,top,0xFF121819);g.fill(0,h-top,w,h,0xFF121819);
            g.fill(0,top,side,h-top,0xFF121819);g.fill(w-side,top,w,h-top,0xFF121819);
        }
    }
    @SubscribeEvent public static void render(RenderGuiEvent.Post event){
        var mc=Minecraft.getInstance();
        if(mc.player!=null&&mc.player.getVehicle() instanceof com.codex.blacklight.entity.BlackwatchHelicopter craft){
            com.codex.blacklight.client.vehicle.HelicopterControls.hud(event.getGuiGraphics(),craft);return;
        }
        if(mc.player!=null&&mc.player.getVehicle() instanceof com.codex.blacklight.entity.CivilianVehicle car){
            if(!mc.options.hideGui&&mc.screen==null&&!TacticalCameraController.active())renderCivilianDashboard(event.getGuiGraphics(),mc,car);
            return;
        }
        if(mc.player==null||!(mc.player.getVehicle() instanceof MilitaryVehicle vehicle))return;
        var g=event.getGuiGraphics();
        if(mc.options.hideGui||mc.screen!=null||TacticalCameraController.active())return;
        String seat=vehicle.seatOf(mc.player.getUUID());
        var seatName=Component.translatable("seat.blacklight."+(seat==null?"passenger":seat));
        boolean compactHud=!com.codex.blacklight.config.GunplayClientConfig.SPEC.isLoaded()||com.codex.blacklight.config.GunplayClientConfig.COMPACT_VEHICLE_HUD.get();
        if(compactHud&&!ClientClawEvents.targetInfoKey().isDown()){
            int w=146,x=g.guiWidth()-w-8,y=g.guiHeight()-100;
            var seatStatus=seatName.getString();
            PrototypeHealthHud.reserve(x-5,y-4,x+w+4,y+42);
            BlacklightUi.hud(g,x-5,y-4,x+w+4,y+42,BlacklightUi.GOLD);
            g.drawString(mc.font,mc.font.plainSubstrByWidth(seatStatus,w),x,y,0xFFD6D6D6,false);
            y+=12;
            g.drawString(mc.font,Component.literal(Math.round(vehicle.health())+" / "+Math.round(vehicle.maxHealth())+" HP"),x,y,0xFFE8EDD9,false);
            g.fill(x,y+12,x+w,y+15,0xFF333A42);g.fill(x,y+12,x+(int)(w*Math.clamp(vehicle.health()/vehicle.maxHealth(),0,1)),y+15,0xFFCA7B65);
            String selected=vehicle.selectedPrimaryWeapon();var def=vehicle.definition().weapons().get(selected);
            if(def!=null){
                int cnt=vehicle.inventory().ammunition(def.ammunitionId());
                var text=Component.translatable("weapon.blacklight."+selected).getString()+"  "+cnt;
                if(vehicle.chassisId().equals("tank")&&!vehicle.emplacement()
                        &&vehicle.fieldEquipment()!=com.codex.blacklight.military.vehicle.FieldEquipment.HOWITZER){
                    String altId=selected.equals("tank_he")?"tank_ap_shell":"tank_he_shell";
                    text+=" | "+(selected.equals("tank_he")?"AP ":"HE ")+vehicle.inventory().ammunition(altId);
                }
                g.drawString(mc.font,mc.font.plainSubstrByWidth(text,w),x,y+20,cnt<=0?0xFFFF5E57:0xFFF7D699,false);
            }
            return;
        }
        int width=layout(g.guiWidth(),g.guiHeight(),0).width();var rows=new ArrayList<Row>();
        var status=Component.translatableWithFallback("hud.blacklight.vehicle_status","HP %s/%s | %s",Math.round(vehicle.health()),Math.round(vehicle.maxHealth()),
                seatName);
        add(rows,mc.font,status,width,0xFFE8EDD9);
        String weapon=vehicle.selectedPrimaryWeapon();
        if(!weapon.isEmpty()) {
            var definition=vehicle.definition().weapons().get(weapon);
            if(definition!=null) {
                var inventory=vehicle.inventory();
                var primary=Component.translatableWithFallback("hud.blacklight.vehicle_primary","Primary: %s",Component.translatable("hud.blacklight.vehicle_ammo",
                        Component.translatable("weapon.blacklight."+weapon),inventory.ammunition(definition.ammunitionId())));
                if(vehicle.chassisId().equals("tank")&&!vehicle.emplacement()
                        &&vehicle.fieldEquipment()!=com.codex.blacklight.military.vehicle.FieldEquipment.HOWITZER)
                    primary.append(Component.literal("  |  ")).append(Component.translatable("item.blacklight."+(weapon.equals("tank_he")?"tank_ap_shell":"tank_he_shell")))
                            .append(Component.literal(": "+inventory.ammunition(weapon.equals("tank_he")?"tank_ap_shell":"tank_he_shell")));
                add(rows,mc.font,primary,width,0xFFF7D699);
                var secondary=vehicle.definition().weapons().get(vehicle.secondaryWeapon());
                if(secondary!=null)add(rows,mc.font,Component.translatableWithFallback("hud.blacklight.vehicle_secondary","Secondary: %s",
                        Component.translatable("hud.blacklight.vehicle_ammo",Component.translatable("weapon.blacklight."+secondary.id()),inventory.ammunition(secondary.ammunitionId()))),width,0xFFF7D699);
            }
        }
        var layout=layout(g.guiWidth(),g.guiHeight(),rows.size());
        int drawY=Math.max(layout.y(),UtilityPowerControls.hudBottom()+4);
        int availH=g.guiHeight()-56-drawY-4;
        if(availH<12)return;
        float scale=Math.min(layout.scale(),Math.min(1.0F,availH/(float)Math.max(1,rows.size()*10)));
        int boxH=Math.min(availH,(int)Math.ceil(rows.size()*10*scale));
        int left=layout.x()-4,top=drawY-4,right=(int)Math.ceil(layout.x()+layout.width()*scale)+4,bottom=drawY+boxH+4;
        PrototypeHealthHud.reserve(left,top,right,bottom);
        g.fill(left,top,right,bottom,0xE0121819);
        g.pose().pushPose();
        try {
            g.pose().translate(layout.x(),drawY,0);g.pose().scale(scale,scale,1);
            for(int line=0;line<rows.size();line++)g.drawString(mc.font,rows.get(line).text(),0,line*10,rows.get(line).color(),false);
        }finally{g.pose().popPose();}
    }

    private static void renderCivilianDashboard(net.minecraft.client.gui.GuiGraphics g,Minecraft mc,com.codex.blacklight.entity.CivilianVehicle car){
        int w=148,x=g.guiWidth()-w-8,y=g.guiHeight()-100;
        int accent=car.breachProgress()>0?0xFFE84848:(car.sirenOn()?0xFF56B8FF:BlacklightUi.GOLD);
        PrototypeHealthHud.reserve(x-5,y-4,x+w+4,y+44);
        BlacklightUi.hud(g,x-5,y-4,x+w+4,y+44,accent);
        String name=Component.translatable("hud.blacklight.civ.variant."+car.variant().key()).getString();
        String kmh=car.speedKmh()+" km/h";
        int kmhW=mc.font.width(kmh);
        g.drawString(mc.font,mc.font.plainSubstrByWidth(name,Math.max(24,w-kmhW-6)),x,y,0xFFE8F0F4,false);
        g.drawString(mc.font,kmh,x+w-kmhW,y,car.isDrifting()?0xFFFFB258:0xFF8BE8C8,false);
        // RPM / speed strip
        float spdFrac=Math.clamp(Math.abs(car.forwardSpeed())/Math.max(0.1F,car.variant().maxSpeed),0F,1F);
        g.fill(x,y+11,x+w,y+14,0xFF222A32);
        g.fill(x,y+11,x+(int)(w*spdFrac),y+14,car.isDrifting()?0xFFFF9A42:(car.isBraking()?0xFFE85252:0xFF66D8B8));
        // Gear + Siren / Breach status line
        String gearKey=car.isDrifting()?"hud.blacklight.civ.gear_drift"
                :car.isReversing()?"hud.blacklight.civ.gear_reverse"
                :car.isBraking()?"hud.blacklight.civ.gear_brake":"hud.blacklight.civ.gear_drive";
        String gear=Component.translatable(gearKey).getString();
        int gearCol=car.isDrifting()?0xFFFFB860:car.isBraking()?0xFFFF7A72:0xFFB8D4DC;
        g.drawString(mc.font,gear,x,y+18,gearCol,false);
        if(car.breachProgress()>0){
            String br=Component.translatable("hud.blacklight.civ.breach_alert",car.breachProgress()).getString();
            g.drawString(mc.font,br,x+w-mc.font.width(br),y+18,0xFFFF5252,false);
        }else if(car.sirenOn()){
            String sr=Component.translatable("hud.blacklight.civ.siren_active").getString();
            int srCol=((car.tickCount/5)&1)==0?0xFFFF5C5C:0xFF5CB8FF;
            g.drawString(mc.font,sr,x+w-mc.font.width(sr),y+18,srCol,false);
        }
        // Hull HP bar
        float hpFrac=Math.clamp(car.health()/Math.max(1F,car.maxHealth()),0F,1F);
        g.drawString(mc.font,Math.round(car.health())+"/"+Math.round(car.maxHealth())+" HP",x,y+30,0xFFD0DCE2,false);
        int barX=x+62,barW=w-62;
        g.fill(barX,y+33,barX+barW,y+37,0xFF303840);
        g.fill(barX,y+33,barX+(int)(barW*hpFrac),y+37,hpFrac<0.35F?0xFFE25048:0xFF78C882);
    }
}
