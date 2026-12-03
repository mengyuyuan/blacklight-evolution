package com.codex.blacklight.client;

import com.codex.blacklight.city.FutianMap;
import com.codex.blacklight.network.CensusAtlas;
import com.codex.blacklight.network.CityFrontView;
import com.codex.blacklight.network.TheaterView;
import net.minecraft.core.BlockPos;
import java.util.*;
import java.util.function.BiConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import static com.codex.blacklight.client.CommandDesk.*;

/** The district grid is in world space. Four 256-block sectors form one reporting district. */
final class CityAtlasCanvas {
    public enum MapLayer { ZONING, RISK, RECON, HUBS, LOGISTICS }

    private static final ResourceLocation MAP=ResourceLocation.fromNamespaceAndPath("blacklight","textures/gui/futian_operations.png");
    private static final int[] RISKS={0xff81be9c,0xffe9b866,0xffeb8077};
    private MapLayer activeLayer = MapLayer.RISK;
    private final int[][] layerTabRects = new int[5][4];
    private int depth,sectorX,sectorZ,west,north,east,south,left,top;

    public MapLayer activeLayer() { return activeLayer; }
    public void setActiveLayer(MapLayer layer) { if (layer != null) activeLayer = layer; }

    public boolean clickLayerTab(double x, double y) {
        for (int i = 0; i < layerTabRects.length; i++) {
            int[] r = layerTabRects[i];
            if (r[2] > 0 && x >= r[0] && x < r[0] + r[2] && y >= r[1] && y < r[1] + r[3]) {
                activeLayer = MapLayer.values()[i];
                return true;
            }
        }
        return false;
    }
    private double scale;
    private double zoom=1,cx=Double.NaN,cz,rightX,rightY;
    private int vx,vy,vw,vh,mapW,mapH,minX,minZ;
    private boolean pressed,dragged;
    private void fit(){zoom=1;cx=Double.NaN;pressed=dragged=false;}
    boolean inPlot(double x,double y){return x>=vx&&x<vx+vw&&y>=vy&&y<vy+vh;}
    void press(double x,double y){pressed=true;dragged=false;rightX=x;rightY=y;}
    boolean drag(double x,double y,double dx,double dy){if(!pressed||scale<=0)return false;
        if(!dragged&&Math.hypot(x-rightX,y-rightY)<3)return true;
        cx-= (dragged?dx:x-rightX)/scale;cz-= (dragged?dy:y-rightY)/scale;dragged=true;return true;}
    boolean release(){if(!pressed)return false;pressed=false;if(!dragged)back();return true;}
    void wheel(double x,double y,double delta){if(scale<=0||delta==0)return;double prev=zoom;zoom=Math.clamp(zoom*Math.pow(1.28,delta),.65,32);double next=scale*zoom/prev;
        cx+=(x-vx-vw*.5)*(1/scale-1/next);cz+=(y-vy-vh*.5)*(1/scale-1/next);}
    private BlockPos choosingFor;
    private UUID receiver;
    private TheaterView.Trace selectedTrace;
    private record Pin(CityFrontView.Marker mark,PlaceSign sign,int x,int y,int size){}
    private final List<Pin> pins=new ArrayList<>();
    private record HoverTip(int x1, int y1, int x2, int y2, String label) {}
    private final List<HoverTip> overlayTips = new ArrayList<>();
    private CityFrontView.Marker inspectedPlace;
    private BlockPos street;
    private int hoveredDistrictId;
    private int selectedDistrictId;

    public record DistrictSummary(int districtId, int residents, int hungry, int shelters, int rations,
                                  int maxZone, int wards, int infected, int guards, long freshestAgeSec, boolean observed) {}

    public static DistrictSummary summarizeDistrict(CityFrontView board, int districtId) {
        var atlas = board.theater().atlas();
        int residents = 0, hungry = 0, shelters = 0, rations = 0, guards = 0, infected = 0, maxZone = -1, wards = 0;
        long latest = -1;
        boolean observed = false;
        for (var c : atlas.cells()) {
            if (!cellTouchesDistrict(c.x(), c.z(), districtId)) continue;
            observed = true;
            residents += c.residents();
            hungry += c.hungry();
            shelters += c.shelters();
            if (c.rations() >= 0) rations += c.rations();
            guards += c.guards() + c.soldiers();
            if (c.zone() > maxZone) maxZone = c.zone();
            if (c.zone() >= 0) infected += c.infected();
            wards |= c.wards();
            latest = Math.max(latest, c.time());
        }
        long ageSec = latest < 0 ? -1 : Math.max(0, (atlas.clock() - latest) / 20);
        return new DistrictSummary(districtId, residents, hungry, shelters, rations, maxZone, wards, infected, guards, ageSec, observed);
    }

    private static boolean cellTouchesDistrict(int cx, int cz, int districtId) {
        int baseX = cx * 256, baseZ = cz * 256;
        int[][] samples = {{128, 128}, {64, 64}, {192, 64}, {64, 192}, {192, 192}};
        for (int[] s : samples) {
            var g = com.codex.blacklight.city.FutianDistricts.at(baseX + s[0], baseZ + s[1]);
            if (g != null && g.id() == districtId) return true;
        }
        return false;
    }

    int activeDistrictId() {
        if (hoveredDistrictId > 0) return hoveredDistrictId;
        if (selectedDistrictId > 0) return selectedDistrictId;
        var at = street != null ? street : sectorCenter();
        var geo = com.codex.blacklight.city.FutianDistricts.at(at);
        return geo != null ? geo.id() : 0;
    }

    record FloatingCardLayout(int x, int y, int w, int h, boolean compact) {}

    static FloatingCardLayout floatingCardLayout(int vx, int vy, int vw, int vh, int mapLeftPx, boolean futian) {
        if (!futian || vw < 130 || vh < 44) return null;
        int leftMargin = mapLeftPx - vx - 8;
        if (leftMargin >= 118 && vh >= 80) {
            int w = Math.min(196, leftMargin);
            int h = 72;
            return new FloatingCardLayout(vx + 4, Math.max(vy + 4, vy + vh - h - 4), w, h, false);
        }
        int w = Math.min(192, vw - 10);
        int h = 43;
        return new FloatingCardLayout(vx + 4, Math.max(vy + 4, vy + vh - h - 4), w, h, true);
    }

    int drawDistrictCard(GuiGraphics g, Font f, int x, int y, int w, CityFrontView board) {
        return drawDistrictCard(g, f, x, y, w, board, false);
    }

    int drawDistrictCard(GuiGraphics g, Font f, int x, int y, int w, CityFrontView board, boolean compact) {
        if (!board.theater().atlas().futian() || w < 90) return y;
        int id = activeDistrictId();
        var d = com.codex.blacklight.city.FutianDistricts.byId(id);
        if (d == null) return y;
        var s = summarizeDistrict(board, id);
        var bonus = com.codex.blacklight.city.DistrictRoleBonuses.forRole(d.role());
        String header = com.codex.blacklight.city.FutianDistricts.name(d).getString() + " · "
                + com.codex.blacklight.city.FutianDistricts.roleName(d.role()).getString();
        var mcCard = Minecraft.getInstance();
        var logiCard = (mcCard != null && mcCard.level != null)
                ? ClientLogisticsOverlay.current(mcCard.level.dimension().location()) : null;
        String pTag = null;
        int pTagCol = 0xff7ae0a8;
        if (logiCard != null && id >= 1 && id <= 10) {
            int pState = logiCard.districtPowerState(id);
            pTag = txt(pState == 2 ? "power_blackout_tag" : pState == 1 ? "power_brownout_tag" : "power_ok_tag").getString();
            pTagCol = pState == 2 ? 0xffff7870 : pState == 1 ? 0xfff5c050 : 0xff7ae0a8;
        }
        String bonusLine = txt("role_bonus",
                com.codex.blacklight.city.DistrictRoleBonuses.fmt(bonus.supplyRate()),
                com.codex.blacklight.city.DistrictRoleBonuses.fmt(bonus.outbreakSurge()),
                com.codex.blacklight.city.DistrictRoleBonuses.fmt(bonus.cordonDefense())).getString();
        String[] titles = {txt("card_civic").getString(), txt("card_cordon").getString(), txt("card_supply").getString(), txt("card_alert").getString()};
        String zoneText = s.maxZone() < 0 ? "?" : txt("risk_short" + s.maxZone()).getString();
        String[] vals = {
                s.observed() ? s.residents() + (s.hungry() > 0 ? " (" + txt("card_hungry_short", s.hungry()).getString() + ")" : "") : "—",
                s.observed() ? zoneText + ((s.wards() & 2) != 0 ? " · #" : "") : "—",
                s.observed() ? String.valueOf(s.rations()) : "—",
                s.observed() ? s.infected() + " · " + (s.freshestAgeSec() < 0 ? "?" : s.freshestAgeSec() + "s") : "—"
        };
        int[] accents = {JADE, s.maxZone() >= 2 ? 0xffeb8077 : s.maxZone() == 1 ? AMBER : JADE, s.hungry() > 0 ? AMBER : 0xff8dd2bf, s.infected() > 0 ? 0xfff18b80 : MUTED};
        if (compact) {
            g.fill(x, y, x + w, y + 11, 0xff20343a);
            g.fill(x, y, x + 2, y + 11, d.tint());
            int titleW = w - 8;
            if (pTag != null && w >= 96) {
                int pw = Math.min(44, f.width(pTag) + 4);
                int pxTag = x + w - pw - 2;
                g.fill(pxTag, y + 1, pxTag + pw, y + 10, 0xd0101820);
                clipped(g, f, pTag, pxTag + 2, y + 1, pw - 3, pTagCol);
                titleW = Math.max(20, pxTag - (x + 5) - 3);
            }
            clipped(g, f, header, x + 5, y + 1, titleW, INK);
            y += 11;
            g.fill(x, y, x + w, y + 10, 0xff16262b);
            g.fill(x, y, x + 2, y + 10, d.tint());
            fitted(g, f, bonusLine, x + 5, y + 1, w - 7, 0xff9ad9cf);
            y += 11;
            int gap = 2, cellW = Math.max(20, (w - gap * 3) / 4), cellH = 20;
            for (int i = 0; i < 4; i++) {
                int cx = x + i * (cellW + gap);
                int cw = i == 3 ? Math.max(cellW, x + w - cx) : cellW;
                g.fill(cx, y, cx + cw, y + cellH, 0xee162428);
                g.fill(cx, y, cx + 2, y + cellH, accents[i]);
                fitted(g, f, titles[i], cx + 4, y + 2, cw - 5, MUTED);
                fitted(g, f, vals[i], cx + 4, y + 11, cw - 5, accents[i]);
            }
            return y + cellH + 2;
        }
        int cellW = (w - 3) / 2, cellH = 22;
        g.fill(x, y, x + w, y + 12, 0xff20343a);
        g.fill(x, y, x + 2, y + 12, d.tint());
        int fullTitleW = w - 8;
        if (pTag != null && w >= 120) {
            int pw = Math.min(48, f.width(pTag) + 4);
            int pxTag = x + w - pw - 2;
            g.fill(pxTag, y + 1, pxTag + pw, y + 11, 0xd0101820);
            clipped(g, f, pTag, pxTag + 2, y + 2, pw - 3, pTagCol);
            fullTitleW = Math.max(24, pxTag - (x + 5) - 3);
        }
        clipped(g, f, header, x + 5, y + 2, fullTitleW, INK);
        y += 12;
        g.fill(x, y, x + w, y + 11, 0xff16262b);
        g.fill(x, y, x + 2, y + 11, d.tint());
        fitted(g, f, bonusLine, x + 5, y + 2, w - 7, 0xff9ad9cf);
        y += 12;
        for (int i = 0; i < 4; i++) {
            int cx = x + (i % 2) * (cellW + 3), cy = y + (i / 2) * (cellH + 2);
            g.fill(cx, cy, cx + cellW, cy + cellH, 0xee162428);
            g.fill(cx, cy, cx + 2, cy + cellH, accents[i]);
            clipped(g, f, titles[i], cx + 5, cy + 2, cellW - 7, MUTED);
            clipped(g, f, vals[i], cx + 5, cy + 12, cellW - 7, accents[i]);
        }
        return y + cellH * 2 + 7;
    }

    void drawFloatingCard(GuiGraphics g, Font f, CityFrontView board) {
        if (!board.theater().atlas().futian() || activeDistrictId() <= 0) return;
        var box = floatingCardLayout(vx, vy, vw, vh, px(0), true);
        if (box == null) return;
        g.fill(box.x() - 3, box.y() - 3, box.x() + box.w() + 3, box.y() + box.h() + 2, 0xe8111b20);
        g.renderOutline(box.x() - 3, box.y() - 3, box.w() + 6, box.h() + 5, 0xff5a7f82);
        drawDistrictCard(g, f, box.x(), box.y(), box.w(), board, box.compact());
    }
    CityFrontView.Marker inspectedPlace(){return inspectedPlace;}
    BlockPos street(){return inspectedPlace!=null?inspectedPlace.pos():street;}
    boolean inspectPlace(double x,double y){if(depth!=2||choosing()||!inPlot(x,y))return false;for(var pin:pins)if(Math.abs(x-pin.x)<=pin.size/2+1&&Math.abs(y-pin.y)<=pin.size/2+1){inspectedPlace=pin.mark;return true;}return false;}
    boolean choosing(){return choosingFor!=null;}
    UUID receiver(){return receiver;}
    void signed(){receiver=null;}
    void chooseCamp(){choosingFor=sectorCenter();if(choosingFor!=null){depth=0;fit();}}
    void finishChoice(UUID id){var source=choosingFor;if(source!=null){locate(source);receiver=id;}}
    void nextTrace(CityFrontView board){var list=board.theater().traces();if(list.isEmpty())return;
        var t=list.get(selectedTrace==null?0:(list.indexOf(selectedTrace)+1)%list.size());locate(t.at());selectedTrace=t;}
    BlockPos scoutPoint(){return selectedTrace==null?null:selectedTrace.goal()!=null?selectedTrace.goal():selectedTrace.at();}
    private void clearSelection(){receiver=null;choosingFor=null;selectedTrace=null;inspectedPlace=null;street=null;}
    void back(){if(choosing()){locate(choosingFor);return;}clearSelection();depth=Math.max(0,depth-1);fit();}
    void reset(){depth=0;hoveredDistrictId=0;selectedDistrictId=0;clearSelection();fit();}
    boolean isAtDeepestZoom(){return zoom>=24.0||(depth>=2&&zoom>=4.0);}
    void locate(net.minecraft.core.BlockPos at){clearSelection();hoveredDistrictId=0;street=at;var geo=com.codex.blacklight.city.FutianDistricts.at(at);selectedDistrictId=geo==null?0:geo.id();sectorX=Math.floorDiv(at.getX(),256);sectorZ=Math.floorDiv(at.getZ(),256);depth=2;fit();}
    net.minecraft.core.BlockPos sectorCenter(){return depth==2?new net.minecraft.core.BlockPos(sectorX*256+128,64,sectorZ*256+128):null;}
    boolean selectedSector(net.minecraft.core.BlockPos at){return depth==2&&sectorX==Math.floorDiv(at.getX(),256)&&sectorZ==Math.floorDiv(at.getZ(),256);}
    List<CityFrontView.Marker> posts(CityFrontView board){
        if(depth!=2&&!choosing())return List.of();
        return board.markers().stream().filter(m->(m.kind()==CityFrontView.Kind.ARMY_POST||m.kind()==CityFrontView.Kind.WATCH_POST)
                &&(choosing()||selectedSector(m.pos()))&&board.theater().posts().stream().anyMatch(p->p.id().equals(m.id()))).toList();
    }
    CityFrontView.Marker postAt(CityFrontView board,double mx,double my){
        if(!inPlot(mx,my))return null;for(var pin:pins)if(Math.abs(mx-pin.x)<=pin.size/2+1&&Math.abs(my-pin.y)<=pin.size/2+1&&posts(board).stream().anyMatch(m->m.id().equals(pin.mark.id())))return pin.mark;
        CityFrontView.Marker nearest=null;double distance=81;
        for(var post:posts(board)){
            double dx=mx-px(post.pos().getX()),dy=my-pz(post.pos().getZ()),squared=dx*dx+dy*dy;
            if(squared<distance){nearest=post;distance=squared;}
        }
        return nearest;
    }
    boolean click(double x,double y){
        if(choosing()||scale<=0||!inPlot(x,y)||x<px(minX)||y<pz(minZ)||x>=px(mapW)||y>=pz(mapH))return false;
        inspectedPlace=null;street=new BlockPos(west+(int)Math.floor((x-left)/scale),64,north+(int)Math.floor((y-top)/scale));
        var clickedGeo=com.codex.blacklight.city.FutianDistricts.at(street);
        if(clickedGeo!=null)selectedDistrictId=clickedGeo.id();
        sectorX=Math.floorDiv(street.getX(),256);
        sectorZ=Math.floorDiv(street.getZ(),256);depth=Math.min(2,depth+1);fit();return true;
    }
    private int px(int at){return left+(int)Math.round((at-west)*scale);}
    private int pz(int at){return top+(int)Math.round((at-north)*scale);}
    private static String code(int x,int z){return x+" / "+z;}
    private boolean lastFutian;
    Component title(){
        if(depth==0)return txt("citywide");
        if(depth==1)return txt("district",code(Math.floorDiv(sectorX,2),Math.floorDiv(sectorZ,2)));
        if(lastFutian){
            var at=street!=null?street:sectorCenter();
            var geo=com.codex.blacklight.city.FutianDistricts.at(at);
            if(geo!=null)return com.codex.blacklight.city.FutianDistricts.name(geo).copy().append(" · ").append(code(sectorX,sectorZ));
        }
        return txt("sector",code(sectorX,sectorZ));
    }
    /** Strict 1.0x native integer-pixel district pill rendering (never downscales Chinese glyphs <1.0f). */
    public static float districtLabelScale() { return 1.0F; }

    private static void drawDistrictPill(GuiGraphics g,Font f,String s,int bx,int by,int pw,int ph,int accent,boolean active){
        g.fill(bx,by,bx+pw,by+ph,active?0xf222383e:0xe2131f24);
        g.fill(bx,by,bx+2,by+ph,accent);
        g.renderOutline(bx,by,pw,ph,active?accent:0x88446166);
        g.drawString(f,s,bx+4,by+Math.max(1,(ph-f.lineHeight)/2),active?0xfffff8eb:0xffeef6f2,false);
    }
    private boolean contains(int x,int z){return x*256<east&&z*256<south&&(x+1)*256>west&&(z+1)*256>north;}
    void draw(GuiGraphics g,Font f,int x,int y,int w,int h,CityFrontView board,int mouseX,int mouseY,boolean civil){
        draw(g,f,x,y,w,h,board,mouseX,mouseY,civil,false);
    }
    void draw(GuiGraphics g,Font f,int x,int y,int w,int h,CityFrontView board,int mouseX,int mouseY,boolean civil,boolean wideOverview){
        CensusAtlas atlas=board.theater().atlas();
        lastFutian=atlas.futian();
        var pl=Minecraft.getInstance().player;if(pl==null)return;
        int maxX=atlas.futian()?FutianMap.WIDTH:atlas.legacy()?512:Integer.MAX_VALUE,maxZ=atlas.futian()?FutianMap.DEPTH:atlas.legacy()?512:Integer.MAX_VALUE;
        if(atlas.futian())maxZ=1810;
        if(depth==0){
            west=maxX==Integer.MAX_VALUE?(Math.floorDiv(pl.getBlockX(),512)-1)*512:0;north=maxZ==Integer.MAX_VALUE?(Math.floorDiv(pl.getBlockZ(),512)-1)*512:0;
            east=maxX==Integer.MAX_VALUE?west+1536:maxX;south=maxZ==Integer.MAX_VALUE?north+1536:maxZ;
        }else{
            int step=depth==1?512:256;west=Math.floorDiv(sectorX*256,step)*step;north=Math.floorDiv(sectorZ*256,step)*step;
            east=Math.min(maxX,west+step);south=Math.min(maxZ,north+step);
        }
        if(east<=west||south<=north){reset();return;}
        vx=x+3;vy=y+15;vw=w-6;vh=h-32;
        scale=zoom*Math.min(vw/(double)(east-west),vh/(double)(south-north));if(scale<=0)return;
        minX=maxX==Integer.MAX_VALUE?(Math.floorDiv(pl.getBlockX(),512)-1)*512:0;minZ=maxZ==Integer.MAX_VALUE?(Math.floorDiv(pl.getBlockZ(),512)-1)*512:0;
        mapW=maxX==Integer.MAX_VALUE?minX+1536:maxX;mapH=maxZ==Integer.MAX_VALUE?minZ+1536:maxZ;
        if(Double.isNaN(cx)){cx=(west+east)*.5;cz=(north+south)*.5;}
        double halfX=Math.min((mapW-minX)*.5,vw/(2*scale)),halfZ=Math.min((mapH-minZ)*.5,vh/(2*scale));
        cx=Math.clamp(cx,minX+halfX,mapW-halfX);cz=Math.clamp(cz,minZ+halfZ,mapH-halfZ);
        left=(int)Math.round(vx+vw*.5-(cx-west)*scale);top=(int)Math.round(vy+vh*.5-(cz-north)*scale);
        g.fill(x,y,x+w,y+h,0xff1a292c);
        var assignment=board.chapter();
        boolean mission=assignment.goal()!=null&&assignment.step().startsWith("crisis_");
        g.enableScissor(vx,vy,vx+vw,vy+vh);
        try {
        if(!atlas.futian()||depth>1)hoveredDistrictId=0;
        if(atlas.futian()){g.blit(MAP,px(0),pz(0),px(FutianMap.WIDTH)-px(0),pz(FutianMap.DEPTH)-pz(0),0,0,FutianMap.WIDTH,FutianMap.DEPTH,FutianMap.WIDTH,FutianMap.DEPTH);
            g.fill(px(0),pz(FutianMap.DEPTH),px(maxX),pz(maxZ),0xff2b3c3b);
            g.fill(px(332),pz(1292),px(568),pz(1788),0xff244859);
            // South Harbor CVN-78 & DDG-79 moored footprints + South Airfield runway graphic
            g.fill(px(396),pz(1382),px(460),pz(1706),0xff4d5d66);
            g.fill(px(530),pz(1481),px(550),pz(1636),0xff55666e);
            g.fill(px(640),pz(1440),px(702),pz(1636),0xff3a4745);
            g.fill(px(652),pz(1448),px(668),pz(1628),0xff5c6a66);
            // R10 Strategic Hub Architectural Footprints: Dual-Use Airport, Civic Stadium & South Fortress Bastion
            g.fill(px(768),pz(1344),px(1344),pz(1760),0xff2f3f3c);
            g.fill(px(784),pz(1520),px(1320),pz(1574),0xff4a5856); // 09L/27R main runway
            g.hLine(px(792),px(1312),pz(1547),0xffcad6d0);
            g.fill(px(888),pz(1368),px(1128),pz(1446),0xff628ea8); // glass international terminal
            g.fill(px(832),pz(1618),px(1188),pz(1732),0xff4f5d5b); // 3 military airlift hangars
            // R11 Enlarged Futian Civic Stadium (208x168) elliptical bowl + terracotta running track + green FIFA pitch
            g.fill(px(1068),pz(924),px(1268),pz(1084),0xff6d8285);
            g.fill(px(1098),pz(948),px(1238),pz(1060),0xff9b5a46);
            g.fill(px(1118),pz(970),px(1218),pz(1038),0xff3a6e4c);
            // South Fortress Bastion footprint (aligned with FortressBastionLayout curtain wall x=112..208)
            g.fill(px(112),pz(1564),px(208),pz(1646),0xff4b5452);
            g.fill(px(112),pz(1564),px(208),pz(1574),0xff808b88);
            g.fill(px(0),pz(0),px(maxX),pz(maxZ),0x26080c10);}
        for(int iz=Math.floorDiv(minZ,256);iz<=Math.floorDiv(mapH-1,256);iz++)for(int ix=Math.floorDiv(minX,256);ix<=Math.floorDiv(mapW-1,256);ix++){
            int sx=px(ix*256),sz=pz(iz*256),ex=px(Math.min(mapW,(ix+1)*256)),ez=pz(Math.min(mapH,(iz+1)*256));if(ex<vx||ez<vy||sx>=vx+vw||sz>=vy+vh)continue;
            var c=atlas.at(ix,iz);
            if(activeLayer==MapLayer.ZONING&&atlas.futian()){
                var dist=com.codex.blacklight.city.FutianDistricts.at(ix*256+128,iz*256+128);
                int roleTint=dist!=null?dist.tint():0xff7c9690;
                g.fill(sx,sz,ex,ez,(roleTint&0xffffff)|0x46000000);
            }else if(!atlas.futian()||c!=null){
                int tint=c==null||c.zone()<0?0xff9caaa5:RISKS[c.zone()];
                g.fill(sx,sz,ex,ez,(tint&0xffffff)|(c==null?0x22000000:atlas.futian()?0x32000000:0x4a000000));
            }
            if(!atlas.futian()){
                g.renderOutline(sx,sz,ex-sx,ez-sz,0x9b97b6b0);
                if(depth<2&&(ex-sx)>24&&(ez-sz)>13){
                    String tag=ix+"·"+iz;g.fill(sx+2,sz+2,sx+5+f.width(tag),sz+12,0xe3203031);
                    g.drawString(f,tag,sx+3,sz+3,c==null?MUTED:INK,false);}
            }
            if(c!=null){
                if((c.wards()&1)!=0){g.hLine(sx+2,sx+8,ez-5,JADE);g.vLine(sx+5,ez-8,ez-2,JADE);}
                if((c.wards()&2)!=0){g.fill(ex-8,ez-8,ex-6,ez-2,AMBER);g.fill(ex-4,ez-8,ex-2,ez-2,AMBER);}
                if(c.occupied())g.renderOutline(sx+1,sz+1,Math.max(1,ex-sx-2),Math.max(1,ez-sz-2),0xffce6f9d);
                if(civil){
                    boolean walking=c.daily().activities().size()==8&&c.daily().activities().get(6)>0;
                    if(need(c,atlas.clock())>0||walking||atlas.clock()-c.time()>1200){String sign=atlas.clock()-c.time()>1200?"?":need(c,atlas.clock())>0?"!":"›";
                        g.fill(ex-10,sz+2,ex-2,sz+13,0xff293530);g.drawString(f,sign,ex-8,sz+3,sign.equals("!")?AMBER:INK,false);}
                }
            }
        }
        var placed=new java.util.ArrayList<int[]>();
        int[] floatingExclusion = null;
        com.codex.blacklight.city.FutianDistricts.District hovered = null;
        if(atlas.futian()&&depth<=1){
            hovered=inPlot(mouseX,mouseY)?com.codex.blacklight.city.FutianDistricts.at(
                    west+(int)Math.floor((mouseX-left)/scale),north+(int)Math.floor((mouseY-top)/scale)):null;
            hoveredDistrictId=hovered==null?0:hovered.id();
        }
        if(atlas.futian()&&(activeLayer==MapLayer.RECON||activeLayer==MapLayer.HUBS||activeLayer==MapLayer.LOGISTICS)){
            placed.add(new int[]{vx+2,vy+1,vx+vw-2,vy+16});
        }
        if(wideOverview&&atlas.futian()&&activeDistrictId()>0){
            var fbox=floatingCardLayout(vx,vy,vw,vh,px(0),true);
            if(fbox!=null){
                floatingExclusion=new int[]{fbox.x()-4,fbox.y()-4,fbox.x()+fbox.w()+4,fbox.y()+fbox.h()+3};
                placed.add(floatingExclusion);
            }
        }
        if(atlas.futian()){
            for(int[] seg:com.codex.blacklight.city.FutianDistricts.boundarySegments()){
                int x1=px(seg[0]),z1=pz(seg[1]),x2=px(seg[2]),z2=pz(seg[3]);
                if(x2<vx||x1>=vx+vw||z2<vy||z1>=vy+vh)continue;
                if(z1==z2)g.hLine(Math.max(vx,x1),Math.min(vx+vw-1,x2),z1,0xead4ece0);
                else if(x1==x2)g.vLine(x1,Math.max(vy,z1),Math.min(vy+vh-1,z2),0xead4ece0);
            }
            if(depth<=1){
                // Pre-reserve facility marker icons so district pills (e.g. Futian South Port) never collide with harbor/post icons
                for (var mark : board.markers()) {
                    var sign = PlaceSign.of(board, mark);
                    if (sign == PlaceSign.ORDER || sign == PlaceSign.HIVE) continue;
                    int msx = px(mark.pos().getX()), msy = pz(mark.pos().getZ());
                    if (inPlot(msx, msy)) placed.add(new int[]{msx - 7, msy - 7, msx + 7, msy + 7});
                }
                if (activeLayer == MapLayer.LOGISTICS && Minecraft.getInstance() != null && Minecraft.getInstance().level != null) {
                    var logiPre = ClientLogisticsOverlay.current(Minecraft.getInstance().level.dimension().location());
                    if (logiPre != null) {
                        for (var hf : logiPre.macroHordes()) {
                            int hx = px(hf.anchor().getX()), hz = pz(hf.anchor().getZ());
                            if (inPlot(hx, hz)) placed.add(new int[]{hx - 8, hz - 8, hx + 9, hz + 9});
                        }
                        for (var node : logiPre.nodes()) {
                            int nx = px(node.pos().getX()), nz = pz(node.pos().getZ());
                            if (inPlot(nx, nz)) placed.add(new int[]{nx - 5, nz - 5, nx + 5, nz + 5});
                        }
                        for (var sh : logiPre.shipments()) {
                            int sx = px(sh.currentPos().getX()), sz = pz(sh.currentPos().getZ());
                            if (inPlot(sx, sz)) placed.add(new int[]{sx - 5, sz - 5, sx + (sh.casevacCount() > 0 ? 12 : 5), sz + 5});
                        }
                    }
                }
                int ph=f.lineHeight+3;
                int hbx=-1,hby=-1,hpw=0;
                String hoveredName=null;
                if(hovered!=null){
                    int hlx=px(com.codex.blacklight.city.FutianDistricts.labelX(hovered.id()));
                    int hlz=pz(com.codex.blacklight.city.FutianDistricts.labelZ(hovered.id()));
                    if(inPlot(hlx,hlz)){
                        hoveredName=com.codex.blacklight.city.FutianDistricts.name(hovered).getString();
                        hpw=f.width(hoveredName)+8;
                        int candX=Math.clamp(hlx-hpw/2,vx+2,Math.max(vx+2,vx+vw-hpw-2));
                        int[] hShifts={0,-(ph+2),ph+2,-(ph+2)*2};
                        for(int sh:hShifts){
                            int candY=Math.clamp(hlz-ph/2+sh,vy+2,Math.max(vy+2,vy+vh-ph-2));
                            boolean hit=false;
                            for(int[] box:placed){
                                if(candX<box[2]+2&&candX+hpw+2>box[0]&&candY<box[3]+2&&candY+ph+2>box[1]){hit=true;break;}
                            }
                            if(!hit){hbx=candX;hby=candY;break;}
                        }
                        if(hbx<0){hbx=candX;hby=Math.clamp(hlz-ph/2,vy+2,Math.max(vy+2,vy+vh-ph-2));}
                        placed.add(new int[]{hbx,hby,hbx+hpw,hby+ph});
                    }
                }
                // Crisp 1.0x native pixel district pills (concise short names at overview zoom, full names on zoom/hover!)
                // On MapLayer.HUBS, hide southern harbor/airport district pills (ids 11 & 12) so the 4 Strategic Hub badges have clean space!
                int[][] offsets2d={
                        {0,0},{0,-(ph+2)},{0,ph+2},{-18,0},{18,0},
                        {-20,-(ph+2)},{20,-(ph+2)},{-20,ph+2},{20,ph+2},
                        {0,-(ph+2)*2},{0,(ph+2)*2},
                        {-30,0},{30,0},{-28,-(ph+2)*2},{28,-(ph+2)*2},{-28,(ph+2)*2},{28,(ph+2)*2},
                        {0,-(ph+2)*3},{0,(ph+2)*3}
                };
                for(var d:com.codex.blacklight.city.FutianDistricts.all()){
                    if(hovered!=null&&d.id()==hovered.id())continue;
                    if((activeLayer==MapLayer.HUBS||activeLayer==MapLayer.LOGISTICS)&&depth==0&&d.id()>=11)continue;
                    int lx=px(com.codex.blacklight.city.FutianDistricts.labelX(d.id()));
                    int lz=pz(com.codex.blacklight.city.FutianDistricts.labelZ(d.id()));
                    if(!inPlot(lx,lz))continue;
                    String s=(depth==0?com.codex.blacklight.city.FutianDistricts.shortName(d):com.codex.blacklight.city.FutianDistricts.name(d)).getString();
                    int pw=f.width(s)+8;
                    int chosenX=-1,chosenY=-1;
                    for(int[] off:offsets2d){
                        int bx=Math.clamp(lx-pw/2+off[0],vx+2,Math.max(vx+2,vx+vw-pw-2));
                        int by=Math.clamp(lz-ph/2+off[1],vy+2,Math.max(vy+2,vy+vh-ph-2));
                        boolean hit=false;
                        for(int[] box:placed){
                            if(bx<box[2]+2&&bx+pw+2>box[0]&&by<box[3]+2&&by+ph+2>box[1]){hit=true;break;}
                        }
                        if(!hit){chosenX=bx;chosenY=by;break;}
                    }
                    if(chosenY<0)continue;
                    placed.add(new int[]{chosenX,chosenY,chosenX+pw,chosenY+ph});
                    drawDistrictPill(g,f,s,chosenX,chosenY,pw,ph,d.tint(),false);
                }
                if(hovered!=null&&hoveredName!=null&&hbx>=0){
                    drawDistrictPill(g,f,hoveredName,hbx,hby,hpw,ph,hovered.tint(),true);
                }
            }
        }
        if(atlas.legacy()){
            g.renderOutline(px(0),pz(0),px(128)-px(0),pz(128)-pz(0),0xff6ceacb);
        }
        if(depth==0&&!atlas.futian()){
            for(int i=Math.floorDiv(west,512)*512;i<=east;i+=512)g.vLine(px(i),top,pz(south),INK);
            for(int i=Math.floorDiv(north,512)*512;i<=south;i+=512)g.hLine(left,px(east),pz(i),INK);
        }
        if(civil)for(var order:board.theater().policies()){
            var dest=!order.network().isEmpty()?null:order.receiver()!=null?order.receiver():order.rule()==TheaterView.CivilRule.CAMP?order.post():null;
            if(!order.network().isEmpty()&&!choosing())for(var id:order.network())board.markers().stream().filter(m->id.equals(m.id())).findFirst().ifPresent(m->route(g,new BlockPos(order.x()*256+128,64,order.z()*256+128),m.pos(),JADE));
            if(dest!=null&&!choosing())board.markers().stream().filter(m->dest.equals(m.id())).findFirst().ifPresent(m->route(g,new BlockPos(order.x()*256+128,64,order.z()*256+128),m.pos(),AMBER));
            if(!contains(order.x(),order.z()))continue;
            int sx=px(order.x()*256)+2,sy=pz(order.z()*256)+2,ex=px(Math.min(east,(order.x()+1)*256))-2;
            int tint=switch(order.rule()){case HOME->0xff97d5ee;case CAMP->0xffedc775;case EVACUATE->0xffec9282;default->JADE;};
            int bottom=pz(Math.min(south,(order.z()+1)*256))-3;
            g.fill(sx,bottom-2,ex,bottom,tint);
            if(depth>0){int width=Math.min(f.width(civilName(order.rule()))+3,ex-sx-4);g.fill(sx+2,sy+12,sx+2+width,sy+23,0xe2243030);clipped(g,f,civilName(order.rule()).getString(),sx+3,sy+13,width,tint);}
        }
        for(var s:atlas.squads())if(s.status().equals("ADVANCE")){
            int ax=px(s.target().getX()),ay=pz(s.target().getZ());g.renderOutline(ax-3,ay-3,7,7,AMBER);
        }
        if(civil){
            for(var t:board.theater().traces().reversed()){
                boolean old=atlas.clock()-t.time()>1200;int ink=old?MUTED:t.source()==TheaterView.Source.FIELD?JADE:0xfff4a79c;
                if(t.home()!=null)route(g,t.home(),t.at(),ink);
                if(t.goal()!=null)route(g,t.at(),t.goal(),old?MUTED:AMBER);
                int sx=px(t.at().getX()),sy=pz(t.at().getZ());
                if(sx>=left&&sx<px(east)&&sy>=top&&sy<pz(south)){
                    String sign=switch(t.phase()){case FULL,NO_CAMP,NO_FOOD,ROAD->old?"?":"!";case MOVING->"›";case ARRIVED->"+";default->"?";};
                    if(t.source()==TheaterView.Source.STEPS){int radius=Math.max(3,(int)Math.ceil(4*scale));g.renderOutline(sx-radius,sy-radius,radius*2+1,radius*2+1,ink);}
                    else if(t.source()==TheaterView.Source.FILE){CommandArt.RADIO.draw(g,sx-5,sy-5,10,AMBER);
                        if(depth==2)g.drawString(f,txt("plan_pin"),sx+6,sy-5,AMBER,true);}
                    else if(t.source()==TheaterView.Source.FIELD){g.renderOutline(sx-4,sy-4,9,9,ink);if(depth==2)g.drawString(f,sign,sx+5,sy-5,ink,true);}
                    else{g.fill(sx-2,sy-2,sx+3,sy+3,ink);if(t.phase()==TheaterView.Phase.NO_CONTACT)g.drawString(f,"×",sx+4,sy-5,ink,true);}
                }
            }
        }else {var trip=board.theater().relief();if(trip.to()!=null&&trip.stage()!=4&&trip.stage()!=7){route(g,trip.last(),trip.to(),AMBER);g.drawString(f,"+",px(trip.last().getX()),pz(trip.last().getZ()),INK,true);}}
        pins.clear();var reserved=new ArrayList<Pin>();for(var mark:board.markers().stream().sorted(Comparator.comparingInt(m->switch(m.kind()){case ARMY_POST,WATCH_POST->0;case DEPOT->1;case TRUCK->2;default->3;})).toList()){
            int sx=px(mark.pos().getX()),sy=pz(mark.pos().getZ()),color=CityOperationsMap.color(mark.kind());
            if(!inPlot(sx,sy))continue;
            var sign=PlaceSign.of(board,mark);boolean facility=sign!=PlaceSign.ORDER&&sign!=PlaceSign.HIVE;int size=depth==2?16:choosing()?14:10,xx=sx;
            if(!facility&&depth<2){g.fill(sx-2,sy-2,sx+2,sy+2,color);continue;}
            if(facility){for(int delta:new int[]{0,-size-2,size+2,-2*size-4,2*size+4}){int at=sx+delta;if(inPlot(at,sy)&&reserved.stream().noneMatch(p->Math.abs(p.x-at)<size&&Math.abs(p.y-sy)<size)){xx=at;break;}}}
            var pin=new Pin(mark,sign,xx,sy,size);pins.add(pin);if(facility)reserved.add(pin);if(xx!=sx)g.hLine(Math.min(xx,sx),Math.max(xx,sx),sy,INK);}
        for(var pin:pins.reversed()){pin.sign.draw(g,pin.x-pin.size/2,pin.y-pin.size/2,pin.size);
            if(civil&&depth==2&&pin.sign==PlaceSign.INTAKE){String s=pin.sign.label();g.fill(pin.x-2,pin.y+8,pin.x+f.width(s)+4,pin.y+19,0xef213034);g.drawString(f,s,pin.x+1,pin.y+10,JADE,false);}
        }
        int mx=px(pl.getBlockX()),my=pz(pl.getBlockZ());g.fill(mx-1,my-1,mx+2,my+2,0xfffbf9ee);
        if(mission){
            int ax=px(assignment.goal().getX()),ay=pz(assignment.goal().getZ());
            g.renderOutline(ax-5,ay-5,11,11,AMBER);g.fill(ax-1,ay-1,ax+2,ay+2,AMBER);
        }
        overlayTips.clear();
        if(atlas.futian()){
            drawLayerOverlay(g,f,board,placed,floatingExclusion);
        }
        } finally {
            g.disableScissor();
        }
        int tabsLeft = atlas.futian() ? drawLayerTabs(g, f, x, y, w) : (x + w - 4);
        if (!atlas.futian()) {
            for (int i = 0; i < layerTabRects.length; i++) layerTabRects[i][2] = 0;
        }
        var hoveredPost=postAt(board,mouseX,mouseY);
        String activeHoverTip = null;
        if (hoveredPost == null) {
            for (var tip : overlayTips) {
                if (mouseX >= tip.x1() && mouseX <= tip.x2() && mouseY >= tip.y1() && mouseY <= tip.y2()) {
                    activeHoverTip = tip.label();
                    break;
                }
            }
        }
        if (activeHoverTip != null) {
            int maxTipW = Math.max(60, w - 10);
            String shownTip = f.plainSubstrByWidth(activeHoverTip, maxTipW);
            int tw = f.width(shownTip);
            int xx = Math.clamp(mouseX + 8, x + 3, Math.max(x + 3, x + w - 4 - tw));
            int yy = Math.clamp(mouseY - 14, y + 14, Math.max(y + 14, y + h - 14));
            g.fill(xx - 2, yy - 1, xx + tw + 2, yy + 10, 0xf2101b20);
            g.renderOutline(xx - 2, yy - 1, tw + 4, 11, 0xaa64b8c8);
            g.drawString(f, shownTip, xx, yy, INK, false);
        } else if(hoveredPost==null&&inPlot(mouseX,mouseY))for(var pin:pins)if(Math.abs(mouseX-pin.x)<=pin.size/2+1&&Math.abs(mouseY-pin.y)<=pin.size/2+1){String s=pin.sign.label();int xx=Math.clamp(mouseX+8,x+3,Math.max(x+3,x+w-3-f.width(s)));g.fill(xx-2,mouseY-13,xx+f.width(s)+2,mouseY-2,GRAPHITE);g.drawString(f,s,xx,mouseY-12,INK,false);break;}
        if(inspectedPlace!=null){var old=inspectedPlace;var live=board.markers().stream().filter(m->m.kind()==old.kind()&&(old.id()!=null?old.id().equals(m.id()):old.pos().equals(m.pos()))).findFirst().orElse(null);if(live==null)inspectedPlace=null;else{var sign=PlaceSign.of(board,live);String caption=sign.label()+"   "+live.pos().getX()+" : "+live.pos().getZ();var fbox=wideOverview&&atlas.futian()&&activeDistrictId()>0?floatingCardLayout(vx,vy,vw,vh,px(0),true):null;int xx=vx+4,yy=fbox!=null?Math.max(vy+2,fbox.y()-21):vy+vh-18;g.fill(xx,yy,xx+Math.min(vw-7,22+f.width(caption)),yy+16,0xf01a2a2a);sign.draw(g,xx+2,yy+1,14);clipped(g,f,caption,xx+19,yy+4,vw-30,INK);}}
        if(hoveredPost!=null){
            var p=board.theater().posts().stream().filter(v->v.id().equals(hoveredPost.id())).findFirst().orElse(null);
            String info=choosing()&&p!=null?txt("camp_preview",p.campCapacity()<0?"?":Math.max(0,p.campCapacity()-p.arrived()-p.travelling()),hoveredPost.stock()<0?"?":hoveredPost.stock()).getString():PlaceSign.of(board,hoveredPost).label()+"  ›";
            int tx=Math.clamp(mouseX+7,x+2,Math.max(x+2,x+w-3-f.width(info))),ty=Math.clamp(mouseY-15,y+15,Math.max(y+15,y+h-21));
            g.fill(tx-2,ty-1,tx+f.width(info)+2,ty+10,0xff213c40);g.drawString(f,info,tx,ty,INK,false);
        }
        int titleMaxW = Math.max(36, tabsLeft - (x + 5) - 6);
        clipped(g,f,txt("atlas_north_prefix",title()).getString(),x+5,y+3,titleMaxW,INK);
        int meters=1;for(int n:new int[]{2,5,10,20,50,100,200,500})if(n*scale<=w*.18)meters=n;int ruler=(int)Math.round(meters*scale),rx=x+w-ruler-6;
        g.hLine(rx,rx+ruler,y+h-5,JADE);g.vLine(rx,y+h-7,y+h-5,JADE);g.vLine(rx+ruler,y+h-7,y+h-5,JADE);
        String units=meters+" m";g.drawString(f,units,x+w-6-f.width(units),y+h-16,INK,false);
        var caption=mission?Component.translatable("screen.blacklight.swarm.reserve.chapter_"+assignment.step(),
                assignment.goal().getX(),assignment.goal().getZ()):txt(choosing()?"choose_on_map":"atlas_gestures");
        clipped(g,f,caption.getString(),x+4,y+h-12,rx-x-11,mission?AMBER:MUTED);
    }
    private int drawLayerTabs(GuiGraphics g, Font f, int x, int y, int w) {
        String[] keys = {"layer_zoning", "layer_risk", "layer_recon", "layer_hubs", "layer_logistics"};
        int[] accents = {0xff7cc8c4, 0xffe9b866, 0xff5ce0e6, 0xff95e096, 0xfff5a25d};
        int minLeft = x + 46;
        int avail = Math.max(0, (x + w - 4) - minLeft);
        int perTabCap = Math.clamp((avail - (keys.length - 1) * 2) / Math.max(1, keys.length), 24, 88);
        int rightEdge = x + w - 4;
        int leftmost = rightEdge;
        for (int i = keys.length - 1; i >= 0; i--) {
            String label = txt(keys[i]).getString();
            int tw = Math.min(perTabCap, Math.max(22, f.width(label) + 7));
            int tx = rightEdge - tw;
            int ty = y + 2;
            boolean sel = activeLayer.ordinal() == i;
            layerTabRects[i][0] = tx; layerTabRects[i][1] = ty; layerTabRects[i][2] = tw; layerTabRects[i][3] = 11;
            if (tx >= minLeft - 4) {
                g.fill(tx, ty, tx + tw, ty + 11, sel ? 0xff264345 : 0xff142124);
                g.fill(tx, ty, tx + 2, ty + 11, accents[i]);
                if (sel) g.renderOutline(tx, ty, tw, 11, accents[i]);
                clipped(g, f, label, tx + 4, ty + 2, tw - 5, sel ? 0xffffffff : MUTED);
                overlayTips.add(new HoverTip(tx, ty, tx + tw, ty + 11, label));
                leftmost = tx;
            } else {
                layerTabRects[i][2] = 0;
            }
            rightEdge = tx - 2;
        }
        return leftmost;
    }

    private void drawLayerOverlay(GuiGraphics g, Font f, CityFrontView board, List<int[]> placed, int[] floatingExclusion) {
        overlayTips.clear();
        var mc = Minecraft.getInstance();
        if (activeLayer == MapLayer.RECON && mc != null && mc.level != null && mc.player != null) {
            var scanBox = mc.player.getBoundingBox().inflate(256.0);
            int pulse = (int) ((mc.level.getGameTime() / 4L) % 6L);
            int uavCnt = 0, ucavCnt = 0, humveeCnt = 0;
            for (var uav : mc.level.getEntitiesOfClass(com.codex.blacklight.entity.MilitaryUav.class, scanBox, e -> e.isAlive())) {
                uavCnt++;
                int ux = px(uav.getBlockX()), uz = pz(uav.getBlockZ());
                int r = Math.max(6, (int) Math.round(48 * scale)) + pulse;
                g.renderOutline(ux - r, uz - r, r * 2, r * 2, 0xb05ce0e6);
                g.fill(ux - 2, uz - 2, ux + 3, uz + 3, 0xff5ce0e6);
            }
            for (var ucav : mc.level.getEntitiesOfClass(com.codex.blacklight.entity.MilitaryAttackUav.class, scanBox, e -> e.isAlive())) {
                ucavCnt++;
                int ux = px(ucav.getBlockX()), uz = pz(ucav.getBlockZ());
                int r = Math.max(7, (int) Math.round(64 * scale));
                int col = ucav.isLoiterMunition() ? 0xffef5c52 : 0xfff5b942;
                g.renderOutline(ux - r, uz - r, r * 2, r * 2, (col & 0xffffff) | 0x99000000);
                g.fill(ux - 2, uz - 2, ux + 3, uz + 3, col);
            }
            for (var v : mc.level.getEntitiesOfClass(com.codex.blacklight.entity.MilitaryVehicle.class, scanBox,
                    v -> v.isAlive() && v.fieldEquipment() == com.codex.blacklight.military.vehicle.FieldEquipment.RECON_HUMVEE)) {
                humveeCnt++;
                int ux = px(v.getBlockX()), uz = pz(v.getBlockZ());
                int r = Math.max(5, (int) Math.round(40 * scale));
                g.renderOutline(ux - r, uz - r, r * 2, r * 2, 0xa08be69a);
                g.fill(ux - 2, uz - 2, ux + 3, uz + 3, 0xff8be69a);
            }
            // Show recent recon events from theater report feed
            int fireMarkCnt = 0;
            for (var rep : board.reports()) {
                if (rep.event() == CityFrontView.Event.RECON_REPORT || rep.event() == CityFrontView.Event.RECON_SENT) {
                    fireMarkCnt++;
                    route(g, rep.from(), rep.to(), 0xff5ce0e6);
                    int rx = px(rep.to().getX()), rz = pz(rep.to().getZ());
                    g.renderOutline(rx - 4, rz - 4, 9, 9, 0xff5ce0e6);
                }
            }
            String radarChip = txt("recon_radar_summary", uavCnt, ucavCnt, humveeCnt, fireMarkCnt).getString();
            int cw = Math.min(vw - 8, f.width(radarChip) + 10);
            g.fill(vx + 4, vy + 3, vx + 4 + cw, vy + 14, 0xd8122024);
            g.fill(vx + 4, vy + 3, vx + 6, vy + 14, 0xff5ce0e6);
            clipped(g, f, radarChip, vx + 9, vy + 5, cw - 7, 0xffc4f5f8);
        } else if (activeLayer == MapLayer.HUBS) {
            var theater = board.theater();
            int airOrd = theater.hubControl(0);
            int stadOrd = theater.hubControl(1);
            int fortOrd = theater.hubControl(2);
            // Supply & logistics lifelines linking Airport/Harbor -> Civic Core & Fortress
            route(g, com.codex.blacklight.city.DualUseAirportLayout.HUB_CENTER, new BlockPos(670, 64, 560), airOrd == 2 ? 0xffc84a42 : 0xff62d49a);
            route(g, new BlockPos(430, 64, 1540), com.codex.blacklight.city.FortressBastionLayout.HUB_CENTER, 0xff6cb4d9);
            int harborOrd = 0;
            if (mc != null && mc.level != null) {
                var logiH = ClientLogisticsOverlay.current(mc.level.dimension().location());
                var cvn = logiH == null ? null : logiH.findNode(com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.NODE_CVN78_CARRIER);
                if (cvn != null) {
                    harborOrd = cvn.destroyed() ? 2 : (!cvn.operational() ? 1 : 0);
                }
            }
            // Pre-reserve all 4 hub anchor squares so no hub pill ever touches or overlaps any sibling anchor pin!
            BlockPos[] hubAnchors = {
                    com.codex.blacklight.city.CivicStadiumLayout.HUB_CENTER,
                    com.codex.blacklight.city.DualUseAirportLayout.HUB_CENTER,
                    new BlockPos(430, 64, 1540),
                    com.codex.blacklight.city.FortressBastionLayout.HUB_CENTER
            };
            for (BlockPos ha : hubAnchors) {
                int ahx = px(ha.getX()), ahz = pz(ha.getZ());
                if (inPlot(ahx, ahz)) placed.add(new int[]{ahx - 8, ahz - 8, ahx + 9, ahz + 9});
            }
            drawHubBadge(g, f, com.codex.blacklight.city.CivicStadiumLayout.HUB_CENTER, "hub_stadium", stadOrd, placed, floatingExclusion, 1);
            drawHubBadge(g, f, com.codex.blacklight.city.DualUseAirportLayout.HUB_CENTER, "hub_airport", airOrd, placed, floatingExclusion, 1);
            drawHubBadge(g, f, new BlockPos(430, 64, 1540), "hub_harbor", harborOrd, placed, floatingExclusion, 0);
            drawHubBadge(g, f, com.codex.blacklight.city.FortressBastionLayout.HUB_CENTER, "hub_fortress", fortOrd, placed, floatingExclusion, -1);
            String hubChip = txt("hub_summary",
                    txt(airOrd == 2 ? "hub_infected" : airOrd == 1 ? "hub_contested" : "hub_military").getString(),
                    txt(stadOrd == 2 ? "hub_infected" : stadOrd == 1 ? "hub_contested" : "hub_military").getString(),
                    txt(fortOrd == 2 ? "hub_infected" : fortOrd == 1 ? "hub_contested" : "hub_military").getString()).getString();
            int[] chip = hubSummaryChipBounds(vx, vy, vw, f.width(hubChip));
            int cw = chip[2] - chip[0];
            g.fill(chip[0], chip[1], chip[2], chip[3], 0xd8122024);
            g.fill(chip[0], chip[1], chip[0] + 2, chip[3], 0xff95e096);
            clipped(g, f, hubChip, chip[0] + 5, chip[1] + 2, cw - 7, 0xffdaf7dc);
        } else if (activeLayer == MapLayer.LOGISTICS && mc != null && mc.level != null) {
            var logi = ClientLogisticsOverlay.current(mc.level.dimension().location());
            long ticks = mc.level.getGameTime();
            boolean blink = ((ticks / 8L) & 1L) == 0L;

            // 1) 10-District Power Grid Blackout / Brownout Shading
            if (logi != null) {
                for (int iz = Math.floorDiv(minZ, 256); iz <= Math.floorDiv(Math.min(mapH, FutianMap.DEPTH) - 1, 256); iz++) {
                    for (int ix = Math.floorDiv(minX, 256); ix <= Math.floorDiv(Math.min(mapW, FutianMap.WIDTH) - 1, 256); ix++) {
                        var dist = com.codex.blacklight.city.FutianDistricts.at(ix * 256 + 128, iz * 256 + 128);
                        if (dist == null || dist.id() < 1 || dist.id() > 10) continue;
                        int pState = logi.districtPowerState(dist.id());
                        if (pState <= 0) continue;
                        int sx = px(ix * 256), sz = pz(iz * 256);
                        int ex = px(Math.min(FutianMap.WIDTH, (ix + 1) * 256)), ez = pz(Math.min(FutianMap.DEPTH, (iz + 1) * 256));
                        if (ex < vx || ez < vy || sx >= vx + vw || sz >= vy + vh) continue;
                        g.fill(sx, sz, ex, ez, pState == 2 ? 0x6e060b16 : 0x3a3b2a08);
                        g.renderOutline(sx + 1, sz + 1, Math.max(1, ex - sx - 2), Math.max(1, ez - sz - 2),
                                pState == 2 ? 0xaa6478a8 : 0x88d4a242);
                    }
                }
            }

            // 2) Off-map Land/Sea/VERTREP Corridors color-coded by live ambush danger heat
            BlockPos stadiumPt = com.codex.blacklight.city.CivicStadiumLayout.HUB_CENTER;
            BlockPos airportPt = com.codex.blacklight.city.DualUseAirportLayout.HUB_CENTER;
            BlockPos[][] corridors = {
                    {new BlockPos(303, 64, 149), stadiumPt},   // LAND_NW_GATE
                    {new BlockPos(1160, 64, 260), stadiumPt},  // LAND_NE_GATE
                    {new BlockPos(256, 64, 520), stadiumPt},   // LAND_W_GATE
                    {new BlockPos(1280, 64, 960), stadiumPt},  // LAND_E_GATE
                    {new BlockPos(500, 63, 1772), new BlockPos(504, 63, 1312)}, // SEA_PORT_BARGE (Harbor water channel)
                    {new BlockPos(504, 63, 1312), new BlockPos(644, 64, 1212)}, // SEA_HARBOR_RORO (Pier-to-shore)
                    {new BlockPos(220, 88, 1780), airportPt},  // AIR_VERTREP
            };
            for (int ci = 0; ci < corridors.length; ci++) {
                int dScore = logi == null ? 0
                        : (ci == 4 ? Math.max(logi.corridorDangerAt(4), logi.corridorDangerAt(5)) : logi.corridorDangerAt(ci));
                int col = dScore >= 60 ? (blink ? 0xfff04848 : 0xffb83030)
                        : dScore >= 25 ? 0xfff0b243
                        : (ci == 4 || ci == 5) ? 0xff46d4f0
                        : ci == 6 ? 0xffc8e6f5 : 0xff5bd68f;
                route(g, corridors[ci][0], corridors[ci][1], col);
            }

            // Pre-compute top summary chip bounds so horde pills never collide with it or bottom-left district cards
            int activeShips = logi == null ? 0 : logi.shipments().size();
            int blackouts = logi == null ? 0 : logi.blackoutDistrictCount();
            int wrecks = logi == null ? 0 : logi.totalWrecks();
            int hordeLiving = logi == null ? 0 : logi.totalMacroLiving();
            int casevac = logi == null ? 0 : logi.totalCasevac();
            String logiChip = txt("logistics_map_summary", activeShips, blackouts, wrecks, hordeLiving, casevac).getString();
            int[] chip = hubSummaryChipBounds(vx, vy, vw, f.width(logiChip));

            List<int[]> occupied = new ArrayList<>();
            if (placed != null) {
                occupied.addAll(placed);
            }
            occupied.add(chip);
            if (floatingExclusion != null) {
                occupied.add(floatingExclusion);
            }

            // 3) Military Emergency Power Islands (44m lit zones) + Non-overlapping Ordnance Hub Ammo Gauges & Tooltips
            if (logi != null) {
                int islandR = Math.max(4, (int) Math.round(44.0 * scale));
                // Pass 3a: reserve & draw all hub pins first so sibling ammo bars never overlap Harbor pins (CVN-78 / DDG-79 / Airfield)!
                List<Object[]> visibleNodes = new ArrayList<>();
                for (var node : logi.nodes()) {
                    int nx = px(node.pos().getX()), nz = pz(node.pos().getZ());
                    if (!inPlot(nx, nz)) continue;
                    if (node.operational() && !node.destroyed() && node.kindOrd() != 3) {
                        g.renderOutline(nx - islandR, nz - islandR, islandR * 2, islandR * 2, 0x885ce6c8);
                    }
                    int accent = node.destroyed() ? 0xffef4848
                            : node.stockPct() < 25 ? 0xfff07050
                            : node.stockPct() < 55 ? 0xfff0b848 : 0xff58e090;
                    g.fill(nx - 3, nz - 3, nx + 4, nz + 4, accent);
                    g.renderOutline(nx - 4, nz - 4, 9, 9, 0xe010181c);
                    occupied.add(new int[]{nx - 5, nz - 5, nx + 5, nz + 5});
                    visibleNodes.add(new Object[]{node, nx, nz, accent});
                }
                // Pass 3b: place compact 20x4 ammo bars via collision-free placer & register hover tooltips!
                for (Object[] vn : visibleNodes) {
                    var node = (com.codex.blacklight.network.LogisticsMapOverlayPayload.NodeSnap) vn[0];
                    int nx = (int) vn[1], nz = (int) vn[2], accent = (int) vn[3];
                    int[] barBox = com.codex.blacklight.military.logistics.LogisticsConvoyRules.placeCompactMapLabel(
                            nx, nz, 20, 4, vx + 2, vy + 16, vx + vw - 2, vy + vh - 4, occupied);
                    int bx = barBox[0], by = barBox[1];
                    g.fill(bx, by, bx + 20, by + 4, 0xe810181c);
                    if (node.destroyed()) {
                        g.fill(bx + 1, by + 1, bx + 19, by + 3, 0xff8a2020);
                    } else if (node.stockPct() > 0) {
                        int fillW = Math.max(1, (int) Math.round(18.0 * node.stockPct() / 100.0));
                        g.fill(bx + 1, by + 1, bx + 1 + fillW, by + 3, accent);
                    }
                    occupied.add(barBox);
                    String hubName = com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.nodeDisplayName(node.id()).getString();
                    String tip = node.destroyed()
                            ? txt("logistics_tip_node_destroyed", hubName).getString()
                            : txt("logistics_tip_node", hubName, node.stockPct(), node.totalOrdnance(), node.integrity()).getString();
                    overlayTips.add(new HoverTip(
                            Math.min(nx - 6, bx - 1), Math.min(nz - 6, by - 1),
                            Math.max(nx + 6, bx + 21), Math.max(nz + 6, by + 5), tip));
                }

                // 4) Live In-Transit Land Convoys, Sea Barges, Air VERTREP & CASEVAC Returns
                for (var sh : logi.shipments()) {
                    int lineCol = sh.returning() ? 0xffe85868 : sh.sea() ? 0xff3ce8ff : sh.air() ? 0xffeef6ff : 0xfff5b942;
                    route(g, sh.currentPos(), sh.targetPos(), lineCol);
                    int sx = px(sh.currentPos().getX()), sz = pz(sh.currentPos().getZ());
                    if (!inPlot(sx, sz)) continue;
                    if (sh.sea()) {
                        g.fill(sx - 3, sz - 1, sx + 4, sz + 2, 0xff3ce8ff);
                        g.fill(sx - 1, sz - 3, sx + 2, sz + 4, 0xff3ce8ff);
                        g.fill(sx - 1, sz - 1, sx + 2, sz + 2, 0xffffffff);
                    } else if (sh.air()) {
                        g.fill(sx - 2, sz - 2, sx + 3, sz + 3, 0xffeef6ff);
                        g.renderOutline(sx - 4, sz - 4, 9, 9, 0xaaffffff);
                    } else {
                        g.fill(sx - 3, sz - 2, sx + 4, sz + 3, 0xfff5b942);
                        g.renderOutline(sx - 4, sz - 3, 9, 7, 0xff162024);
                    }
                    if (sh.casevacCount() > 0) {
                        // Exact 7x7 crimson badge with symmetrically centered 5x5 white cross (1 GUI px margin on all 4 sides)
                        g.fill(sx + 4, sz - 3, sx + 11, sz + 4, 0xffe83848);
                        g.fill(sx + 5, sz, sx + 10, sz + 1, 0xffffffff);
                        g.fill(sx + 7, sz - 2, sx + 8, sz + 3, 0xffffffff);
                    }
                    occupied.add(new int[]{sx - 5, sz - 5, sx + (sh.casevacCount() > 0 ? 11 : 5), sz + 5});
                    String kindLbl = txt(sh.returning() ? "logistics_kind_casevac"
                            : sh.sea() ? "logistics_kind_barge"
                            : sh.air() ? "logistics_kind_air" : "logistics_kind_convoy").getString();
                    String destLbl = com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.nodeDisplayName(sh.targetNodeId()).getString();
                    String shTip = sh.casevacCount() > 0
                            ? txt("logistics_tip_casevac", destLbl, sh.casevacCount()).getString()
                            : txt("logistics_tip_shipment", kindLbl, destLbl, sh.cargoCount()).getString();
                    overlayTips.add(new HoverTip(sx - 6, sz - 6, sx + 11, sz + 6, shTip));
                }

                // 5) Approaching Macro-Horde Fronts (2-pass: register all anchor icons first, then place non-overlapping pills!)
                List<int[]> hordeAnchors = new ArrayList<>();
                for (var hf : logi.macroHordes()) {
                    int hx = px(hf.anchor().getX()), hz = pz(hf.anchor().getZ());
                    if (!inPlot(hx, hz)) continue;
                    int r = blink ? 6 : 5;
                    g.renderOutline(hx - r, hz - r, r * 2 + 1, r * 2 + 1, 0xfff24878);
                    g.fill(hx - 2, hz - 2, hx + 3, hz + 3, 0xffd82858);
                    occupied.add(new int[]{hx - 6, hz - 6, hx + 7, hz + 7});
                    hordeAnchors.add(new int[]{hx, hz, hf.living(), hf.reserve(), hf.hydrated()});
                }
                for (int[] ha : hordeAnchors) {
                    int hx = ha[0], hz = ha[1];
                    String lbl = String.valueOf(ha[2]);
                    int lw = f.width(lbl) + 4;
                    int[] pill = com.codex.blacklight.military.logistics.LogisticsConvoyRules.placeCompactMapLabel(
                            hx, hz, lw, 10, vx + 2, vy + 16, vx + vw - 2, vy + vh - 2, occupied);
                    int lx = pill[0], ly = pill[1];
                    int edgeDx = Math.max(0, Math.max(lx - hx, hx - (lx + lw)));
                    int edgeDy = Math.max(0, Math.max(ly - hz, hz - (ly + 10)));
                    if (edgeDx + edgeDy > 9) {
                        int tx = Math.clamp(hx, lx, lx + lw);
                        int ty = Math.clamp(hz, ly, ly + 10);
                        g.hLine(Math.min(hx, tx), Math.max(hx, tx), hz, 0xaaee5888);
                        g.vLine(tx, Math.min(hz, ty), Math.max(hz, ty), 0xaaee5888);
                    }
                    g.fill(lx, ly, lx + lw, ly + 10, 0xe0280e18);
                    g.renderOutline(lx, ly, lw, 10, 0xaaee5888);
                    g.drawString(f, lbl, lx + 2, ly + 1, 0xffffc4d4, false);
                    occupied.add(pill);
                    String hTip = txt("logistics_tip_horde", ha[2], ha[3], ha[4]).getString();
                    overlayTips.add(new HoverTip(Math.min(hx - 7, lx), Math.min(hz - 7, ly),
                            Math.max(hx + 7, lx + lw), Math.max(hz + 7, ly + 10), hTip));
                }
            }

            // 6) Top Logistics Summary Chip (drawn last so it stays crisp on top)
            int cw = chip[2] - chip[0];
            g.fill(chip[0], chip[1], chip[2], chip[3], 0xd8122024);
            g.fill(chip[0], chip[1], chip[0] + 2, chip[3], 0xfff5a25d);
            clipped(g, f, logiChip, chip[0] + 5, chip[1] + 2, cw - 7, 0xffffe8cc);
        }
    }

    /** Pure headless-testable placement for the HUBS summary chip (top-left below map border, strictly clear of bottom-left district card and hub badges). */
    public static int[] hubSummaryChipBounds(int vx, int vy, int vw, int textWidth) {
        int cw = Math.min(Math.max(16, vw - 8), Math.max(0, textWidth) + 10);
        return new int[]{vx + 4, vy + 3, vx + 4 + cw, vy + 14};
    }

    private static int rectOverlapArea(int ax1, int ay1, int ax2, int ay2, int bx1, int by1, int bx2, int by2) {
        int ow = Math.min(ax2, bx2) - Math.max(ax1, bx1);
        int oh = Math.min(ay2, by2) - Math.max(ay1, by1);
        return (ow > 0 && oh > 0) ? ow * oh : 0;
    }

    private void drawHubBadge(GuiGraphics g, Font f, BlockPos at, String nameKey, int controlOrd,
                              List<int[]> placedHubs, int[] floatingExclusion, int sideBias) {
        int hx = px(at.getX()), hz = pz(at.getZ());
        if (!inPlot(hx, hz)) return;
        String stateKey = controlOrd == 2 ? "hub_infected" : controlOrd == 1 ? "hub_contested" : "hub_military";
        int accent = controlOrd == 2 ? 0xffeb5e55 : controlOrd == 1 ? 0xfff0b243 : 0xff58d68d;
        String text = txt(nameKey).getString() + " · " + txt(stateKey).getString();
        var mcHub = Minecraft.getInstance();
        var logiHub = (mcHub != null && mcHub.level != null)
                ? ClientLogisticsOverlay.current(mcHub.level.dimension().location()) : null;
        if (logiHub != null) {
            String nodeId = switch (nameKey) {
                case "hub_stadium" -> com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.NODE_STADIUM_HQ;
                case "hub_airport" -> com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.NODE_AIRPORT_MAIN;
                case "hub_fortress" -> com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.NODE_FORTRESS_BASTION;
                case "hub_harbor" -> com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.NODE_CVN78_CARRIER;
                default -> null;
            };
            var nSnap = logiHub.findNode(nodeId);
            if (nSnap != null) {
                text = text + " · " + (nSnap.destroyed()
                        ? txt("hub_ammo_destroyed").getString()
                        : txt("hub_ammo_pct", nSnap.stockPct()).getString());
            }
        }
        int bw = Math.min(Math.max(16, vw - 8), f.width(text) + 8);
        int bh = 12;
        int minX = vx + 2, maxX = Math.max(minX, vx + vw - bw - 2);
        int minY = vy + 16, maxY = Math.max(minY, vy + vh - bh - 4);
        int rightMarginX = Math.clamp(px(com.codex.blacklight.city.FutianMap.WIDTH) + 6, minX, maxX);
        int leftSafeX = floatingExclusion != null ? Math.clamp(floatingExclusion[2] + 4, minX, maxX) : minX;

        // Broad 2D candidate grid covering pin-relative, right-aligned, left-safe, wide right margin, and staggered rows
        int[][] candidates = {
                {hx + (sideBias > 0 ? 12 : sideBias < 0 ? 12 : -bw / 2), hz - 22},
                {hx + 12, hz + 12},
                {hx - bw / 2, hz + 12},
                {hx - bw / 2, hz - 22},
                {leftSafeX, hz + 12},
                {leftSafeX, hz - 22},
                {leftSafeX, hz + 26},
                {leftSafeX, hz - 38},
                {rightMarginX, hz - 6},
                {rightMarginX, hz - 22},
                {rightMarginX, hz + 10},
                {rightMarginX, hz + 26},
                {rightMarginX, hz - 38},
                {hx - bw / 2, hz - 38},
                {hx - bw / 2, hz - 54},
                {leftSafeX, hz - 54},
                {vx + 4, floatingExclusion != null ? floatingExclusion[1] - bh - 6 : hz - 24},
                {vx + 4, floatingExclusion != null ? floatingExclusion[1] - (bh + 4) * 2 : hz - 40},
                {hx + 18, hz - 38},
                {hx + 18, hz + 26},
                {hx - bw - 12, hz - 20}
        };
        int bx = Math.clamp(leftSafeX, minX, maxX);
        int by = Math.clamp(hz - 18, minY, maxY);
        int bestPenalty = Integer.MAX_VALUE;
        for (int[] cand : candidates) {
            int cx = Math.clamp(cand[0], minX, maxX);
            int cy = Math.clamp(cand[1], minY, maxY);
            int penalty = 0;
            if (floatingExclusion != null) {
                int fArea = rectOverlapArea(cx - 2, cy - 2, cx + bw + 2, cy + bh + 2,
                        floatingExclusion[0], floatingExclusion[1], floatingExclusion[2], floatingExclusion[3]);
                if (fArea > 0) penalty += 1_000_000 + fArea * 100;
            }
            for (int[] box : placedHubs) {
                int area = rectOverlapArea(cx - 2, cy - 2, cx + bw + 2, cy + bh + 2, box[0], box[1], box[2], box[3]);
                if (area > 0) penalty += 10_000 + area * 10;
            }
            // Prefer closer candidates when overlap penalty ties (especially zero-overlap!)
            penalty += Math.abs((cx + bw / 2) - hx) + Math.abs((cy + bh / 2) - hz);
            if (penalty < bestPenalty) {
                bestPenalty = penalty;
                bx = cx;
                by = cy;
                if (penalty < 60) break;
            }
        }
        placedHubs.add(new int[]{bx, by, bx + bw, by + bh});
        // Crisp leader connector from exact map pin to badge edge when offset
        int anchorX = Math.clamp(hx, bx + 4, Math.max(bx + 4, bx + bw - 4));
        int anchorY = (by + bh / 2) < hz ? (by + bh) : by;
        if (Math.abs(anchorY - hz) > 6 || Math.abs(anchorX - hx) > 8) {
            int steps = Math.max(4, Math.max(Math.abs(anchorX - hx), Math.abs(anchorY - hz)) / 2);
            for (int s = 0; s <= steps; s++) {
                int lx = hx + (anchorX - hx) * s / steps;
                int ly = hz + (anchorY - hz) * s / steps;
                g.fill(lx, ly, lx + 1, ly + 1, (accent & 0xffffff) | 0xb0000000);
            }
        }
        g.fill(hx - 3, hz - 3, hx + 4, hz + 4, accent);
        g.renderOutline(hx - 5, hz - 5, 11, 11, accent);
        g.fill(bx, by, bx + bw, by + bh, 0xf0111e22);
        g.fill(bx, by, bx + 2, by + bh, accent);
        g.renderOutline(bx, by, bw, bh, accent);
        clipped(g, f, text, bx + 4, by + 2, Math.max(4, bw - 5), 0xfff5faf7);
    }

    private void route(GuiGraphics g,BlockPos a,BlockPos b,int ink){
        int x=px(a.getX()),y=pz(a.getZ()),dx=px(b.getX())-x,dy=pz(b.getZ())-y;
        int steps=Math.clamp(Math.max(Math.abs(dx),Math.abs(dy))/5,1,320);
        for(int i=0;i<steps;i++){int sx=x+(int)((long)dx*i/steps),sy=y+(int)((long)dy*i/steps);g.fill(sx,sy,sx+2,sy+1,ink);}
    }
    TheaterView.Sector policy(CityFrontView view){
        if(depth!=2)return null;
        return view.theater().policies().stream().filter(p->p.x()==sectorX&&p.z()==sectorZ).findFirst().orElse(null);
    }
    private static Component civilName(TheaterView.CivilRule rule){return CityOperationsMap.text("civil_"+rule.name().toLowerCase(Locale.ROOT));}
    private static int need(CensusAtlas.Cell cell,long clock){
        if(clock-cell.time()>1200)return 0;
        return cell.hungry()+(cell.rations()==0?cell.hungry():0);
    }
    private List<CensusAtlas.Cell> priorities(CensusAtlas atlas){
        return atlas.cells().stream().filter(c->need(c,atlas.clock())>0)
                .sorted(Comparator.<CensusAtlas.Cell>comparingInt(c->need(c,atlas.clock())).reversed()
                        .thenComparingInt(CensusAtlas.Cell::x).thenComparingInt(CensusAtlas.Cell::z)).toList();
    }
    private List<BlockPos> alerts(CityFrontView view){
        var spots=new LinkedHashMap<Long,BlockPos>();long time=view.theater().atlas().clock();
        for(var t:view.theater().traces())if(t.source()==TheaterView.Source.FIELD&&time-t.time()<=1200&&switch(t.phase()){case FULL,NO_FOOD,NO_CAMP,ROAD->true;default->false;}){
            var p=t.home();if(p!=null)spots.put(net.minecraft.world.level.ChunkPos.asLong(p.getX()>>8,p.getZ()>>8),p);
        }
        for(var c:priorities(view.theater().atlas()))spots.putIfAbsent(net.minecraft.world.level.ChunkPos.asLong(c.x(),c.z()),new BlockPos(c.x()*256+128,64,c.z()*256+128));
        return List.copyOf(spots.values());
    }
    boolean hasAlerts(CityFrontView view){return !alerts(view).isEmpty();}
    void nextAlert(CityFrontView view){var spots=alerts(view);if(spots.isEmpty())return;int i=0;for(var at:spots){if(selectedSector(at)){locate(spots.get((i+1)%spots.size()));return;}i++;}locate(spots.getFirst());}
    interface Register {void draw(TheaterView.Post p,int food);}
    void civilDesk(CityFrontView board,CityFrontView.Marker origin,BiConsumer<Component,Integer> row,Register register){
        if(choosing()){row.accept(txt("choose_on_map"),AMBER);var home=choosingFor;
            for(var m:posts(board).stream().sorted(Comparator.comparingDouble(p->p.pos().distSqr(home))).limit(3).toList()){
                var p=board.theater().posts().stream().filter(v->v.id().equals(m.id())).findFirst().orElseThrow();
                row.accept(txt("intake_site",m.pos().getX(),m.pos().getZ()),JADE);
                row.accept(txt("camp_preview",p.campCapacity()<0?"?":Math.max(0,p.campCapacity()-p.arrived()-p.travelling()),m.stock()<0?"?":m.stock()),INK);
            }row.accept(txt("choose_hint"),MUTED);return;}
        var reports=board.theater().traces().stream().filter(t->t.home()!=null&&contains(Math.floorDiv(t.home().getX(),256),Math.floorDiv(t.home().getZ(),256))).toList();
        var district=board.theater().population().stream().filter(p->contains(p.x(),p.z())).toList();if(!district.isEmpty()){
            int total=district.stream().mapToInt(TheaterView.Population::initial).sum(),back=district.stream().mapToInt(TheaterView.Population::homes).sum();
            row.accept(txt("pop_ledger",String.format(Locale.ROOT,"%,d",total)),JADE);row.accept(txt("pop_status",String.format(Locale.ROOT,"%,d",back),district.stream().mapToInt(TheaterView.Population::local).sum(),district.stream().mapToInt(TheaterView.Population::road).sum(),district.stream().mapToInt(TheaterView.Population::camp).sum(),district.stream().mapToInt(TheaterView.Population::removed).sum()),MUTED);
            long food=district.stream().mapToLong(TheaterView.Population::food).sum();
            row.accept(txt("pop_pantry",food,district.stream().mapToLong(TheaterView.Population::eaten).sum(),district.stream().mapToLong(TheaterView.Population::missed).sum()),MUTED);
            if(back>0){
                long shortage=district.stream().mapToLong(p->Math.max(0,p.homes()-p.food())).sum();
                long inbound=board.routes().stream().filter(r->r.destination()!=null&&!r.destination().equals(r.depot())&&contains(Math.floorDiv(r.destination().getX(),256),Math.floorDiv(r.destination().getZ(),256))).mapToLong(r->Math.max(0,r.cargo())).sum();
                row.accept(txt("meal_outlook",district.stream().filter(p->p.homes()>0).mapToLong(p->p.food()/p.homes()).min().orElse(0),shortage,inbound),shortage>0?AMBER:JADE);
            }}
        for(var phase:List.of(TheaterView.Phase.FULL,TheaterView.Phase.NO_FOOD,TheaterView.Phase.ROAD,TheaterView.Phase.NO_CAMP)){
            long n=reports.stream().filter(t->t.phase()==phase&&board.theater().atlas().clock()-t.time()<=1200).count();
            if(n>0)row.accept(txt("hold_reason",n,txt("trace_"+phase.name().toLowerCase(Locale.ROOT))),AMBER);
        }
        if(depth!=2){
            row.accept(txt("civil_choose"),JADE);
            var atlas=board.theater().atlas();
            for(var cell:priorities(atlas).stream().filter(c->contains(c.x(),c.z())).limit(3).toList())
                row.accept(txt("civil_alert",code(cell.x(),cell.z()),cell.hungry(),Math.max(0,(atlas.clock()-cell.time())/20)),AMBER);
            return;
        }
        var order=policy(board);
        if(order!=null&&!order.network().isEmpty()){
            var r=order.roll();row.accept(txt("flow_title",order.network().size(),txt(order.npc()==null?"flow_player":"flow_npc")),JADE);
            row.accept(txt("flow_roll",r.waiting(),r.moving(),r.arrived(),r.lost()),INK);
            if(r.time()>=0)row.accept(txt("flow_time",Math.max(0,(board.theater().atlas().clock()-r.time())/20),r.road()),MUTED);
            for(var id:order.network()){var p=board.theater().posts().stream().filter(v->v.id().equals(id)).findFirst().orElse(null);var m=board.markers().stream().filter(v->id.equals(v.id())).findFirst().orElse(null);if(p==null||m==null)continue;
                int beds=p.campCapacity()-p.arrived()-p.travelling(),food=m.stock()-p.travelling();String reason=p.campCapacity()<0||m.stock()<0?"flow_unknown":p.campCapacity()==0?"flow_closed":beds<=0?"flow_full":food<=0?"flow_food":"flow_open";
                row.accept(txt("flow_camp",m.pos().getX(),m.pos().getZ(),txt(reason,Math.min(beds,food))),reason.equals("flow_open")?JADE:AMBER);}
        }
        row.accept(txt("civil_policy",civilName(order==null?TheaterView.CivilRule.ROUTINE:order.rule())),JADE);
        if(order!=null&&order.remaining()>=0)row.accept(txt("batch_left",order.remaining()),AMBER);
        if(order!=null&&order.fallback()!=null)board.markers().stream().filter(m->order.fallback().equals(m.id())).findFirst().ifPresent(m->row.accept(txt("fallback_site",m.pos().getX(),m.pos().getZ()),AMBER));
        UUID chosen=receiver!=null?receiver:order!=null&&order.receiver()!=null?order.receiver():order!=null?order.post():origin==null?null:origin.id();
        var station=board.theater().posts().stream().filter(p->p.id().equals(chosen)).findFirst().orElse(null);
        if(station==null){row.accept(txt("civil_no_post"),MUTED);return;}
        var mark=board.markers().stream().filter(m->station.id().equals(m.id())).findFirst().orElse(null);
        if(mark==null)return;
        row.accept(txt(receiver!=null?"draft_camp":"intake_site",mark.pos().getX(),mark.pos().getZ()),INK);
        register.draw(station,mark.stock());
        if(station.nextDelivery()!=null){var to=station.nextDelivery();row.accept(txt("next_load",to.getX(),to.getZ()),MUTED);}
        var recent=reports.stream().filter(t->board.theater().atlas().clock()-t.time()<=1200).toList();
        if(!recent.isEmpty())row.accept(txt("street_count",recent.stream().filter(t->t.phase()==TheaterView.Phase.MOVING).count(),recent.stream().filter(t->t.phase()==TheaterView.Phase.ARRIVED).count(),(board.theater().atlas().clock()-recent.getFirst().time())/20),MUTED);
        if(station.foodRequested())row.accept(txt("food_priority"),AMBER);
        if(station.campCapacity()==0)row.accept(txt("camp_unavailable"),MUTED);
    }
    void impressions(CityFrontView board,BiConsumer<Component,Integer> row){
        var t=selectedTrace;if(t==null)t=board.theater().traces().stream().filter(v->contains(Math.floorDiv(v.at().getX(),256),Math.floorDiv(v.at().getZ(),256))).findFirst().orElse(null);
        if(t==null){row.accept(txt("trace_none"),MUTED);return;}
        row.accept(txt("impression",txt("src_"+t.source().name().toLowerCase(Locale.ROOT)),(board.theater().atlas().clock()-t.time())/20),0xffefab9e);
        row.accept(txt("trace_"+t.phase().name().toLowerCase(Locale.ROOT)),INK);
        if(t.goal()!=null)row.accept(txt("file_goal",t.goal().getX(),t.goal().getZ()),AMBER);
        var focal=t;var point=t.goal()==null?t.at():t.goal();
        var others=board.theater().traces().stream().filter(v->!v.equals(focal)&&(v.at().distSqr(point)<=24*24||point.equals(v.goal())))
                .limit(3).toList();
        if(!others.isEmpty()){row.accept(txt("nearby_reports"),MUTED);for(var v:others){row.accept(txt("evidence_line",Math.max(0,(board.theater().atlas().clock()-v.time())/20),txt("src_"+v.source().name().toLowerCase(Locale.ROOT)),txt("trace_"+v.phase().name().toLowerCase(Locale.ROOT))),INK);}}
    }
    void daily(CensusAtlas atlas,BiConsumer<Component,Integer> row,java.util.function.Consumer<int[]> graph){
        var cells=atlas.cells().stream().filter(c->contains(c.x(),c.z())).toList();
        long latest=cells.stream().mapToLong(CensusAtlas.Cell::time).max().orElse(-1);
        var same=cells.stream().filter(c->c.time()==latest&&c.daily().dayTick()>=0&&c.daily().activities().size()==8).toList();
        if(same.isEmpty()){row.accept(txt("routine_unknown"),MUTED);return;}
        int tick=same.getFirst().daily().dayTick();
        String hour=String.format(Locale.ROOT,"%02d:%02d",(tick/1000+6)%24,tick%1000*60/1000);
        row.accept(txt("routine_time",hour,same.size(),Math.max(0,(atlas.clock()-latest)/20)),JADE);
        int sources=same.stream().mapToInt(CensusAtlas.Cell::sources).reduce(0,(a,b)->a|b);
        var names=new ArrayList<String>();for(int i=0;i<5;i++)if((sources&(1<<i))!=0)names.add(txt("source"+i).getString());
        row.accept(txt("sources",String.join(" / ",names)),MUTED);
        int[] counts=new int[8];
        for(var c:same)for(int i=0;i<counts.length;i++)counts[i]+=c.daily().activities().get(i);
        row.accept(txt("civil_needs",same.stream().mapToInt(CensusAtlas.Cell::hungry).sum(),counts[6],counts[7]),AMBER);
        if(Arrays.stream(counts).sum()==0)row.accept(txt("no_routine_bodies"),MUTED);
        graph.accept(counts);
    }
    void legend(CityFrontView view,BiConsumer<Component,Integer> row){
        var atlas=view.theater().atlas();
        if(depth==2){
            var c=atlas.at(sectorX,sectorZ);
            boolean fixed=atlas.futian()?west<=1000&&east>320&&north<=1000:atlas.legacy()&&west<128&&north<128;
            if(fixed)row.accept(txt("fixed_here"),JADE);
            if(c==null)row.accept(txt("unsurveyed"),MUTED);
            else{
                if(c.zone()<0)row.accept(txt("recon_unknown"),MUTED);
                else row.accept(txt("observed_risk",txt("risk_short"+c.zone()),Math.max(0,(atlas.clock()-c.contact().time())/20)),RISKS[c.zone()]);
                if((c.wards()&1)!=0)row.accept(txt("refuge"),JADE);
                if((c.wards()&2)!=0)row.accept(txt("cordon"),AMBER);
                if(c.occupied())row.accept(txt("occupied_here"),0xffe39eba);
            }
            if(atlas.squads().stream().anyMatch(s->selectedSector(s.target())&&s.status().equals("ADVANCE")))row.accept(txt("clear_here"),AMBER);
        }
        for(int i=0;i<3;i++)row.accept(txt("risk"+i),RISKS[i]);
        row.accept(txt("fixed_legend"),JADE);row.accept(txt("ward_legend"),INK);row.accept(txt("cordon_legend"),AMBER);
        row.accept(txt("occupation_legend"),0xffe39eba);row.accept(txt("sweep_legend"),AMBER);
        row.accept(txt("unknown_legend"),MUTED);
        // R14 Logistics & Power Grid Layer Legend
        row.accept(txt("logistics_legend_barge"), 0xff3ce8ff);
        row.accept(txt("logistics_legend_convoy"), 0xfff5b942);
        row.accept(txt("logistics_legend_air"), 0xffeef6ff);
        row.accept(txt("logistics_legend_casevac"), 0xffe85868);
        row.accept(txt("logistics_legend_horde"), 0xfff24878);
        row.accept(txt("logistics_legend_power"), 0xff5ce6c8);
    }
    @FunctionalInterface interface RangePlot {void draw(boolean infected,int counted,int lower,int upper,int scale);}
    void details(CityFrontView board,BiConsumer<Component,Integer> row,RangePlot plot,SurveyDisplay visual){
        var atlas=board.theater().atlas();var seen=atlas.cells().stream().filter(c->contains(c.x(),c.z())).toList();
        if(visual==null&&atlas.lens()==CensusAtlas.Lens.PROTOTYPE){
            long bodies=board.markers().stream().filter(m->m.kind()==CityFrontView.Kind.SWARM_UNIT&&contains(Math.floorDiv(m.pos().getX(),256),Math.floorDiv(m.pos().getZ(),256))).count();
            long wings=board.forces().stream().filter(f->contains(Math.floorDiv(f.at().getX(),256),Math.floorDiv(f.at().getZ(),256))).count();
            row.accept(txt("swarm_presence",bodies,wings),0xfff1a095);
        }
        int sectors=(Math.floorDiv(east-1,256)-Math.floorDiv(west,256)+1)*(Math.floorDiv(south-1,256)-Math.floorDiv(north,256)+1);
        if(visual!=null)visual.header(seen.size(),sectors);else row.accept(txt("surveyed",seen.size(),sectors),JADE);
        if(seen.isEmpty()){if(visual!=null){visual.population(-1,0,0,-1,0,0,false);return;}row.accept(txt("unsurveyed"),MUTED);return;}
        int residents=0,infected=0,soldiers=0,covered=0,total=0,shelters=0,hives=0,sources=0,wards=0,guards=0;
        long oldest=atlas.clock(),latestRecon=-1,latest=seen.stream().mapToLong(CensusAtlas.Cell::time).max().orElseThrow();
        long lastContact=seen.stream().mapToLong(c->c.contact().time()).max().orElse(-1);
        int rLow=0,rHigh=0,iLow=0,iHigh=0,fresh=0,confirmed=0;boolean storesKnown=false;
        int[] zones=new int[3];int hungry=0,displaced=0,rations=0;
        for(var c:seen){
            if(c.time()==latest){fresh++;residents+=c.residents();soldiers+=c.soldiers();shelters+=c.shelters();guards+=c.guards();
                hungry+=c.hungry();displaced+=c.displaced();if(c.rations()>=0){rations+=c.rations();storesKnown=true;}}
            if(c.zone()>=0){
                zones[c.zone()]++;confirmed++;
                if(c.contact().time()==lastContact){infected+=c.infected();hives+=c.hives();}
                var i=c.estimate(true,atlas.clock());iLow+=i.low();iHigh+=i.high();
            }
            covered+=c.covered();total+=c.total();sources|=c.sources();wards|=c.wards();
            oldest=Math.min(oldest,c.time());latestRecon=Math.max(latestRecon,c.reconAt());
            var r=c.estimate(false,atlas.clock());rLow+=r.low();rHigh+=r.high();
        }
        int ceiling=Math.max(1,Math.max(rHigh,iHigh));
        if(visual!=null){visual.population(residents,rLow,rHigh,infected,iLow,iHigh,confirmed>0);visual.coverage(covered,total,zones,sectors,confirmed);visual.readiness(soldiers,guards,storesKnown?rations:-1,hungry);visual.age(Math.max(0,(atlas.clock()-latest)/20),fresh);return;}
        row.accept(txt("survey_legend"),MUTED);
        plot.draw(false,residents,rLow,rHigh,ceiling);
        if(confirmed>0){plot.draw(true,infected,iLow,iHigh,ceiling);
            row.accept(txt("contact_age",confirmed,sectors,Math.max(0,(atlas.clock()-lastContact)/20)),AMBER);}
        else row.accept(txt("recon_unknown"),MUTED);
        row.accept(txt("present_military",soldiers),INK);
        row.accept(txt("round",fresh,Math.max(0,(atlas.clock()-latest)/20)),MUTED);
        if(seen.size()<sectors)row.accept(txt("partial"),MUTED);
        row.accept(txt("coverage",covered,total,Math.max(0,(atlas.clock()-oldest)/20)),MUTED);
        var list=new ArrayList<String>();for(int i=0;i<5;i++)if((sources&(1<<i))!=0)list.add(txt("source"+i).getString());
        row.accept(txt("sources",String.join(" / ",list)),MUTED);
        if(latestRecon>=0)row.accept(txt("last_recon",Math.max(0,(atlas.clock()-latestRecon)/20)),JADE);
        if(confirmed>0)row.accept(txt("zones",zones[0],zones[1],zones[2]),INK);
        row.accept(txt("civil",shelters,guards,confirmed>0?hives:"?"),INK);
        row.accept(txt("reception",displaced,hungry,storesKnown?rations:"?"),INK);
        if((wards&1)!=0)row.accept(txt("refuge"),JADE);if((wards&2)!=0)row.accept(txt("cordon"),AMBER);
        for(var s:atlas.squads())if(contains(Math.floorDiv(s.target().getX(),256),Math.floorDiv(s.target().getZ(),256))){
            row.accept(txt("squad",txt(s.watch()?"watch":"army"),txt("objective_"+s.objective().toLowerCase(Locale.ROOT))),AMBER);
            var status=txt("result_"+s.status().toLowerCase(Locale.ROOT));
            row.accept(s.reserve()<0?txt("squad_seen",status,s.members()):txt("squad_state",status,s.members(),s.reserve(),s.lost()),INK);
            row.accept(txt("target_at",s.target().getX(),s.target().getZ()),MUTED);
        }
        for(var r:board.reports().reversed())if(r.event().ordinal()>=CityFrontView.Event.RECON_SENT.ordinal()
                &&contains(Math.floorDiv(r.to().getX(),256),Math.floorDiv(r.to().getZ(),256)))
            row.accept(CityOperationsMap.text("report_"+r.event().name().toLowerCase(Locale.ROOT),r.to().getX()+", "+r.to().getZ(),r.amount()),MUTED);
    }
}
