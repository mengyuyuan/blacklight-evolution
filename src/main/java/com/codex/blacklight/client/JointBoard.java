package com.codex.blacklight.client;

import com.codex.blacklight.military.aircraft.Airframe;
import com.codex.blacklight.network.TheaterView;
import java.util.*;
import java.util.function.BiConsumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import static com.codex.blacklight.client.CommandDesk.*;

/** One real station at a time. Never turn a missing selected airframe into a type-wide order. */
final class JointBoard {
    private static final ResourceLocation SHAPES=ResourceLocation.fromNamespaceAndPath("blacklight","textures/gui/fleet_elevations.png");
    private static final ResourceLocation AIR_SHAPES=ResourceLocation.fromNamespaceAndPath("blacklight","textures/gui/airfield_elevations.png");
    private static final ResourceLocation PLANES=ResourceLocation.fromNamespaceAndPath("blacklight","textures/gui/airframe_profiles.png");
    private static final ResourceLocation PLANS=ResourceLocation.fromNamespaceAndPath("blacklight","textures/gui/hull_survey_plans.png");
    private record Hit(int x,int y,int w,int h,Runnable action){}
    private final List<Hit> hits=new ArrayList<>();
    private UUID station,plane;
    private int hull,offset,maxOffset;
    void bind(UUID id){if(!Objects.equals(id,station)){station=id;plane=null;hull=offset=0;hits.clear();}}
    UUID plane(){return plane;}
    Component title(TheaterView view){
        var v=selected(view);if(v!=null)return Component.literal(Airframe.of(v.fighter(),v.fleet()).label);
        return hull!=0?Component.literal(hull==1?"CVN-78":"DDG-79"):txt(style(view)==ServiceStyle.NAVY?"task_group":"wing_manifest");
    }
    void back(){if(plane!=null)plane=null;else hull=0;offset=0;}
    private void pickHull(int i){hull=i;plane=null;offset=0;}
    boolean click(double x,double y){for(var hit:hits)if(x>=hit.x&&x<hit.x+hit.w&&y>=hit.y&&y<hit.y+hit.h){hit.action.run();return true;}return false;}
    void wheel(double dy){offset=Math.clamp(offset-(int)Math.round(dy*19),0,maxOffset);}
    TheaterView.Wing selected(TheaterView view){return plane==null?null:view.wings().stream().filter(v->v.id().equals(plane)&&v.post().equals(station)).findFirst().orElse(null);}
    private static String serial(UUID id){return id.toString().substring(0,8).toUpperCase(Locale.ROOT);}
    static void planeShape(GuiGraphics g,Airframe frame,int x,int y,int w,int h,int ink){
        int sw=(int)Math.ceil(frame.length*5)+2,sh=(int)Math.ceil(frame.span*5)+2;
        float scale=Math.min((w-4f)/sw,(h-2f)/sh);
        int dw=Math.max(1,Math.round(sw*scale)),dh=Math.max(1,Math.round(sh*scale));
        g.setColor((ink>>16&255)/255f,(ink>>8&255)/255f,(ink&255)/255f,1);
        g.blit(PLANES,x+(w-dw)/2,y+(h-dh)/2,dw,dh,100f-sw/2f,frame.ordinal()*100+50f-sh/2f,sw,sh,200,400);g.setColor(1,1,1,1);
    }
    ServiceStyle style(TheaterView view){
        var s=view.station(station);
        return s==null?ServiceStyle.ARMY:switch(s.service()){case "navy","escort"->ServiceStyle.NAVY;case "air"->ServiceStyle.AIR;case "watch"->ServiceStyle.WATCH;default->ServiceStyle.ARMY;};
    }
    private static int roll(GuiGraphics g,Font f,TheaterView.Station roster,ServiceStyle style,int x,int y,int w){
        clipped(g,f,txt("duty_title").getString(),x,y,w,style.ink);y+=13;
        String[] keys={"planned","present","away","lost"};
        boolean narrow=w<185;
        if(!narrow){
            g.fill(x,y,x+w,y+16,style.ink);g.drawString(f,txt("duty_post"),x+4,y+4,INK,false);
            for(int i=0;i<4;i++)center(g,f,txt("col_"+keys[i]).getString(),x+ManifestLayout.numberCenter(w,i),y+4,INK);
            y+=16;
        }
        for(var b:roster.billets()){
            String role=b.duty().equals("STATION")?txt(roster.service().equals("air")?"base_crew":"ship_crew").getString():txt("duty_"+b.duty().toLowerCase(Locale.ROOT)).getString();
            String[] values={b.authorized()<0?"?":String.format(Locale.ROOT,"%,d",b.authorized()),""+b.present(),""+b.unknown(),""+b.lost()};
            g.fill(x,y,x+w,y+(narrow?45:17),style.panel);
            clipped(g,f,role,x+4,y+4,narrow?w-8:Math.min(87,w/3)-6,style.ink);
            for(int i=0;i<4;i++){
                if(narrow){int left=x+i%2*w/2+4,yy=y+17+i/2*13;clipped(g,f,txt("col_"+keys[i]).getString()+" "+values[i],left,yy,w/2-5,style.ink);}
                else center(g,f,values[i],x+ManifestLayout.numberCenter(w,i),y+4,style.ink);
            }
            y+=narrow?46:18;
        }
        int registered=0,present=0,slots=0;boolean known=true;
        for(var b:roster.billets()){
            registered+=b.present()+b.unknown();present+=b.present();slots+=Math.max(0,b.authorized());known&=b.authorized()>=0;
        }
        var summary=txt(known?"roll_fill":"roll_fill_unknown",registered,present,Math.max(0,slots-registered));
        for(var line:f.split(summary,w-8)){g.drawString(f,line,x+4,y+3,style.ink,false);y+=f.lineHeight+2;}
        return y+4;
    }
    private static int plan(GuiGraphics g,Font f,int x,int y,int w,boolean escort,int report,int mx,int my){
        int sw=w-16,sh=Math.clamp(sw/5,28,46),start=x+8;
        int[] colors={0xff9cb0bc,0xff52d684,0xfff0aa3a,0xffe03c35};
        g.fill(x,y,x+w,y+sh+32,0xff173343);
        for(int i=0;i<4;i++){
            int state=report>>(i*2)&3,ink=colors[state],left=start+i*sw/4,right=start+(i+1)*sw/4,cx=(left+right)/2;
            boolean hover=mx>=left&&mx<right&&my>=y&&my<y+sh+32;
            if(hover)g.fill(left,y+1,right,y+sh+31,0xff314d5e);
            if(i>0)for(int py=y+2;py<y+sh+29;py+=5)g.vLine(left,py,py+1,0xff607887);
            g.setColor((ink>>16&255)/255f,(ink>>8&255)/255f,(ink&255)/255f,1);
            g.blit(PLANS,left,y+3,right-left,sh,i*128f,escort?128f:0f,128,128,512,256);
            g.setColor(1,1,1,1);g.vLine(cx,y+sh+3,y+sh+7,ink);
            center(g,f,txt("hull_zone"+i).getString(),cx,y+sh+9,INK);
            center(g,f,txt("hull_state"+state).getString(),cx,y+sh+21,ink);
        }
        return y+sh+37;
    }
    private static int airfieldPlan(GuiGraphics g,Font f,int x,int y,int w,List<TheaterView.Wing> wings){
        int sw=w-16,sh=Math.clamp(sw/5,30,46),start=x+8;
        g.fill(x,y,x+w,y+sh+32,0xff1a2638);
        for(int gx=x+10;gx<x+w-6;gx+=18)g.vLine(gx,y+2,y+sh+2,0xff223249);
        for(int gy=y+8;gy<y+sh+2;gy+=12)g.hLine(x+4,x+w-4,gy,0xff223249);
        // Main concrete runway strip (09 / 27)
        int rwY=y+sh*2/3-5,rwH=Math.max(10,sh/4);
        g.fill(start+4,rwY,start+sw-4,rwY+rwH,0xff394c66);
        g.hLine(start+4,start+sw-4,rwY,0xff7f9ab8);
        g.hLine(start+4,start+sw-4,rwY+rwH-1,0xff7f9ab8);
        for(int tx=start+18;tx<start+sw-18;tx+=14)g.hLine(tx,Math.min(start+sw-14,tx+7),rwY+rwH/2,0xffd7e5f2);
        // Threshold piano-key bars on both runway ends
        for(int k=0;k<3;k++){int ty=rwY+2+k*Math.max(2,(rwH-4)/3);g.hLine(start+7,start+13,ty,0xffe8f2fb);g.hLine(start+sw-13,start+sw-7,ty,0xffe8f2fb);}
        // 4 hardened dispersal flight pads along northern apron + taxiway connectors + control tower
        int padW=Math.max(18,Math.min(34,(sw-36)/5)),padH=Math.max(10,Math.min(18,rwY-y-8));
        int readyCount=0,sortieCount=0,lostCount=0;
        for(var v:wings){
            if("lost".equals(v.status()))lostCount++;
            else if("out".equals(v.status())||"launch".equals(v.status())||"home".equals(v.status())||"divert".equals(v.status()))sortieCount++;
            else readyCount++;
        }
        for(int i=0;i<4;i++){
            int px=start+12+i*(sw-48)/4,py=Math.max(y+4,rwY-padH-6);
            int padColor=0xff8eb4d6;
            if(i<wings.size()){
                String st=wings.get(i).status();
                padColor="lost".equals(st)?0xffef8a79:("out".equals(st)||"launch".equals(st)||"home".equals(st)||"divert".equals(st))?0xffedbc74:0xff8dd2bf;
            }
            g.fill(px,py,px+padW,py+padH,0xff273950);
            g.renderOutline(px,py,padW,padH,padColor);
            g.vLine(px+padW/2,py+padH,rwY,0xff627c9c);
            center(g,f,"P"+(i+1),px+padW/2,py+Math.max(1,(padH-8)/2),padColor);
        }
        // Control tower & hangar block on eastern edge
        int tx=start+sw-26,ty=Math.max(y+5,rwY-18);
        g.fill(tx,ty,tx+18,ty+12,0xff314864);
        g.renderOutline(tx,ty,18,12,0xff8ec8e8);
        g.fill(tx+5,ty+3,tx+13,ty+7,0xff9ee0ff);
        // 4 live airfield telemetry columns below schematic (strictly clipped inside each column!)
        String[] labels={txt("airfield_runway").getString(),txt("airfield_pads").getString(),txt("airfield_ready").getString(),txt("airfield_sortie").getString()};
        String[] vals={txt("airfield_open").getString(),wings.size()+" / "+Math.max(4,wings.size()),txt("airfield_count",readyCount).getString(),lostCount>0?sortieCount+" · -"+lostCount:txt("airfield_count",sortieCount).getString()};
        int[] inks={0xff8dd2bf,0xffa8d2f0,0xff8dd2bf,lostCount>0?0xffef8a79:sortieCount>0?0xffedbc74:0xffa6b8c2};
        for(int i=0;i<4;i++){
            int left=start+i*sw/4,right=start+(i+1)*sw/4,cx=(left+right)/2,colRoom=Math.max(12,right-left-4);
            if(i>0)for(int py=y+sh+4;py<y+sh+29;py+=5)g.vLine(left,py,py+1,0xff4e6580);
            g.vLine(cx,y+sh+3,y+sh+7,inks[i]);
            centerClipped(g,f,labels[i],cx,y+sh+9,colRoom,INK);
            centerClipped(g,f,vals[i],cx,y+sh+21,colRoom,inks[i]);
        }
        return y+sh+37;
    }
    private static void centerClipped(GuiGraphics g,Font f,String text,int cx,int y,int maxW,int color){
        String fit=f.width(text)<=maxW?text:f.plainSubstrByWidth(text,Math.max(4,maxW-f.width("…")))+"…";
        g.drawString(f,fit,cx-f.width(fit)/2,y,color,false);
    }
    private static void center(GuiGraphics g,Font f,String text,int cx,int y,int color){g.drawString(f,text,cx-f.width(text)/2,y,color,false);}
    void draw(GuiGraphics g,Font f,int x,int y,int w,int h,TheaterView view,int mx,int my){hits.clear();var s=view.station(station);var style=style(view);int dark=style.ink;
        g.fill(x,y,x+w,y+h,style.paper);g.enableScissor(x,y,x+w,y+h);
        try{if(s==null){clipped(g,f,txt("find_post").getString(),x+7,y+7,w-14,dark);return;}
            var all=view.wings().stream().filter(v->v.post().equals(station)).sorted(Comparator.comparing(TheaterView.Wing::berth).thenComparing(TheaterView.Wing::id)).toList();
            boolean escort=s.service().equals("escort"),navy=s.service().equals("navy")||escort;if(escort)hull=2;int top=y+4-offset;
            String heading=navy?(hull==2?"DDG-79  ·  USS Oscar Austin":hull==1?"CVN-78  ·  USS Gerald R. Ford":txt("task_group").getString()):txt("org_"+s.service()).getString()+"  /  "+txt("wing_manifest").getString();
            String chain=navy?txt(hull==2?"escort_chain":hull==0?"choose_ship":"naval_chain").getString():txt(s.service().equals("air")?"air_chain":"inspect_silhouette").getString();
            style.heading(g,f,x+4,top,w-8,heading,chain);top+=38;
            if(navy){int count=!escort&&s.escort()?2:1,room=w-8;
                int split=count==1?room:hull==2?room*2/5:hull==1?room*3/5:room/2;
                int plate=w>=250?73:55;
                for(int k=0;k<count;k++){int i=escort?1:k,id=i+1,xx=x+4+(k==0?0:split),cell=(k==0?split:room-split)-2;
                    boolean on=hull==id,hover=mx>=xx&&mx<xx+cell&&my>=top&&my<top+plate;
                    g.fill(xx,top,xx+cell,top+plate,on?dark:hover?0xff3c5868:0xff284454);
                    for(int t=xx+7;t<xx+cell-4;t+=16)g.vLine(t,top+3,top+plate-18,0xff2d4e60);
                    for(int t=top+7;t<top+plate-17;t+=12)g.hLine(xx+4,xx+cell-4,t,0xff2d4e60);
                    int sw=Math.max(1,Math.min(cell-10,(plate-24)*5)),sh=Math.max(1,sw/5);
                    g.blit(SHAPES,xx+(cell-sw)/2,top+2+(plate-20-sh)/2,sw,sh,0f,i*64f,320,64,320,128);
                    g.hLine(xx+4,xx+cell-4,top+plate-18,0xff537180);
                    if(on)g.fill(xx,top+plate-2,xx+cell,top+plate,style.accent);
                    clipped(g,f,(i==0?"CVN-78":"DDG-79")+"   "+txt(i==0?"carrier":"escort").getString(),xx+5,top+plate-13,cell-9,on?style.accent:INK);
                    hits.add(new Hit(xx,top,cell,plate,()->pickHull(id)));
                }top+=plate+5;}
            else if(s.service().equals("air")){
                int room=w-8,split=room/2,plate=w>=250?73:55;
                var selWing=selected(view);
                for(int i=0;i<2;i++){
                    boolean wantFighter=i==0;
                    int xx=x+4+(i==0?0:split),cell=(i==0?split:room-split)-2;
                    boolean on=selWing!=null&&selWing.fighter()==wantFighter;
                    boolean hover=mx>=xx&&mx<xx+cell&&my>=top&&my<top+plate;
                    g.fill(xx,top,xx+cell,top+plate,on?dark:hover?0xff364c69:0xff23354c);
                    for(int t=xx+7;t<xx+cell-4;t+=16)g.vLine(t,top+3,top+plate-18,0xff2b405c);
                    for(int t=top+7;t<top+plate-17;t+=12)g.hLine(xx+4,xx+cell-4,t,0xff2b405c);
                    int sw=Math.max(1,Math.min(cell-10,(plate-24)*5)),sh=Math.max(1,sw/5);
                    g.blit(AIR_SHAPES,xx+(cell-sw)/2,top+2+(plate-20-sh)/2,sw,sh,0f,i*64f,320,64,320,128);
                    g.hLine(xx+4,xx+cell-4,top+plate-18,0xff566e8d);
                    if(on)g.fill(xx,top+plate-2,xx+cell,top+plate,style.accent);
                    clipped(g,f,(wantFighter?"F-35A":"A-10C")+"   "+txt(wantFighter?"air_fighter":"air_attacker").getString(),xx+5,top+plate-13,cell-9,on?style.accent:INK);
                    var match=all.stream().filter(v->v.fighter()==wantFighter).findFirst().orElse(null);
                    if(match!=null){UUID id=match.id();hits.add(new Hit(xx,top,cell,plate,()->plane=id));}
                }
                top+=plate+5;
            }
            if(hull!=2){clipped(g,f,txt(navy?"carrier_air_group":s.service().equals("air")?"land_air_group":"attached_air",all.size()).getString(),x+8,top,w-16,dark);top+=14;
                var grid=ManifestLayout.fit(w-8,all.size(),Math.max(44,h-(top+offset-y)-126));int k=0;for(var v:all){int xx=x+4+grid.left(k),yy=top+grid.top(k),cell=grid.right(k)-grid.left(k),ch=grid.height()-2;boolean on=v.id().equals(plane);var frame=Airframe.of(v.fighter(),v.fleet());int ink=on?INK:dark;
                    String tailCode = (navy ? "CVW-" : s.service().equals("air") ? "AF-" : "AUX-") + String.format(java.util.Locale.ROOT, "%02d", k + 1);
                    g.fill(xx,yy,xx+cell,yy+ch,on?dark:style.panel);if(on)g.fill(xx,yy,xx+2,yy+ch,style.accent);
                    boolean wideCard = ch >= 46 && cell >= 92;
                    int drawW = wideCard ? cell * 2 / 5 : cell;
                    int drawH = wideCard ? ch : Math.max(8, ch - 14);
                    if (wideCard) {
                        planeShape(g, frame, xx, yy, drawW, ch, ink);
                        clipped(g, f, frame.label, xx + drawW + 2, yy + 5, cell - drawW - 6, ink);
                        clipped(g, f, tailCode, xx + drawW + 2, yy + 19, cell - drawW - 6, ink);
                        clipped(g, f, txt("wing_" + v.status()).getString(), xx + drawW + 2, yy + ch - 13, cell - drawW - 6, ink);
                    } else {
                        planeShape(g, frame, xx, yy, drawW, drawH, ink);
                        clipped(g, f, frame.label + " · " + tailCode, xx + 4, yy + ch - 11, cell - 8, ink);
                    }
                    if (v.status().equals("lost")) {
                        // Bold Signal-Lost red X strictly over the airframe silhouette plate so serial # and status stay 100% crisp!
                        CommandArt.drawLostCross(g, xx, yy, drawW, drawH);
                    }
                    if (v.status().equals("lost") || v.hp() < 0 || v.hp() < v.max()) {
                        var badge = FormationCanvas.damageStatusBadge(v.hp(), v.max(), v.status().equals("lost"));
                        String tag = txt(badge.langKey()).getString();
                        int pw = Math.min(Math.max(8, cell - 6), f.width(tag) + 6);
                        g.fill(xx + 3, yy + 2, xx + 3 + pw, yy + 12, badge.bgColor());
                        clipped(g, f, tag, xx + 6, yy + 3, Math.max(4, pw - 4), badge.textColor());
                    }
                    hits.add(new Hit(xx,yy,cell,ch,()->{plane=v.id();hull=navy?1:0;}));k++;}top+=grid.rows()*grid.height();
                if(all.isEmpty()){clipped(g,f,txt("wing_empty").getString(),x+9,top+3,w-18,dark);top+=18;}}
            else {clipped(g,f,txt("escort_detail").getString(),x+8,top,w-16,dark);top+=18;}
            var roster=hull==2&&!escort?view.station(s.escortPost()):s;
            if(navy&&roster!=null&&roster.hullReport()>=0){
                var report=roster.hullReport();
                String age=roster.hullTime()<0?txt("survey_none").getString():txt("survey_age",Math.max(0,view.atlas().clock()-roster.hullTime())/20).getString();
                clipped(g,f,txt((report&512)!=0?(report&256)!=0?"fleet_wreck":"fleet_report":(report&256)!=0?"wreck":"shell_report").getString()+" · "+age,x+8,top+3,w-16,dark);top+=17;
                top=plan(g,f,x+5,top,w-10,hull==2,report,mx,my);
            }else if(!navy&&s.service().equals("air")){
                clipped(g,f,txt("airfield_schematic").getString(),x+8,top+3,w-16,dark);top+=17;
                top=airfieldPlan(g,f,x+5,top,w-10,all);
            }
            if(roster!=null&&!roster.billets().isEmpty()){
                top=roll(g,f,roster,style,x+5,top+4,w-10);
                if(hull==2&&!roster.people().isEmpty()){
                    top+=6;clipped(g,f,txt("muster_roll",roster.people().size()).getString(),x+9,top,w-18,dark);top+=14;
                    for(var p:roster.people()){
                        g.hLine(x+7,x+w-7,top,style.panel);
                        clipped(g,f,FormationCanvas.personRole(p).getString(),x+9,top+4,w/2-12,dark);
                        clipped(g,f,"#"+serial(p.id()),x+w/2,top+4,w/2-10,dark);top+=16;
                    }
                }
            }
            maxOffset=Math.max(0,top+offset-y-h+2);offset=Math.min(offset,maxOffset);
            if(maxOffset>0){g.fill(x+w-4,y+2,x+w-1,y+h-2,0x44000000);int thumb=Math.max(12,h*h/(h+maxOffset)),sy=y+(h-thumb)*offset/maxOffset;g.fill(x+w-4,sy,x+w-1,sy+thumb,style.accent);}
        }finally{g.disableScissor();}}
    void details(TheaterView view,BiConsumer<Component,Integer> row){var s=view.station(station);if(s==null)return;var v=selected(view);
        if(v!=null){var a=Airframe.of(v.fighter(),v.fleet());row.accept(Component.literal(a.label+"  #"+serial(v.id())),JADE);row.accept(txt("wing_"+v.status()),INK);row.accept(txt("wing_size",a.length,a.span,a.height),MUTED);
             row.accept(txt(v.status().equals("unknown")||v.status().equals("lost")?"last_pilot":"wing_pilot",v.pilot()==null?"?":"#"+serial(v.pilot())),INK);row.accept(txt("wing_hp",v.hp()<0?"?":v.hp()+"/"+v.max(),v.hp()<0?"?":v.loaded()?1:0),AMBER);
        }else if(plane!=null)row.accept(txt("wing_unknown"),MUTED);
        else if(hull!=0){row.accept(Component.literal(hull==1?"USS Gerald R. Ford · CVN-78":"USS Oscar Austin · DDG-79"),JADE);row.accept(txt(hull==1?"ford_detail":"escort_detail"),INK);row.accept(txt(hull==1&&s.hullReport()>=0&&(s.hullReport()&512)!=0?"fleet_report":"anchored_exterior"),MUTED);
            if(hull==1)for(var p:s.people())row.accept(FormationCanvas.personRole(p).copy().append(" #"+serial(p.id())),MUTED);}
        else row.accept(txt(s.service().equals("air")?"inspect_airframe":"inspect_silhouette"),JADE);
        row.accept(txt("roll_guide"),MUTED);
        if(hull!=2&&s.service().equals("air"))row.accept(txt("bench_help_air"),MUTED);
        else if(style(view)==ServiceStyle.NAVY)row.accept(txt("bench_help"),MUTED);
        if(hull!=2&&s.signed()!=null){row.accept(txt(s.automatic()?"auto_air_receipt":"player_air_receipt",serial(s.signed()),s.airframe()==null?"?":serial(s.airframe())),AMBER);}
    }
}
