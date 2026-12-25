package com.codex.blacklight.diagnostics;

import com.codex.blacklight.config.MultiplayerConfig;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;

/** One game server per process. Only the last completed duration is read by the local client. */
@EventBusSubscriber(modid="blacklight")
public final class TickDiagnostics {
    private static final StallWindow TICKS=new StallWindow(128);
    private static final StallSink LOG=new StallSink();
    private static long start, planNs, placeNs;
    private static int threshold, planned, placed;
    private static volatile long lastUs;
    private TickDiagnostics() {}

    public static long lastUs() { return lastUs; }
    public static void plan(long ns, int visits) { planNs+=ns; planned+=visits; }
    public static void place(long ns, int count) { placeNs+=ns; placed+=count; }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void begin(TickEvent.ServerTickEvent event) {
        if(event.phase!=TickEvent.Phase.START)return;
        threshold=MultiplayerConfig.SPEC.isLoaded()?MultiplayerConfig.SLOW_TICK_MS.get():0;
        if (threshold==0) { if(start!=0 || lastUs!=0) reset(); return; }
        planNs=placeNs=0;
        planned=placed=0;
        start=System.nanoTime();
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void end(TickEvent.ServerTickEvent event) {
        if(event.phase!=TickEvent.Phase.END)return;
        if (start==0) return;
        long now=System.nanoTime(), duration=now-start;
        start=0;
        lastUs=duration/1000;
        if(TICKS.record(now,duration,threshold))
            LOG.submit("tick us="+lastUs+TICKS.report(now)+" lairPlanUs="+planNs/1000
                    +" planSteps="+planned+" lairEditUs="+placeNs/1000+" editChecks="+placed);
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) { reset(); }
    private static void reset() {
        start=lastUs=planNs=placeNs=0;
        TICKS.reset();
    }
}
