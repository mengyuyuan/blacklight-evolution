package com.codex.blacklight.client;

import com.codex.blacklight.network.MindWeb;
import java.util.*;
import com.mojang.math.Axis;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** The lens shows the selected body's actual links. All observed bodies remain in the contact strip. */
final class MindWebCanvas {
    record Point(int x,int y){}
    private record Contact(UUID id,int x,int y,int w,int h){}
    private record Strand(MindWeb.Edge edge,Point[] path){}
    private final Map<UUID,Point> positions=new LinkedHashMap<>();
    private final List<Contact> contacts=new ArrayList<>();
    private final List<Strand> strands=new ArrayList<>();
    private final Deque<UUID> history=new ArrayDeque<>();
    private List<MindWeb.Node> list=List.of();
    private UUID selection;
    private int first,visible,stripY,left,right;
    private Component hover;
    Component hover(){return hover;}
    MindWeb.Node selected(MindWeb web){
        return web.nodes().stream().filter(n->n.id().equals(selection)).findFirst().orElse(web.nodes().isEmpty()?null:web.nodes().getFirst());
    }
    void select(MindWeb web,UUID id){
        var old=selected(web);if(old==null||old.id().equals(id)||web.nodes().stream().noneMatch(n->n.id().equals(id)))return;
        if(history.size()==32)history.removeFirst();
        history.addLast(old.id());selection=id;
        for(int i=0;i<list.size();i++)if(list.get(i).id().equals(id)&&(i<first||i>=first+visible))first=i;
    }
    boolean canBack(MindWeb web){return history.stream().anyMatch(id->web.nodes().stream().anyMatch(n->id.equals(n.id())));}
    void back(MindWeb web){
        while(!history.isEmpty()){
            UUID prior=history.removeLast();if(web.nodes().stream().anyMatch(n->n.id().equals(prior))){selection=prior;first=0;break;}
        }
    }
    void cycle(MindWeb web,int dir){
        if(!list.isEmpty())select(web,list.get(Math.floorMod(list.indexOf(selected(web))+dir,list.size())).id());
    }
    static List<MindWeb.Edge> links(MindWeb web,UUID id){return web.edges().stream().filter(e->e.from().equals(id)||e.to().equals(id)).toList();}
    static UUID peer(MindWeb.Edge e,UUID id){return id.equals(e.from())?e.to():e.from();}
    static Component label(MindWeb.Tie tie){return Component.translatable(tie==MindWeb.Tie.BROOD?"desk.blacklight.brood_link":"mind.blacklight."+tie.name().toLowerCase(Locale.ROOT));}
    void roster(List<MindWeb.Node> nodes,boolean reset){list=nodes;if(reset)first=0;}
    void page(MindWeb web,int dir){first=Math.clamp(first+dir*Math.max(1,visible),0,Math.max(0,list.size()-visible));}
    boolean click(MindWeb web,double x,double y){
        var focus=selected(web);if(focus==null)return false;
        if(y>=stripY){
            if(x<left+14)page(web,-1);else if(x>right-14)page(web,1);
            else for(var c:contacts)if(x>=c.x&&x<c.x+c.w&&y>=c.y&&y<c.y+c.h){select(web,c.id);break;}
            return true;
        }
        var picked=positions.entrySet().stream().filter(e->Math.hypot(e.getValue().x-x,e.getValue().y-y)<12)
                .min(Comparator.comparingDouble(e->Math.hypot(e.getValue().x-x,e.getValue().y-y)));
        if(picked.isPresent()){select(web,picked.get().getKey());return true;}
        var edge=nearest(x,y);if(edge==null)return false;
        select(web,peer(edge,focus.id()));return true;
    }
    static int color(MindWeb.Tie tie){
        return switch(tie){case HUNT,ASSIMILATE->0xfffa594b;case SIGNAL->0xffffb570;case BROOD->0xffce94a6;default->0xfff0d5bd;};
    }
    private MindWeb.Edge nearest(double x,double y){
        double best=23;MindWeb.Edge result=null;
        for(var strand:strands)for(int i=1;i<strand.path.length;i++){
            var a=strand.path[i-1];var b=strand.path[i];double dx=b.x-a.x,dy=b.y-a.y;
            double t=Math.clamp(((x-a.x)*dx+(y-a.y)*dy)/Math.max(1,dx*dx+dy*dy),0,1);
            double d=Math.pow(x-a.x-t*dx,2)+Math.pow(y-a.y-t*dy,2);
            if(d<best){best=d;result=strand.edge;}
        }return result;
    }
    private static void line(GuiGraphics g,Point a,Point b,int ink){
        int dx=b.x-a.x,dy=b.y-a.y;
        var pose=g.pose();pose.pushPose();pose.translate(a.x,a.y,0);pose.mulPose(Axis.ZP.rotation((float)Math.atan2(dy,dx)));
        g.fill(0,0,(int)Math.ceil(Math.hypot(dx,dy)),1,ink);pose.popPose();
    }
    private static Point[] curve(Point from,Point to,MindWeb.Edge edge){
        double dx=to.x-from.x,dy=to.y-from.y,len=Math.max(1,Math.hypot(dx,dy));
        double bend=Math.min(20,len*.25)*((edge.from().compareTo(edge.to())<0)?1:-1);
        int segments=12;var points=new Point[segments+1];
        for(int i=0;i<=segments;i++){
            double t=(double)i/segments,sin=Math.sin(t*Math.PI)*bend;
            points[i]=new Point((int)Math.round(from.x+t*dx-sin*dy/len),(int)Math.round(from.y+t*dy+sin*dx/len));
        }return points;
    }
    void draw(GuiGraphics g,Font font,int x,int y,int w,int h,MindWeb web,int mx,int my,boolean received,int firstLink){
        positions.clear();contacts.clear();strands.clear();hover=null;left=x;right=x+w;stripY=y+h-33;
        var focus=selected(web);g.enableScissor(x,y,x+w,y+h);
        try{
            int pulse=(int)(net.minecraft.client.Minecraft.getInstance().level==null?0:
                    net.minecraft.client.Minecraft.getInstance().level.getGameTime()%48);
            g.fillGradient(x,y,x+w,stripY,0xff170a10,0xff28111b);
            g.fill(x,y+1,x+w,stripY,0x281e0a12);
            int grid=24;
            for(int gx=x+((pulse/6)%grid);gx<x+w;gx+=grid)g.vLine(gx,y+27,stripY,0x2498364a);
            for(int gy=y+30+((pulse/6)%grid);gy<stripY;gy+=grid)g.hLine(x+2,x+w-3,gy,0x2498364a);
            for(int corner=0;corner<4;corner++){
                int cx=corner%2==0?x+4:x+w-5,cy=corner<2?y+28:stripY-3;
                g.fill(cx,cy,cx+(corner%2==0?8:-8),cy+1,0xffcf5562);
                g.fill(cx,cy,cx+1,cy+(corner<2?7:-7),0xffcf5562);
            }
            for(int i=0;i<7;i++){
                int cx=x+w/2+(int)(Math.sin((i+pulse*.08)*1.4)*w*.31),cy=y+35+i*Math.max(4,(stripY-y-55)/7);
                g.fill(cx,cy,cx+2,cy+2,i==pulse/7%7?0xffe86066:0x66783440);
            }
            g.fill(x,y,x+w,y+25,0x8e160f15);
            var count=web.strength();int columns=count.owned()<0?1:3;
            String[] vals={received?count.seen()+(count.limited()?"+":""):"?",""+count.owned(),String.format(Locale.ROOT,"%,d",count.horde())};
            for(int k=0;k<columns;k++){int xx=x+3+k*(w-6)/columns,ww=(w-6)/columns;g.fill(xx,y+2,xx+ww-2,y+23,0xff321c25);
                CommandDesk.clipped(g,font,CommandDesk.txt("strength_tag"+k).getString(),xx+3,y+4,ww-6,0xffc09ba0);
                CommandDesk.clipped(g,font,vals[k],xx+3,y+13,ww-6,0xffffe7d5);}
            if(focus==null){CommandDesk.clipped(g,font,CommandDesk.txt(received?"listen":"listening").getString(),x+7,y+h/2,w-14,0xffd39b95);return;}
            var all=links(web,focus.id());var peers=all.stream().skip(firstLink).map(e->peer(e,focus.id())).distinct().limit(h>=195?6:4).toList();
            var edges=all.stream().filter(e->peers.contains(peer(e,focus.id()))).toList();
            int cy=(y+28+stripY-11)/2,cx=x+(peers.isEmpty()?w/2:w/5);
            positions.put(focus.id(),new Point(cx,cy));
            for(int i=0;i<peers.size();i++){
                int cols=peers.size()>2?2:1,rows=Math.ceilDiv(peers.size(),cols),row=i/cols,col=i%cols;
                int near=y+36,far=stripY-23;
                positions.put(peers.get(i),new Point(x+w*(cols==1?70:col==0?53:81)/100,rows==1?cy:near+(far-near)*row/(rows-1)));
            }
            for(var e:edges)strands.add(new Strand(e,curve(positions.get(e.from()),positions.get(e.to()),e)));
            var under=nearest(mx,my);
            for(var s:strands){
                int ink=s.edge.equals(under)?0xffffefe0:color(s.edge.tie());
                for(int i=1;i<s.path.length;i++)if(s.edge.tie()!=MindWeb.Tie.SIGNAL||i%3!=0)line(g,s.path[i-1],s.path[i],ink);
                if(s.path.length>2){
                    int sparkIdx=Math.floorMod((pulse/2)+Math.abs(s.edge.to().hashCode())%s.path.length,s.path.length);
                    var sp=s.path[sparkIdx];
                    g.fill(sp.x-1,sp.y-1,sp.x+2,sp.y+2,s.edge.equals(under)?0xffffffff:0xffffd9a8);
                }
                var a=s.path[6];var b=s.path[7];double angle=Math.atan2(b.y-a.y,b.x-a.x);
                for(double off:new double[]{.62,-.62})line(g,b,new Point(b.x-(int)(6*Math.cos(angle+off)),b.y-(int)(6*Math.sin(angle+off))),ink);
                if(strands.size()==1&&Math.abs(s.path[12].x-s.path[0].x)>75){
                    String rel=label(s.edge.tie()).getString();int xx=a.x-font.width(rel)/2,yy=a.y-13;
                    g.fill(xx-2,yy-1,xx+font.width(rel)+2,yy+9,0xff341b23);g.drawString(font,rel,xx,yy,ink,false);
                }
                if(s.edge.equals(under))hover=label(s.edge.tie()).copy().append("  ›");
            }
            for(var node:web.nodes()){
                var pt=positions.get(node.id());if(pt==null)continue;
                boolean active=node.id().equals(focus.id()),over=Math.hypot(mx-pt.x,my-pt.y)<12;
                int radius=active?18:peers.size()>12?6:10;
                if(active){
                    int r=radius+4;
                    for(int corner=0;corner<4;corner++)for(int part=0;part<4;part++){
                        double t=corner*Math.PI/2+.17+part*.16;
                        var a=new Point(pt.x+(int)Math.round(r*Math.cos(t)),pt.y+(int)Math.round(r*Math.sin(t)));
                        var b=new Point(pt.x+(int)Math.round(r*Math.cos(t+.16)),pt.y+(int)Math.round(r*Math.sin(t+.16)));
                        line(g,a,b,0xffbc6365);
                    }
                }
                for(int i=-radius;i<=radius;i++){
                    int half=radius-Math.max(0,Math.abs(i)-radius/2);
                    g.hLine(pt.x-half,pt.x+half,pt.y+i,active?0xff822432:0xff42202c);
                }
                int ink=over?0xffffffff:active?0xffffd493:0xffd1d9cd;
                CommandArt.of(node).draw(g,pt.x-radius,pt.y-radius,2*radius,ink);
                long children=node.followers()>=0?node.followers():web.edges().stream().filter(e->e.from().equals(node.id())&&(e.tie()==MindWeb.Tie.DIRECT||e.tie()==MindWeb.Tie.DELEGATE||e.tie()==MindWeb.Tie.BROOD)).map(MindWeb.Edge::to).distinct().count();
                if(children>0){int bx=pt.x+radius-2,by=pt.y-radius-2;String value="×"+children;g.fill(bx-1,by-1,bx+font.width(value)+1,by+9,0xff4a1f2b);g.drawString(font,value,bx,by,0xfff4ccb5,false);}
                if(node.hp()<node.max())g.fill(pt.x-radius,pt.y-1,pt.x-radius+4,pt.y+1,0xffefb76e);
                if(over)hover=Component.translatable(node.name());
                if(active||over||peers.size()<=6){
                    String name=font.plainSubstrByWidth(Component.translatable(node.name()).getString(),w/3);
                    int xx=Math.clamp(pt.x-font.width(name)/2,x+3,x+w-3-font.width(name)),yy=Math.min(stripY-12,pt.y+radius+3);
                    g.fill(xx-3,yy-1,xx+font.width(name)+3,yy+9,active?0xff57402a:0xd9161c20);
                    g.drawString(font,name,xx,yy,active?0xffffe8c5:0xffd2d7cb,false);
                }
            }
            g.fill(x,stripY,x+w,y+h,0xff26171c);g.hLine(x,x+w-1,stripY,0xff70343b);
            visible=Math.max(1,(w-29)/64);int cell=(w-29)/visible;first=Math.clamp(first,0,Math.max(0,list.size()-visible));
            g.drawString(font,"‹",x+4,stripY+15,first==0?0xff795057:0xfff6d7c1,false);
            g.drawString(font,"›",x+w-10,stripY+15,first+visible>=list.size()?0xff795057:0xfff6d7c1,false);
            if(list.isEmpty())CommandDesk.clipped(g,font,CommandDesk.txt("empty_lens").getString(),x+16,stripY+12,w-30,0xffd8b8af);
            for(int i=first;i<Math.min(first+visible,list.size());i++){
                var n=list.get(i);int px=x+15+(i-first)*cell,py=stripY+4;boolean on=n.equals(focus);
                g.fill(px,py,px+cell-2,py+25,on?0xff7b2632:0xff3b252c);
                CommandArt.of(n).draw(g,px+1,py+1,17,on?0xffffddc7:0xffd4a5a5);
                CommandDesk.clipped(g,font,Component.translatable(n.name()).getString(),px+20,py+5,cell-23,0xffffddc7);
                if(n.max()>0){
                    int healthWidth=Math.clamp((int)((cell-7L)*n.hp()/n.max()),0,cell-7);
                    g.fill(px+2,py+20,px+cell-5,py+22,0xff50333a);
                    g.fill(px+2,py+20,px+2+healthWidth,py+22,n.hp()*4<=n.max()?0xfff16758:on?0xffffad88:0xffbc8885);
                }
                contacts.add(new Contact(n.id(),px,py,cell-2,25));
                if(mx>=px&&mx<px+cell-2&&my>=py&&my<py+25)hover=Component.translatable(n.name());
            }
        }finally{g.disableScissor();}
    }
}
