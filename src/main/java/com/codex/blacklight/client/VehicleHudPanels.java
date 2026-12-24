package com.codex.blacklight.client;

import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.vehicle.VehicleBoarding;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

/** Vehicle panels use scaled GUI units. Reserve their actual bounds before the
 * configurable health/biomass layer resolves its position at the end of the frame. */
public final class VehicleHudPanels {
    private VehicleHudPanels() {}
    private static final int GAP=9;
    static int column(int width){return Math.max(1,Math.min(260,(width-24)/2));}
    static VehicleHud.Layout details(int width,int height,int lines,int utilityTop){
        int available=height-84;
        int y=Math.max(26,Math.min(Math.max(28,utilityTop+4),available-(int)Math.ceil(lines*7.5)));
        float scale=Mth.clamp((available-y)/(Math.max(1,lines)*10F),.1F,1F);
        return new VehicleHud.Layout(8,y,column(width),scale);
    }

    private record Wrapped(Component text,List<FormattedCharSequence> lines,int color) {}
    /** Bounded per-panel slots. Changing one ammo counter or rotor percentage only
     * reflows that row. A language reload or window resize invalidates all slots. */
    public static final class Readout {
        private final ArrayList<Wrapped> slots=new ArrayList<>(5);
        private Font font;
        private Language language;
        private int width,used,lines;
        public void begin(Font font,int screenWidth){
            var language=Language.getInstance();
            int width=column(screenWidth);
            if(this.font!=font||this.width!=width||this.language!=language){
                slots.clear();this.font=font;this.width=width;this.language=language;
            }
            used=lines=0;
        }
        public void add(Component text,int color){
            var cached=used<slots.size()?slots.get(used):null;
            if(cached==null||cached.color()!=color||!cached.text().equals(text)){
                cached=new Wrapped(text,font.split(text,width),color);
                if(used==slots.size())slots.add(cached);else slots.set(used,cached);
            }
            used++;lines+=cached.lines().size();
        }
        public void draw(GuiGraphics g){
            var box=details(g.guiWidth(),g.guiHeight(),lines,PrototypeHealthHud.utilityTop());
            int left=box.x()-4,top=box.y()-4;
            int right=(int)Math.ceil(box.x()+box.width()*box.scale())+4;
            int bottom=(int)Math.ceil(box.bottom(lines))+4;
            PrototypeHealthHud.reserve(left,top,right,bottom);
            g.fill(left,top,right,bottom,0xD510181E);
            g.pose().pushPose();
            try {
                g.pose().translate(box.x(),box.y(),0);
                g.pose().scale(box.scale(),box.scale(),1);
                int line=0;
                for(int i=0;i<used;i++){
                    var row=slots.get(i);
                    for(int k=0;k<row.lines().size();k++)
                        g.drawString(font,row.lines().get(k),0,line++*10,row.color(),false);
                }
            }finally{g.pose().popPose();}
        }
    }

    record Prompt(int x,int y,int width,boolean stacked) {}
    static Prompt prompt(int screenWidth,int top,int label,int action,int extra){
        int max=Math.max(1,Math.min(screenWidth-26,Math.min(296,Math.max(218,screenWidth/2-26))));
        int pair=label+(action>0?GAP+action:0);
        boolean stacked=pair>max;
        int text=stacked?Math.max(label,action):pair;
        return new Prompt(13,Math.max(37,top+5),Math.min(max,Math.max(extra>0?211:185,Math.max(text,extra))),stacked);
    }
    private static int rows(List<FormattedCharSequence> wrap){return wrap==null?1:wrap.size();}
    private static void text(GuiGraphics g,Font font,Component component,List<FormattedCharSequence> wrap,
                             int x,int y,int step,int color){
        if(wrap==null)g.drawString(font,component,x,y,color,false);
        else for(int i=0;i<wrap.size();i++)g.drawString(font,wrap.get(i),x,y+i*step,color,false);
    }

    public static void boarding(GuiGraphics g,Font font,VehicleBoarding b,float progress,
                                Component label,Component action,Component extra,int accent){
        if(b.tank())return;
        int titleWidth=font.width(label),actionWidth=font.width(action),extraWidth=extra==null?0:font.width(extra);
        var panel=prompt(g.guiWidth(),PrototypeHealthHud.utilityTop(),titleWidth,actionWidth,extraWidth);
        int x=panel.x(),y=panel.y(),w=panel.width(),step=font.lineHeight+2;
        // Most translations fit in one row. Long custom bindings stack or wrap
        // as whole words, keeping the action verb and its key on screen.
        var name=titleWidth>w?font.split(label,w):null;
        var key=actionWidth>w?font.split(action,w):null;
        var note=extraWidth>w?font.split(extra,w):null;
        int keyY=panel.stacked()?y+step*rows(name):y;
        int bar=keyY+step*rows(key)-1,mid=bar+5;
        int bottom=mid+(extra==null?0:step*rows(note)+3);
        PrototypeHealthHud.reserve(x-6,y-5,x+w+6,bottom);
        g.fill(x-6,y-5,x+w+6,mid,0xc50a1015);
        g.fill(x-6,y-5,x-4,mid,accent);
        g.fill(x,bar,x+w,bar+2,0xff444647);
        g.fill(x,bar,x+Math.round(w*Mth.clamp(progress,0,1)),bar+2,accent);
        if(!b.awaitingTakeover()&&!b.departing()){
            for(int i=0;i<4;i++){
                int mark=switch(i){
                    case 0 -> b.approach();
                    case 1 -> b.impact();
                    case 2 -> b.wrench();
                    default -> b.extract();
                };
                int px=x+w*mark/b.complete();
                g.fill(px,bar-1,px+1,bar+3,0xfff2a847);
            }
        }
        text(g,font,label,name,x,y,step,0xfff2f0ea);
        if(actionWidth>0)text(g,font,action,key,panel.stacked()?x:x+w-actionWidth,keyY,step,accent);
        if(extra!=null){
            g.fill(x-6,mid,x+w+6,bottom,0xb20a1015);
            text(g,font,extra,note,x,mid+2,step,0xffffd789);
        }
    }

    record KeyPrompt(int x,int y,int width,int height,int rows) {}
    static KeyPrompt hatchPrompt(int width,int height,int lines,int lineWidth,int step,boolean mouse){
        int w=Math.min(width-14,lineWidth+(mouse?34:18));
        int h=10+Math.max(mouse?16:0,Math.max(1,lines)*step);
        return new KeyPrompt((width-w)/2,Math.max(6,height-84-h),w,h,lines);
    }

    /** The latch has no exposed meter, stage ticks or countdown. The mouse lights
     * on a physical press only. A rebound Use key replaces the mouse entirely. */
    public static void hatch(GuiGraphics g,Font font,net.minecraft.client.KeyMapping use,boolean onHatch){
        boolean mouse=use.matchesMouse(1)&&"NONE".equals(use.getKeyModifier().name());
        var verb=Component.translatable("hud.blacklight.board."+(onHatch?"hatch_press":"hatch_wait"));
        Component text=mouse?verb:Component.empty().append(verb).append("  ").append(use.isUnbound()?
                Component.translatable("tutorial.blacklight.unbound"):use.getTranslatedKeyMessage());
        int limit=Math.max(1,g.guiWidth()-(mouse?48:32)),span=font.width(text);
        int step=font.lineHeight+2;
        var wrap=span>limit?font.split(text,limit):null;
        var panel=hatchPrompt(g.guiWidth(),g.guiHeight(),rows(wrap),Math.min(limit,span),step,mouse);
        int x=panel.x(),y=panel.y(),r=x+panel.width(),bottom=y+panel.height();
        int ink=onHatch?0xffffcb70:0xffd1d5d8;
        PrototypeHealthHud.reserve(x,y,r,bottom);
        g.fill(x,y+1,r,bottom-1,0xcb0b1117);
        g.fill(x+2,y,r-2,y+1,0xcb0b1117);
        g.fill(x+2,bottom-1,r-2,bottom,0xcb0b1117);
        if(mouse){
            int left=x+7,top=y+(panel.height()-16)/2;
            int button=onHatch&&SkillBindings.down(use)?0xffffffff:ink;
            g.fill(left+2,top,left+10,top+16,0xffcdd5dc);
            g.fill(left,top+2,left+12,top+14,0xffcdd5dc);
            g.fill(left+1,top+2,left+11,top+13,0xff16202a);
            g.fill(left+2,top+1,left+10,top+15,0xff16202a);
            g.fill(left+1,top+7,left+11,top+8,0xff85939b);
            g.fill(left+5,top+1,left+6,top+7,0xff85939b);
            g.fill(left+6,top+1,left+10,top+7,button);
            g.fill(left+10,top+2,left+11,top+7,button);
        }
        text(g,font,text,wrap,x+(mouse?25:9),y+(panel.height()-step*panel.rows())/2+1,step,ink);
    }

    static void compact(GuiGraphics g,Font font,MilitaryVehicle vehicle,Component seat){
        String selected=vehicle.selectedPrimaryWeapon();
        var def=vehicle.definition().weapons().get(selected);
        var ammo=def==null?null:Component.translatable("weapon.blacklight."+selected)
                .append("  "+vehicle.ammunition(def.ammunitionId()));
        var hp=Component.literal(Math.round(vehicle.health())+" / "+Math.round(vehicle.maxHealth())+" HP");
        int seatWidth=font.width(seat),ammoWidth=ammo==null?0:font.width(ammo);
        int w=Math.max(1,Math.min(column(g.guiWidth()),Math.max(146,Math.max(seatWidth,ammoWidth))));
        var title=seatWidth>w?font.split(seat,w):null;
        var rounds=ammoWidth>w?font.split(ammo,w):null;
        int step=font.lineHeight+2;
        int x=g.guiWidth()-w-8;
        int bottom=g.guiHeight()-(x<=g.guiWidth()/2+100?84:58);
        int last=bottom-11-step*(rows(rounds)-1),health=last-20,y=health-12-step*(rows(title)-1);
        PrototypeHealthHud.reserve(x-5,y-4,x+w+4,bottom);
        BlacklightUi.hud(g,x-5,y-4,x+w+4,bottom,BlacklightUi.GOLD);
        text(g,font,seat,title,x,y,step,0xFFD6D6D6);
        g.drawString(font,hp,x,health,0xFFE8EDD9,false);
        g.fill(x,health+12,x+w,health+15,0xFF333A42);
        g.fill(x,health+12,x+(int)(w*Mth.clamp(vehicle.health()/vehicle.maxHealth(),0,1)),health+15,0xFFCA7B65);
        if(ammo!=null)text(g,font,ammo,rounds,x,last,step,0xFFF7D699);
    }
}
