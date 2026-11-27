package com.codex.blacklight.client;

import com.codex.blacklight.network.FormationBook;
import com.codex.blacklight.network.MindWeb;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** Original monochrome sprites retain their modelling when tinted by role, selection or damage. */
enum CommandArt {
    ATLAS,HQ,POST,RADIO,SUPPLY,PROTOTYPE,MOTHER,INDEPENDENT,EVOLVED,BROOD,ALPHA,SENSOR,RELAY,PACK,PREDATOR,INSTINCT,SPINE,RECLAIMER,LINK,CLUSTER,DOCK,LURKER;
    private static final ResourceLocation ATLAS_TEXTURE=ResourceLocation.fromNamespaceAndPath("blacklight","textures/gui/command_symbols.png");
    static final ResourceLocation LENS=ResourceLocation.fromNamespaceAndPath("blacklight","textures/gui/mind_lens.png");
    void draw(GuiGraphics g,int x,int y,int size,int ink){
        sprite(g,x,y,size,size,(ordinal()%8)*32,(ordinal()/8)*32,32,32,ink);
    }
    static CommandArt of(MindWeb.Mind role){return switch(role){
        case PROTOTYPE->PROTOTYPE; case BROOD_MOTHER->MOTHER; case INDEPENDENT->INDEPENDENT; case EVOLVED->EVOLVED; case BROOD->BROOD;
        case ALPHA->ALPHA; case SENSOR->SENSOR; case RELAY->RELAY; case PACK->PACK; case PREDATOR->PREDATOR; case INSTINCT->INSTINCT;
    };}
    static net.minecraft.world.entity.Entity body(MindWeb.Node node){
        if(node==null)return null;
        var level=net.minecraft.client.Minecraft.getInstance().level;
        var entity=level==null?null:level.getEntity(node.entity());
        return entity!=null&&entity.getUUID().equals(node.id())?entity:null;
    }
    static CommandArt of(MindWeb.Node node){
        var entity=body(node);
        if(entity instanceof com.codex.blacklight.entity.SpineBeast)return SPINE;
        if(entity instanceof com.codex.blacklight.entity.Reclaimer)return RECLAIMER;
        if(entity instanceof com.codex.blacklight.entity.Lurker)return LURKER;
        if(entity instanceof com.codex.blacklight.entity.BlacklightCommonInfected unit&&unit.aggregateSlot()>=0)return CLUSTER;
        return of(node.mind());
    }
    static void vehicle(GuiGraphics g,FormationBook.Type kind,int x,int y,int width,int ink){
        switch(kind){
            case APC -> chassis(g,0,x,y,width,ink);
            case TANK -> chassis(g,1,x,y,width,ink);
            case AA -> chassis(g,3,x,y,width,ink);
            case SPG -> chassis(g,4,x,y,width,ink);
            case TRUCK -> support(g,0,x,y,width,ink);
            case HUMVEE -> support(g,1,x,y,width,ink);
            case GUN -> support(g,2,x,y,width,ink);
            case AIR, HELI -> support(g,3,x,y,width,ink);
            case RECON_UAV -> support(g,4,x,y,width,ink);
            case STRIKE_UAV -> support(g,5,x,y,width,ink);
        }
    }
    private static final ResourceLocation CHASSIS=ResourceLocation.fromNamespaceAndPath("blacklight","textures/gui/chassis_profiles.png");
    private static final ResourceLocation SUPPORT=ResourceLocation.fromNamespaceAndPath("blacklight","textures/gui/support_profiles.png");
    static void chassis(GuiGraphics g,int index,int x,int y,int width,int ink){g.setColor((ink>>16&255)/255f,(ink>>8&255)/255f,(ink&255)/255f,1);g.blit(CHASSIS,x,y,width,width/2,0f,index*128f,256,128,256,640);g.setColor(1,1,1,1);}
    static void support(GuiGraphics g,int index,int x,int y,int width,int ink){g.setColor((ink>>16&255)/255f,(ink>>8&255)/255f,(ink&255)/255f,1);g.blit(SUPPORT,x,y,width,width/2,0f,index*128f,256,128,256,768);g.setColor(1,1,1,1);}
    private static void sprite(GuiGraphics g,int x,int y,int w,int h,int u,int v,int sw,int sh,int ink){
        g.setColor(((ink>>16)&255)/255f,((ink>>8)&255)/255f,(ink&255)/255f,1);
        g.blit(ATLAS_TEXTURE,x,y,w,h,(float)u,(float)v,sw,sh,256,160);
        g.setColor(1,1,1,1);
    }
}
