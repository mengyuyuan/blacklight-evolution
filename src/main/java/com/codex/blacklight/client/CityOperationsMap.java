package com.codex.blacklight.client;

import com.codex.blacklight.city.CityTravel;
import com.codex.blacklight.network.CityFrontView;
import com.codex.blacklight.network.CityFrontView.Marker;
import com.codex.blacklight.network.SwarmCampaignStatePayload.Horde;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** North-up map in world coordinates. Inspecting and moving the camera never requests world chunks. */
final class CityOperationsMap {
    private static final ResourceLocation FUTIAN=ResourceLocation.fromNamespaceAndPath("blacklight","textures/gui/futian_operations.png");
    private static final int PAPER=0xff17201d, GRID=0x45576d61, INK=0xfff5eee1, MUTED=0xffc0c8bb,
            ARMY=0xff95cda7, WATCH=0xff9ebdf0, INFECTED=0xfff19182, SUPPLY=0xfff4c47a;
    private CityFrontView board=CityFrontView.EMPTY;
    private Marker selected;
    private int x,y,w,h;
    private double cx,cz,scale;
    private int lastClickX=Integer.MIN_VALUE,lastClickY=Integer.MIN_VALUE;

    static Component text(String key,Object... args){return Component.translatable("screen.blacklight.swarm.reserve."+key,args);}
    static Component name(Enum<?> kind) { return text("city_"+kind.name().toLowerCase(Locale.ROOT)); }
    void bounds(int x,int y,int width,int height){this.x=x;this.y=y;w=width;h=height;}
    boolean inside(double mx,double my){return mx>=x&&mx<x+w&&my>=y&&my<y+h;}
    Marker selected(){return selected;}
    CityFrontView board(){return board;}
    void selectPost(java.util.UUID id){
        if(id==null)return;
        board.markers().stream().filter(m->id.equals(m.id())&&(m.kind()==CityFrontView.Kind.ARMY_POST||m.kind()==CityFrontView.Kind.WATCH_POST))
                .findFirst().ifPresent(m->selected=m);
    }
    void reset(){scale=0;selected=null;board=CityFrontView.EMPTY;}
    void accept(CityFrontView fresh) {
        if(board==CityFrontView.EMPTY)scale=0;
        board=fresh;
        var old=selected;
        selected=old==null?null:fresh.markers().stream().filter(m->m.kind()==old.kind()
                && (old.id()!=null?old.id().equals(m.id()):old.pos().equals(m.pos()))).findFirst().orElse(null);
        var player=Minecraft.getInstance().player;
        if(selected==null)selected=fresh.markers().stream().filter(m->m.kind()==CityFrontView.Kind.ARMY_POST||m.kind()==CityFrontView.Kind.WATCH_POST)
                .min(java.util.Comparator.comparingDouble(m->player==null?0:m.pos().distToCenterSqr(player.position())))
                .or(()->fresh.markers().stream().filter(Marker::targetable).findFirst())
                .orElse(fresh.markers().isEmpty()?null:fresh.markers().getFirst());
        if(old==null&&selected!=null&&w>0&&h>0){cx=selected.pos().getX();cz=selected.pos().getZ();scale=Math.min(w,h)/440.;}
    }
    private boolean futian(){var mc=Minecraft.getInstance();return mc.level!=null && (CityTravel.CITY.equals(mc.level.dimension())
            || CityTravel.WORLD.equals(mc.level.dimension()) && mc.player!=null && com.codex.blacklight.city.FutianMap.inside(mc.player.getBlockX(),mc.player.getBlockZ()));}
    void overview(Horde army) {
        var p=Minecraft.getInstance().player;
        int minX=p.blockPosition().getX(),maxX=minX,minZ=p.blockPosition().getZ(),maxZ=minZ;
        if(futian()){minX=Math.min(0,minX);maxX=Math.max(1440,maxX);minZ=Math.min(0,minZ);maxZ=Math.max(1232,maxZ);}
        for(var marker:board.markers()){
            minX=Math.min(minX,marker.pos().getX());maxX=Math.max(maxX,marker.pos().getX());
            minZ=Math.min(minZ,marker.pos().getZ());maxZ=Math.max(maxZ,marker.pos().getZ());
        }
        var points=new java.util.ArrayList<BlockPos>();points.add(army.hatch());points.add(army.target());
        for(var r:board.routes()){points.add(r.depot());points.add(r.truck());points.add(r.destination());}
        for(var f:board.forces()){points.add(f.from());points.add(f.at());points.add(f.to());}
        for(var pos:points)if(pos!=null){
            minX=Math.min(minX,pos.getX());maxX=Math.max(maxX,pos.getX());minZ=Math.min(minZ,pos.getZ());maxZ=Math.max(maxZ,pos.getZ());
        }
        cx=(minX+maxX)/2.;cz=(minZ+maxZ)/2.;
        scale=Math.min((w-18.)/Math.max(48,maxX-minX),(h-18.)/Math.max(48,maxZ-minZ));
        scale=Math.max(.000001,Math.min(6,scale));
    }
    private int px(double world){return x+w/2+(int)Math.clamp(Math.round((world-cx)*scale),-100000,100000);}
    private int pz(double world){return y+h/2+(int)Math.clamp(Math.round((world-cz)*scale),-100000,100000);}
    boolean click(double mx,double my) {
        if(!inside(mx,my))return false;
        var hits=new java.util.ArrayList<Marker>();
        for(var m:board.markers()) {
            double a=px(m.pos().getX())-mx,b=pz(m.pos().getZ())-my,dist=a*a+b*b;
            if(dist<=64)hits.add(m);
        }
        hits.sort(java.util.Comparator.comparingDouble(m->{double a=px(m.pos().getX())-mx,b=pz(m.pos().getZ())-my;return a*a+b*b;}));
        if(!hits.isEmpty()){
            boolean repeat=Math.abs((long)lastClickX-(int)mx)<=3&&Math.abs((long)lastClickY-(int)my)<=3;
            selected=hits.get(repeat?(hits.indexOf(selected)+1)%hits.size():0);
        }
        lastClickX=(int)mx;lastClickY=(int)my;
        return true;
    }
    void cycle(int offset){
        List<Marker> marks=board.markers();
        if(!marks.isEmpty()){
            selected=marks.get(Math.floorMod(marks.indexOf(selected)+offset,marks.size()));
            cx=selected.pos().getX();cz=selected.pos().getZ();
            scale=Math.max(scale,Math.min(w,h)/128.);
        }
    }
    void zoom(double mx,double my,double wheel){
        double old=scale;
        if(old<=0)return;
        scale=Math.clamp(old*Math.pow(1.5,wheel),.000001,8);
        cx+=(mx-x-w/2.)*(1/old-1/scale);cz+=(my-y-h/2.)*(1/old-1/scale);
    }
    void pan(double dx,double dy){if(scale>0){cx-=dx/scale;cz-=dy/scale;}}
    static int color(CityFrontView.Kind kind){return switch(kind){
        case ARMY_BASE,ARMY_ORDER,ARMY_POST->ARMY; case WATCH_BASE,WATCH_ORDER,WATCH_POST->WATCH;
        case UNKNOWN_ORDER->MUTED; case HIVE,DETACHMENT,OCCUPATION,SWARM_UNIT->INFECTED;case DEPOT,TRUCK->SUPPLY;
    };}
    void draw(GuiGraphics g,Font font,Horde army) {
        if(w<=0||h<=0)return;
        if(scale<=0)overview(army);
        g.fill(x,y,x+w,y+h,PAPER);
        g.enableScissor(x,y,x+w,y+h);
        try {
            if(futian()){
                int left=px(0),top=pz(0),width=px(1440)-left,height=pz(1232)-top;
                if(width>0&&height>0)g.blit(FUTIAN,left,top,width,height,0F,0F,1440,1232,1440,1232);
                for(int[] seg:com.codex.blacklight.city.FutianDistricts.boundarySegments()){
                    int x1=px(seg[0]),z1=pz(seg[1]),x2=px(seg[2]),z2=pz(seg[3]);
                    if(x2<x||x1>=x+w||z2<y||z1>=y+h)continue;
                    if(z1==z2)g.hLine(Math.max(x,x1),Math.min(x+w-1,x2),z1,0x99bed8cb);
                    else if(x1==x2)g.vLine(x1,Math.max(y,z1),Math.min(y+h-1,z2),0x99bed8cb);
                }
            }
            double step=256;
            while(step*scale>w/2. && step>1)step/=2;
            while(step*scale<30)step*=2;
            double west=cx-w/(2*scale),north=cz-h/(2*scale);
            for(double a=Math.ceil(west/step)*step;px(a)<x+w;a+=step)g.vLine(px(a),y,y+h,GRID);
            for(double b=Math.ceil(north/step)*step;pz(b)<y+h;b+=step)g.hLine(x,x+w,pz(b),GRID);
            for(var r:board.routes()){
                route(g,r.truck(),r.destination(),SUPPLY);route(g,r.reliefFrom(),r.reliefTo(),ARMY);
                pin(g,r.depot(),SUPPLY,false);pin(g,r.truck(),SUPPLY,true);
            }
            var player=Minecraft.getInstance().player.blockPosition();
            for(var f:board.forces()) {route(g,f.from(),f.to(),INFECTED);pin(g,f.to(),INFECTED,true);}
            for(var m:board.markers()){
                int mx=px(m.pos().getX()),my=pz(m.pos().getZ());
                if(!inside(mx,my))continue;
                int color=m.occupied()?INFECTED:color(m.kind());
                if(m.occupied()){
                    int cellX=Math.floorDiv(m.pos().getX(),256)*256,cellZ=Math.floorDiv(m.pos().getZ(),256)*256;
                    g.renderOutline(px(cellX),pz(cellZ),Math.max(1,px(cellX+256)-px(cellX)),Math.max(1,pz(cellZ+256)-pz(cellZ)),0xaae88f82);
                }
                PlaceSign.of(board,m).draw(g,mx-6,my-6,12);
                if(Objects.equals(m,selected)){
                    g.renderOutline(mx-6,my-6,13,13,CommandDesk.GRAPHITE);
                    for(int a:new int[]{-1,1})for(int b:new int[]{-1,1}){
                        int tx=mx+8*a,tz=my+8*b;g.hLine(Math.min(tx,tx-3*a),Math.max(tx,tx-3*a),tz,INK);
                        g.vLine(tx,Math.min(tz,tz-3*b),Math.max(tz,tz-3*b),INK);}
                }
            }
            if(board.chapter().goal()!=null&&!board.chapter().step().startsWith("ending_"))pin(g,board.chapter().goal(),0xfff5d991,true);
            pin(g,army.hatch(),INFECTED,false);pin(g,player,0xffffffff,false);
            if(selected!=null){
                int mx=px(selected.pos().getX()),my=pz(selected.pos().getZ());
                if(inside(mx,my)){
                    var label=name(selected.kind());int lx=Math.clamp(mx+8,x+3,Math.max(x+3,x+w-font.width(label)-5));
                    int ly=Math.clamp(my-18,y+18,y+h-25);
                    g.fill(lx-3,ly-1,lx+font.width(label)+3,ly+10,0xf21c2521);
                    g.drawString(font,label,lx,ly,INK,false);
                }
            }
            g.fill(x,y,x+w,y+13,0xe51c2521);
            g.drawString(font,"N",x+4,y+3,INK,false);
            int legendX=x+15;
            for(var entry:new String[]{"army","watch","horde","convoy"}){
                var label=text("city_key_"+entry); int len=font.width(label);
                if(legendX+len+7>x+w-3)break;
                int tint=switch(entry){case "army"->ARMY;case "watch"->WATCH;case "horde"->INFECTED;default->SUPPLY;};
                g.fill(legendX,y+5,legendX+3,y+8,tint);g.drawString(font,label,legendX+5,y+2,tint,false);
                legendX+=len+12;
            }
            g.fill(x,y+h-15,x+w,y+h,0xf11d2a2c);
            g.drawString(font,(int)step+" m",x+4,y+h-11,INK,false);
            if(futian()){
                g.drawString(font,"© OpenStreetMap",x+w-font.width("© OpenStreetMap")-3,y+h-11,INK,false);
                if(w>188&&h>120){
                    int iw=Math.min(82,w/4),ih=iw*1232/1440,ix=x+w-iw-5,iy=y+h-ih-19;
                    g.fill(ix-2,iy-11,ix+iw+2,iy+ih+2,CommandDesk.GRAPHITE);
                    g.drawString(font,CommandDesk.txt("locator"),ix+1,iy-10,CommandDesk.PAPER,false);
                    g.blit(FUTIAN,ix,iy,iw,ih,0F,0F,1440,1232,1440,1232);
                    g.enableScissor(ix,iy,ix+iw,iy+ih);
                    int vx=ix+(int)(west*iw/1440),vz=iy+(int)(north*ih/1232);
                    g.renderOutline(vx,vz,Math.clamp((int)(w/scale*iw/1440),2,iw*4),Math.clamp((int)(h/scale*ih/1232),2,ih*4),0xffffdb8f);
                    int sx=ix+player.getX()*iw/1440,sz=iy+player.getZ()*ih/1232;g.fill(sx-1,sz-1,sx+2,sz+2,0xfff9fff5);
                    g.disableScissor();
                }
            }
        } finally { g.disableScissor(); }
    }
    private void pin(GuiGraphics g,BlockPos p,int color,boolean cross){
        if(p==null)return;
        int mx=px(p.getX()),my=pz(p.getZ());
        if(cross){g.hLine(mx-5,mx+5,my,color);g.vLine(mx,my-5,my+5,color);}
        else g.renderOutline(mx-3,my-3,7,7,color);
    }
    private void route(GuiGraphics g,BlockPos from,BlockPos to,int color) {
        if(from==null||to==null)return;
        double ax=px(from.getX()),ay=pz(from.getZ()),dx=px(to.getX())-ax,dy=pz(to.getZ())-ay;
        // Clip the segment before rasterizing; zooming into one end must not draw a city's worth of dashes.
        double lo=0,hi=1;
        if(dx!=0){double a=(x-ax)/dx,b=(x+w-ax)/dx;lo=Math.max(lo,Math.min(a,b));hi=Math.min(hi,Math.max(a,b));}
        if(dy!=0){double a=(y-ay)/dy,b=(y+h-ay)/dy;lo=Math.max(lo,Math.min(a,b));hi=Math.min(hi,Math.max(a,b));}
        for(double t=lo;t<=hi;t+=4/Math.max(1,Math.max(Math.abs(dx),Math.abs(dy)))){
            int mx=(int)(ax+dx*t),my=(int)(ay+dy*t);g.fill(mx,my,mx+2,my+2,color);
        }
    }
}
