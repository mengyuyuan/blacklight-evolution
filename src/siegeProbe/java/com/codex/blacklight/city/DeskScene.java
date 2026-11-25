package com.codex.blacklight.city;

import com.codex.blacklight.client.SwarmCommandScreen;
import com.codex.blacklight.client.MindCommandScreen;
import net.minecraft.client.gui.screens.Screen;
import com.codex.blacklight.disguise.DisguiseIdentity;
import com.codex.blacklight.entity.*;
import com.codex.blacklight.network.*;
import com.codex.blacklight.registry.*;
import com.codex.blacklight.swarm.SwarmController;
import com.mojang.blaze3d.platform.InputConstants;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import org.lwjgl.glfw.GLFW;

/** Graphical acceptance through the shipped Screen, buttons, codecs, command handlers and real bodies. */
final class DeskScene {
    static final boolean ENABLED=Boolean.getBoolean("blacklight.deskProbe");
    private static final boolean FULLSCREEN_ONLY=Boolean.getBoolean("blacklight.fullscreenPagesOnly");
    private static boolean fullscreenWindowSaved;
    static final BlockPos AT=new BlockPos(1136,150,1040);
    private static TheaterArmy army;
    private static TheaterArmy.Front front;
    private static DistrictCampaign.Post post;
    private static MilitaryVehicle body;
    private static BlacklightCommonInfected companion;
    private static boolean orderConfirmed;
    private static boolean uniformReady;
    private static volatile boolean prepareScout,scoutReady;
    private static MilitaryVehicle scout;
    private static BlockPos scoutStart;
    private static CityResident household;
    private static volatile boolean issued,heal,healed,held;
    private static boolean repairReceived;
    private static volatile boolean reviewReady;
    private static volatile UUID carrierPost;
    private static int phase,wait,ticks,serverTicks,redHp,fullHp;
    private static double mapAnchorX,mapAnchorZ,preDrag;
    private static int zoomX,zoomY;
    static void start(ServerLevel l,ServerPlayer p){
        // This disposable visit measures operating a commissioned dock, not the separate lost-base path.
        // A natural lair can otherwise replace its empty registration post with deepslate before arrival.
        com.codex.blacklight.infection.OutbreakConfig.LAIR_MAX_CHANCE.set(0D);
        for(var tile:BlockPos.betweenClosed(AT.offset(-23,-1,-22),AT.offset(20,-1,16)))l.setBlock(tile,Blocks.STONE.defaultBlockState(),2);
        var d=MilitaryCampaignData.get(l);var line=new DistrictCampaign(AT.west(18),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),AT.west(18));
        post=new DistrictCampaign.Post(UUID.randomUUID(),AT,false);line.headquarters=line.civilianSupply=true;line.posts.add(post);d.lines.add(line);
        l.setBlockAndUpdate(AT,Blocks.BARREL.defaultBlockState());var box=DistrictOperations.box(l,AT);box.setItem(0,new ItemStack(Items.BREAD,32));box.setItem(1,new ItemStack(Items.COBBLESTONE_WALL,8));
        army=d.theaters.computeIfAbsent(false,TheaterArmy::new);front=army.register(post.id,AT);front.nextMuster=l.getGameTime()+10000;
        if(Boolean.getBoolean("blacklight.actionPages")){
            var reserve=new StrategicHorde();reserve.ready=2048;reserve.brood.born(2048);
            reserve.dispatch(UUID.randomUUID(),1024,0);reserve.orderedAt=AT;reserve.withdraw();d.hordes.put(p.getUUID(),reserve);
        }
        for(int i=0;i<2;i++){
            var wall=DistrictEngineers.site(AT,i);l.setBlockAndUpdate(wall,Blocks.COBBLESTONE_WALL.defaultBlockState());army.works.add(wall.asLong());
        }
        int strength=army.size(TheaterArmy.Grade.BATTALION,front.leaf);army.mobilize(front,TheaterArmy.Grade.BATTALION,strength);army.depot.supply(front.arms,strength);
        var officer=ModEntities.MILITARY_COMMANDER.get().create(l);officer.setPos(AT.east(5).getBottomCenter());officer.setPersistenceRequired();
        TheaterCommand.post(officer,army,front,TheaterArmy.Grade.CORPS);l.addFreshEntity(officer);post.guards.add(officer.getUUID());
        for(int i=0;i<3;i++){var s=ModEntities.MILITARY_SOLDIER.get().create(l);s.setPos(AT.offset(-3+i,0,2).getBottomCenter());s.setPersistenceRequired();l.addFreshEntity(s);post.guards.add(s.getUUID());}
        post.staffConfirmed=true;p.teleportTo(l,AT.getX()+.5,AT.getY(),AT.getZ()+8.5,180,0);
        var st=p.getData(ModAttachments.PLAYER_STATE);st.infect();st.setPrototypeMode(true);p.setData(ModAttachments.PLAYER_STATE,st);
        com.codex.blacklight.disguise.DisguiseSystem.captured(p,DisguiseIdentity.capture(officer));
        p.setData(ModAttachments.EVOLUTION_MILESTONES,p.getData(ModAttachments.EVOLUTION_MILESTONES).grant(com.codex.blacklight.state.EvolutionMilestones.INFINITE));
        p.syncData(ModAttachments.EVOLUTION_MILESTONES);
        for(var type:List.of(ModEntities.COMMON_INFECTED.get(),ModEntities.CHOIR_ARBITER.get(),ModEntities.TRAIL_SEER.get())){
            var m=(net.minecraft.world.entity.Mob)type.create(l);m.setPos(p.position().add(type==ModEntities.TRAIL_SEER.get()?-2:2,0,1));
            m.setNoAi(!(m instanceof BlacklightCommonInfected));m.setInvulnerable(true);m.setPersistenceRequired();l.addFreshEntity(m);
            if(m instanceof BlacklightCommonInfected u){companion=u;SwarmController.handle(p,"recruit",1,m.getId(),null,List.of());
                if(!SwarmController.bound(m))throw new AssertionError("The QA companion was not recruited");}
        }
        var home=AT.west(16).south(5);
        for(var b:BlockPos.betweenClosed(home.offset(-2,0,-2),home.offset(2,3,2))){
            boolean wall=Math.abs(b.getX()-home.getX())==2||Math.abs(b.getZ()-home.getZ())==2;
            boolean doorway=b.getX()==home.getX()+2&&b.getZ()==home.getZ()&&b.getY()<home.getY()+2;
            if((wall&&!doorway)||b.getY()==home.getY()+3)l.setBlock(b,Blocks.BRICKS.defaultBlockState(),2);
        }
        l.setDayTime(14000);household=ModEntities.CITY_RESIDENT.get().create(l);
        var householdData=household.saveWithoutId(new net.minecraft.nbt.CompoundTag());householdData.putLong("Residence",home.asLong());
        householdData.putLong("NextMeal",l.getGameTime()+3000);householdData.putUUID("RationPost",post.id);household.load(householdData);
        household.setInvulnerable(true);household.setPersistenceRequired();household.setPos(home.getBottomCenter());l.addFreshEntity(household);
        int offset=-5;
        for(var type:List.of(ModEntities.SPINE_BEAST.get(),ModEntities.RECLAIMER.get(),ModEntities.LURKER.get(),ModEntities.RELAY_HOST.get())){
            var unit=type.create(l);unit.setPos(p.position().add(offset,0,3));unit.setPersistenceRequired();
            l.addFreshEntity(unit);SwarmController.handle(p,"recruit",1,unit.getId(),null,List.of());
            if(!SwarmController.bound(unit))throw new AssertionError("Observed role not recruited: "+unit.getType());
            offset+=3;
        }
        p.teleportTo(l,AT.getX()+.5,AT.getY()+64,AT.getZ()+8.5,180,0);
        com.codex.blacklight.disguise.DisguiseSystem.request(p);
    }
    static void server(ServerLevel l,ServerPlayer p){
        if(++serverTicks>2700)throw new IllegalStateException("desk timed out stage="+phase+" vehicle="+issued+" commander="+front.leaf+" held="+held);
        if(!uniformReady){
            if(CommandAccess.current(p)==null){
                if(serverTicks>35)throw new IllegalStateException("uniform did not take effect, morph="+p.getData(ModAttachments.DISGUISE_MORPH)+" alert="+p.getData(ModAttachments.PLAYER_STATE).getAlert());
                return;
            }
            uniformReady=true;p.teleportTo(l,AT.getX()+.5,AT.getY(),AT.getZ()+8.5,180,0);
        }
        if(!issued){
            if(SiegeVehicles.issue(l,MilitaryCampaignData.get(l),post,army,front,8)!=3)return;
            body=(MilitaryVehicle)l.getEntity(front.vehicle);fullHp=(int)body.maxHealth();
            body.hurt(l.damageSources().generic(),body.maxHealth()*.82F);redHp=(int)Math.ceil(body.health());issued=true;
            System.out.println("CITY15 vehicle="+body.getUUID()+" serial="+front.serial+" battalion="+front.leaf/64+" hp="+redHp+"/"+fullHp+" crew="+body.getPassengers().size());
        }
        if(heal&&!healed){body.repair(body.maxHealth());healed=true;}
        held=SwarmController.order(companion).getString("Order").equals("hold");
        if(prepareScout&&!scoutReady&&l.getGameTime()%100<24){
            scout=com.codex.blacklight.military.vehicle.DeskPatrolFixture.prepare(l,AT);
            scoutStart=scout.blockPosition();scoutReady=true;
        }
    }
    static boolean client(Minecraft mc,Path dir)throws Exception{
        if(!issued)return false;
        if(++ticks>2400)throw new IllegalStateException("client desk stalled at "+phase+" in "+mc.screen+" "+DockNavigation.state(mc)+" camp="+post.campBeds+" scout="+(scout==null?"waiting":scout.blockPosition()));
        if(wait-->0)return false;
        if(Boolean.getBoolean("blacklight.actionPages"))return actionPages(mc,dir);
        if(phase==25){
            if(!DockNavigation.tick(mc,dir))return false;
            Files.writeString(dir.resolve("desk-result.txt"),"mouse launch from abilities, pause, survival inventory with recipe book and creative inventory; carried stack and creative slots preserved; three independent world bindings; three menu tiles; curve/peer navigation; original unit hold="+orderConfirmed+
                    "; mind and post to actual street sector and back; city flag to battalion; hull="+body.getUUID()+" hp="+redHp+" -> "+fullHp+
                    " crew=2; civilian census withheld enemy contacts until mouse-dispatched scout "+scout.getUUID()+" arrived; ward order accepted; scanner closed open HQ; locked tile and world key denied; 1280x720 + 960x540");
            Files.writeString(dir.resolve("desk-pass.txt"),"PASS");return true;
        }
        if(phase==0){
            GLFW.glfwSetWindowSize(mc.getWindow().getWindow(),1280,720);
            openKey(GLFW.GLFW_KEY_SEMICOLON);advance();return false;
        }
        Screen s=mc.screen;if(s==null)return false;
        boolean mind=s instanceof MindCommandScreen;
        var panel=s.getClass().getSimpleName().equals("FieldDeskScreen")?get(s,"panel"):null;
        var tree=panel==null?null:get(panel,"formation");
        switch(phase){
            case 1->{
                require(mind,"world hive key opens the mind screen");var graph=get(s,"canvas");
                var web=(MindWeb)get(s,"web");
                if((int)get(s,"lens")==1){press(s,((Button[])get(s,"lenses"))[0]);s.keyPressed(GLFW.GLFW_KEY_BACKSPACE,0,0);wait=6;return false;}
                if(web.edges().stream().noneMatch(e->e.to().equals(companion.getUUID())))return false;
                var strands=(List<?>)get(graph,"strands");if(strands.isEmpty())return false;
                shot(mc,dir,"mind");
                var line=strands.stream().filter(v->{try{return ((MindWeb.Edge)get(v,"edge")).to().equals(companion.getUUID());}catch(Exception error){throw new RuntimeException(error);}}).findFirst().orElseThrow();
                Object[] path=(Object[])get(line,"path");var middle=path[path.length/2];
                s.mouseClicked((int)get(middle,"x"),(int)get(middle,"y"),0);advance();
            }
            case 2->{require(companion.getUUID().equals(get(s,"inspected")),"strand leads to original companion");
                var lenses=(Button[])get(s,"lenses");press(s,lenses[1]);require(companion.getUUID().equals(get(s,"inspected"))&&((List<?>)get(get(s,"canvas"),"list")).size()>0,"owned lens keeps original controllable body");
                press(s,lenses[2]);for(var n:(List<?>)get(get(s,"canvas"),"list")){var body=(MindWeb.Node)n;require(body.hp()<body.max(),"wounded lens excludes healthy bodies");}
                press(s,lenses[0]);if(!companion.getUUID().equals(get(s,"inspected"))){s.keyPressed(GLFW.GLFW_KEY_BACKSPACE,0,0);}
                require(companion.getUUID().equals(get(s,"inspected")),"restored companion before order");press(s,(Button)get(s,"hold"));advance();}
            case 3->{if(!held)return false;var web=(MindWeb)get(s,"web");
                if(web.nodes().stream().noneMatch(n->n.id().equals(companion.getUUID())&&n.order().equals("hold")))return false;
                orderConfirmed=true;advance();}
            case 4->{shot(mc,dir,"mind-order");press(s,(Button)get(s,"locate"));advance();}
            case 5->{require(panel!=null&&get(panel,"desk").toString().equals("CITY"),"hive location opens civic atlas");
                var atlas=get(panel,"atlasCanvas");require((int)get(atlas,"depth")==2&&(int)get(atlas,"sectorX")==Math.floorDiv(companion.getBlockX(),256),"correct body sector");
                require(!((Map<?,?>)get(panel,"controls")).containsKey("hq_clear"),"atlas has no military controls");
                shot(mc,dir,"sector");press(s,control(panel,"society"));phase=50;wait=10;}
            case 50->{
                var board=(CityFrontView)get(get(panel,"cityMap"),"board");
                var cell=board.theater().atlas().at(Math.floorDiv(AT.getX(),256),Math.floorDiv(AT.getZ(),256));
                if(cell==null||cell.daily().activities().size()!=8)return false;
                require(cell.daily().activities().stream().mapToInt(Integer::intValue).sum()<=cell.residents(),"activity census exceeds observed residents");
                 require(control(panel,"society").getMessage().getString().equals(net.minecraft.network.chat.Component.translatable("screen.blacklight.swarm.reserve.civil_intel").getString()),"prototype reads civilian intelligence");
                 shot(mc,dir,"civilian-intel");press(s,control(panel,"legend"));phase=51;wait=10;
            }
            case 51->{shot(mc,dir,"zone-key");s.onClose();phase=6;wait=10;}
            case 6->{require(mind&&companion.getUUID().equals(get(s,"inspected")),"returned to original mind");
                press(s,((Button[])get(s,"peers"))[0]);require(!companion.getUUID().equals(get(s,"inspected")),"sidebar relationship opens opposite endpoint");
                s.keyPressed(GLFW.GLFW_KEY_BACKSPACE,0,0);require(companion.getUUID().equals(get(s,"inspected")),"link history returns");press(s,(Button)get(s,"local"));advance();}
            case 7->{require(s instanceof SwarmCommandScreen,"local commands reachable");s.onClose();advance();}
            case 8->{require(mind,"local returns to hive");press(s,(Button)get(s,"horde"));advance();}
            case 9->{require(s instanceof SwarmCommandScreen,"horde route opened");
                var swarm=get(s,"reservePanel");require(get(swarm,"tab").toString().equals("CITY")&&!((Map<?,?>)get(swarm,"controls")).containsKey("hq_hold"),"horde has independent actions");
                s.onClose();advance();}
            case 10->{require(mind,"horde returns to hive");s.onClose();openKey(GLFW.GLFW_KEY_LEFT_BRACKET);advance();}
             case 11->{require(panel!=null&&get(panel,"desk").toString().equals("ARMY"),"HQ opens directly");
                 if(get(panel,"sheet").toString().equals("BRIEFING")){if(!control(panel,"hq").active)return false;press(s,control(panel,"hq"));wait=5;return false;}
                if(get(tree,"post")==null)return false;
                require(!((Map<?,?>)get(panel,"controls")).containsKey("city_march"),"army has no horde controls");
                shot(mc,dir,"organization");press(s,control(panel,"muster_roll"));phase=86;wait=8;}
            case 86->{require((boolean)get(tree,"peoplePage"),"open actual personnel");hit(tree,s,0);phase=87;wait=8;}
            case 87->{var person=(TheaterView.Person)get(tree,"dossier");require(person!=null&&person.present()&&person.health()>0,"selected registered person");shot(mc,dir,"personnel-roll");press(s,control(panel,"muster_roll"));phase=88;wait=8;}
            case 88->{hit(tree,s,1);phase=12;wait=8;}
            case 12->{require((int)get(tree,"level")==5,"division expanded");if(Boolean.getBoolean("blacklight.profile24")){shot(mc,dir,"division-manifest");Files.writeString(dir.resolve("desk-pass.txt"),"PASS: new ground force and Army division opened via the organization chart");return true;}hit(tree,s,0);advance();}
            case 13->{require((int)get(tree,"level")==6,"breadcrumb reached corps");s.keyPressed(GLFW.GLFW_KEY_HOME,0,0);advance();}
            case 14->{var book=(FormationBook)get(tree,"book");if(book==null)return false;
                var h=book.hulls().getFirst();require(h.hp()==redHp&&body.getUUID().equals(h.body())&&h.crew()==2,"actual hull in home battalion");
                shot(mc,dir,"damaged");heal=true;advance();}
            case 15->{var book=(FormationBook)get(tree,"book");if(!healed||book==null||book.hulls().getFirst().hp()!=fullHp)return false;
                if(!repairReceived){repairReceived=true;wait=10;return false;}
                shot(mc,dir,"repaired");press(s,control(panel,"locate"));advance();}
            case 16->{require(get(panel,"desk").toString().equals("MILITARY_CITY"),"army cross-link arrived at military atlas");
                require((int)get(get(panel,"atlasCanvas"),"sectorZ")==Math.floorDiv(AT.getZ(),256),"correct garrison sector");
                var atlas=((CityFrontView)get(get(panel,"cityMap"),"board")).theater().atlas();
                var cell=atlas.at(AT.getX()/256,AT.getZ()/256);
                if(cell==null)return false;
                require(atlas.lens()==CensusAtlas.Lens.ARMY&&cell.contact().time()<0&&cell.infected()<0,"military municipal records carry no enemy census");
                shot(mc,dir,"army-before-recon");press(s,control(panel,"admin"));phase=60;wait=10;}
            case 60->{press(s,control(panel,"hq_outside"));phase=70;wait=12;}
            case 70->{var v=((CityFrontView)get(get(panel,"cityMap"),"board")).theater().relief();if(v.stage()==0)return false;
                require(v.lots()==2&&v.to().equals(AT),"actual external detachment reserved for post");shot(mc,dir,"outside-relief");press(s,control(panel,"hq_ward"));phase=61;wait=10;}
            case 61->{
                var board=(CityFrontView)get(get(panel,"cityMap"),"board");
                if(board.theater().posts().stream().noneMatch(p->p.id().equals(post.id)&&p.wardPlan()==1))return false;
                press(s,control(panel,"society"));phase=64;wait=10;}
            case 64->{
                require(control(panel,"civil_camp").active,"sector camp policy available");press(s,control(panel,"choose_camp"));phase=71;wait=8;}
            case 71->{shot(mc,dir,"choose-camp");area(panel,s);phase=72;wait=8;}
            case 72->{require(post.id.equals(get(get(panel,"atlasCanvas"),"receiver")),"actual camp selected on map");press(s,control(panel,"civil_camp"));phase=65;wait=6;}
            case 65->{
                var board=(CityFrontView)get(get(panel,"cityMap"),"board");
                if(board.theater().policies().stream().noneMatch(z->z.rule()==TheaterView.CivilRule.CAMP)||board.theater().posts().stream().noneMatch(p->p.id().equals(post.id)&&p.arrived()>0))return false;
                require(Boolean.TRUE.equals(post.campBeds.get(household.getUUID())),"original resident in camp register");
                 shot(mc,dir,"civil-affairs");press(s,control(panel,"batch"));require((boolean)get(panel,"pair"),"map did not swallow batch click");press(s,control(panel,"civil_camp"));phase=81;wait=10;}
            case 81->{var board=(CityFrontView)get(get(panel,"cityMap"),"board");if(board.theater().policies().stream().noneMatch(z->z.rule()==TheaterView.CivilRule.CAMP&&z.remaining()>=0))return false;
                 shot(mc,dir,"civil-batch");press(s,control(panel,"civil_network"));phase=89;wait=12;}
            case 89->{var board=(CityFrontView)get(get(panel,"cityMap"),"board");if(board.theater().policies().stream().noneMatch(z->!z.network().isEmpty()&&z.roll().arrived()>0))return false;shot(mc,dir,"reception-network");press(s,control(panel,"civil_routine"));phase=66;wait=10;}
            case 66->{if(get(panel,"pending")!=null)return false;press(s,control(panel,"admin"));phase=67;wait=8;}
            case 67->{prepareScout=true;if(!scoutReady)return false;press(s,control(panel,"hq_recon"));phase=63;wait=10;}
            case 63->{
                if(get(panel,"pending")!=null)return false;
                require((boolean)get(panel,"success"),"municipal screen dispatched the available scout");
                press(s,control(panel,"atlas"));phase=62;wait=10;}
            case 62->{var atlas=((CityFrontView)get(get(panel,"cityMap"),"board")).theater().atlas();
                var cell=atlas.at(AT.getX()/256,AT.getZ()/256);if(cell==null||cell.reconAt()<0)return false;
                var board=(CityFrontView)get(get(panel,"cityMap"),"board");
                var report=board.reports().stream().filter(r->r.event()==CityFrontView.Event.RECON_REPORT&&r.side()==1&&r.from().distSqr(scoutStart)<12*12).findFirst().orElse(null);
                if(report==null)return false;
                require(report.to().distSqr(scoutStart)>=12*12,"scout reported only after driving");
                System.out.println("DESK_SCOUT16 vehicle="+scout.getUUID()+" from="+report.from()+" at="+report.to()+" time="+report.time()+" enemy="+cell.infected());
                shot(mc,dir,"army-after-recon");s.onClose();phase=17;wait=10;}
            case 17->{require((int)get(tree,"level")==3,"back preserves selected battalion");s.onClose();openKey(GLFW.GLFW_KEY_RIGHT_BRACKET);advance();}
            case 18->{require(get(panel,"desk").toString().equals("MILITARY_CITY")&&(int)get(get(panel,"atlasCanvas"),"depth")==0,"officer city key opens municipal view");
                shot(mc,dir,"city");area(panel,s);advance();}
            case 19->{require((int)get(get(panel,"atlasCanvas"),"depth")==1,"district selected");area(panel,s);advance();}
            case 20->{require(control(panel,"locate").active,"known garrison link");area(panel,s);advance();}
            case 21->{if(get(tree,"book")==null)return false;
                require(((FormationBook)get(tree,"book")).battalion()==front.leaf/64&&(int)get(tree,"level")==3,"city opens garrison's own battalion");
                GLFW.glfwSetWindowSize(mc.getWindow().getWindow(),960,540);advance();}
            case 22->{shot(mc,dir,"formation");s.onClose();advance();}
            case 23->{require((int)get(get(panel,"atlasCanvas"),"depth")==2,"atlas drilldown survived");shot(mc,dir,"sector");press(s,control(panel,"survey_records"));phase=82;wait=7;}
            case 82->{require((boolean)get(panel,"atlasRecords"),"detail register opens");shot(mc,dir,"survey-records");press(s,control(panel,"survey_records"));press(s,control(panel,"expand_atlas"));phase=83;wait=7;}
            case 83->{require((boolean)get(panel,"wideAtlas"),"expanded map");var a=get(panel,"atlasCanvas");zoomX=(int)get(a,"vx")+(int)get(a,"vw")/2+15;zoomY=(int)get(a,"vy")+(int)get(a,"vh")/2+8;
                mapAnchorX=(int)get(a,"west")+(zoomX-(int)get(a,"left"))/(double)get(a,"scale");mapAnchorZ=(int)get(a,"north")+(zoomY-(int)get(a,"top"))/(double)get(a,"scale");s.mouseScrolled(zoomX,zoomY,0,3);phase=84;wait=6;}
            case 84->{var a=get(panel,"atlasCanvas");double sc=(double)get(a,"scale");require((double)get(a,"zoom")>1.9&&Math.abs(mapAnchorX-((int)get(a,"west")+(zoomX-(int)get(a,"left"))/sc))*sc<3&&Math.abs(mapAnchorZ-((int)get(a,"north")+(zoomY-(int)get(a,"top"))/sc))*sc<3,"wheel holds the map point under the mouse");preDrag=(double)get(a,"cx");
                s.mouseClicked(zoomX,zoomY,1);s.mouseDragged(zoomX+19,zoomY+10,1,19,10);s.mouseReleased(zoomX+19,zoomY+10,1);phase=85;wait=6;}
            case 85->{var a=get(panel,"atlasCanvas");require((double)get(a,"cx")<preDrag&&(int)get(a,"depth")==2,"drag pans without going back");shot(mc,dir,"expanded-map");s.mouseClicked(zoomX,zoomY,1);s.mouseReleased(zoomX,zoomY,1);require((int)get(a,"depth")==1,"right click goes up");s.mouseClicked(zoomX,zoomY,2);require((int)get(a,"depth")==0,"middle resets extent");s.onClose();openKey(GLFW.GLFW_KEY_SEMICOLON);phase=24;wait=8;}
            case 24->{require(mind,"compact hive");shot(mc,dir,"mind");press(s,(Button)get(s,"numbers"));phase=73;wait=8;}
            case 73->{shot(mc,dir,"hive-strength");press(s,(Button)get(s,"numbers"));var server=mc.getSingleplayerServer();var id=mc.player.getUUID();server.execute(()->{
                var p=server.getPlayerList().getPlayer(id);var l=p.serverLevel();int i=0;for(var type:List.of(ModEntities.BLACKLIGHT_HUNTER.get(),ModEntities.BLACKLIGHT_STALKER.get(),ModEntities.BLACKLIGHT_BRUTE.get(),ModEntities.BLACKLIGHT_SPITTER.get(),ModEntities.BLACKLIGHT_HIVE.get(),com.codex.blacklight.registry.EncounterEntities.CREATURES.get(com.codex.blacklight.entity.EncounterKind.FLYER).get())){
                    var m=type.create(l);m.setNoAi(type!=ModEntities.BLACKLIGHT_SPITTER.get());m.setInvulnerable(true);m.setNoGravity(true);m.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED).setBaseValue(0);m.setPos(p.position().add(-6+i++*2,0,-4));l.addFreshEntity(m);}
            });press(s,(Button)get(s,"species"));phase=74;wait=35;}
            case 74->{var web=(MindWeb)get(s,"web");if(web.nodes().stream().noneMatch(n->n.species().equals("entity.blacklight.blacklight_spitter")))return false;
                for(var entry:(List<?>)get(s,"kindHits")){var nodes=(List<?>)get(entry,"nodes");if(!nodes.isEmpty()&&((MindWeb.Node)nodes.getFirst()).species().equals("entity.blacklight.blacklight_spitter")){s.mouseClicked((int)get(entry,"x")+2,(int)get(entry,"y")+2,0);phase=79;wait=6;break;}}}
            case 79->{var view=(MindWeb)get(s,"web");var selected=(UUID)get(s,"inspected");require(view.nodes().stream().anyMatch(n->n.id().equals(selected)&&n.species().equals("entity.blacklight.blacklight_spitter")),"selected original spitter");
                shot(mc,dir,"species-mixed");press(s,(Button)get(s,"recruit"));phase=80;wait=12;}
            case 80->{var view=(MindWeb)get(s,"web");var selected=(UUID)get(s,"inspected");if(view.nodes().stream().noneMatch(n->n.id().equals(selected)&&n.group()>0&&n.species().equals("entity.blacklight.blacklight_spitter")))return false;
                shot(mc,dir,"species-recruited");s.onClose();var server=mc.getSingleplayerServer();var id=mc.player.getUUID();server.execute(()->{var p=server.getPlayerList().getPlayer(id);var at=HarborLayout.post(true);p.teleportTo(p.serverLevel(),at.getX()+.5,at.getY()+5,at.getZ()+5.5,0,10);});
                openKey(GLFW.GLFW_KEY_LEFT_BRACKET);phase=75;wait=40;}
            case 75->{var server=mc.getSingleplayerServer();if(!reviewReady){var id=mc.player.getUUID();server.execute(()->{var l=server.getPlayerList().getPlayer(id).serverLevel();WingStation.commission(l,true);var line=MilitaryCampaignData.get(l).lineAt(HarborLayout.post(true).north(4));if(line!=null){carrierPost=line.posts.getFirst().id;reviewReady=true;}});wait=10;return false;}
                if(panel==null)return false;var board=(CityFrontView)get(get(panel,"cityMap"),"board");if(board.theater().wings().stream().noneMatch(v->v.post().equals(carrierPost)))return false;press(s,control(panel,"wings"));phase=76;wait=8;}
            case 76->{var j=get(panel,"joint");if(!carrierPost.equals(get(j,"station"))){press(s,control(panel,"city_next"));wait=5;return false;}
                var board=(CityFrontView)get(get(panel,"cityMap"),"board");var t=board.theater().station(carrierPost);int count=t.escort()?2:1;
                hit(j,s,0);hit(j,s,count);phase=77;wait=8;}
            case 77->{var j=get(panel,"joint");var air=(UUID)get(j,"plane");require(air!=null,"clicked actual airframe");shot(mc,dir,"fleet-inspect");var b=control(panel,"hq_cover").visible?control(panel,"hq_cover"):control(panel,"hq_air");press(s,b);phase=78;wait=20;}
            case 78->{var board=(CityFrontView)get(get(panel,"cityMap"),"board");var st=board.theater().station(carrierPost);var air=(UUID)get(get(panel,"joint"),"plane");if(!air.equals(st.airframe()))return false;
                require(!st.automatic(),"player signed for exact airframe");shot(mc,dir,"fleet-dispatched");s.onClose();var server=mc.getSingleplayerServer();var id=mc.player.getUUID();server.execute(()->{var p=server.getPlayerList().getPlayer(id);p.teleportTo(p.serverLevel(),AT.getX()+.5,AT.getY(),AT.getZ()+8.5,180,0);});phase=25;wait=20;}
        }
        return false;
    }
    private static void advance(){phase++;wait=10;}
    private static int sizeIndex;
    private static boolean actionPages(Minecraft mc,Path dir)throws Exception{
        var w=mc.getWindow();var screen=mc.screen;
        if(phase==0){
            CommandUiReview.verifyDesktop(mc);mc.options.guiScale().set(2);mc.options.pauseOnLostFocus=false;
            if(FULLSCREEN_ONLY&&!fullscreenWindowSaved){
                GLFW.glfwSetWindowSize(w.getWindow(),960,540);mc.resizeDisplay();sizeIndex=2;fullscreenWindowSaved=true;return false;
            }
            if(sizeIndex==2){w.setPreferredFullscreenVideoMode(Optional.of(w.findBestMonitor().getCurrentMode()));w.toggleFullScreen();}
            else GLFW.glfwSetWindowSize(w.getWindow(),sizeIndex==0?1280:960,sizeIndex==0?720:540);
            mc.resizeDisplay();advance();return false;
        }
        if(phase==1){
            if(sizeIndex==2&&!w.isFullscreen()||sizeIndex!=2&&w.getWidth()!=(sizeIndex==0?1280:960))return false;
            openKey(GLFW.GLFW_KEY_SEMICOLON);advance();return false;
        }
        if(phase==2){
            if(!(screen instanceof MindCommandScreen)||get(screen,"roster")==null||(int)get(screen,"lens")!=1)return false;
            require(w.getGuiScale()==(sizeIndex==2?Math.max(2,Math.min(w.getWidth()/640,w.getHeight()/360)):2),"legible native coordinates");
            shot(mc,dir,"squad");press(screen,(Button)get(screen,"species"));phase=20;wait=8;return false;
        }
        if(phase==20){
            require((boolean)get(screen,"catalog"),"opened guide in the actual mind screen");
            var guide=(Map<?,?>)get(screen,"guide");require(guide.size()==6,"six field guide families");
            shot(mc,dir,"guide");press(screen,(Button)get(screen,"numbers"));press(screen,(Button)get(screen,"previous"));phase=21;wait=8;return false;
        }
        if(phase==21){
            require((int)get(screen,"wingPage")==1,"actual archived wing selected");shot(mc,dir,"wing-roll");
            press(screen,(Button)get(screen,"local"));phase=3;wait=8;return false;
        }
        if(phase==3){
            if(!(screen instanceof SwarmCommandScreen)||get(screen,"state")==null)return false;
            shot(mc,dir,"orders");leaveForBody(mc);openKey(GLFW.GLFW_KEY_LEFT_BRACKET);advance();return false;
        }
        if(phase==4||phase==5||phase==6){
            if(screen==null||!screen.getClass().getSimpleName().equals("FieldDeskScreen"))return false;
            var panel=get(screen,"panel");
            if(phase==4){
                if(!control(panel,"hq").active)return false;
                require(get(panel,"sheet").toString().equals("BRIEFING"),"officer starts with assignments");
                shot(mc,dir,"briefing");press(screen,control(panel,"hq"));
            }else if(phase==5){
                if(!control(panel,"locate").active)return false;
                shot(mc,dir,"formation");press(screen,control(panel,"locate"));
            }else{
                if(!get(panel,"desk").toString().equals("MILITARY_CITY")||get(panel,"state")==null)return false;
                shot(mc,dir,"atlas");
                if(sizeIndex==2){
                    var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
                    server.execute(()->{var player=server.getPlayerList().getPlayer(id);var member=player.serverLevel().getEntity(post.guards.iterator().next());
                        if(member instanceof MilitarySoldier soldier)com.codex.blacklight.disguise.DisguiseSystem.vehicleHostileAct(player,soldier);});
                    advance();return false;
                }
                leaveForBody(mc);sizeIndex++;phase=0;wait=8;return false;
            }
            advance();return false;
        }
        if(phase==7){
            if(mc.screen!=null||CommandAccess.wearingOfficer(mc.player))return false;
            require(w.getGuiScale()==2,"exposure restores the body GUI scale");
            w.toggleFullScreen();advance();return false;
        }
        if(w.isFullscreen()||w.getWidth()!=960||w.getHeight()!=540)return false;
        Files.writeString(dir.resolve("desk-pass.txt"),(FULLSCREEN_ONLY?"Native fullscreen interaction review: ":"Three-resolution interaction review: ")+"owned squad, field orders, officer assignments, formation and local atlas. Exposure revoked the active staff screens; End returned to body; body scale and 960x540 window restored.");
        return true;
    }
    private static void leaveForBody(Minecraft mc){
        var event=new net.neoforged.neoforge.client.event.ScreenEvent.KeyPressed.Pre(mc.screen,GLFW.GLFW_KEY_END,0,0);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(event);
        require(event.isCanceled()&&mc.screen==null&&mc.getWindow().getGuiScale()==2,"End returns to body and original scale");
    }
    private static void require(boolean ok,String reason){if(!ok)throw new AssertionError(reason);}
    private static void openKey(int key){KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(key));}
    private static Button control(Object panel,String key)throws Exception{return (Button)((Map<?,?>)get(panel,"controls")).get(key);}
    private static void press(Screen s,Button b){require(b.visible&&b.active,"inactive "+b.getMessage().getString());s.mouseClicked(b.getX()+3,b.getY()+3,0);}
    private static Object get(Object obj,String name)throws Exception{var field=obj.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(obj);}
    private static void hit(Object tree,Screen s,int n)throws Exception{var r=((List<?>)get(tree,"hits")).get(n);s.mouseClicked((int)get(r,"x")+3,(int)get(r,"y")+3,0);}
    private static void area(Object panel,Screen s)throws Exception{var a=get(panel,"atlasCanvas");double scale=(double)get(a,"scale");
        s.mouseClicked((int)get(a,"left")+(AT.getX()-(int)get(a,"west"))*scale,(int)get(a,"top")+(AT.getZ()-(int)get(a,"north"))*scale,0);}
    private static void shot(Minecraft mc,Path dir,String name)throws Exception{
        try(var im=Screenshot.takeScreenshot(mc.getMainRenderTarget())){im.writeToFile(dir.resolve(name+"-"+im.getWidth()+"x"+im.getHeight()+".png"));}
    }
}
