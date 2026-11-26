package com.codex.blacklight.client;

import com.codex.blacklight.network.SwarmCampaignStatePayload;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** One editable row per actual inventory type; the server rechecks the complete draft atomically. */
public final class MusterScreen extends LiveCommandScreen {
    public enum Preset {
        SPEED_FLOOD("speed_flood", new int[]{75, 18, 0, 0, 0, 5, 0, 0, 0, 2}),
        SIEGE_BREAKER("siege_breaker", new int[]{45, 0, 5, 20, 25, 0, 5, 0, 0, 0}),
        SPORE_SUPPRESS("spore_suppress", new int[]{45, 0, 25, 0, 0, 0, 5, 15, 10, 0}),
        BALANCED_MAIN("balanced_main", new int[]{60, 10, 8, 7, 7, 3, 2, 1, 1, 1});
        public final String key;
        final int[] weights;
        Preset(String key, int[] weights) { this.key = key; this.weights = weights; }
    }

    /** Pure brood composition allocator guaranteeing exact total conservation across all 10 unit types. */
    public static int[] computePresetCounts(Preset preset, int totalBudget) {
        int[] out = new int[IDS.length];
        if (preset == null || totalBudget <= 0) return out;
        int sum = 0;
        for (int i = 1; i < IDS.length; i++) {
            out[i] = (int) ((long) totalBudget * preset.weights[i] / 100L);
            sum += out[i];
        }
        out[0] = Math.max(0, totalBudget - sum);
        return out;
    }

    private static final String[] IDS={"common_infected","blacklight_stalker","blacklight_spitter","spine_beast","blacklight_brute","lurker","choir_arbiter","reclaimer","relay_host","trail_seer"};
    private static final int[] ROW_ACCENTS={0xffb8c2bb,0xfff0a48b,0xff9cd49b,0xffd7b982,0xffe88578,0xff9cbce8,0xffd49ce8,0xff7fd4b8,0xff8cb3f2,0xffe8cf7a};
    private final Screen parent;
    private final UUID post;
    private final SwarmCampaignStatePayload.Horde horde;
    private final EditBox[] counts=new EditBox[IDS.length];
    private int x,y,panelW,panelH,colW,boxW;

    MusterScreen(Screen parent,UUID post){this(parent,post,null);}
    MusterScreen(Screen parent,UUID post,SwarmCampaignStatePayload.Horde horde){
        super(Component.translatable("desk.blacklight.draft"));
        this.parent=parent;this.post=post;this.horde=horde;
    }

    private void applyPreset(Preset preset) {
        int budget = horde != null && horde.ready() > 0 ? Math.min(horde.ready(), 2000) : 200;
        int[] draft = computePresetCounts(preset, budget);
        for (int i = 0; i < IDS.length && i < counts.length; i++) {
            if (counts[i] != null) counts[i].setValue(Integer.toString(draft[i]));
        }
    }

    @Override protected void init(){
        panelW=Math.min(448,width-16);
        panelH=208;
        x=(width-panelW)/2;
        y=Math.max(4,(height-panelH)/2);
        colW=(panelW-28)/2;
        boxW=Math.min(58,Math.max(44,colW/3));
        var presets = Preset.values();
        int presetGap = 4;
        int presetW = (panelW - 20 - presetGap * (presets.length - 1)) / presets.length;
        for (int p = 0; p < presets.length; p++) {
            Preset preset = presets[p];
            var btn = SwarmHudVisuals.button(Component.translatable("desk.blacklight.preset." + preset.key),
                    b -> applyPreset(preset), "");
            btn.setX(x + 10 + p * (presetW + presetGap));
            btn.setY(y + 44);
            btn.setWidth(presetW);
            btn.setHeight(16);
            addRenderableWidget(btn);
        }
        for(int i=0;i<IDS.length;i++){
            int col=i/5,row=i%5;
            int cellX=x+10+col*(colW+8);
            int ry=y+66+21*row;
            String v=counts[i]==null?"0":counts[i].getValue();
            var label=Component.translatable("entity.blacklight."+IDS[i]);
            var box=counts[i]=new EditBox(font,cellX+colW-boxW-2,ry,boxW,17,label);
            box.setMaxLength(7);box.setFilter(s->s.matches("[0-9]{0,7}"));box.setValue(v);
            addRenderableWidget(box);
        }
        int backW=84,sendW=Math.min(180,panelW-backW-32);
        var back=SwarmHudVisuals.button(Component.translatable("gui.back"),b->onClose(),"");
        back.setX(x+12);back.setY(y+panelH-25);back.setWidth(backW);back.setHeight(18);
        addRenderableWidget(back);
        var send=SwarmHudVisuals.button(Component.translatable("desk.blacklight.draft_send"),b->{
            var cmd=new StringBuilder("blacklightcity crisis muster ").append(post);
            for(var input:counts)cmd.append(' ').append(input.getValue().isEmpty()?"0":input.getValue());
            minecraft.player.connection.sendCommand(cmd.toString());onClose();
        },"attack");
        send.setX(x+panelW-sendW-12);send.setY(y+panelH-25);send.setWidth(sendW);send.setHeight(18);
        SwarmHudVisuals.style(send,true,null,0,-1);
        addRenderableWidget(send);
    }

    private int draftedTotal(){
        int sum=0;
        for(var box:counts){
            if(box==null||box.getValue().isEmpty())continue;
            try{sum=Math.min(1_000_000,sum+Integer.parseInt(box.getValue()));}catch(NumberFormatException ignored){}
        }
        return sum;
    }

    @Override public void onClose(){minecraft.setScreen(parent);}
    @Override public boolean isPauseScreen(){return false;}
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float partial){}

    @Override public void render(GuiGraphics g,int mx,int my,float dt){
        int right=x+panelW,bottom=y+panelH,accent=0xffff705e;
        g.fill(0,0,width,height,0x780c080d);
        g.fill(x+2,y+2,right-2,bottom-2,0xef150c12);
        g.fill(x+2,y+2,right-2,y+26,0xf43a1521);
        g.fill(x+2,y+2,right-2,y+4,accent);
        g.fill(x+2,y+4,x+4,bottom-2,accent);
        int notch=12;
        g.hLine(x,x+notch,y,accent);g.vLine(x,y,y+notch,accent);
        g.hLine(right-notch,right-1,y,accent);g.vLine(right-1,y,y+notch,accent);
        g.hLine(x,x+notch,bottom-1,0xff7a4b52);g.vLine(x,bottom-notch,bottom-1,0xff7a4b52);
        g.hLine(right-notch,right-1,bottom-1,0xff7a4b52);g.vLine(right-1,bottom-notch,bottom-1,0xff7a4b52);
        CommandArt.PROTOTYPE.draw(g,x+9,y+5,18,accent);
        CommandDesk.clipped(g,font,title.getString(),x+31,y+10,panelW-44,0xfffff0e4);
        int drafted=draftedTotal();
        int ready=horde==null?-1:horde.ready();
        boolean over=ready>=0&&drafted>ready;
        g.fill(x+10,y+28,right-10,y+41,0xe624141d);
        var summary=ready>=0
                ?Component.translatable("desk.blacklight.draft_summary",drafted,ready)
                :Component.translatable("desk.blacklight.draft_selected",drafted);
        CommandDesk.clipped(g,font,summary.getString(),x+14,y+31,panelW-28,over?0xffff6e63:0xffe9c79b);
        int labelW=colW-boxW-12;
        for(int i=0;i<IDS.length;i++){
            int col=i/5,row=i%5;
            int cellX=x+10+col*(colW+8);
            int ry=y+66+row*21;
            g.fill(cellX,ry,cellX+colW,ry+17,(row%2==0)?0x9e21151d:0x78191017);
            g.fill(cellX,ry,cellX+2,ry+17,ROW_ACCENTS[i]);
            CommandDesk.clipped(g,font,Component.translatable("entity.blacklight."+IDS[i]).getString(),cellX+6,ry+5,labelW,0xfff2dfd6);
        }
        g.hLine(x+10,right-10,bottom-30,0xff59373f);
        super.render(g,mx,my,dt);
    }
}
