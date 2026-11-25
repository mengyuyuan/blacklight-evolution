package com.codex.blacklight.city;

import java.nio.file.*;
import java.util.Arrays;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** One wall-clock hour in a disposable survival sandbox. Count slow frames even during map handoffs. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class SandboxSoak {
    static final boolean ON=Boolean.getBoolean("blacklight.sandboxSoak");
    private static volatile long start,requested,latency;private static volatile int ticks,peak,ledger,vehicles,specials,entered,colonies,orders;
    private static int rendered;private static volatile int streets;private static final java.util.Set<Long> visited=new java.util.HashSet<>();
    private static long inSandbox,lastObserved;private static boolean inside;
    private static long pre,lastFrame;private static int minute=-1,reentry;private static boolean joined,done;
    private static final boolean MIX=Boolean.getBoolean("blacklight.mixedSoak");
    private static final java.util.List<UUID> loadActors=new java.util.ArrayList<>();
    private static volatile int mixedSamples,nearMixedSamples;
    private static final long[] frames=new long[2002],work=new long[2002];private static double maxFrame,maxTick;
    private static void add(long[] h,double ms){h[Math.min(2001,(int)ms)]++;}
    private static int p95(long[] h){long goal=(Arrays.stream(h).sum()*95+99)/100,total=0;for(int i=0;i<h.length;i++)if((total+=h[i])>=goal)return i;return 2001;}
    @SubscribeEvent public static void frame(RenderFrameEvent.Post e){if(!ON||start==0)return;long now=System.nanoTime();if(lastFrame!=0){double ms=(now-lastFrame)/1e6;add(frames,ms);maxFrame=Math.max(ms,maxFrame);}lastFrame=now;}
    @SubscribeEvent public static void before(ServerTickEvent.Pre e){if(ON)pre=System.nanoTime();}
    @SubscribeEvent public static void after(ServerTickEvent.Post e){
        if(!ON||start==0)return;double ms=(System.nanoTime()-pre)/1e6;add(work,ms);maxTick=Math.max(maxTick,ms);ticks++;
        if(ticks%100!=0)return;var l=e.getServer().getLevel(CrisisDistrict.SANDBOX);if(l==null)return;
        for(var p:l.players())if(p.isAlive()&&!p.isSpectator())visited.add(CrisisDistrict.sector(p.blockPosition()));streets=visited.size();
        int n=0,v=0,s=0;for(var actor:l.getAllEntities()){n++;if(actor instanceof com.codex.blacklight.entity.MilitaryVehicle)v++;
            if(actor instanceof com.codex.blacklight.entity.HiveVariant||actor instanceof com.codex.blacklight.entity.BlacklightMutant)s++;}
        peak=Math.max(peak,n);vehicles=Math.max(vehicles,v);specials=Math.max(specials,s);
        if(v>0&&s>0&&!l.players().isEmpty()){mixedSamples++;if(l.players().stream().anyMatch(p->{var area=p.getBoundingBox().inflate(80);return !l.getEntitiesOfClass(com.codex.blacklight.entity.MilitaryVehicle.class,area,a->a.isAlive()).isEmpty()&&!l.getEntitiesOfClass(com.codex.blacklight.entity.HiveVariant.class,area,a->a.isAlive()).isEmpty();}))nearMixedSamples++;}
        var d=MilitaryCampaignData.get(l);ledger=Math.max(ledger,d.hordes.values().stream().mapToInt(StrategicHorde::living).sum());
        colonies=Math.max(colonies,(int)com.codex.blacklight.infection.BuildingInfectionData.get(l).activeColonies());
        orders=Math.max(orders,(int)d.hordes.values().stream().filter(a->a.wild).flatMap(a->a.wings().stream()).filter(w->w.operation!=null||!w.archive.isEmpty()).count());
    }
    static boolean client(Minecraft mc,Path dir)throws Exception{
        if(done)return true;rendered=Math.max(rendered,com.codex.blacklight.client.HordeVista.drawn());
        if(!joined){joined=true;var server=mc.getSingleplayerServer();UUID id=mc.player.getUUID();server.execute(()->{
            var p=server.getPlayerList().getPlayer(id);p.setGameMode(GameType.SURVIVAL);
            CrisisDistrict.enter(p,false,5);
        });return false;}
        long now=System.nanoTime();boolean present=mc.player.level().dimension()==CrisisDistrict.SANDBOX&&!mc.player.isDeadOrDying();
        if(present&&inside)inSandbox+=now-lastObserved;inside=present;lastObserved=now;
        if(mc.player.isDeadOrDying()){mc.player.respawn();return false;}
        if(mc.player.level().dimension()!=CrisisDistrict.SANDBOX){
            if(++reentry%100==0){var server=mc.getSingleplayerServer();var id=mc.player.getUUID();server.execute(()->{var p=server.getPlayerList().getPlayer(id);if(p!=null&&p.isAlive()&&p.level().dimension()!=CrisisDistrict.SANDBOX)CrisisDistrict.resume(p);});}
            return false;
        }
        if(start==0){start=System.nanoTime();mc.options.pauseOnLostFocus=false;
            Files.writeString(dir.resolve("soak.csv"),"minute,serverTicks,frames,p95FrameMs,maxFrameMs,p95TickMs,maxTickMs,peakEntities,peakVehicles,peakSpecial,serverQueueMs,worldBytes,peakLedger,drawnRanks,naturalColonies,wildWings,visitedSectors,wallSeconds,mixedSamples,nearMixedSamples\n");}
        int m=(int)(inSandbox/60_000_000_000L);
        if(m!=minute){minute=m;long bytes;try(var paths=Files.walk(dir.resolve("saves"))){bytes=paths.filter(Files::isRegularFile).mapToLong(p->p.toFile().length()).sum();}
            Files.writeString(dir.resolve("soak.csv"),m+","+ticks+","+Arrays.stream(frames).sum()+","+p95(frames)+","+maxFrame+","+p95(work)+","+maxTick+","+peak+","+vehicles+","+specials+","+latency/1e6+","+bytes+","+ledger+","+rendered+","+colonies+","+orders+","+streets+","+(now-start)/1_000_000_000L+","+mixedSamples+","+nearMixedSamples+"\n",StandardOpenOption.APPEND);
            if(m>=60){String result="60 minutes in sandbox; sectors="+streets+", vehicles="+vehicles+", specials="+specials+", travel requests="+entered+", fixtureUUIDs="+loadActors+", mixedSamples="+mixedSamples+", nearMixedSamples="+nearMixedSamples;Files.writeString(dir.resolve("siege-result.txt"),result);if(streets>=2&&vehicles>0&&specials>0&&(!MIX||nearMixedSamples>=6))Files.writeString(dir.resolve("siege-pass.txt"),result);done=true;return true;}
            var server=mc.getSingleplayerServer();UUID id=mc.player.getUUID();requested=System.nanoTime();
            server.execute(()->{latency=System.nanoTime()-requested;var p=server.getPlayerList().getPlayer(id);if(p==null)return;
                if(MIX&&m%8==1&&loadActors.size()<4){
                    // Bounded benchmark population, distinct from survival progression. No respawning
                    // a lost load actor, and no change to its AI, health or battlefield budget.
                    var l=p.serverLevel();for(var stand:SwarmFieldBattle.ground(l,p.blockPosition().south(14))){
                        if(loadActors.size()==4)break;
                        var actor=switch(loadActors.size()){case 0->com.codex.blacklight.registry.ModEntities.MILITARY_TRUCK.get().create(l);case 1->com.codex.blacklight.registry.ModEntities.SPINE_BEAST.get().create(l);case 2->com.codex.blacklight.registry.ModEntities.LURKER.get().create(l);default->com.codex.blacklight.registry.ModEntities.RELAY_HOST.get().create(l);};
                        if(actor==null)continue;actor.setPos(stand.getBottomCenter());if(!l.noCollision(actor)||!l.getEntities(actor,actor.getBoundingBox()).isEmpty())continue;
                        if(l.addFreshEntity(actor))loadActors.add(actor.getUUID());
                    }
                }
                if(m%4==0){var at=new BlockPos(m%8==0?1280:1024,64,m%8==0?960:860);if(CityTravel.travel(p,CrisisDistrict.SANDBOX,at,"crisis.blacklight.welcome")!=0)entered++;}
                if(m%4==1)CrisisDistrict.selectStage(p,5);});
        }
        return false;
    }
}
