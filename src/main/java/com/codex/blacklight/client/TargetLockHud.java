package com.codex.blacklight.client;

import com.codex.blacklight.item.GreeneTissueItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/** Explicit target feedback is native to Blacklight and follows every user-selected perspective. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class TargetLockHud {
    private static final int[] TWIST={-3,-4,-2,2,4,3};
    private static final int[] BRACKET_SIGNS={-1,1};
    public record Marker(int targetId,float x,float y,boolean inFront,boolean onScreen,String cameraType) { }
    private static net.minecraft.core.BlockPos den;
    private static net.minecraft.client.multiplayer.ClientLevel denLevel;
    private static long denExpires;

    public static void greeneSignal(net.minecraft.core.BlockPos site) {
        var level = Minecraft.getInstance().level;
        if (level == null || level.dimension() != com.codex.blacklight.city.CityTravel.WORLD) return;
        den = site;
        denLevel = level;
        denExpires = level.getGameTime() + 30;
    }

    private static void drawGreeneSignal(GuiGraphics g, Minecraft mc) {
        if (den == null || denLevel != mc.level || mc.level.getGameTime() >= denExpires) {
            den = null;
            denLevel = null;
            return;
        }
        if (mc.player.isSpectator() || !GreeneTissueItem.held(mc.player)) return;
        var at = Vec3.atCenterOf(den);
        var clip = handTarget(at);
        if (clip == null || !clip.isFinite()) return;
        var bearing = WorldHudProjection.waypointBearing(clip);
        long distance = Math.round(mc.player.getPosition(worldPartial).distanceTo(at));
        var label = net.minecraft.network.chat.Component.translatable("hud.blacklight.greene_signal",distance);
        int margin = Math.min(g.guiWidth()/2, mc.font.width(label)/2 + 3);
        int x = net.minecraft.util.Mth.clamp(Math.round((1+bearing.x)*g.guiWidth()*.5F),margin,g.guiWidth()-margin);
        int y = net.minecraft.util.Mth.clamp(Math.round((1-bearing.y)*g.guiHeight()*.5F),8,g.guiHeight()-34);
        for (int row = -4; row <= 4; row++) {
            int edge = 4 - Math.abs(row);
            g.fill(x-edge, y+row, x+edge+1, y+row+1, 0xD52E1722);
            g.fill(x-edge, y+row, x-edge+1, y+row+1, 0xFFF39EAD);
            g.fill(x+edge, y+row, x+edge+1, y+row+1, 0xFFF39EAD);
        }
        g.drawCenteredString(mc.font,label,x,y+7,0xFFF5D6DA);
    }
    private static long frame;
    private static Object worldLevel;
    private static long worldFrame;
    private static final Matrix4f worldView=new Matrix4f(),worldProjection=new Matrix4f();
    private static Vec3 worldCamera=Vec3.ZERO;
    private static float worldPartial;
    private static Marker marker;
    private static Object candidateLevel;
    private static int quillRadius=-1;
    private static final java.util.Map<Integer,com.codex.blacklight.entity.QuillOrgan> rootedHosts=new java.util.HashMap<>();
    private static int candidateTick=-100,readyCount;
    private static final java.util.List<net.minecraft.world.entity.Mob> candidates=new java.util.ArrayList<>();
    private TargetLockHud() { }
    public static Marker lastMarker(){return marker;}
    public static int readyMarkerCount(){return readyCount;}
    @SubscribeEvent public static void begin(net.minecraftforge.event.TickEvent.RenderTickEvent event){if(event.phase!=net.minecraftforge.event.TickEvent.Phase.START)return;frame++;marker=null;if(Minecraft.getInstance().level==null){den=null;denLevel=null;worldLevel=null;candidateLevel=null;candidateTick=-100;candidates.clear();rootedHosts.clear();quillRadius=-1;}}
    @SubscribeEvent public static void captureWorld(RenderLevelStageEvent event) {
        // Forge 1.20 supplies GameRenderer's projection stack at AFTER_LEVEL.
        // Entity-stage PoseStack is the real view transform used for world points.
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES)return;
        var mc=Minecraft.getInstance();
        worldLevel=mc.level;
        worldFrame=frame;
        worldView.set(event.getPoseStack().last().pose());
        worldProjection.set(event.getProjectionMatrix());
        worldCamera=event.getCamera().getPosition();
        worldPartial=event.getPartialTick();
    }
    /** Clip coordinates from the same world draw as this frame's first-person hand. */
    public static org.joml.Vector4f handTarget(Vec3 at){
        if(worldLevel==null||worldLevel!=Minecraft.getInstance().level||worldFrame!=frame)return null;
        var d=at.subtract(worldCamera);
        var p=new org.joml.Vector4f((float)d.x,(float)d.y,(float)d.z,1);
        worldView.transform(p);
        return worldProjection.transform(p);
    }
    @SubscribeEvent public static void render(RenderGuiEvent.Post event) {
        var mc=Minecraft.getInstance();var g=event.getGuiGraphics();
        readyCount=0;
        if(mc.player==null||mc.level==null||mc.options.hideGui)return;
        drawGreeneSignal(g,mc);
        consumeMarkers(g,mc);
        var dive=com.codex.blacklight.registry.ModAttachments.getData(mc.player, com.codex.blacklight.registry.ModAttachments.DEVASTATOR_VISUAL);
        if(dive.kind()==3&&dive.phase()==com.codex.blacklight.combat.DevastatorSystem.FLIGHT&&dive.diveAim()!=null){
            Vec3 delta=dive.diveAim().subtract(mc.player.position());
            String aim=net.minecraft.network.chat.Component.translatable("hud.blacklight.bulletdive_aim",
                    String.format(java.util.Locale.ROOT,"%.1f",Math.hypot(delta.x,delta.z))).getString();
            panel(g,aim,g.guiWidth()/2,g.guiHeight()-82,0xFFFFB297);
        }
        if(!ClientTargetLock.active())return;
        var target=ClientTargetLock.entityTarget();
        if(target==null)return;
        String name=(ClientTargetLock.pending()?"锁定中 · ":"锁定 · ")+ClientTargetLock.selection(target).label();
        if(worldLevel!=null&&worldLevel==mc.level&&worldFrame==frame) {
            var focus=ClientTargetLock.renderedFocus(target,worldPartial);
            var eye=worldCamera;
            var point=WorldHudProjection.project(worldView,worldProjection,eye.x,eye.y,eye.z,
                    focus.x,focus.y,focus.z,g.guiWidth(),g.guiHeight());
            marker=new Marker(target.getId(),point.x(),point.y(),point.inFront(),point.onScreen(),mc.options.getCameraType().name());
            if(point.onScreen()) {
                int x=Math.round(point.x()),y=Math.round(point.y()),color=ClientTargetLock.pending()?0xFFFFCA77:0xFFFF6B64;
                brackets(g,x,y,color);
            }
        }
        String status=name+"  "+Math.round(Math.sqrt(ClientTargetLock.selection(target).distanceSquared(mc.player)))+"m"
                +(marker==null||!marker.onScreen()?" · 目标在视野外":"");
        var shown=mc.font.plainSubstrByWidth(status,182);int statusY=g.guiHeight()-108;
        BlacklightUi.hud(g,4,statusY-4,12+Math.min(182,mc.font.width(shown)),statusY+12,BlacklightUi.RED);
        g.drawString(mc.font,shown,8,statusY,0xFFE8DDD6,false);
        if(target instanceof com.codex.blacklight.entity.MilitaryVehicle vehicle){
            int w=72,x=8,y=statusY+13;
            g.fill(x,y,x+w,y+3,0xB0202020);g.fill(x,y,x+(int)(w*com.codex.blacklight.forge.WingMath.clamp(vehicle.health()/vehicle.maxHealth(),0,1)),y+3,0xFFFF6B64);
            g.drawString(mc.font,String.format(java.util.Locale.ROOT,"%.1f / %.0f",vehicle.health(),vehicle.maxHealth()),x+w+5,y-3,0xFFBFAEA8,false);
        }
        if(ClientClawEvents.targetInfoKey().isDown()&&mc.screen==null&&target instanceof net.minecraft.world.entity.Mob mob){
            int signal=mob instanceof com.codex.blacklight.entity.BlacklightInfectedHost h?h.tissueNiche():
                    com.codex.blacklight.infection.NativeTissue.snapshot(mob).getInt("NicheStatus");
            nichePanel(g,signal);
            if(mob instanceof com.codex.blacklight.entity.BlacklightInfectedHost||com.codex.blacklight.infection.NativeInfection.active(mob))
                adaptationPanel(g,mob);
        }
        if(ClientClawEvents.targetInfoKey().isDown()&&mc.screen==null&&target instanceof com.codex.blacklight.entity.BlacklightInfectedHost host&&com.codex.blacklight.power.AssimilationSystem.tissue(host)){
            var core=host.nativeTissueCore();
            int quality=com.codex.blacklight.infection.TissueCore.quality(host.tissueAge());
            String condition=com.codex.blacklight.combat.ConsumeSystem.healthReady(mc.player,host)?"ready":quality>=2&&host.tissueCoreFracture()<1?"armored":"weaken";
            var qualityLabel=net.minecraft.network.chat.Component.translatable(quality==0?"hud.blacklight.organ_developing":"hud.blacklight.organ_quality",quality);
            String info=net.minecraft.network.chat.Component.translatable("hud.blacklight.organ_target",net.minecraft.network.chat.Component.translatable("upgrade.blacklight."+core.id),qualityLabel,
                    net.minecraft.network.chat.Component.translatable("hud.blacklight.organ_"+condition)).getString();
            panel(g,info,g.guiWidth()/2,g.guiHeight()-68,0xFFDDA6A1);
            long generation=com.codex.blacklight.infection.TissueGrowth.generation(host.tissueAge());
            String evolution=net.minecraft.network.chat.Component.translatable("hud.blacklight.host_evolution",generation,host.tissueNutrition(),com.codex.blacklight.infection.TissueMetabolism.MAX_RESERVE).getString();
            var digestion=host.digestiveVisual();
            if(digestion.getInt("Queued")>0||digestion.getInt("Fat")>0)evolution+=" · "+net.minecraft.network.chat.Component.translatable("hud.blacklight.digestive_reserves",digestion.getInt("Queued"),digestion.getInt("Fat")).getString();
            panel(g,evolution,g.guiWidth()/2,g.guiHeight()-82,0xFFB9B0A3);
            String growthCost=net.minecraft.network.chat.Component.translatable("hud.blacklight.host_growth_cost",String.format(java.util.Locale.ROOT,"%.0f",com.codex.blacklight.infection.TissueMetabolism.phaseFood(host.tissueAge()))).getString();
            panel(g,growthCost,g.guiWidth()/2,g.guiHeight()-96,0xFFB9B0A3);
        }
    }
    private static String growthLabel(String id){
        return net.minecraft.network.chat.Component.translatable("hud.blacklight.remodel."+id.toLowerCase(java.util.Locale.ROOT)).getString();
    }
    private static void adaptationPanel(GuiGraphics g,net.minecraft.world.entity.Mob mob){
        var state=com.codex.blacklight.infection.TissueRemodeling.state(mob);
        if(!state.active())return;
        var info=new java.util.ArrayList<String>();
        float p=state.progress(mob.level().getGameTime(),0);
        if(p<1)info.add(growthLabel("molt")+" "+(int)(100*p)+"%");
        if(state.elite())info.add(growthLabel("elite"));
        if(state.armored())info.add(growthLabel("armor"));
        if(!state.donor().isEmpty()){
            String name=net.minecraft.network.chat.Component.translatableWithFallback("entity."+state.donor().replace(':','.'),state.donor().substring(state.donor().indexOf(':')+1)).getString();
            info.add(name+" → "+growthLabel(state.trait().name()));
        }
        if(state.habitat()!=com.codex.blacklight.infection.TissueAdaptationState.Habitat.NONE)
            info.add(growthLabel(state.habitat().name()));
        if(!info.isEmpty())panel(g,String.join("  ·  ",info),g.guiWidth()/2,g.guiHeight()-126,state.elite()?0xFFFFCC82:0xFFE2A0A9);
    }
    private static void nichePanel(GuiGraphics g,int signal){
        var state=com.codex.blacklight.infection.TissueNiche.status(signal);
        if(state==null)return;
        var path=net.minecraft.network.chat.Component.translatable("hud.blacklight.niche."+state.path().name().toLowerCase(java.util.Locale.ROOT));
        var organ=net.minecraft.network.chat.Component.translatable("upgrade.blacklight."+state.core().id);
        var progress=net.minecraft.network.chat.Component.translatable("hud.blacklight.niche."+state.phase().name().toLowerCase(java.util.Locale.ROOT),state.percent());
        int tone=switch(state.phase()){
            case HUNGRY,IMMATURE,WAITING,INTEGRATING->0xFFFAC180;
            case FORMING->0xFFFF958E;
            case ACTIVE->0xFF8FE4C5;
            default->0xFFBED5EB;
        };
        var text=net.minecraft.network.chat.Component.translatable("hud.blacklight.niche.line",path,organ,progress).getString();
        panel(g,text,g.guiWidth()/2,g.guiHeight()-110,tone);
    }
    private static boolean ready(Minecraft mc,net.minecraft.world.entity.Mob mob){return mob.isAlive()&&!mob.isRemoved()&&com.codex.blacklight.combat.ConsumeSystem.eligible(mob)&&(com.codex.blacklight.power.BiomassSystem.active(mc.player)?com.codex.blacklight.power.BiomassSystem.healthReady(mc.player,mob):com.codex.blacklight.combat.ConsumeSystem.healthReady(mc.player,mob));}
    private static void consumeMarkers(GuiGraphics g,Minecraft mc){
        var state=com.codex.blacklight.registry.ModAttachments.getData(mc.player, com.codex.blacklight.registry.ModAttachments.PLAYER_STATE);
        if(!state.isInfected()||!state.isPrototypeMode()||worldLevel==null||worldLevel!=mc.level||worldFrame!=frame)return;
        if (mc.crosshairPickEntity instanceof com.codex.blacklight.world.GreeneHost host
                && host.stage() == com.codex.blacklight.world.GreeneHost.SPENT && ready(mc,host)
                && com.codex.blacklight.world.GreeneHost.aimedForGrab(mc.player) == host) {
            var hint = net.minecraft.network.chat.Component.translatable("hud.blacklight.grab_greene",
                    net.minecraft.network.chat.Component.keybind("key.blacklight.grab"));
            g.drawCenteredString(mc.font,hint,g.guiWidth()/2,g.guiHeight()/2+14,0xFFFFD4D4);
        }
        int radius=state.getActivePower()==com.codex.blacklight.power.PowerForm.BACKSPINES ? com.codex.blacklight.combat.QuillHarvest.harvestRange(state) : -1;
        if(candidateLevel!=mc.level||quillRadius!=radius||mc.player.tickCount-candidateTick>=5||mc.player.tickCount<candidateTick){
            candidateLevel=mc.level;candidateTick=mc.player.tickCount;
            quillRadius=radius;rootedHosts.clear();candidates.clear();
            if(radius>=0){
                for(var root:mc.level.getEntitiesOfClass(com.codex.blacklight.entity.QuillOrgan.class,mc.player.getBoundingBox().inflate(radius+4),
                        q->q.phase()==com.codex.blacklight.entity.QuillOrgan.ROOT && q.actor()==mc.player.getId()))
                    rootedHosts.put(root.hostId(),root);
                for(var id:rootedHosts.keySet()){
                    if(mc.level.getEntity(id) instanceof net.minecraft.world.entity.Mob mob)candidates.add(mob);
                }
            } else {
                var nearby=mc.level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class,mc.player.getBoundingBox().inflate(16),mob->ready(mc,mob)&&mc.player.hasLineOfSight(mob));
                nearby.sort(java.util.Comparator.comparingDouble(mc.player::distanceToSqr));
                int limit=Math.min(8,nearby.size());
                for(int i=0;i<limit;i++)candidates.add(nearby.get(i));
            }
        }
        for(var mob:candidates){
            if(!ready(mc,mob)||(radius>=0 ? !canRecall(mc,mob) : mc.player.distanceToSqr(mob)>16*16))continue;
            var p=mob.getPosition(worldPartial).add(0,mob.getBbHeight()+.35,0);var eye=worldCamera;
            var screen=WorldHudProjection.project(worldView,worldProjection,eye.x,eye.y,eye.z,p.x,p.y,p.z,g.guiWidth(),g.guiHeight());
            if(!screen.onScreen())continue;readyCount++;int x=Math.round(screen.x()),y=Math.round(screen.y());
            int pulse=205+(int)(35*Math.sin((mc.level.getGameTime()+worldPartial)*.16)),red=pulse<<24|0xFF5650;
            for(int i=0;i<TWIST.length;i++){
                int yy=y-6+i*2,dx=TWIST[i];
                g.fill(x+dx-1,yy-1,x+dx+3,yy+3,0x99000000);g.fill(x-dx-1,yy-1,x-dx+3,yy+3,0x99000000);
                g.fill(x+dx,yy,x+dx+2,yy+2,red);g.fill(x-dx,yy,x-dx+2,yy+2,red);
                if(i%2==0)g.fill(x-Math.abs(dx)+1,yy+1,x+Math.abs(dx)+1,yy+2,0xCCFFB0A4);
            }
        }
    }
    private static boolean canRecall(Minecraft mc,net.minecraft.world.entity.Mob mob){
        var root=rootedHosts.get(mob.getId());
        return root!=null && !root.isRemoved() && root.phase()==com.codex.blacklight.entity.QuillOrgan.ROOT
                && !com.codex.blacklight.combat.QuillHarvest.protectedPet(mob)
                && mc.player.distanceToSqr(mob)<=quillRadius*quillRadius && com.codex.blacklight.combat.CombatTargeting.damageable(mc.player,mob);
    }
    private static void brackets(GuiGraphics g,int x,int y,int color) {
        int r=9,l=5;
        for(int sx:BRACKET_SIGNS)for(int sy:BRACKET_SIGNS) {
            int px=x+sx*r,py=y+sy*r;
            g.fill(Math.min(px,px-sx*l),py,Math.max(px,px-sx*l)+1,py+2,color);
            g.fill(px,Math.min(py,py-sy*l),px+2,Math.max(py,py-sy*l)+1,color);
        }
    }
    private static void panel(GuiGraphics g,String text,int x,int y,int color) {
        var font=Minecraft.getInstance().font;text=font.plainSubstrByWidth(text,Math.max(20,g.guiWidth()-24));
        int w=font.width(text);x=net.minecraft.util.Mth.clamp(x,w/2+6,Math.max(w/2+6,g.guiWidth()-w/2-6));
        g.fill(x-w/2-4,y-2,x+w/2+5,y+11,0xA6090B10);
        g.drawCenteredString(font,text,x,y,color);
    }
}
