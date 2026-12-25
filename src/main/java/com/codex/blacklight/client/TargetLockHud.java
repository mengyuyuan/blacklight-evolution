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
        signalDiamond(g,x,y);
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
    private static int[] projectedMarkers = new int[16];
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
    /** Half the vertical span at unit depth. Scope and mod-provided zoom
     * should shrink the targeting cone together with the visible image. */
    static double halfHeight(Minecraft mc) {
        float focal = Math.abs(worldProjection.m11());
        if (mc.level!=null && worldLevel==mc.level && Float.isFinite(focal) && focal>.01F)
            return 1d/focal;
        return Math.tan(Math.toRadians(mc.options.fov().get())*.5);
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
        if(dive.kind()==3&&dive.phase()==com.codex.blacklight.combat.DevastatorSystem.FLIGHT&&dive.diveAim()!=null
                && !ClientTargetLock.obscured() && ClientTargetLock.requestedId()>=0){
            Vec3 delta=dive.diveAim().subtract(mc.player.position());
            String aim=net.minecraft.network.chat.Component.translatable("hud.blacklight.bulletdive_aim",
                    String.format(java.util.Locale.ROOT,"%.1f",Math.hypot(delta.x,delta.z))).getString();
            panel(g,aim,g.guiWidth()/2,g.guiHeight()-82,0xFFFFB297);
        }
        if(!ClientTargetLock.active())return;
        String notice=ClientTargetLock.notice();
        if(!notice.isEmpty())panel(g,notice,g.guiWidth()/2,g.guiHeight()/2+26,0xFFFFCA77);
        var target=ClientTargetLock.intent();
        if(target==null)return;
        if(ClientTargetLock.obscured()){
            // Do not reveal movement, distance or health updates behind terrain.
            String hidden=net.minecraft.network.chat.Component.translatable(
                    "hud.blacklight.threat.obscured",target.getDisplayName()).getString();
            panel(g,hidden,g.guiWidth()/2,g.guiHeight()-108,0xFFFFCA77);
            return;
        }
        var selection=ClientTargetLock.selection(target);
        String name=net.minecraft.network.chat.Component.translatable(ClientTargetLock.pending()
                ?"hud.blacklight.threat.pending":"hud.blacklight.threat.locked",selection.label()).getString();
        if(worldLevel!=null&&worldLevel==mc.level&&worldFrame==frame) {
            var focus=ClientTargetLock.renderedFocus(target,worldPartial);
            var eye=worldCamera;
            var point=WorldHudProjection.project(worldView,worldProjection,eye.x,eye.y,eye.z,
                    focus.x,focus.y,focus.z,g.guiWidth(),g.guiHeight());
            marker=new Marker(target.getId(),point.x(),point.y(),point.inFront(),point.onScreen(),mc.options.getCameraType().name());
            com.codex.blacklight.client.diagnostics.FrameDiagnostics.marker(target.getId());
            if(point.onScreen()) {
                int x=Math.round(point.x()),y=Math.round(point.y()),color=ClientTargetLock.pending()?0xFFFFCA77:0xFFFF6B64;
                brackets(g,x,y,color);
            } else if(!ClientTargetLock.pending()) {
                edgeDirection(g,focus);
            }
        }
        long meters=Math.round(Math.sqrt(ClientTargetLock.displayDistanceSquared(target)));
        String distance=marker==null||!marker.onScreen()
                ?net.minecraft.network.chat.Component.translatable("hud.blacklight.threat.outside",meters).getString()
                :meters+" m";
        if(target instanceof net.minecraft.world.entity.Mob mob&&TargetThreatHud.render(g,mc,mob,name,distance))return;
        String status=name+"  "+distance;
        var shown=mc.font.plainSubstrByWidth(status,182);int statusY=g.guiHeight()-108;
        BlacklightUi.hud(g,4,statusY-4,12+Math.min(182,mc.font.width(shown)),statusY+12,BlacklightUi.RED);
        g.drawString(mc.font,shown,8,statusY,0xFFE8DDD6,false);
        if(target instanceof com.codex.blacklight.entity.MilitaryVehicle vehicle){
            int w=72,x=8,y=statusY+13;
            g.fill(x,y,x+w,y+3,0xB0202020);g.fill(x,y,x+(int)(w*com.codex.blacklight.forge.WingMath.clamp(vehicle.health()/vehicle.maxHealth(),0,1)),y+3,0xFFFF6B64);
            g.drawString(mc.font,String.format(java.util.Locale.ROOT,"%.1f / %.0f",vehicle.health(),vehicle.maxHealth()),x+w+5,y-3,0xFFBFAEA8,false);
        }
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
            if(!screen.onScreen())continue;
            int at = readyCount++ * 2;
            if (at == projectedMarkers.length)
                projectedMarkers = java.util.Arrays.copyOf(projectedMarkers, at * 2);
            projectedMarkers[at] = Math.round(screen.x());
            projectedMarkers[at+1] = Math.round(screen.y());
        }
        if (readyCount == 0) return;
        int pulse = 205 + (int)(35*Math.sin((mc.level.getGameTime()+worldPartial)*.16));
        int red = pulse<<24 | 0xFF5650;
        g.drawManaged(() -> {
            // Acquire GUI material once for the whole marker pass, retaining the
            // projection, depth, scissors, winding and blend order of GuiGraphics.fill.
            var out = g.bufferSource().getBuffer(net.minecraft.client.renderer.RenderType.gui());
            var pose = g.pose().last().pose();
            for (int i=0;i<readyCount*2;i+=2)
                consumeMarker(out,pose,projectedMarkers[i],projectedMarkers[i+1],red);
        });
    }
    private static boolean canRecall(Minecraft mc,net.minecraft.world.entity.Mob mob){
        var root=rootedHosts.get(mob.getId());
        return root!=null && !root.isRemoved() && root.phase()==com.codex.blacklight.entity.QuillOrgan.ROOT
                && !com.codex.blacklight.combat.QuillHarvest.protectedPet(mob)
                && mc.player.distanceToSqr(mob)<=quillRadius*quillRadius && com.codex.blacklight.combat.CombatTargeting.damageable(mc.player,mob);
    }
    private static void signalDiamond(GuiGraphics g,int x,int y){
        g.drawManaged(()->{
            for (int row = -4; row <= 4; row++) {
                int edge = 4 - Math.abs(row);
                g.fill(x-edge, y+row, x+edge+1, y+row+1, 0xD52E1722);
                g.fill(x-edge, y+row, x-edge+1, y+row+1, 0xFFF39EAD);
                g.fill(x+edge, y+row, x+edge+1, y+row+1, 0xFFF39EAD);
            }
        });
    }
    private static void consumeMarker(com.mojang.blaze3d.vertex.VertexConsumer out,
                                      org.joml.Matrix4f pose,int x,int y,int red) {
        for (int i=0; i<TWIST.length; i++) {
            int yy=y-6+i*2, dx=TWIST[i];
            mark(out,pose,x+dx-1,yy-1,x+dx+3,yy+3,0x99000000);
            mark(out,pose,x-dx-1,yy-1,x-dx+3,yy+3,0x99000000);
            mark(out,pose,x+dx,yy,x+dx+2,yy+2,red);
            mark(out,pose,x-dx,yy,x-dx+2,yy+2,red);
            if ((i & 1)==0)
                mark(out,pose,x-Math.abs(dx)+1,yy+1,x+Math.abs(dx)+1,yy+2,0xCCFFB0A4);
        }
    }
    private static void mark(com.mojang.blaze3d.vertex.VertexConsumer out,org.joml.Matrix4f pose,
                             int left,int top,int right,int bottom,int color) {
        out.vertex(pose,right,bottom,0).color(color).endVertex();
        out.vertex(pose,right,top,0).color(color).endVertex();
        out.vertex(pose,left,top,0).color(color).endVertex();
        out.vertex(pose,left,bottom,0).color(color).endVertex();
    }
    /** A small edge chevron lets the player turn back manually. */
    private static void edgeDirection(GuiGraphics g,Vec3 focus) {
        var clip=handTarget(focus);
        if(clip==null||!clip.isFinite())return;
        var bearing=WorldHudProjection.waypointBearing(clip);
        if(Math.max(Math.abs(bearing.x),Math.abs(bearing.y))<.99F)return;
        int x=Math.round(g.guiWidth()*.5F+bearing.x*Math.max(0,g.guiWidth()*.5F-13));
        int y=Math.round(g.guiHeight()*.5F-bearing.y*Math.max(0,g.guiHeight()*.5F-25));
        boolean side=Math.abs(bearing.x)>=Math.abs(bearing.y);
        int sign=side?(bearing.x>0?1:-1):(bearing.y>0?-1:1);
        for(int i=0;i<5;i++)for(int branch:BRACKET_SIGNS){
            int px=x+(side?-sign*i:branch*i),py=y+(side?branch*i:-sign*i);
            g.fill(px,py,px+2,py+2,0xFFFF6B64);
        }
    }
    private static void brackets(GuiGraphics g,int x,int y,int color) {
        int r=9,l=5;
        g.drawManaged(()->{
            for(int sx:BRACKET_SIGNS)for(int sy:BRACKET_SIGNS) {
                int px=x+sx*r,py=y+sy*r;
                g.fill(Math.min(px,px-sx*l),py,Math.max(px,px-sx*l)+1,py+2,color);
                g.fill(px,Math.min(py,py-sy*l),px+2,Math.max(py,py-sy*l)+1,color);
            }
        });
    }
    static void panel(GuiGraphics g,String text,int x,int y,int color) {
        var font=Minecraft.getInstance().font;text=font.plainSubstrByWidth(text,Math.max(20,g.guiWidth()-24));
        int w=font.width(text);x=net.minecraft.util.Mth.clamp(x,w/2+6,Math.max(w/2+6,g.guiWidth()-w/2-6));
        g.fill(x-w/2-4,y-2,x+w/2+5,y+11,0xA6090B10);
        g.drawCenteredString(font,text,x,y,color);
    }
}
