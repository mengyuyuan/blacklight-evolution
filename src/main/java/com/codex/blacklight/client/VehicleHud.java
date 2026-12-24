package com.codex.blacklight.client;

import com.codex.blacklight.entity.MilitaryVehicle;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.RenderGuiEvent;

@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class VehicleHud {
    private VehicleHud(){}
    public record Layout(int x,int y,int width,float scale) {
        public float lineY(int line){return y+line*10*scale;}
        public float bottom(int lines){return lineY(lines);}
    }
    /** GUI coordinates; leave vanilla's actionbar and hotbar unobstructed. */
    public static Layout layout(int width,int height,int lines){
        return VehicleHudPanels.details(width,height,lines,54);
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
    private static final VehicleHudPanels.Readout DETAILS=new VehicleHudPanels.Readout();
    @SubscribeEvent public static void viewport(RenderGuiEvent.Pre event){
        var mc=Minecraft.getInstance();
        if(mc.player==null||!(mc.player.getVehicle() instanceof MilitaryVehicle vehicle))return;
        var g=event.getGuiGraphics();
        if(mc.options.getCameraType().isFirstPerson()&&!vehicle.onGrip(mc.player.getUUID())&&!vehicle.chassisId().equals("truck")) {
            int w=g.guiWidth(),h=g.guiHeight(),side=w/10,top=h/7;
            g.fill(0,0,w,top,0xFF121819);g.fill(0,h-top,w,h,0xFF121819);
            g.fill(0,top,side,h-top,0xFF121819);g.fill(w-side,top,w,h-top,0xFF121819);
        }
    }
    @SubscribeEvent public static void render(RenderGuiEvent.Post event){
        var mc=Minecraft.getInstance();
        if(com.codex.blacklight.client.vehicle.BoardingView.hud(event.getGuiGraphics()))return;
        if(mc.player!=null&&mc.player.getVehicle() instanceof com.codex.blacklight.entity.BlackwatchHelicopter craft){
            com.codex.blacklight.client.vehicle.HelicopterControls.hud(event.getGuiGraphics(),craft);return;
        }
        if(mc.player==null||!(mc.player.getVehicle() instanceof MilitaryVehicle vehicle))return;
        var g=event.getGuiGraphics();
        if(mc.options.hideGui)return;
        VehicleGunsight.draw(g,mc,vehicle);
        String seat=vehicle.seatOf(mc.player.getUUID());
        var seatName=Component.translatable("seat.blacklight."+(seat==null?"passenger":seat));
        if(com.codex.blacklight.config.GunplayClientConfig.COMPACT_VEHICLE_HUD.get()&&!ClientClawEvents.targetInfoKey().isDown()){
            VehicleHudPanels.compact(g,mc.font,vehicle,seatName);
            return;
        }
        DETAILS.begin(mc.font,g.guiWidth());
        var status=Component.translatableWithFallback("hud.blacklight.vehicle_status","HP %s/%s | %s",Math.round(vehicle.health()),Math.round(vehicle.maxHealth()),
                seatName);
        DETAILS.add(status,0xFFE8EDD9);
        String weapon=vehicle.selectedPrimaryWeapon();
        if(!weapon.isEmpty()) {
            var definition=vehicle.definition().weapons().get(weapon);
            if(definition!=null) {
                var primary=Component.translatableWithFallback("hud.blacklight.vehicle_primary","Primary: %s",Component.translatable("hud.blacklight.vehicle_ammo",
                        Component.translatable("weapon.blacklight."+weapon),vehicle.ammunition(definition.ammunitionId())));
                if(vehicle.chassisId().equals("tank"))primary.append(Component.literal("  |  ")).append(Component.translatable("item.blacklight."+(weapon.equals("tank_he")?"tank_ap_shell":"tank_he_shell")))
                        .append(Component.literal(": "+vehicle.ammunition(weapon.equals("tank_he")?"tank_ap_shell":"tank_he_shell")));
                DETAILS.add(primary,0xFFF7D699);
                var secondary=vehicle.definition().weapons().get(vehicle.secondaryWeapon());
                if(secondary!=null)DETAILS.add(Component.translatableWithFallback("hud.blacklight.vehicle_secondary","Secondary: %s",
                        Component.translatable("hud.blacklight.vehicle_ammo",Component.translatable("weapon.blacklight."+secondary.id()),vehicle.ammunition(secondary.ammunitionId()))),0xFFF7D699);
            }
        }
        DETAILS.draw(g);
    }
}
