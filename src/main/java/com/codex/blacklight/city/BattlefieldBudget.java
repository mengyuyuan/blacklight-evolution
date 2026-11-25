package com.codex.blacklight.city;

import java.util.WeakHashMap;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid="blacklight")
public final class BattlefieldBudget {
    private static final WeakHashMap<MinecraftServer,BattlefieldBudget> SERVERS=new WeakHashMap<>();
    private long started,delayUntil,softUntil;
    private int tick,spent,returned;
    private double average;
    private static BattlefieldBudget state(MinecraftServer s){return SERVERS.computeIfAbsent(s,k->new BattlefieldBudget());}
    @SubscribeEvent public static void begin(ServerTickEvent.Pre e){
        var b=state(e.getServer());b.started=System.nanoTime();b.tick=e.getServer().getTickCount();b.spent=b.returned=0;
    }
    @SubscribeEvent public static void finish(ServerTickEvent.Post e){
        var b=state(e.getServer());if(b.started!=0)b.sample((System.nanoTime()-b.started)/1e6,b.tick);
    }
    void sample(double ms,int now){average=average==0?ms:.875*average+.125*ms;if(ms>50){delayUntil=now+10L;softUntil=now+100L;}}
    int slots(int now){return now<delayUntil||average>=50?0:average>=36?2:8;}
    public static boolean take(MinecraftServer server){
        return take(server,1);
    }
    public static boolean take(MinecraftServer server,int amount){
        var b=state(server);
        if(b.spent+amount>b.slots(b.tick)||b.started!=0&&System.nanoTime()-b.started>42_000_000L)return false;
        b.spent+=amount;return true;
    }
    public static int remaining(MinecraftServer server){var b=state(server);return Math.max(0,b.slots(b.tick)-b.spent);}
    static int localCap(MinecraftServer server,int configured){var b=state(server);return b.tick<b.softUntil?Math.min(configured,Math.max(24,configured/2)):configured;}
    static boolean takeReturn(MinecraftServer server){var b=state(server);if(b.returned>=8)return false;b.returned++;return true;}
}
