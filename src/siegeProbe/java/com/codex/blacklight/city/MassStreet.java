package com.codex.blacklight.city;

import com.codex.blacklight.entity.*;
import com.codex.blacklight.registry.ModEntities;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

/** Second fixture in the same real client. No march sprites or summon commands in the 1,000-body case. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class MassStreet {
    static final boolean ENABLED=Boolean.getBoolean("blacklight.massStreet");
    private record Site(BlockPos pos,int block,boolean blue){}
    private static final List<Site> sites=new ArrayList<>();
    private static final Set<UUID> reds=new HashSet<>(),blues=new HashSet<>();
    private static final List<Mob> born=new ArrayList<>();
    private static final List<DistrictCampaign.Post> posts=new ArrayList<>();
    private static volatile int stage,age,peakTracked;
    private static int ageAtStart,redHits,blueHits,staged,spaced,groupsAlive,rendered,drawPeak,photoBodies;
    private static double gap;
    private static volatile boolean shot, wide;
    private static final List<Double> serverTimes=new ArrayList<>(),frameTimes=Collections.synchronizedList(new ArrayList<>());
    private static long lastFrame;
    private MassStreet(){}
    static void start(ServerLevel l,ServerPlayer p){
        if(stage!=0)return;
        var data=MilitaryCampaignData.get(l);var used=new HashSet<BlockPos>();var random=new Random(7716);
        for(int i=0;i<6;i++){
            var at=new BlockPos(1076+24*i,64,828);var depot=at.south(5);
            var c=new DistrictCampaign(depot,UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),depot);
            c.headquarters=true;c.civilianSupply=true;
            var post=new DistrictCampaign.Post(UUID.randomUUID(),at,(i&1)==1);c.posts.add(post);posts.add(post);data.lines.add(c);
            for(int j=0;j<24;j++){
                var slot=DistrictCommand.slot(at,at,depot,j);var found=space(l,used,slot,14);
                if(found==null)throw new IllegalStateException("No station space "+slot);sites.add(new Site(found,i,true));
            }
        }
        for(int i=0;i<6;i++){
            var post=posts.get(i);var cells=new ArrayList<BlockPos>();
            for(int x=-15;x<=15;x++)for(int z=-32;z<=5;z++){
                var pos=post.box.offset(x,0,z);if(!used.contains(pos)&&open(l,pos))cells.add(pos);}
            Collections.shuffle(cells,random);
            int need=i<4?143:142,count=0;
            for(var pos:cells)if(used.add(pos)){sites.add(new Site(pos,i,false));if(++count==need)break;}
            // A block can be occupied on a particular map seed. Keep this group on its own street
            // and grow the search backwards, instead of spawning inside the obstacle.
            for(int z=-1;count<need&&z>=-64;z--)for(int x=-22;count<need&&x<=22;x++){
                var pos=post.box.offset(x,0,z);if(open(l,pos)&&used.add(pos)){sites.add(new Site(pos,i,false));count++;}}
            if(count<need)throw new IllegalStateException("Not enough pavement at "+post.box+": "+count+"/"+need);
        }
        if(sites.size()!=1000)throw new IllegalStateException("Invalid fixture size "+sites.size());
        p.teleportTo(l,1136.5,111,853.5,180,60);stage=1;
    }
    private static boolean open(ServerLevel l,BlockPos p){return l.hasChunkAt(p)&&l.canSeeSky(p)&&l.getBlockState(p.below()).isSolid()&&l.isEmptyBlock(p)&&l.isEmptyBlock(p.above());}
    private static BlockPos space(ServerLevel l,Set<BlockPos> used,BlockPos p,int range){
        for(int r=0;r<=range;r++)for(int x=-r;x<=r;x++)for(int z=-r;z<=r;z++){
            var at=p.offset(x,0,z);if(open(l,at)&&used.add(at))return at;}
        return null;
    }
    static boolean tick(ServerLevel l,ServerPlayer player,double workMs){
        ++age;if(age>1800)throw new IllegalStateException("Mass fixture stalled at "+stage+"; actors="+staged+"; tracked="+peakTracked);
        if(stage==1){
            for(int n=0;n<24&&staged<sites.size();n++){
                var s=sites.get(staged++);var post=posts.get(s.block);Mob mob;
                if(s.blue){
                    var g=(post.watch?ModEntities.BLACKWATCH_SOLDIER:ModEntities.MILITARY_SOLDIER).get().create(l);
                    g.initializeNativeLoadout("street-qa");g.setAutomaticUnitJoin(false);
                    if(post.guards.isEmpty())g.setCommandRole(com.codex.blacklight.military.MilitaryRole.OFFICER);
                    post.guards.add(g.getUUID());blues.add(g.getUUID());mob=g;
                }else{mob=ModEntities.COMMON_INFECTED.get().create(l);reds.add(mob.getUUID());}
                mob.setPos(s.pos.getBottomCenter());mob.setNoAi(true);mob.setPersistenceRequired();mob.setInvulnerable(true);
                if(!l.addFreshEntity(mob))throw new IllegalStateException("Cannot admit "+s);born.add(mob);
            }
            if(staged==sites.size()){stage=2;ageAtStart=age;}
        }else if(stage==2&&age-ageAtStart>35&&wide){
            for(var m:born){m.setInvulnerable(false);m.setNoAi(false);}
            stage=3;ageAtStart=age;
        }else if(stage==3){
            int elapsed=age-ageAtStart;
            if(elapsed>10)serverTimes.add(workMs);
            if(elapsed==75)player.teleportTo(l,1137.5,108,858.5,178,47);
            if(elapsed==120||elapsed==200){
                var troops=born.stream().filter(MilitarySoldier.class::isInstance).filter(Mob::isAlive).map(MilitarySoldier.class::cast).toList();
                var gaps=troops.stream().mapToDouble(a->Math.sqrt(troops.stream().filter(b->a!=b).mapToDouble(a::distanceToSqr).min().orElse(0))).sorted().toArray();
                gap=gaps.length==0?0:gaps[gaps.length/2];spaced=(int)Arrays.stream(gaps).filter(d->d>=1.25).count();
                groupsAlive=(int)posts.stream().filter(p->p.guards.stream().filter(id->l.getEntity(id) instanceof MilitarySoldier s&&s.isAlive()&&s.districtSlot()!=null).count()>=3).count();
            }
            if(elapsed>=230&&shot){
                try{
                    Path dir=Minecraft.getInstance().gameDirectory.toPath();
                    String r=String.format(Locale.ROOT,"realAtOpening=%d military=%d infected=%d trackedPeak=%d drawnPeak=%d drawnInBattlePhoto=%d posts=%d activeSlotGroups=%d spacedSurvivors=%d medianNearestAllyBlocks=%.2f infectedHits=%d militaryHits=%d battleTicks=%d%n",
                            staged,blues.size(),reds.size(),peakTracked,drawPeak,photoBodies,posts.size(),groupsAlive,spaced,gap,redHits,blueHits,elapsed);
                    var frames=List.copyOf(frameTimes);
                    Files.writeString(dir.resolve("mass-result.txt"),r+"clientFrameMs "+stats(frames)+"\nserverWorkMs "+stats(serverTimes)+"\n");
                    Files.write(dir.resolve("mass-frames.csv"),frames.stream().map(Object::toString).toList());
                    Files.write(dir.resolve("mass-ticks.csv"),serverTimes.stream().map(Object::toString).toList());
                    if(redHits==0||blueHits==0||groupsAlive<3||spaced<35||gap<1.1)throw new IllegalStateException(r);
                    Files.writeString(dir.resolve("mass-pass.txt"),"PASS");stage=4;return true;
                }catch(java.io.IOException ex){throw new IllegalStateException(ex);}
            }
        }
        return false;
    }
    static void frame(){
        if(stage<2||stage>=4)return;var mc=Minecraft.getInstance();if(mc.level==null)return;
        if(stage==3&&age-ageAtStart>10){long now=System.nanoTime();if(lastFrame!=0)frameTimes.add((now-lastFrame)/1e6);lastFrame=now;}
        mc.options.hideGui=true;
        drawPeak=Math.max(drawPeak,rendered);
        if(stage==2||stage==3&&age%8==0){int n=0;for(var e:mc.level.entitiesForRendering())if(e.isAlive()&&(blues.contains(e.getUUID())||reds.contains(e.getUUID())))n++;
            peakTracked=Math.max(peakTracked,n);}
        String file=null;
        if(!wide&&stage==2&&age-ageAtStart>25&&peakTracked>=650&&rendered>=350){wide=true;file="mass-open.png";}
        if(!shot&&stage==3&&age-ageAtStart>=96&&redHits>0&&blueHits>0&&rendered>=220){photoBodies=rendered;shot=true;file="mass-battle.png";}
        if(file!=null)try(var im=Screenshot.takeScreenshot(mc.getMainRenderTarget())){im.writeToFile(mc.gameDirectory.toPath().resolve(file));}
        catch(java.io.IOException ex){throw new IllegalStateException(ex);}
    }
    private static String stats(List<Double> samples){
        if(samples.isEmpty())return "n=0";var values=samples.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        return String.format(Locale.ROOT,"n=%d median=%.2f p95=%.2f max=%.2f",values.length,values[values.length/2],values[(int)(values.length*.95)],values[values.length-1]);
    }
    @SubscribeEvent public static void begin(net.neoforged.neoforge.client.event.RenderFrameEvent.Pre e){if(ENABLED)rendered=0;}
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.HIGHEST)
    public static void drawn(net.neoforged.neoforge.client.event.RenderLivingEvent.Pre<?,?> e){
        if(ENABLED&&stage>=2&&(reds.contains(e.getEntity().getUUID())||blues.contains(e.getEntity().getUUID())))rendered++;
    }
    @SubscribeEvent public static void damage(LivingDamageEvent.Post e){
        if(!ENABLED||stage!=3||e.getNewDamage()<=0||e.getSource().getEntity()==null)return;
        var who=e.getSource().getEntity().getUUID();var victim=e.getEntity().getUUID();
        if(reds.contains(who)&&blues.contains(victim))redHits++;
        if(blues.contains(who)&&reds.contains(victim))blueHits++;
    }
}
