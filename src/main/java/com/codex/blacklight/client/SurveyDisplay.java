package com.codex.blacklight.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import static com.codex.blacklight.client.CommandDesk.*;

/** Native survey instruments. Unknown contact and a confirmed count of zero have distinct marks. */
final class SurveyDisplay {
    private static final int DARK=0xff233932,PALE=0xffe5e3ce,SOFT=0xffb3c5bb,FAINT=0xff445952;
    private final GuiGraphics g;private final Font f;private final int x,w;int y;
    SurveyDisplay(GuiGraphics g,Font f,int x,int y,int w){this.g=g;this.f=f;this.x=x;this.y=y;this.w=w;}
    private String t(String k,Object...v){return txt(k,v).getString();}
    private void label(String s,int xx,int yy,int width,int ink){clipped(g,f,s,xx,yy,width,ink);}
    private void numeral(String text,int xx,int yy,int width,int color,float max){float size=Math.min(max,(float)width/Math.max(1,f.width(text)));g.pose().pushPose();g.pose().translate(xx,yy,0);g.pose().scale(size,size,1);g.drawString(f,text,0,0,color,false);g.pose().popPose();}
    void header(int seen,int sectors){g.fill(x,y,x+w,y+12,DARK);label(t("vis_sample"),x+3,y+2,w-54,SOFT);String n=seen+" / "+sectors;g.drawString(f,n,x+w-f.width(n)-3,y+2,JADE,false);y+=14;}
    void population(int people,int low,int high,int infected,int il,int ih,boolean known){int a=w/2;
        metric(x,a,people,low,high,t("vis_people"),PALE,DARK);metric(x+a+1,w-a-1,known?infected:-1,il,ih,t("vis_contacts"),0xff4d3740,0xfff5d5bf);y+=47;}
    private void metric(int xx,int ww,int count,int lo,int hi,String title,int paper,int ink){g.fill(xx,y,xx+ww,y+45,paper);label(title,xx+5,y+3,ww-8,ink);
        numeral(count<0?"—":Integer.toString(count),xx+5,y+14,ww-10,ink,1.8f);
        label(count<0?t("vis_unknown"):t("vis_estimate",lo+"–"+hi),xx+5,y+33,ww-8,ink);}
    void coverage(int covered,int total,int[] zones,int sectors,int confirmed){int half=w/2,rx=x+half+4;
        int pct=total==0?0:(int)Math.round(100.*covered/total);label(t("vis_coverage"),x+2,y+2,half-4,SOFT);label(t("vis_risk"),rx,y+2,w-half-5,SOFT);
        int cell=Math.min(6,Math.max(3,(half-6)/12)),filled=total<=0?0:(int)Math.round(36.*covered/total);for(int i=0;i<36;i++){int xx=x+2+(i%12)*cell,yy=y+14+(i/12)*4;g.fill(xx,yy,xx+cell-1,yy+3,i<filled?JADE:FAINT);}
        int ww=w-half-6;int[] colors={0xff91c8a8,0xffe4b362,0xffe38370,FAINT};int n=0;for(int i=0;i<4;i++){int next=n+(i<3?zones[i]:Math.max(0,sectors-confirmed));int l=rx+ww*n/Math.max(1,sectors),r=rx+ww*next/Math.max(1,sectors);if(r>l)g.fill(l,y+14,r,y+25,colors[i]);n=next;}
        label(covered+"/"+total+" · "+pct+"%",x+2,y+28,half-3,INK);label(confirmed==0?t("vis_unknown"):t("vis_red",zones[2],confirmed),rx,y+28,ww,INK);y+=42;}
    void readiness(int soldiers,int guards,int food,int hungry){g.hLine(x,x+w-1,y,FAINT);int half=w/2;
        stat(x,half,CommandArt.HQ,t("vis_duty"),guards+" / "+soldiers,JADE);
        stat(x+half, w-half,CommandArt.SUPPLY,t("vis_stock"),food<0?"?":String.valueOf(food),hungry>0?AMBER:INK);y+=31;}
    private void stat(int xx,int ww,CommandArt icon,String title,String value,int color){icon.draw(g,xx+1,y+8,11,color);fitted(g,f,title,xx+14,y+4,ww-15,SOFT);fitted(g,f,value,xx+14,y+17,ww-15,color);}
    void age(long age,int fresh){label(t("vis_fresh",fresh,age),x+2,y,w-3,MUTED);y+=14;}
    void activity(int[] values){int sum=java.util.Arrays.stream(values).sum();if(sum==0)return;
        int[] colors={0xffb6bbab,0xff75c8b4,0xff8db7c3,0xffddae63,0xffa4c79a,0xffcd9568,0xffd27d71,0xff9e9fc2};int n=0;
        for(int i=0;i<values.length;i++){int left=x+w*n/sum;n+=values[i];if(values[i]>0)g.fill(left,y,x+w*n/sum,y+8,colors[i]);}y+=12;
        String[] keys={"home","work","meet","queue","share","shelter","evacuate","displaced"};for(int i=0,j=0;i<values.length;i++)if(values[i]>0){int xx=x+j%2*(w/2),yy=y+j/2*14;g.fill(xx,yy+2,xx+4,yy+8,colors[i]);label(net.minecraft.network.chat.Component.translatable("civil.blacklight."+keys[i]).getString()+"  "+values[i],xx+7,yy,w/2-8,INK);j++;}y+=14*Math.ceilDiv((int)java.util.Arrays.stream(values).filter(v->v>0).count(),2);}
}
