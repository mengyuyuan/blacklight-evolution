package com.codex.blacklight.city;

import com.codex.blacklight.entity.*;
import com.codex.blacklight.network.SwarmCampaignRequestPayload;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.swarm.SwarmController;
import com.codex.blacklight.swarm.SwarmRoster;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.*;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static com.codex.blacklight.network.SwarmCampaignRequestPayload.Action.*;

/** Optional graphical QA: actual client frames and server work time, no sleep in the simulation. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class SiegeProbe {
    private static final BlockPos AT=Boolean.getBoolean("blacklight.deskProbe")?DeskScene.AT:new BlockPos(1136,64,816);
    private static final int NEVER=0,LOAD=1,NEAR=2,AWAY=3,BACK=4,DONE=5,EDGE=6;
    private static final boolean ENABLED=Boolean.getBoolean("blacklight.siegeProbe");
    private static final boolean FILE=Boolean.getBoolean("blacklight.personnelProbe");
    private static int fileFrames;
    private static volatile int phase,age,field,peak,redHits,blueHits,peakAdded,roundTrip;
    private static volatile boolean landed,unloaded;
    private static volatile String failure;
    private static boolean creating,requested,shot,finished;
    private static int bluePeak,samples,awayTicks,initialContact,backTicks;
    private static long tickStart,lastFrame;
    private static int tickPhase,renderPhase;
    private static final List<Double> serverTimes=new ArrayList<>(),frameTimes=new ArrayList<>(),transitionTimes=new ArrayList<>();
    private static final Set<UUID> blue=new HashSet<>(),knownRed=new HashSet<>();
    private static UUID owner,elite;
    private static UUID firstVehicle;
    private static int mountedPeak,peakRanksAndGarrison;
    private static int edgeTicks;
    private static Set<UUID> firstCrew=Set.of();
    private static int firstAmmo=-1,lastNearAmmo=-1,parkedAmmo=-1,returnedAmmo=-1;
    private static boolean gunFired,crewReturned;
    private static int vistaPeak,streetShotCount,formationSlots,spacedPeak;
    private static boolean formationShot;
    private static DistrictCampaign line;
    private static DistrictCampaign.Post post;
    private static TheaterArmy army;
    private static StrategicHorde wave;
    private static Path directory;
    private static net.minecraft.client.gui.screens.Screen lastLoadScreen;

    @SubscribeEvent public static void client(ClientTickEvent.Post event){
        if(!ENABLED||finished)return;var mc=Minecraft.getInstance();directory=mc.gameDirectory.toPath();
        try{
            if(failure!=null)throw new IllegalStateException(failure);
            if(!creating && mc.screen instanceof AccessibilityOnboardingScreen screen){screen.onClose();return;}
            if(!creating && mc.screen instanceof TitleScreen){creating=true;
                mc.options.pauseOnLostFocus=false;
                if(SurvivalJourney.ON){
                    if(System.getProperty("blacklight.reviewDesktop")==null)throw new AssertionError("isolated desktop required");
                    CommandUiReview.verifyDesktop(mc);var w=mc.getWindow();
                    if(!w.isFullscreen()){w.setPreferredFullscreenVideoMode(java.util.Optional.of(w.findBestMonitor().getCurrentMode()));w.toggleFullScreen();mc.resizeDisplay();}
                }
                boolean survival=SandboxSoak.ON||SurvivalJourney.ON;
                String survivalWorld=System.getProperty("blacklight.survivalWorldName","Siege11");
                if(SurvivalJourney.ON&&Files.exists(directory.resolve("saves").resolve(survivalWorld).resolve("level.dat"))){SurvivalJourney.selectedExistingWorld();mc.createWorldOpenFlows().openWorld(survivalWorld,()->mc.stop());return;}
                var worldOptions=survival?WorldOptions.defaultWithRandomSeed().withBonusChest(false):new WorldOptions(7716L,true,false);
                if(SurvivalJourney.ON)SurvivalJourney.createdFreshWorld();
                mc.createWorldOpenFlows().createFreshLevel(survival?survivalWorld:"Siege11",new LevelSettings(survival?survivalWorld:"Siege11",survival?GameType.SURVIVAL:GameType.CREATIVE,false,Difficulty.NORMAL,!survival,new GameRules(),WorldDataConfiguration.DEFAULT),
                        worldOptions,regs->regs.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(survival?WorldPresets.NORMAL:WorldPresets.FLAT).value().createWorldDimensions(),mc.screen);return;}
               if(mc.player==null||mc.getSingleplayerServer()==null){
                   if(SurvivalJourney.ON&&creating&&mc.screen!=null&&mc.screen!=lastLoadScreen){
                       lastLoadScreen=mc.screen;
                       Files.writeString(directory.resolve("journey-load.txt"),mc.screen.getClass().getName()+" "+mc.screen.getTitle().getString()+"\n",java.nio.file.StandardOpenOption.CREATE,java.nio.file.StandardOpenOption.APPEND);
                       if(mc.screen instanceof net.minecraft.client.gui.screens.BackupConfirmScreen screen&&Files.isRegularFile(directory.resolve("journey-parent.json"))){
                           var backup=net.minecraft.network.chat.Component.translatable("selectWorld.backupJoinConfirmButton").getString();
                           for(var widget:screen.children())if(widget instanceof net.minecraft.client.gui.components.Button b&&b.active&&b.visible&&b.getMessage().getString().equals(backup)){b.onPress();break;}
                       }
                   }
                   return;
               }
               if(SurvivalJourney.ON){if(SurvivalJourney.tick(mc,directory)){finished=true;mc.stop();}return;}
               if(SandboxSoak.ON){if(SandboxSoak.client(mc,directory)){finished=true;mc.stop();}return;}
              if(Boolean.getBoolean("blacklight.commandUiReview")){if(CommandUiReview.tick(mc,directory)){finished=true;mc.stop();}return;}
              if(Boolean.getBoolean("blacklight.visualReview")){if(VisualReviewProbe.tick(mc,directory)){finished=true;mc.stop();}return;}
              if(Boolean.getBoolean("blacklight.crisisReview")){if(CrisisReview.tick(mc,directory)){finished=true;mc.stop();}return;}
              if(Boolean.getBoolean("blacklight.ordnanceReview")){if(OrdnanceReview.tick(mc,directory)){finished=true;mc.stop();}return;}
              if(Boolean.getBoolean("blacklight.gearReview")){if(GearReview.tick(mc,directory)){finished=true;mc.stop();}return;}
              if(Boolean.getBoolean("blacklight.pilotReview")){if(PilotReview.tick(mc,directory)){finished=true;mc.stop();}return;}
              if(Boolean.getBoolean("blacklight.hullReview")){if(HullReview.tick(mc,directory)){finished=true;mc.stop();}return;}
             if(WorksiteReview.ON){if(WorksiteReview.tick(mc,directory)){finished=true;mc.stop();}return;}
             if(System.getProperty("blacklight.serviceReview")!=null){if(ServiceReview.tick(mc,directory)){finished=true;mc.stop();}return;}
             if(Boolean.getBoolean("blacklight.fieldTrial")){if(FieldTrial.tick(mc,directory)){finished=true;mc.stop();}return;}
             if(Boolean.getBoolean("blacklight.harborGallery")){if(HarborGallery.tick(mc,directory)){finished=true;mc.stop();}return;}
            if(FILE&&mc.screen instanceof com.codex.blacklight.client.SoldierFileScreen&&fileFrames>=3){
                Files.writeString(directory.resolve("file-pass.txt"),"PASS");finished=true;mc.stop();return;}
            if(phase==NEAR||phase==BACK)mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            if(!requested&&mc.screen==null){
                requested=true;owner=mc.player.getUUID();var server=mc.getSingleplayerServer();
                server.execute(()->{var l=server.getLevel(CityTravel.CITY);var p=server.getPlayerList().getPlayer(owner);
                    p.setGameMode(GameType.CREATIVE);p.getAbilities().flying=true;p.onUpdateAbilities();
                    p.teleportTo(l,AT.getX()+.5,AT.getY()+15,AT.getZ()+22.5,180,36);phase=LOAD;});
            }
            if(DeskScene.ENABLED&&phase==NEAR){if(DeskScene.client(mc,directory)){finished=true;mc.stop();}return;}
            if(FutianWorksScene.ENABLED&&phase==NEAR){if(FutianWorksScene.client(mc,directory)){finished=true;mc.stop();}return;}
            if(phase==DONE){
                if(MassStreet.ENABLED){finished=true;mc.stop();return;}
                var result=new ArrayList<String>();result.add("viewport="+mc.getWindow().getWidth()+"x"+mc.getWindow().getHeight());
                result.add("initialStrategic=1000000; faction="+(post.watch?"blackwatch":"military")+"; baselineCorps="+army.establishment+"; fieldLimit="+MilitaryCampaignConfig.STRATEGIC_BATTLEFIELD_LIMIT.get());
                result.add("peakPhysicalRanks="+peak+"; peakNewRanksInTick="+peakAdded+"; observedMilitary="+bluePeak+"; originalEliteLanded="+landed);
                result.add("infectedDamageEvents="+redHits+"; militaryDamageEvents="+blueHits+"; warehouseFortifications="+army.works.size());
                result.add("firstVehicle="+firstVehicle+"; seatedCrewPeak="+mountedPeak+"; physicalRanksPlusPostGuardsPeak="+peakRanksAndGarrison);
                result.add("drawnMarchingPeak="+vistaPeak+"; screenshotMarching="+streetShotCount+"; distinctFormationSlots="+formationSlots+"; guardsOnDistinctSlotsPeak="+spacedPeak);
                result.add("crew="+new TreeSet<>(firstCrew)+"; gunFired="+gunFired+"; firstAmmo="+firstAmmo+"; lastNearAmmo="+lastNearAmmo+
                        "; parkedAmmo="+parkedAmmo+"; firstReturnAmmo="+returnedAmmo+"; originalCrewReturned="+crewReturned);
                result.add("unloadedTarget="+unloaded+"; awayTicks="+awayTicks+"; nearReturnTicks="+backTicks+"; handoffs="+roundTrip);
                result.add("strategicLiving="+wave.living()+"; strategicLost="+wave.losses+"; theaterLiving="+army.living()+"; theaterLost="+army.fallen);
                result.add("clientFrameMs "+stats(frameTimes));result.add("serverWorkMs "+stats(serverTimes));result.add("handoffFrameMs "+stats(transitionTimes));
                Files.write(directory.resolve("siege-result.txt"),result);Files.write(directory.resolve("siege-frames.csv"),frameTimes.stream().map(Object::toString).toList());
                Files.write(directory.resolve("siege-ticks.csv"),serverTimes.stream().map(Object::toString).toList());
                check(frameTimes.size()>150&&serverTimes.size()>500&&peak>=8&&landed&&peakAdded<=8&&peak<=96
                        &&redHits>0&&blueHits>0&&unloaded&&roundTrip==1&&army.works.size()>0&&gunFired&&mountedPeak==2&&crewReturned
                        &&firstAmmo>=lastNearAmmo&&lastNearAmmo>=parkedAmmo&&parkedAmmo>=returnedAmmo&&returnedAmmo>=0
                        &&streetShotCount>=200&&formationSlots>=8&&spacedPeak>=5,"missing gameplay evidence "+result);
                Files.writeString(directory.resolve("siege-pass.txt"),"PASS");finished=true;mc.stop();
            }
        }catch(Throwable e){finished=true;try{Files.writeString(directory.resolve("siege-failure.txt"),e.toString());}catch(Exception ignored){}e.printStackTrace();mc.stop();}
    }
    private static String stats(List<Double> samples){
        if(samples.isEmpty())return "n=0";var s=samples.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        return String.format(Locale.ROOT,"n=%d median=%.2f p95=%.2f p99=%.2f max=%.2f",s.length,s[s.length/2],s[(int)(s.length*.95)],s[(int)(s.length*.99)],s[s.length-1]);
    }
    @SubscribeEvent public static void frame(RenderFrameEvent.Post event){
        if(!ENABLED||finished||DeskScene.ENABLED||FutianWorksScene.ENABLED)return;long now=System.nanoTime();int stage=phase;
        if(FILE){
            if(Minecraft.getInstance().screen instanceof com.codex.blacklight.client.SoldierFileScreen&&++fileFrames==3)
                try(var im=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){im.writeToFile(directory.resolve("soldier-file.png"));}
                catch(Exception ex){failure=ex.toString();}
            return;
        }
        if(MassStreet.ENABLED){MassStreet.frame();return;}
        if(lastFrame!=0&&renderPhase==stage){
            double dt=(now-lastFrame)/1e6;
            if((stage==NEAR&&age>120||stage==BACK&&backTicks>80)&&field>0)frameTimes.add(dt);
            if(stage==EDGE||stage==AWAY||stage==BACK&&backTicks<=80)transitionTimes.add(dt);
        }
        lastFrame=now;renderPhase=stage;
        int drawn=com.codex.blacklight.client.HordeVista.drawn();vistaPeak=Math.max(vistaPeak,drawn);
        if(!shot&&(stage==NEAR&&age>180||stage==BACK&&backTicks>80)&&field>0&&drawn>=200){
            streetShotCount=drawn;
            shot=true;try(var image=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
                image.writeToFile(directory.resolve("siege-near.png"));
            }catch(Exception e){failure=e.toString();}
        }
        if(!formationShot&&stage==BACK&&backTicks>160&&field>4&&drawn>=100){
            formationShot=true;try(var image=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
                image.writeToFile(directory.resolve("siege-formation.png"));
            }catch(Exception e){failure=e.toString();}
        }
    }
    @SubscribeEvent public static void hit(LivingDamageEvent.Post e){
        if(!ENABLED||phase!=NEAR&&phase!=BACK||e.getNewDamage()<=0)return;
        if(e.getEntity() instanceof MilitarySoldier && e.getSource().getEntity() instanceof Mob m && !(m instanceof MilitarySoldier))redHits++;
        if((e.getEntity() instanceof BlacklightCommonInfected||e.getEntity() instanceof ChoirMind)&&e.getSource().getEntity() instanceof MilitarySoldier)blueHits++;
    }
    @SubscribeEvent public static void start(ServerTickEvent.Pre e){if(ENABLED){tickStart=System.nanoTime();tickPhase=phase;}}
    @SubscribeEvent public static void server(ServerTickEvent.Post e){
        if(!ENABLED||phase==NEVER||phase==DONE||failure!=null)return;
        try{
            var l=e.getServer().getLevel(CityTravel.CITY);var p=e.getServer().getPlayerList().getPlayer(owner);if(l==null||p==null)return;
             if(phase==LOAD){if(++samples>1600)throw new IllegalStateException("City did not start ticking");
                 if(DeskScene.ENABLED){if(samples>40&&SwarmCampaignSystem.returnPositionLoaded(l,AT)){DeskScene.start(l,p);phase=NEAR;}return;}
                 if(FutianWorksScene.ENABLED){if(samples>40&&SwarmCampaignSystem.returnPositionLoaded(l,AT)){FutianWorksScene.start(l,p,AT);phase=NEAR;}return;}
                 if(FILE){if(samples==60){
                     var s=ModEntities.BLACKWATCH_TEAM_LEADER.get().create(l);s.setPos(p.position().add(0,0,2));
                     s.setNoGravity(true);s.setPersistenceRequired();s.initializeNativeLoadout("personnel-qa");l.addFreshEntity(s);
                     p.setShiftKeyDown(true);p.interactOn(s,net.minecraft.world.InteractionHand.MAIN_HAND);p.setShiftKeyDown(false);
                 }return;}
                 if(MassStreet.ENABLED){
                     if(samples>50&&SwarmCampaignSystem.returnPositionLoaded(l,AT.offset(-72,0,16))&&SwarmCampaignSystem.returnPositionLoaded(l,AT.offset(70,0,15))){
                         MassStreet.start(l,p);phase=NEAR;
                     }return;
                 }
                 if(samples>30&&SwarmCampaignSystem.returnPositionLoaded(l,AT))prepare(l,p);return;}
             if(DeskScene.ENABLED){DeskScene.server(l,p);return;}
             if(FutianWorksScene.ENABLED){FutianWorksScene.server(l);return;}
             if(MassStreet.ENABLED){if(MassStreet.tick(l,p,(System.nanoTime()-tickStart)/1e6))phase=DONE;return;}
            age++;if(tickPhase==phase&&(phase==NEAR&&age>120||phase==BACK&&backTicks>80)){
                double work=(System.nanoTime()-tickStart)/1e6;serverTimes.add(work);
                if(work>250&&Boolean.getBoolean("blacklight.siegeProfile"))System.out.println("SIEGE_SLOW time="+java.time.Instant.now()+" phase="+phase+" age="+age+" workMs="+work);
            }
            field=wave.field.size();peak=Math.max(peak,field);int added=0;for(UUID id:wave.field)if(knownRed.add(id))added++;peakAdded=Math.max(peakAdded,added);
            if(l.getEntity(elite) instanceof ChoirMind mind && owner.equals(SwarmRoster.get(l).owner(mind.getUUID())))landed=true;
            var front=army.fronts.get(post.id);
            if(front!=null&&front.vehicle!=null){
                if(l.getEntity(front.vehicle) instanceof MilitaryVehicle v){
                    var crew=new HashSet<UUID>();v.getPassengers().forEach(s->crew.add(s.getUUID()));
                    int ammo=v.inventory().ammunition(front.gun.profile().ammoId());
                    if(firstVehicle==null){firstVehicle=v.getUUID();firstCrew=Set.copyOf(crew);firstAmmo=ammo;}
                    if(firstVehicle.equals(v.getUUID())){
                        gunFired|=v.primaryShot()>=0||v.secondaryShot()>=0;mountedPeak=Math.max(mountedPeak,crew.size());
                        if(phase==NEAR)lastNearAmmo=ammo;
                        if(phase==BACK&&returnedAmmo<0){returnedAmmo=ammo;crewReturned=crew.size()==2&&crew.equals(firstCrew);}
                        if(Boolean.getBoolean("blacklight.siegeProfile")&&age%140==0){
                            var enemy=com.codex.blacklight.military.vehicle.VehicleThreatBridge.find(v).orElse(null);
                            var fleet=com.codex.blacklight.military.vehicle.VehicleFleetSavedData.get(l).fleet(front.fleet).orElseThrow();
                            System.out.println("SIEGE_CREW age="+age+" pos="+v.blockPosition()+" target="+(enemy==null?null:enemy.blockPosition())+
                                    " status="+fleet.status()+" mission="+fleet.mission()+" turret="+v.turretYaw()+" ammo="+ammo);
                        }
                    }
                }else if(firstVehicle!=null&&firstVehicle.equals(front.vehicle)&&front.parked!=null){
                    var saved=front.parked;parkedAmmo=saved.getCompound("VehicleInventory").getCompound("Ammunition").getInt(front.gun.profile().ammoId());
                    var seated=new HashSet<UUID>();for(var tag:saved.getList("Passengers",10))seated.add(((net.minecraft.nbt.CompoundTag)tag).getUUID("UUID"));
                    check(firstCrew.equals(seated)&&firstVehicle.equals(saved.getUUID("UUID")),"parked identities");
                }
            }
            if(age%20==0){bluePeak=Math.max(bluePeak,post.living(post.guards));
                var goals=new HashSet<BlockPos>();var reached=new HashSet<BlockPos>();
                for(var id:post.guards)if(l.getEntity(id) instanceof MilitarySoldier s&&s.districtSlot()!=null){
                    goals.add(s.districtSlot());if(s.districtSlot().closerToCenterThan(s.position(),3.25))reached.add(s.districtSlot());}
                formationSlots=Math.max(formationSlots,goals.size());spacedPeak=Math.max(spacedPeak,reached.size());
                peakRanksAndGarrison=Math.max(peakRanksAndGarrison,field+post.living(post.guards));
                 check(wave.living()+wave.losses==1000000&&army.living()+army.fallen==army.establishment,"personnel imbalance");}
            if(phase==NEAR&&age>=720){
                // Out of observation range, same ticking columns. The later horizontal move actually unloads the district.
                initialContact=wave.contact;p.teleportTo(l,AT.getX()+.5,AT.getY()+130,AT.getZ()+.5,180,75);phase=EDGE;
            }else if(phase==EDGE&&++edgeTicks>=80){
                p.teleportTo(l,AT.getX()+1024.5,AT.getY()+40,AT.getZ()+.5,180,30);phase=AWAY;
            }else if(phase==AWAY){
                awayTicks++;if(SwarmCampaignSystem.districtUnloaded(l,AT))unloaded=true;
                if(unloaded&&wave.contact!=initialContact){
                    phase=BACK;roundTrip++;p.teleportTo(l,AT.getX()-20.5,AT.getY()+31,AT.getZ()-22.5,-34,37);
                }else if(awayTicks>1800)throw new IllegalStateException("Target did not hand off: loaded="+l.hasChunkAt(AT)+" field="+field+" operation="+wave.operation);
            }else if(phase==BACK&&++backTicks>=400){phase=DONE;}
        }catch(Throwable ex){ex.printStackTrace();failure=ex.toString();}
    }
    private static void prepare(ServerLevel l,ServerPlayer p){
        post=new DistrictCampaign.Post(UUID.randomUUID(),AT,!Boolean.getBoolean("blacklight.regularFront"));line=new DistrictCampaign(AT.west(20),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),AT.west(20));
        line.headquarters=true;line.civilianSupply=true;line.posts.add(post);var d=MilitaryCampaignData.get(l);d.lines.add(line);
        var other=MilitaryCampaignData.get(l.getServer().overworld());
        check(other!=d&&other.line(line.id)==null,"same line appeared in another dimension");
        l.setBlockAndUpdate(AT,Blocks.BARREL.defaultBlockState());var box=DistrictOperations.box(l,AT);box.setItem(0,new ItemStack(Items.BREAD,48));box.setItem(1,new ItemStack(Items.COBBLESTONE_WALL,8));post.stock=48;
        l.setBlockAndUpdate(line.depot,Blocks.BARREL.defaultBlockState());DistrictOperations.box(l,line.depot).setItem(0,new ItemStack(Items.BREAD,48));line.depotStock=48;
        army=d.theaters.computeIfAbsent(post.watch,TheaterArmy::new);var f=army.register(post.id,post.box);army.mobilize(f,TheaterArmy.Grade.CORPS,army.establishment);
        army.depot.supply(f.arms,f.committed());f.readiness=8;
        for(int i=0;i<14;i++){var s=(post.watch?ModEntities.BLACKWATCH_SOLDIER:ModEntities.MILITARY_SOLDIER).get().create(l);s.setPos(AT.offset((i%7-3)*2,0,-2-(i/7)*2).getBottomCenter());
            if(i==0)s.setCommandRole(com.codex.blacklight.military.MilitaryRole.OFFICER);
            s.initializeNativeLoadout("siege-probe");s.setPersistenceRequired();l.addFreshEntity(s);post.guards.add(s.getUUID());blue.add(s.getUUID());}
        p.setPos(AT.south(16).getBottomCenter());
        check(StrategicHordeSystem.startScenario(p)==1000000,"no starting reserve");wave=d.hordes.get(owner);
        var mind=ModEntities.CHOIR_ARBITER.get().create(l);mind.setPos(p.position().add(2,0,0));mind.setPersistenceRequired();l.addFreshEntity(mind);elite=mind.getUUID();
        SwarmController.handle(p,"recruit",1,mind.getId(),null,List.of());
        check(SwarmCampaignSystem.control(p,new SwarmCampaignRequestPayload(HORDE_MARCH,1,post.id)).affected()==1000000,"dispatch");
        check(SwarmCampaignSystem.control(p,new SwarmCampaignRequestPayload(HORDE_ELITES,1,post.id)).affected()==1,"no elite");wave.travel=0;
        p.teleportTo(l,AT.getX()-7.5,AT.getY()+12,AT.getZ()-25.5,-13,18);phase=NEAR;
    }
    private static void check(boolean ok,String msg){if(!ok)throw new IllegalStateException(msg);}
}
