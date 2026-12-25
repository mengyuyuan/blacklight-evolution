package com.codex.blacklight.client.screen;

import com.codex.blacklight.client.SkillArt;

import com.codex.blacklight.client.MenuSkin;
import com.codex.blacklight.client.MenuMotion;

import com.codex.blacklight.client.BlacklightUi;

import com.codex.blacklight.power.*;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.network.PowerSelectPayload;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import com.codex.blacklight.forge.PacketDistributor;

/** Hold the bound key, point at an unlocked sector, release to select. */
public final class PowerWheelScreen extends Screen {
    private final KeyMapping binding;
    private int selected=-1;
    private boolean submitted,utility,scrollSelection;
    private PowerForm heldForm;
    private static final int HOLD_TICKS = 10;
    private final MenuMotion wheel = new MenuMotion(), page = new MenuMotion();
    private int heldTicks;
    private WheelTabs tabs;
    public PowerWheelScreen(KeyMapping binding){super(Component.translatable("screen.blacklight.wheel"));this.binding=binding;com.codex.blacklight.client.ClientWeaponCombat.beginWeaponWheel();}
    @Override protected void init() {
        tabs = WheelTabs.layout(width, height);
        int buttonWidth=tabs.width();
        addRenderableWidget(net.minecraft.client.gui.components.Button.builder(Component.translatable("screen.blacklight.wheel.weapons"), b->{utility=false;selected=-1;})
                .bounds(tabs.left(),tabs.y(),buttonWidth,20).build(TutorialButton::new));
        addRenderableWidget(net.minecraft.client.gui.components.Button.builder(Component.translatable("screen.blacklight.wheel.utilities"), b->{utility=true;selected=-1;})
                .bounds(tabs.right(),tabs.y(),buttonWidth,20).build(TutorialButton::new));
    }
    @Override public void renderBackground(GuiGraphics g) { }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void tick(){
        if(minecraft.player==null||!minecraft.player.isAlive()||!com.codex.blacklight.registry.ModAttachments.getData(minecraft.player, ModAttachments.PLAYER_STATE).isPrototypeMode()||com.codex.blacklight.registry.ModAttachments.getData(minecraft.player, ModAttachments.CONSUMING)){onClose();return;}
        var form=selected<0?null:PowerWheel.form(utility,selected);
        if(form!=heldForm){heldForm=form;heldTicks=0;}else if(form!=null)heldTicks++;
    }
    @Override public void render(GuiGraphics g,int mouseX,int mouseY,float partial){
        if(minecraft.player==null)return;
        var state=com.codex.blacklight.registry.ModAttachments.getData(minecraft.player, ModAttachments.PLAYER_STATE);
        int cx=width/2,cy=height/2;
        float outer=tabs.radius(),inner=outer*.38F;
        if(!scrollSelection)selected=PowerWheel.sector(mouseX-cx,mouseY-cy,inner,outer+12,utility);
        var current=selected<0?null:PowerWheel.form(utility,selected);
        boolean unlocked=current!=null&&(current==PowerForm.NONE || state.hasUnlocked(current));
        boolean canHold=unlocked&&!PowerMorph.key(current).isEmpty();
        int held=canHold&&current==heldForm?heldTicks:0;
        int charged=MenuMotion.notches(held,HOLD_TICKS,10);
        wheel.frame(current);
        page.frame(utility);
        g.fill(0,0,width,height,0x7506090D);
        int crownRadius=Math.round(outer*(1.07F+.08F*page.enter()));
        MenuSkin.crown(g,cx,cy,crownRadius,.55F+.45F*page.enter());
        g.flush();
        RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();RenderSystem.disableCull();RenderSystem.setShader(GameRenderer::getPositionColorShader);
        try {
            var mesh=Tesselator.getInstance().getBuilder();mesh.begin(VertexFormat.Mode.TRIANGLES,DefaultVertexFormat.POSITION_COLOR);
            var matrix=g.pose().last().pose();
            for(int slot=0;slot<PowerWheel.size(utility);slot++) {
                var form=PowerWheel.form(utility,slot);boolean owned=form==PowerForm.NONE||state.hasUnlocked(form);
                boolean available=owned;
                int color=slot==selected?(available?0xF571303D:0xEF453440):available?0xF128242D:0xEA18171F;
                int edge=slot==selected?(available?BlacklightUi.RED:0xFF997077):available?0xFF86535A:0xDD47424E;

                double middle=-Math.PI/2+slot*Math.PI*2/PowerWheel.size(utility),span=Math.PI/PowerWheel.size(utility)-.035;
                for(int j=0;j<18;j++) {
                    double a=middle-span+2*span*j/18,b=middle-span+2*span*(j+1)/18;
                    float ax=(float)Math.cos(a),ay=(float)Math.sin(a),bx=(float)Math.cos(b),by=(float)Math.sin(b);
                    vertex(mesh,matrix,cx+ax*inner,cy+ay*inner,color);vertex(mesh,matrix,cx+ax*outer,cy+ay*outer,color);vertex(mesh,matrix,cx+bx*outer,cy+by*outer,color);
                    vertex(mesh,matrix,cx+ax*inner,cy+ay*inner,color);vertex(mesh,matrix,cx+bx*outer,cy+by*outer,color);vertex(mesh,matrix,cx+bx*inner,cy+by*inner,color);
                    float rim=outer-(slot==selected ? 2.5F+1.5F*wheel.focus():1.5F);
                    if (slot==selected && j < Math.round(18*wheel.focus()))
                        band(mesh,matrix,cx,cy,ax,ay,bx,by,inner,inner+1.7F,available?MenuSkin.AMBER:edge);
                    vertex(mesh,matrix,cx+ax*rim,cy+ay*rim,edge);vertex(mesh,matrix,cx+ax*outer,cy+ay*outer,edge);vertex(mesh,matrix,cx+bx*outer,cy+by*outer,edge);
                    vertex(mesh,matrix,cx+ax*rim,cy+ay*rim,edge);vertex(mesh,matrix,cx+bx*outer,cy+by*outer,edge);vertex(mesh,matrix,cx+bx*rim,cy+by*rim,edge);
                }
                if (slot==selected && canHold) for(int notch=0;notch<10;notch++) {
                    double a=middle-span+span*(notch+.10)/5, b=middle-span+span*(notch+.90)/5;
                    int c=notch<charged?(charged==10?0xFFFFEBC3:MenuSkin.AMBER):0xFF673C47;
                    band(mesh,matrix,cx,cy,(float)Math.cos(a),(float)Math.sin(a),(float)Math.cos(b),(float)Math.sin(b),
                            outer+1,outer+4,c);
                }
            }
            for(int n=0;n<48;n++){
                double a=n*Math.PI/24,b=(n+1)*Math.PI/24;
                float radius=inner-2;
                vertex(mesh,matrix,cx,cy,0xED19171D);
                vertex(mesh,matrix,cx+radius*(float)Math.cos(a),cy+radius*(float)Math.sin(a),0xE9322B30);
                vertex(mesh,matrix,cx+radius*(float)Math.cos(b),cy+radius*(float)Math.sin(b),0xE9322B30);
            }
            BufferUploader.drawWithShader(mesh.end());
        } finally {RenderSystem.defaultBlendFunc();RenderSystem.enableCull();RenderSystem.disableBlend();}
        for(int slot=0;slot<PowerWheel.size(utility);slot++) {
            var form=PowerWheel.form(utility,slot);boolean owned=form==PowerForm.NONE||state.hasUnlocked(form);
            double angle=-Math.PI/2+slot*Math.PI*2/PowerWheel.size(utility);
            int x=cx+(int)(Math.cos(angle)*outer*.70),y=cy+(int)(Math.sin(angle)*outer*.70);
            int base = Math.max(18, Math.min(30, Math.round(outer*.275F)));
            int size = base + (slot == selected ? Math.round(2 * wheel.focus()) : 0);
            SkillArt.draw(g, form.id(), x-size/2, y-size/2-5, size, owned || slot==selected);
            var name=Component.translatable("power.blacklight."+form.id());
            if (!owned) SkillArt.badge(g, MenuSkin.LOCK, x+size/2-3, y-size/2-5);
            int limit=Math.max(29,(int)(outer*(utility?.64F:.52F)));
            MenuSkin.centered(g,font,name.getString(),x,y+size/2-4,limit,owned?BlacklightUi.TEXT:BlacklightUi.MUTED);
            if(form==state.getActivePower()||UtilityPowerSystem.active(minecraft.player,form))
                g.fill(x-7,y+size/2+7,x+7,y+size/2+9,MenuSkin.AMBER);
        }
        MenuSkin.hub(g,cx,cy,Math.round(inner-1));
        if(current==null) {
            MenuSkin.seal(g,cx-11,cy-19,22,0);
            g.drawCenteredString(font,Component.translatable("screen.blacklight.wheel.cancel"),cx,cy+6,BlacklightUi.MUTED);
        } else {
            Component name=Component.translatable("power.blacklight."+current.id());
            int maxWidth=Math.max(30,(int)(inner*1.66F));
            boolean roomy=inner>=29;
            if (roomy) {
                int size=Math.min(26,Math.round(inner*.72F))+Math.round(2*wheel.focus());
                BlacklightUi.emblem(g,current,cx-size/2,cy-size,size);
                if (!unlocked) SkillArt.badge(g,MenuSkin.LOCK,cx+size/2-2,cy-size+1);
            }
            int nameY=cy+(roomy?1:-8);
            var lines=font.split(name,maxWidth);
            if (lines.size()==2 && unlocked && !canHold) {
                g.drawCenteredString(font,lines.get(0),cx,nameY,BlacklightUi.TEXT);
                g.drawCenteredString(font,lines.get(1),cx,nameY+10,BlacklightUi.TEXT);
            } else {
                MenuSkin.centered(g,font,name.getString(),cx,nameY,maxWidth,BlacklightUi.TEXT);
            }
            if(!unlocked && current!=PowerForm.GAZE_VACUOLE)
                g.drawCenteredString(font,Component.literal(current.epCost()+" EP"),cx,nameY+11,BlacklightUi.GOLD);
            if(canHold) for(int i=0;i<10;i++){
                int x=cx-19+i*4;
                g.fill(x,nameY+13,x+3,nameY+16,i<charged?MenuSkin.AMBER:0xFF6B4B58);
            }
        }
        Component hint=Component.translatable("screen.blacklight.wheel.hint",binding.getTranslatedKeyMessage());
        if (current!=null && !unlocked)
            hint = current==PowerForm.GAZE_VACUOLE ? Component.translatable("message.blacklight.gaze_source")
                    : Component.translatable("screen.blacklight.wheel.locked",current.epCost());
        else if(canHold)
            hint=Component.translatable(held>=HOLD_TICKS?"screen.blacklight.wheel.morph_ready":"screen.blacklight.wheel.morph_hold");
        int lineY=cy+Math.round(outer)+14;
        int hintWidth=Math.min(350,width-24);
        BlacklightUi.wheelHint(g,font,hint,cx,lineY,hintWidth);
        if (unlocked && current!=PowerForm.GAZE_VACUOLE) {
            int tipY=lineY+font.split(hint,hintWidth).size()*10+5;
            var tip=Component.translatable("screen.blacklight.wheel."+current.id());
            if (tipY+11<=height && font.width(tip)<=width-26) {
                int half=font.width(tip)/2+6;
                g.fill(cx-half,tipY-2,cx+half,tipY+11,0xDF111117);
                g.drawCenteredString(font,tip,cx,tipY,BlacklightUi.GOLD);
            }
        }
        super.render(g,mouseX,mouseY,partial);
        float travel=page.track(utility?1F:0F);
        int end=tabs.left()+tabs.width(), y=tabs.y()+19;
        g.fill(end-Math.round(tabs.width()*(1-travel)),y,end,y+2,BlacklightUi.RED);
        g.fill(tabs.right(),y,tabs.right()+Math.round(tabs.width()*travel),y+2,BlacklightUi.RED);
        MenuSkin.glint(g,utility?tabs.right():tabs.left(),y,tabs.width(),page,0xFFFFDAA6);
        int hook=utility?tabs.right()-3:end;
        g.fill(hook,y-12,hook+3,y-6,MenuSkin.AMBER);
    }

    private static void band(BufferBuilder b,org.joml.Matrix4f m,int x,int y,float ax,float ay,
                             float bx,float by,float in,float out,int color) {
        vertex(b,m,x+ax*in,y+ay*in,color);vertex(b,m,x+ax*out,y+ay*out,color);
        vertex(b,m,x+bx*out,y+by*out,color);vertex(b,m,x+ax*in,y+ay*in,color);
        vertex(b,m,x+bx*out,y+by*out,color);vertex(b,m,x+bx*in,y+by*in,color);
    }
    private static void vertex(BufferBuilder b,org.joml.Matrix4f m,float x,float y,int color){b.vertex(m,x,y,0).color(color).endVertex();}
    private void confirm(){
        if(!submitted&&selected>=0&&minecraft.player!=null){
            var form=PowerWheel.form(utility,selected);var state=com.codex.blacklight.registry.ModAttachments.getData(minecraft.player, ModAttachments.PLAYER_STATE);
            submitted=true;
            boolean unlocked=form==PowerForm.NONE||state.hasUnlocked(form);
            if(unlocked)com.codex.blacklight.client.ClientWeaponCombat.finishWeaponWheel(form);
            PacketDistributor.sendToServer(new PowerSelectPayload(form.ordinal(),unlocked&&form==heldForm&&heldTicks>=HOLD_TICKS));
        }
        onClose();
    }
    @Override public boolean mouseScrolled(double x,double y,double vertical){if(vertical==0)return false;scrollSelection=true;selected=Math.floorMod(selected+(vertical>0?-1:1),PowerWheel.size(utility));return true;}
    @Override public void mouseMoved(double x,double y){scrollSelection=false;super.mouseMoved(x,y);}
    @Override public boolean keyPressed(int key,int scan,int mods){if(key==org.lwjgl.glfw.GLFW.GLFW_KEY_TAB){utility=!utility;selected=-1;return true;}return super.keyPressed(key,scan,mods);}
    @Override public boolean keyReleased(int key,int scan,int mods){if(binding.matches(key,scan)){confirm();return true;}return super.keyReleased(key,scan,mods);}
    @Override public boolean mouseReleased(double x,double y,int button){if(binding.matchesMouse(button)){confirm();return true;}return super.mouseReleased(x,y,button);}
    @Override public boolean mouseClicked(double x,double y,int button){if(button==0){if(tabs.contains(x,y))return super.mouseClicked(x,y,button);confirm();return true;}if(button==1){onClose();return true;}return super.mouseClicked(x,y,button);}
}
