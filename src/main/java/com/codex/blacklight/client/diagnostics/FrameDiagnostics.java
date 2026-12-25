package com.codex.blacklight.client.diagnostics;

import com.codex.blacklight.client.ClientTargetLock;
import com.codex.blacklight.client.ShaderPackCompat;
import com.codex.blacklight.config.PassiveHudConfig;
import com.codex.blacklight.diagnostics.StallSink;
import com.codex.blacklight.diagnostics.StallWindow;
import com.codex.blacklight.diagnostics.TickDiagnostics;
import com.codex.blacklight.movement.GlideWindow;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;

/** Count the interval between two presented game frames, including input and waits outside draw.
 * Do not enumerate entities or use a filesystem/management call on the hot path. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class FrameDiagnostics {
    private static final StallWindow FRAMES=new StallWindow(2048);
    private static final StallSink LOG=new StallSink();
    private static Object level;
    private static long last, begin, sceneNs, keyNs, candidatesNs, geometryNs, validationNs, vehicleNs;
    private static int drawn, candidates, rays, vehicles;
    private static long pressedAt, markerNs;
    private static int waitingFor=-1;
    private FrameDiagnostics() {}

    public static void lock(long start,long gather,long geometry,long validation,int count,int checked) {
        keyNs+=System.nanoTime()-start;
        waitingFor=ClientTargetLock.requestedId();
        pressedAt=start;
        markerNs=0;
        candidatesNs+=gather;
        geometryNs+=geometry;
        validationNs+=validation;
        candidates+=count;
        rays+=checked;
    }
    // Time to the first HUD marker for this exact target, including the wait for the next frame.
    public static void marker(int id){
        if(waitingFor<0 || id!=waitingFor)return;
        long delay=System.nanoTime()-pressedAt;
        if(delay>0 && delay<=2_000_000_000L)markerNs=delay;
        waitingFor=-1;
    }
    public static void scene(int actors, long duration) {
        drawn+=actors;
        sceneNs+=duration;
    }
    public static void vehicle(long duration) { vehicles++; vehicleNs+=duration; }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void begin(TickEvent.RenderTickEvent event) {
        if(event.phase!=TickEvent.Phase.START)return;
        begin=System.nanoTime();
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void end(TickEvent.RenderTickEvent event) {
        if(event.phase!=TickEvent.Phase.END)return;
        var mc=Minecraft.getInstance();
        int threshold=PassiveHudConfig.SPEC.isLoaded()?PassiveHudConfig.SLOW_FRAME_MS.get():0;
        if(threshold==0 || mc.level==null || mc.player==null) {
            reset();
            return;
        }
        if(mc.isPaused() || mc.screen!=null || mc.getOverlay()!=null || !mc.isWindowActive()) {
            last=0;
            waitingFor=-1;
            FRAMES.pause();
            clearFrame();
            return;
        }
        long now=System.nanoTime();
        if(level!=mc.level){
            reset();
            level=mc.level;
        }
        long duration=last==0 ? 0 : now-last;
        last=now;
        if(FRAMES.record(now,duration,threshold,keyNs>0 || markerNs>0)){
            var player=mc.player;
            var wings=ModAttachments.peekData(player,ModAttachments.WING_FLIGHT,null);
            int powers=ModAttachments.peekData(player,ModAttachments.UTILITY_POWERS,0);
            long until=ModAttachments.peekData(player,ModAttachments.GLIDE_UNTIL,0L);
            LOG.submit("frame us="+duration/1000+FRAMES.report(now)+" drawUs="+(begin==0?0:(now-begin)/1000)
                    +" sceneUs="+sceneNs/1000+" blDraws="+drawn+" vehicles="+vehicles+" vehicleUs="+vehicleNs/1000
                    +" camera="+mc.options.getCameraType()+" shaders="+ShaderPackCompat.active()
                    +" gliding="+GlideWindow.active(until,mc.level.getGameTime())+" flying="+(wings!=null&&wings.flying())
                    +" armor="+((powers&PowerForm.ARMOR.bit())!=0)+" shield="+((powers&PowerForm.SHIELD.bit())!=0)
                    +" locked="+(ClientTargetLock.requestedId()>=0)+" lockUs="+keyNs/1000
                    +" gatherUs="+candidatesNs/1000+" geometryUs="+geometryNs/1000
                    +" validateUs="+validationNs/1000+" firstMarkerUs="+markerNs/1000+" candidates="+candidates+" aircraftRays="+rays
                    +" localTickUs="+TickDiagnostics.lastUs());
        }
        clearFrame();
    }

    private static void clearFrame(){
        begin=sceneNs=keyNs=candidatesNs=geometryNs=validationNs=vehicleNs=markerNs=0;
        drawn=candidates=rays=vehicles=0;
    }
    private static void reset(){
        level=null; last=0; waitingFor=-1;
        FRAMES.reset();
        clearFrame();
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event){reset();}
}
