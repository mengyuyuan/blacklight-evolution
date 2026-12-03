package com.codex.blacklight.combat;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Prototype's slowMotion/small after a full-charge hit: a short half-speed window once the
 * contact freeze ends. Singleplayer only, since a server tick rate is shared by every player.
 * A tick rate the user set themselves is never touched.
 */
@EventBusSubscriber(modid="blacklight")
public final class HeavySlowMotion {
    private static final float NORMAL=20F,SLOW=10F;
    private static int delay=-1,remaining;
    private static boolean slowed;
    private static Object owner;
    interface RateAccess {
        float tickrate();
        boolean isSprinting();
        boolean isFrozen();
        void setTickRate(float rate);
    }
    private HeavySlowMotion(){}
    public static void trigger(ServerPlayer p,int afterTicks){
        if(p==null||p.server==null)return;
        var server=p.server;
        if(!server.isSingleplayer()||server.isPublished()||server.getPlayerCount()!=1)return;
        var rates=server.tickRateManager();
        trigger(server,new RateAccess(){
            @Override public float tickrate(){return rates.tickrate();}
            @Override public boolean isSprinting(){return rates.isSprinting();}
            @Override public boolean isFrozen(){return rates.isFrozen();}
            @Override public void setTickRate(float rate){rates.setTickRate(rate);}
        },afterTicks);
    }
    static void trigger(Object server,RateAccess rates,int afterTicks){
        if(owner==server&&slowed){remaining=Math.max(remaining,5);return;}
        if(owner==null&&(rates.tickrate()!=NORMAL||rates.isSprinting()||rates.isFrozen()))return;
        owner=server;delay=Math.max(0,afterTicks);remaining=5;
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post e){
        var server=e.getServer();
        if(owner==null||server!=owner)return;
        var rates=server.tickRateManager();
        tick(server,new RateAccess(){
            @Override public float tickrate(){return rates.tickrate();}
            @Override public boolean isSprinting(){return rates.isSprinting();}
            @Override public boolean isFrozen(){return rates.isFrozen();}
            @Override public void setTickRate(float rate){rates.setTickRate(rate);}
        });
    }
    static void tick(Object server,RateAccess rates){
        if(owner==null||server!=owner)return;
        if(delay>0){delay--;return;}
        if(delay==0){
            delay=-1;
            if(!slowed){
                if(rates.tickrate()==NORMAL&&!rates.isSprinting()){rates.setTickRate(SLOW);slowed=true;}
                else{restore(rates);return;}
            }
        }
        if(--remaining<=0)restore(rates);
    }
    private static void restore(RateAccess rates){
        if(owner!=null&&slowed&&rates.tickrate()==SLOW)rates.setTickRate(NORMAL);
        slowed=false;owner=null;delay=-1;remaining=0;
    }
    @SubscribeEvent public static void stopping(ServerStoppingEvent e){
        if(e.getServer()==owner){
            var rates=e.getServer().tickRateManager();
            restore(new RateAccess(){
                @Override public float tickrate(){return rates.tickrate();}
                @Override public boolean isSprinting(){return rates.isSprinting();}
                @Override public boolean isFrozen(){return rates.isFrozen();}
                @Override public void setTickRate(float rate){rates.setTickRate(rate);}
            });
        }
    }
}
