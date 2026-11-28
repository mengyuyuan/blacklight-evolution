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
        var mc=net.minecraft.client.Minecraft.getInstance();
        var level=mc==null?null:mc.level;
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
    private static final ResourceLocation ECHELON=ResourceLocation.fromNamespaceAndPath("blacklight","textures/gui/echelon_insignia.png");
    private static final ResourceLocation INFANTRY=ResourceLocation.fromNamespaceAndPath("blacklight","textures/gui/infantry_roles.png");
    static void chassis(GuiGraphics g,int index,int x,int y,int width,int ink){g.setColor((ink>>16&255)/255f,(ink>>8&255)/255f,(ink&255)/255f,1);g.blit(CHASSIS,x,y,width,width/2,0f,index*128f,256,128,256,640);g.setColor(1,1,1,1);}
    static void support(GuiGraphics g,int index,int x,int y,int width,int ink){g.setColor((ink>>16&255)/255f,(ink>>8&255)/255f,(ink&255)/255f,1);g.blit(SUPPORT,x,y,width,width/2,0f,index*128f,256,128,256,768);g.setColor(1,1,1,1);}
    static void echelon(GuiGraphics g,int grade,int x,int y,int size,int ink){
        int idx=Math.clamp(grade,0,6);
        g.setColor((ink>>16&255)/255f,(ink>>8&255)/255f,(ink&255)/255f,1);
        g.blit(ECHELON,x,y,size,size,idx*32f,0f,32,32,224,32);
        g.setColor(1,1,1,1);
    }
    static void infantryRole(GuiGraphics g,int roleIdx,int x,int y,int size,int ink){
        int idx=Math.clamp(roleIdx,0,4);
        g.setColor((ink>>16&255)/255f,(ink>>8&255)/255f,(ink&255)/255f,1);
        g.blit(INFANTRY,x,y,size,size,idx*32f,0f,32,32,160,32);
        g.setColor(1,1,1,1);
    }
    /** Bold full-card diagonal "Signal Lost / 掉线红" crimson X spanning the entire wrecked silhouette plate. */
    static void drawLostCross(GuiGraphics g,int x,int y,int w,int h){
        if(w<12||h<12)return;
        int pad=3;
        float x0=x+pad,y0=y+pad,x1=x+w-pad,y1=y+h-pad;
        float dx=x1-x0,dy=y1-y0;
        int len=Math.max(1,(int)Math.ceil(Math.hypot(dx,dy)));
        float ang=(float)Math.atan2(dy,dx);
        var pose=g.pose();
        // Slash 1: top-left -> bottom-right
        pose.pushPose();
        pose.translate(x0,y0,0);
        pose.mulPose(com.mojang.math.Axis.ZP.rotation(ang));
        g.fill(0,-2,len,3,0xc84a0c0e);
        g.fill(0,-1,len,2,0xffe83333);
        g.fill(0,0,len,1,0xffff6b62);
        pose.popPose();
        // Slash 2: top-right -> bottom-left
        pose.pushPose();
        pose.translate(x1,y0,0);
        pose.mulPose(com.mojang.math.Axis.ZP.rotation((float)Math.atan2(dy,-dx)));
        g.fill(0,-2,len,3,0xc84a0c0e);
        g.fill(0,-1,len,2,0xffe83333);
        g.fill(0,0,len,1,0xffff6b62);
        pose.popPose();
    }
    private static void sprite(GuiGraphics g,int x,int y,int w,int h,int u,int v,int sw,int sh,int ink){
        g.setColor(((ink>>16)&255)/255f,((ink>>8)&255)/255f,(ink&255)/255f,1);
        g.blit(ATLAS_TEXTURE,x,y,w,h,(float)u,(float)v,sw,sh,256,160);
        g.setColor(1,1,1,1);
    }
}
