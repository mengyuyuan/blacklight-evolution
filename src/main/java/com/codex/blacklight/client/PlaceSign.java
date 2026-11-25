package com.codex.blacklight.client;

import com.codex.blacklight.network.CityFrontView;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

enum PlaceSign {
    INTAKE,DEPOT,TRUCK,AIR,PORT,HQ,HIVE,CORDON,POST,ORDER;
    private static final ResourceLocation ICONS=ResourceLocation.fromNamespaceAndPath("blacklight","textures/gui/service_pins.png");
    void draw(GuiGraphics g,int x,int y,int size){g.blit(ICONS,x,y,size,size,ordinal()*16f,0f,16,16,160,16);}
    String label(){return CommandDesk.txt("pin_"+name().toLowerCase(java.util.Locale.ROOT)).getString();}
    static PlaceSign of(CityFrontView board,CityFrontView.Marker m){return switch(m.kind()){
        case ARMY_POST,WATCH_POST->{var station=board.theater().station(m.id());if(station!=null){if(station.service().equals("navy")||station.service().equals("escort"))yield PORT;if(station.service().equals("air"))yield AIR;}
            var p=board.theater().posts().stream().filter(v->v.id().equals(m.id())).findFirst().orElse(null);if(p!=null&&p.campCapacity()>0)yield INTAKE;
            if(p!=null&&p.wardPlan()==2)yield CORDON;yield POST;}
        case TRUCK->TRUCK;case DEPOT->DEPOT;case WATCH_BASE,ARMY_BASE->HQ;case HIVE,OCCUPATION,SWARM_UNIT->HIVE;default->ORDER;};}
}
