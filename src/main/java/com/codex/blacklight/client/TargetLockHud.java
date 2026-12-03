package com.codex.blacklight.client;

import com.codex.blacklight.item.GreeneTissueItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/** Explicit target feedback is native to Blacklight and follows every user-selected perspective. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class TargetLockHud {
    private record WorldFrame(Object level,long frame,Matrix4f view,Matrix4f projection,Vec3 camera,float partial) { }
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
        long distance = Math.round(mc.player.getPosition(world.partial).distanceTo(at));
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
    private static WorldFrame world;
    private static Marker marker;
    private static Object candidateLevel;
    private static int quillRadius=-1;
    private static final java.util.Map<Integer,com.codex.blacklight.entity.QuillOrgan> rootedHosts=new java.util.HashMap<>();
    private static int candidateTick=-100,readyCount;
    private static java.util.List<net.minecraft.world.entity.Mob> candidates=java.util.List.of();
    private TargetLockHud() { }
    public static Marker lastMarker(){return marker;}
    public static int readyMarkerCount(){return readyCount;}
    @SubscribeEvent public static void begin(RenderFrameEvent.Pre event){frame++;marker=null;if(Minecraft.getInstance().level==null){den=null;denLevel=null;world=null;candidateLevel=null;candidateTick=-100;candidates=java.util.List.of();rootedHosts.clear();quillRadius=-1;}}
    @SubscribeEvent public static void captureWorld(RenderLevelStageEvent event) {
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_LEVEL)return;
        var mc=Minecraft.getInstance();
        world=new WorldFrame(mc.level,frame,new Matrix4f(event.getModelViewMatrix()),new Matrix4f(event.getProjectionMatrix()),
                event.getCamera().getPosition(),event.getPartialTick().getGameTimeDeltaPartialTick(false));
    }
    /** Clip coordinates from the same world draw as this frame's first-person hand. */
    public static org.joml.Vector4f handTarget(Vec3 at){
        var w=world;
        if(w==null||w.level!=Minecraft.getInstance().level||w.frame!=frame)return null;
        var d=at.subtract(w.camera);
        var p=new org.joml.Vector4f((float)d.x,(float)d.y,(float)d.z,1);
        w.view.transform(p);
        return w.projection.transform(p);
    }
    @SubscribeEvent public static void render(RenderGuiEvent.Post event) {
        var mc=Minecraft.getInstance();var g=event.getGuiGraphics();
        readyCount=0;
        if(mc.player==null||mc.level==null||mc.options.hideGui||mc.screen!=null)return;
        drawGreeneSignal(g,mc);
        consumeMarkers(g,mc);
        squadMarks(g,mc);
        var dive=mc.player.getData(com.codex.blacklight.registry.ModAttachments.DEVASTATOR_VISUAL);
        if(dive.kind()==3&&dive.phase()==com.codex.blacklight.combat.DevastatorSystem.FLIGHT&&dive.diveAim()!=null){
            Vec3 delta=dive.diveAim().subtract(mc.player.position());
            String aim=net.minecraft.network.chat.Component.translatable("hud.blacklight.bulletdive_aim",
                    String.format(java.util.Locale.ROOT,"%.1f",Math.hypot(delta.x,delta.z))).getString();
            panel(g,aim,g.guiWidth()/2,g.guiHeight()-82,0xFFFFB297);
        }
        if(!ClientTargetLock.active())return;
        var target=ClientTargetLock.entityTarget();
        if(target==null)return;
        String name=net.minecraft.network.chat.Component.translatable(
                ClientTargetLock.pending()?"hud.blacklight.lock_pending":"hud.blacklight.lock_active").getString()
                +ClientTargetLock.selection(target).label();
        var captured=world;
        if(captured!=null&&captured.level==mc.level&&captured.frame==frame) {
            var focus=ClientTargetLock.renderedFocus(target,captured.partial);
            var eye=captured.camera;
            var point=WorldHudProjection.project(captured.view,captured.projection,eye.x,eye.y,eye.z,
                    focus.x,focus.y,focus.z,g.guiWidth(),g.guiHeight());
            marker=new Marker(target.getId(),point.x(),point.y(),point.inFront(),point.onScreen(),mc.options.getCameraType().name());
            if(point.onScreen()) {
                int x=Math.round(point.x()),y=Math.round(point.y()),color=ClientTargetLock.pending()?0xFFFFCA77:0xFFFF6B64;
                brackets(g,x,y,color);
            }
        }
        String status=name+"  "+Math.round(Math.sqrt(ClientTargetLock.selection(target).distanceSquared(mc.player)))+"m"
                +(marker==null||!marker.onScreen()?net.minecraft.network.chat.Component.translatable("hud.blacklight.lock_offscreen").getString():"");
        var shown=mc.font.plainSubstrByWidth(status,182);int statusY=g.guiHeight()-108;
        BlacklightUi.hud(g,4,statusY-4,12+Math.min(182,mc.font.width(shown)),statusY+12,BlacklightUi.RED);
        g.drawString(mc.font,shown,8,statusY,0xFFE8DDD6,false);
        if(target instanceof com.codex.blacklight.entity.MilitaryVehicle vehicle){
            int w=72,x=8,y=statusY+13;
            g.fill(x,y,x+w,y+3,0xB0202020);g.fill(x,y,x+(int)(w*Math.clamp(vehicle.health()/vehicle.maxHealth(),0,1)),y+3,0xFFFF6B64);
            g.drawString(mc.font,String.format(java.util.Locale.ROOT,"%.1f / %.0f",vehicle.health(),vehicle.maxHealth()),x+w+5,y-3,0xFFBFAEA8,false);
        } else if(target instanceof com.codex.blacklight.entity.NavalSupplyBarge barge){
            int w=72,x=8,y=statusY+13;
            g.fill(x,y,x+w,y+3,0xB0202020);g.fill(x,y,x+(int)(w*Math.clamp(barge.health()/barge.maxHealth(),0,1)),y+3,0xFF4CC6FF);
            g.drawString(mc.font,String.format(java.util.Locale.ROOT,"%.0f / %.0f",barge.health(),barge.maxHealth()),x+w+5,y-3,0xFFBFAEA8,false);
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
    private static void squadMarks(GuiGraphics g,Minecraft mc){
        var f=world;if(mc.screen!=null||f==null||f.level!=mc.level||f.frame!=frame)return;
        var ids=ClientSwarmCommands.responders(mc.player.tickCount);if(ids.isEmpty())return;
        var focus=mc.level.getEntity(ClientSwarmCommands.markedTarget());int visible=0,contact=0;
        for(int i=-1;i<ids.size();i++){
            var mob=mc.level.getEntity(i<0?ClientSwarmCommands.markedTarget():ids.get(i));
            if(!(mob instanceof net.minecraft.world.entity.Mob living)||!living.isAlive()||!mc.player.hasLineOfSight(living))continue;
            var p=mob.getPosition(f.partial).add(0,mob.getBbHeight()+.6,0);var e=f.camera;
            var point=WorldHudProjection.project(f.view,f.projection,e.x,e.y,e.z,p.x,p.y,p.z,g.guiWidth(),g.guiHeight());
            if(!point.onScreen())continue;int x=Math.round(point.x()),y=Math.round(point.y());
            if(i>=0){visible++;if(focus!=null&&living.getBoundingBox().inflate(2).intersects(focus.getBoundingBox()))contact++;}
            boolean consumeReady=ready(mc,living);
            boolean lockedTarget=ClientTargetLock.active()&&ClientTargetLock.entityTarget()==living;
            if(i<0&&(consumeReady||lockedTarget)){x+=13;y-=6;}
            else if(i>=0&&(consumeReady||lockedTarget)){y-=8;}
            int color=i<0?0xFFFF8068:0xFF8DE8C9;
            for(int k=-4;k<=4;k++){int yy=y-Math.abs(k);g.fill(x+k,yy-1,x+k+1,yy+3,0xBC161816);g.fill(x+k,yy,x+k+1,yy+2,color);}
            if(i<0)g.fill(x-1,y-9,x+2,y-5,color);
        }
        var label=net.minecraft.network.chat.Component.translatable("desk.blacklight.contact_report",ids.size(),visible,contact);
        int width=mc.font.width(label),left=(g.guiWidth()-width)/2,top=g.guiHeight()-60;
        g.fill(left-4,top-3,left+width+4,top+10,0xbe17282a);g.drawString(mc.font,label,left,top,0xffa5e1cb,false);
    }
    private static boolean ready(Minecraft mc,net.minecraft.world.entity.Mob mob){return mob.isAlive()&&!mob.isRemoved()&&com.codex.blacklight.combat.ConsumeSystem.eligible(mob)&&(com.codex.blacklight.power.BiomassSystem.active(mc.player)?com.codex.blacklight.power.BiomassSystem.healthReady(mc.player,mob):com.codex.blacklight.combat.ConsumeSystem.healthReady(mc.player,mob));}
    private static void consumeMarkers(GuiGraphics g,Minecraft mc){
        var state=mc.player.getData(com.codex.blacklight.registry.ModAttachments.PLAYER_STATE);var captured=world;
        if(mc.screen!=null||!state.isInfected()||!state.isPrototypeMode()||captured==null||captured.level!=mc.level||captured.frame!=frame)return;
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
            quillRadius=radius;rootedHosts.clear();
            if(radius>=0){
                for(var root:mc.level.getEntitiesOfClass(com.codex.blacklight.entity.QuillOrgan.class,mc.player.getBoundingBox().inflate(radius+4),
                        q->q.phase()==com.codex.blacklight.entity.QuillOrgan.ROOT && q.actor()==mc.player.getId()))
                    rootedHosts.put(root.hostId(),root);
                candidates=rootedHosts.keySet().stream().map(id->mc.level.getEntity(id))
                        .filter(net.minecraft.world.entity.Mob.class::isInstance).map(net.minecraft.world.entity.Mob.class::cast).toList();
            } else candidates=mc.level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class,mc.player.getBoundingBox().inflate(16),mob->ready(mc,mob)&&mc.player.hasLineOfSight(mob)).stream()
                    .sorted(java.util.Comparator.comparingDouble(mc.player::distanceToSqr)).limit(8).toList();
        }
        for(var mob:candidates){
            if(!ready(mc,mob)||(radius>=0 ? !canRecall(mc,mob) : mc.player.distanceToSqr(mob)>16*16))continue;
            var p=mob.getPosition(captured.partial).add(0,mob.getBbHeight()+.35,0);var eye=captured.camera;
            var screen=WorldHudProjection.project(captured.view,captured.projection,eye.x,eye.y,eye.z,p.x,p.y,p.z,g.guiWidth(),g.guiHeight());
            if(!screen.onScreen())continue;readyCount++;int x=Math.round(screen.x()),y=Math.round(screen.y());
            int pulse=205+(int)(35*Math.sin((mc.level.getGameTime()+captured.partial)*.16)),red=pulse<<24|0xFF5650;
            int[] twist={-3,-4,-2,2,4,3};
            for(int i=0;i<twist.length;i++){
                int yy=y-6+i*2,dx=twist[i];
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
        for(int sx:new int[]{-1,1})for(int sy:new int[]{-1,1}) {
            int px=x+sx*r,py=y+sy*r;
            g.fill(Math.min(px,px-sx*l),py,Math.max(px,px-sx*l)+1,py+2,color);
            g.fill(px,Math.min(py,py-sy*l),px+2,Math.max(py,py-sy*l)+1,color);
        }
    }
    private static void panel(GuiGraphics g,String text,int x,int y,int color) {
        var font=Minecraft.getInstance().font;text=font.plainSubstrByWidth(text,Math.max(20,g.guiWidth()-24));
        int w=font.width(text);x=Math.clamp(x,w/2+6,Math.max(w/2+6,g.guiWidth()-w/2-6));
        g.fill(x-w/2-4,y-2,x+w/2+5,y+11,0xA6090B10);
        g.drawCenteredString(font,text,x,y,color);
    }
}
