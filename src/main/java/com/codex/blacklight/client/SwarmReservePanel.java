package com.codex.blacklight.client;

import com.codex.blacklight.network.SwarmCampaignRequestPayload;
import com.codex.blacklight.network.SwarmCampaignRequestPayload.Action;
import com.codex.blacklight.network.SwarmCampaignStatePayload;
import com.codex.blacklight.network.SwarmCampaignStatePayload.Target;
import com.codex.blacklight.network.SwarmStatePayload;
import com.codex.blacklight.network.CityFrontView;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** A page within the command screen, so the battlefield camera and selection survive a visit. */
final class SwarmReservePanel {
    enum Tab { RESERVE, TARGETS, MISSIONS, HORDE, CITY }
    enum Desk { HIVE, ARMY, CITY, MILITARY_CITY }
    private enum Sheet { BRIEFING, FRONT, SERVICES, RADIO, HQ, ATLAS, SOCIETY, LEGEND, ADMIN, WINGS }
    private final Desk desk;
    private final java.util.List<Sheet> pages;
    private final CityAtlasCanvas atlasCanvas=new CityAtlasCanvas();
    private final FormationCanvas formation=new FormationCanvas();
    private final JointBoard joint=new JointBoard();
    private Sheet sheet=Sheet.FRONT;
    private int scroll,scrollMax,detailBottom;

    private final Map<String, Button> controls = new LinkedHashMap<>();
    private final CityOperationsMap cityMap = new CityOperationsMap();
    private int height, sidebar;
    private Tab tab;
    private int group, ticks, requestedAt, left, top, width;
    private UUID selectedTarget;
    private SwarmCampaignStatePayload state;
    private Action pending;
    private Component feedback;
    private boolean success;
    private Runnable refresh;
    private UUID requestedPost;
    private boolean showSurvey;
    private boolean atlasRecords;
    private boolean wideAtlas=true;
    private boolean pair;
    private String activeDoctrine="";
    private Runnable zoomBackToOverhead;
    private double lastBannerX,lastBannerY;

    void setZoomBackToOverhead(Runnable callback){this.zoomBackToOverhead=callback;}

    SwarmReservePanel(Desk desk){
        this.desk=desk;
        pages=switch(desk){case HIVE->java.util.List.of(Sheet.FRONT);case ARMY->java.util.List.of(Sheet.BRIEFING,Sheet.HQ,Sheet.FRONT,Sheet.SERVICES,Sheet.WINGS);
            case CITY->java.util.List.of(Sheet.ATLAS,Sheet.SOCIETY,Sheet.LEGEND,Sheet.RADIO);
            case MILITARY_CITY->java.util.List.of(Sheet.ATLAS,Sheet.SOCIETY,Sheet.ADMIN,Sheet.LEGEND,Sheet.RADIO);};
    }
    private boolean atlasPage(){return sheet==Sheet.ATLAS||sheet==Sheet.SOCIETY||sheet==Sheet.LEGEND||sheet==Sheet.ADMIN;}
    void locate(BlockPos point){sheet=Sheet.ATLAS;wideAtlas=false;atlasCanvas.locate(point);scroll=0;}
    void inspect(UUID post){sheet=Sheet.HQ;requestedPost=post;scroll=0;}
    void renew(){if(isOpen())request(refreshAction(),null);}

    void init(Consumer<Button> add, Runnable refresh, Runnable back) {
        this.refresh = refresh;
        controls.clear();
        button(add, "back", back);
        button(add, "city_fit", () -> {if(atlasPage()){atlasCanvas.back();scroll=0;}else if(sheet==Sheet.HQ){formation.home();scroll=0;}else if(sheet==Sheet.WINGS){joint.back();scroll=0;}else if(state!=null)cityMap.overview(state.horde());refresh.run();});
        button(add, "city_previous", () -> turn(-1));
        button(add, "city_next", () -> turn(1));
        for(var page:pages)button(add,page.name().toLowerCase(java.util.Locale.ROOT),()->{
            sheet=page;scroll=0;if(page==Sheet.HQ||page==Sheet.WINGS)ensurePost();refresh.run();
        });
        if(desk!=Desk.HIVE){
            if(desk==Desk.MILITARY_CITY){button(add,"choose_camp",()->{atlasCanvas.chooseCamp();scroll=0;refresh.run();});button(add,"survey_notes",()->{showSurvey=!showSurvey;scroll=0;refresh.run();});button(add,"batch",()->{pair=!pair;refresh.run();});button(add,"civil_more",()->{var p=adminPost();if(p!=null)submit(Action.CIVIL_MORE,p.id());});}
            if(desk==Desk.CITY){button(add,"next_trace",()->{atlasCanvas.nextTrace(cityMap.board());scroll=0;refresh.run();});button(add,"trace_scout",()->submit(Action.TRACE_SCOUT,null));}
            if(desk!=Desk.ARMY){button(add,"civil_find",()->{atlasCanvas.nextAlert(cityMap.board());scroll=0;refresh.run();});button(add,"survey_records",()->{atlasRecords=!atlasRecords;scroll=0;refresh.run();});button(add,"expand_atlas",()->{wideAtlas=!wideAtlas;refresh.run();});}
            button(add,"locate",()->{
                var screen=(FieldDeskScreen)net.minecraft.client.Minecraft.getInstance().screen;
                if(desk==Desk.ARMY&&cityMap.selected()!=null)screen.openAtlas(cityMap.selected().pos());
                else if(desk==Desk.MILITARY_CITY&&sectorPost()!=null)screen.openPost(sectorPost().id());
            });
            if(desk==Desk.ARMY)armyButtons(add);
            if(desk==Desk.MILITARY_CITY)for(var action:java.util.List.of(Action.HQ_WARD,Action.HQ_WORKS,Action.HQ_RECON,Action.HQ_SWEEP,Action.HQ_OUTSIDE,Action.HQ_REROUTE,Action.HQ_RETURN,Action.CIVIL_FALLBACK,
                     Action.CIVIL_ROUTINE,Action.CIVIL_HOME,Action.CIVIL_CAMP,Action.CIVIL_EVACUATE,Action.CIVIL_RATIONS,Action.CIVIL_NETWORK)){
                button(add,action.name().toLowerCase(java.util.Locale.ROOT),()->{
                    var source=adminPost();if(source!=null)submit(pair&&action==Action.CIVIL_CAMP?Action.CIVIL_CAMP_PAIR:pair&&action==Action.CIVIL_EVACUATE?Action.CIVIL_EVAC_PAIR:action,source.id());
                });
            }
            return;
        }
        button(add, "reserve", () -> show(Tab.RESERVE));
        button(add, "targets", () -> show(Tab.TARGETS));
        button(add, "missions", () -> show(Tab.MISSIONS));
        button(add, "horde", () -> show(Tab.HORDE));
        button(add, "city", () -> show(Tab.CITY));
        button(add, "city_scout", () -> { var sel = cityMap.selected(); if (sel != null) submit(Action.HORDE_VANGUARD, sel.id()); });
        button(add, "city_march", () -> { var sel = cityMap.selected(); if (sel != null) submit(Action.HORDE_MARCH, sel.id()); });
        button(add, "muster_custom", () -> {
            var sel = cityMap.selected();
            if (sel == null) return;
            var mc = net.minecraft.client.Minecraft.getInstance();
            mc.setScreen(new MusterScreen(mc.screen, sel.id(), state == null ? null : state.horde()));
        });
        button(add, "city_half", () -> { var sel = cityMap.selected(); if (sel != null) submit(Action.HORDE_HALF, sel.id()); });
        button(add,"city_guard",()->submit(Action.HORDE_GUARD,null));
        button(add,"doctrine_overwhelm",()->submit(Action.HORDE_DOCTRINE_OVERWHELM,recallId()));
        button(add,"doctrine_starve",()->submit(Action.HORDE_DOCTRINE_STARVE,recallId()));
        button(add,"doctrine_consolidate",()->submit(Action.HORDE_DOCTRINE_CONSOLIDATE,recallId()));
        button(add,"minds",()->{if(net.minecraft.client.Minecraft.getInstance().screen instanceof SwarmCommandScreen screen)screen.onClose();});
        button(add,"station_one",()->submit(Action.STATION_ONE,stationId()));
        button(add,"station_eight",()->submit(Action.STATION_SQUAD,stationId()));
        button(add,"station_many",()->submit(Action.STATION_COMPANY,stationId()));
        button(add, "elites", () -> { var sel = cityMap.selected(); if (sel != null) submit(Action.HORDE_ELITES, sel.id()); });
        button(add, "horde_link", () -> submit(state.horde().hatch() == null ? Action.HORDE_LINK : Action.HORDE_UNLINK, null));
        button(add, "horde_rally", () -> submit(Action.HORDE_RALLY, null));
        button(add, "horde_vanguard", () -> submit(Action.HORDE_VANGUARD, selectedTarget));
        button(add, "horde_march", () -> submit(Action.HORDE_MARCH, selectedTarget));
        button(add, "horde_recall", () -> submit(Action.HORDE_RECALL, recallId()));
        button(add, "gather", () -> submit(Action.GATHER, null));
        button(add, "auto", () -> submit(state.recruiting() ? Action.AUTO_OFF : Action.AUTO_ON, null));
        button(add, "call", () -> submit(Action.CALL, null));
        button(add, "previous", () -> cycle(-1));
        button(add, "next", () -> cycle(1));
        button(add, "dispatch_squad", () -> submit(Action.DISPATCH_SQUAD, selectedTarget));
        button(add, "dispatch_host", () -> submit(Action.DISPATCH_HOST, selectedTarget));
        button(add, "recall_squad", () -> submit(Action.RECALL_SQUAD, state.squadMission()));
        button(add, "recall_host", () -> submit(Action.RECALL_HOST, state.hostMission()));
        for (int i = 1; i <= 4; i++) {
            int squad = i;
            var b = button(add, "group" + i, () -> chooseGroup(squad));
            b.setMessage(Component.literal(Integer.toString(i)));
            b.setTooltip(Tooltip.create(label("squad", i)));
        }
    }
    private void armyButtons(Consumer<Button> add){
        for(var kind:java.util.List.of("patrol","strike","gunship"))button(add,"request_"+kind,()->net.minecraft.client.Minecraft.getInstance().player.connection.sendCommand("blacklightcity crisis support "+kind));
        button(add,"pause_line",()->{var r=route();if(r!=null)submit(r.paused()?Action.ROUTE_RESUME:Action.ROUTE_PAUSE,r.id());});
        button(add,"move_line",()->submit(Action.ROUTE_MOVE_DEPOT,route().id()));
        button(add,"remove_stop",()->submit(Action.ROUTE_REMOVE_POST,cityMap.selected().id()));
        button(add,"retire_line",()->submit(Action.ROUTE_RETIRE,route().id()));
        for(String key:java.util.List.of("pause_line","move_line","remove_stop","retire_line"))
            controls.get(key).setTooltip(Tooltip.create(label("manage_hint")));
        for(var a:java.util.List.of(Action.HQ_AUTO,Action.HQ_HOLD,Action.HQ_RELIEF,Action.HQ_CLEAR,Action.HQ_WORKS,Action.HQ_AIR,Action.HQ_COVER,Action.HQ_GUNS))
            button(add,a.name().toLowerCase(java.util.Locale.ROOT),()->submit(a,cityMap.selected().id()));
        button(add,"refit",formation::nextKit);
        button(add,"muster_roll",()->{formation.togglePeople();scroll=0;refresh.run();});
    }

    private Button button(Consumer<Button> add, String key, Runnable action) {
        String icon=switch(key){case "front"->desk==Desk.HIVE?"attack":"post";case "services"->"supply";case "radio","hq_recon"->"radio";case "hq","admin"->"hq";case "wings"->"wings";case "hq_ward"->"post";case "hq_sweep"->"attack";case "minds"->"nerve";
            case "atlas","locate","city","city_fit"->"map";case "society"->"group";case "legend"->"post";case "hq_hold"->"hold";case "hq_clear"->"attack";case "hq_relief"->"supply";
            case "hq_works"->"works";case "refit"->"refit";case "hq_auto","auto"->"auto";case "horde","host"->"host";default->"";};
        var button = SwarmHudVisuals.button(key.startsWith("group") ? Component.empty() : label(key), b -> action.run(), icon);
        button.visible = button.active = false;
        controls.put(key, button);
        add.accept(button);
        return button;
    }

    private static Component label(String key, Object... args) {
        return Component.translatable("screen.blacklight.swarm.reserve." + key, args);
    }

    boolean owns(Button button) { return controls.containsValue(button); }
    boolean isOpen() { return tab != null; }
    boolean isCity(){return tab==Tab.CITY;}
    BlockPos mapLocation(){return isCity()&&cityMap.selected()!=null?cityMap.selected().pos():null;}
    private CityFrontView.Marker sectorPost(){
        var posts=atlasCanvas.posts(cityMap.board());
        return posts.size()==1?posts.getFirst():null;
    }
    private CityFrontView.Marker adminPost(){
        var goal=atlasCanvas.sectorCenter();
        if(goal==null)return null;
        var board=cityMap.board();
        var selected=cityMap.selected();
        if(selected!=null&&isPost(selected)&&atlasCanvas.selectedSector(selected.pos())&&post()!=null)return selected;
        return board.markers().stream().filter(m->isPost(m)&&board.theater().posts().stream().anyMatch(p->p.id().equals(m.id()))
                &&Math.abs(Math.floorDiv(m.pos().getX(),256)-Math.floorDiv(goal.getX(),256))<=1
                &&Math.abs(Math.floorDiv(m.pos().getZ(),256)-Math.floorDiv(goal.getZ(),256))<=1)
                .min(java.util.Comparator.comparingDouble(m->m.pos().distSqr(goal))).orElse(null);
    }
    private void ensurePost(){
        if(post()!=null)return;
        var posts=cityMap.board().theater().posts();
        if(!posts.isEmpty())cityMap.selectPost(posts.getFirst().id());
    }
    void acceptBook(com.codex.blacklight.network.FormationBook b){if(isCity()&&sheet==Sheet.HQ){formation.accept(b);refresh.run();}}
    private com.codex.blacklight.network.TheaterView.Post post(){
        var m=cityMap.selected();return m==null?null:cityMap.board().theater().posts().stream().filter(p->p.id().equals(m.id())).findFirst().orElse(null);
    }
    static String resolveDisplayedDoctrine(SwarmCampaignStatePayload state, CityFrontView view, UUID selectedWing) {
        if (view != null && selectedWing != null) {
            for (var f : view.forces()) {
                if (selectedWing.equals(f.order()) && isDoctrineKey(f.mandate())) return f.mandate();
            }
        }
        if (view != null && view.forces().size() == 1 && isDoctrineKey(view.forces().getFirst().mandate())) {
            return view.forces().getFirst().mandate();
        }
        if (state != null && state.horde() != null && isDoctrineKey(state.horde().doctrine())) {
            return state.horde().doctrine();
        }
        return "";
    }

    private static boolean isDoctrineKey(String doc) {
        return "overwhelm".equals(doc) || "starve".equals(doc) || "consolidate".equals(doc);
    }

    private UUID recallId(){
        if(tab!=Tab.CITY)return state.horde().mission();
        var forces=cityMap.board().forces();var m=cityMap.selected();
        if(m!=null)for(var f:forces)if(f.order().equals(m.id()))return f.order();
        return forces.size()==1?forces.getFirst().order():null;
    }
    private CityFrontView.Route route(){
        var mark=cityMap.selected();
        return mark!=null && (isPost(mark)||mark.kind()==CityFrontView.Kind.DEPOT||mark.kind()==CityFrontView.Kind.TRUCK)
                ?cityMap.board().route(mark):null;
    }
    private static boolean isPost(CityFrontView.Marker mark){
        return mark!=null&&(mark.kind()==CityFrontView.Kind.ARMY_POST||mark.kind()==CityFrontView.Kind.WATCH_POST);
    }
    private CityFrontView.Garrison garrison(){
        var m=cityMap.selected();if(m==null||m.id()==null)return null;
        return cityMap.board().garrisons().stream().filter(s->s.post().equals(m.id())||m.occupied()&&
                Math.floorDiv(s.pos().getX(),256)==Math.floorDiv(m.pos().getX(),256)&&
                Math.floorDiv(s.pos().getZ(),256)==Math.floorDiv(m.pos().getZ(),256)).findFirst().orElse(null);
    }
    private UUID stationId(){var g=garrison();return g==null?cityMap.selected().id():g.post();}
    private void turn(int dir){
        if(sheet==Sheet.HQ||sheet==Sheet.WINGS){
            var posts=cityMap.board().theater().posts();
            if(!posts.isEmpty())cityMap.selectPost(posts.get(Math.floorMod(posts.indexOf(post())+dir,posts.size())).id());
        }else cityMap.cycle(dir);
        scroll=0;refresh.run();
    }

    void open(Tab initial) {
        tab = initial;
        group = ClientSwarmCommands.group;
        ticks = 0;
        feedback = null;
        state = null;
        pending = null;
        selectedTarget = null;
        cityMap.reset();
        sheet=pages.getFirst();scroll=0;atlasCanvas.reset();formation.bind(null);
        request(refreshAction(), null);
    }

    void close() { tab = null; }
    void forget(){close();state=null;pending=null;requestedPost=null;formation.bind(null);cityMap.reset();}

    private void show(Tab next) {
        tab = next;
        if (next==Tab.CITY)request(refreshAction(),null);
        refresh.run();
    }
    private Action refreshAction(){
        if(tab!=Tab.CITY)return Action.REFRESH;
        return switch(desk){case HIVE->Action.CITY_MAP;case ARMY->Action.ARMY_DESK;case CITY->Action.PERSONAL_ATLAS;case MILITARY_CITY->Action.MILITARY_ATLAS;};
    }

    private void chooseGroup(int next) {
        if (next == group || pending != null) return;
        group = next;
        state = null;
        feedback = null;
        request(Action.REFRESH, null);
        refresh.run();
    }

    void tick() {
        ticks++;
        if (pending != null && ticks - requestedAt >= 100) {
            pending = null;
            success = false;
            feedback = label("timeout");
            request(refreshAction(), null);
            refresh.run();
        } else if (ticks % 40 == 0 && pending == null) {
            request(refreshAction(), null);
            if(isCity()&&sheet==Sheet.HQ)formation.refreshBook();
        }
    }

    private void request(Action action, UUID target) {
        request(action, target, null);
    }

    private void request(Action action, UUID target, UUID explicitReceiver) {
        var sector=action==Action.TRACE_SCOUT?atlasCanvas.scoutPoint():desk==Desk.MILITARY_CITY?atlasCanvas.sectorCenter():null;
        var policy=atlasCanvas.policy(cityMap.board());var receive=atlasCanvas.receiver();
        if(receive==null&&policy!=null&&(action==Action.CIVIL_CAMP_PAIR||action==Action.CIVIL_EVAC_PAIR))receive=policy.receiver();
        UUID payloadReceiver = explicitReceiver != null ? explicitReceiver
                : action==Action.HQ_AIR||action==Action.HQ_COVER?joint.plane()
                : action==Action.CIVIL_CAMP||action==Action.CIVIL_EVACUATE||action==Action.CIVIL_CAMP_PAIR||action==Action.CIVIL_EVAC_PAIR||action==Action.CIVIL_FALLBACK?receive:null;
        PacketDistributor.sendToServer(new SwarmCampaignRequestPayload(action,group,target,sector,payloadReceiver));
    }

    private void submit(Action action, UUID target) {
        submit(action, target, null);
    }

    private void submit(Action action, UUID target, UUID explicitReceiver) {
        if (state == null || pending != null) return;
        pending = action;
        requestedAt = ticks;
        feedback = null;
        request(action, target, explicitReceiver);
        refresh.run();
    }

    void accept(SwarmCampaignStatePayload fresh) {
        if (!isOpen() || fresh.group() != group) return;
        if(fresh.action()!=refreshAction()&&fresh.action()!=pending)return;
        state = fresh;
        if(isCity()&&fresh.action()==refreshAction()){
            cityMap.accept(fresh.city());
            if(sheet==Sheet.HQ){
                if(requestedPost!=null){
                    cityMap.selectPost(requestedPost);
                    if(post()!=null&&post().id().equals(requestedPost)){formation.bind(post());formation.home();}
                    requestedPost=null;
                }
                ensurePost();
            }
        }
        if (currentTarget() == null)
            selectedTarget = state.targets().isEmpty() ? null : state.targets().getFirst().id();
        if (fresh.action() != Action.REFRESH && fresh.action() == pending) {
            pending = null;
            success = fresh.affected() > 0;
            if(success&&(fresh.action()==Action.CIVIL_CAMP||fresh.action()==Action.CIVIL_EVACUATE||fresh.action()==Action.CIVIL_CAMP_PAIR||fresh.action()==Action.CIVIL_EVAC_PAIR||fresh.action()==Action.CIVIL_FALLBACK||fresh.action()==Action.CIVIL_ROUTINE||fresh.action()==Action.CIVIL_HOME||fresh.action()==Action.CIVIL_NETWORK))atlasCanvas.signed();
            feedback = result(fresh.action(), fresh.affected());
            if(tab==Tab.CITY)request(refreshAction(),null);
        }
        activeDoctrine = resolveDisplayedDoctrine(state, cityMap.board(), recallId());
        refresh.run();
    }

    private static Component result(Action action, int affected) {
        return switch (action) {
            case GATHER -> label(affected > 0 ? "gathered" : "no_recruits", affected);
            case CALL -> label(affected > 0 ? "called" : "no_arrival", affected);
            case AUTO_ON, AUTO_OFF -> label(affected <= 0 ? "refused" : action == Action.AUTO_ON ? "auto_enabled" : "auto_disabled");
            case DISPATCH_SQUAD, DISPATCH_HOST -> label(affected > 0 ? "dispatched" : "no_dispatch", affected);
            case RECALL_SQUAD, RECALL_HOST -> label(affected > 0 ? "recalled" : "no_recall", affected);
            case HORDE_LINK -> label(affected > 0 ? "horde_linked" : "horde_link_failed");
            case HORDE_UNLINK -> label(affected > 0 ? "horde_unlinked" : "refused");
            case HORDE_RALLY, HORDE_VANGUARD, HORDE_MARCH, HORDE_REROUTE, HORDE_HALF, HORDE_GUARD -> label(affected > 0 ? "dispatched" : "no_dispatch", affected);
            case HORDE_RECALL -> label(affected > 0 ? "horde_withdrawn" : "no_recall");
            case HORDE_DOCTRINE_OVERWHELM, HORDE_DOCTRINE_STARVE, HORDE_DOCTRINE_CONSOLIDATE -> label(affected > 0 ? "order_accepted" : "refused", affected);
            case ROUTE_PAUSE,ROUTE_RESUME,ROUTE_RETIRE,ROUTE_REMOVE_POST,ROUTE_MOVE_DEPOT -> label(affected>0?"line_updated":"line_refused");
            case STATION_ONE,STATION_SQUAD,STATION_COMPANY -> label(affected>0?"station_result":"refused",affected);
            case HQ_RECON -> affected>0?label("order_accepted",affected):label("no_scout");
            case HQ_SWEEP -> affected>0?label("order_accepted",affected):label("no_clearance");
            case CIVIL_ROUTINE,CIVIL_HOME,CIVIL_CAMP,CIVIL_EVACUATE,CIVIL_FALLBACK,CIVIL_CAMP_PAIR,CIVIL_EVAC_PAIR,CIVIL_MORE,CIVIL_NETWORK -> label(affected>0?"policy_issued":"policy_refused");
            case CIVIL_RATIONS -> label(affected>0?"rations_requested":"rations_refused");
            case TRACE_SCOUT -> label(affected>0?"scout_following":"scout_unavailable");
            case HQ_OUTSIDE -> label(affected>0?"aid_accepted":"aid_refused");
            case HQ_REROUTE,HQ_RETURN -> label(affected>0?"aid_updated":"aid_refused");
            case HQ_AIR,HQ_COVER,HQ_GUNS -> label(affected>0?"support_sent":"support_refused");
            case HQ_AUTO,HQ_HOLD,HQ_RELIEF,HQ_CLEAR,HQ_WORKS,HQ_WARD,HORDE_ELITES -> label(affected>0?"order_accepted":"refused",affected);
            default -> Component.empty();
        };
    }

    private Target currentTarget() {
        if (state == null || selectedTarget == null) return null;
        for (var target : state.targets()) if (selectedTarget.equals(target.id())) return target;
        return null;
    }

    private void cycle(int offset) {
        var targets = state.targets();
        if (targets.size() < 2) return;
        selectedTarget = targets.get(Math.floorMod(targets.indexOf(currentTarget()) + offset, targets.size())).id();
        refresh.run();
    }

    static int armySidebarWidth(int inner) { return Math.clamp(inner * 28 / 100, 115, 198); }

    static int fitButtonWidth(int split) { return Math.min(96, Math.max(66, split / 3)); }

    static int musterButtonWidth(int split, int fitBtnW) { return Math.max(0, Math.min(split - fitBtnW - 3, 108)); }

    record BottomBarLayout(int fitW, int musterX, int musterW, int statusX, int statusRoom, int titleInset) {}

    static BottomBarLayout cityBottomBarLayout(int split, boolean musterVisible, boolean hasNavArrows) {
        int fitW = fitButtonWidth(split);
        int musterX = fitW + 3;
        int musterW = musterVisible ? musterButtonWidth(split, fitW) : 0;
        int buttonsEnd = musterVisible && musterW > 0 ? musterX + musterW : fitW;
        int statusX = buttonsEnd + 6;
        int statusRoom = Math.max(0, split - statusX);
        int titleInset = hasNavArrows ? 23 : 8;
        return new BottomBarLayout(fitW, musterX, musterW, statusX, statusRoom, titleInset);
    }

    static double armyViewportShare(int screenWidth) {
        int panelW = Math.min(780, screenWidth - 8);
        int inner = Math.max(1, panelW - 20);
        int sb = armySidebarWidth(inner);
        return (inner - sb - 8) / (double) inner;
    }

    void layout(int screenWidth, int screenHeight, SwarmStatePayload roster) {
        for (var button : controls.values()){button.active = button.visible = false;SwarmHudVisuals.organic(button,desk==Desk.HIVE);}
        if (!isOpen()) return;
        if(tab==Tab.CITY){
            width=Math.min(780,screenWidth-8);height=Math.min(460,screenHeight-8);
            left=(screenWidth-width)/2;top=(screenHeight-height)/2;
            int inner=width-20;
            sidebar=desk==Desk.ARMY?armySidebarWidth(inner):Math.clamp(inner*2/5,115,206);
            int split=inner-sidebar-8;
            boolean full=wideAtlas&&sheet==Sheet.ATLAS;cityMap.bounds(left+10,top+51,full?inner:split,mapHeight());
            place("back",inner-50,5,50,true);
            int tabWidth=Math.min(96,(inner-4)/(pages.size()+1));
            for(var page:pages){
                var key=page.name().toLowerCase(java.util.Locale.ROOT);
                if(page==Sheet.FRONT)controls.get(key).setMessage(CommandDesk.txt(desk==Desk.HIVE?"horde_board":"posts_board"));
                if(page==Sheet.SOCIETY)controls.get(key).setMessage(label(desk==Desk.MILITARY_CITY?"civil_management":
                        cityMap.board().theater().atlas().lens()==com.codex.blacklight.network.CensusAtlas.Lens.PROTOTYPE?"civil_intel":"society"));
                if(sheet==Sheet.BRIEFING&&page!=Sheet.BRIEFING){
                    int i=pages.indexOf(page)-1,cell=(inner-6)/2,tall=Math.min(70,(height-104)/2);
                    var board=cityMap.board();
                    int count=switch(page){case HQ->board.theater().posts().size();case FRONT->board.markers().size();
                        case SERVICES->board.routes().size();case WINGS->board.theater().wings().size();default->0;};
                    controls.get(key).setMessage(CommandDesk.txt("brief_"+key,state==null?"…":count));
                    place(key,(i%2)*(cell+6),61+(i/2)*(tall+5),cell,state!=null);
                    controls.get(key).setHeight(tall);
                }else{
                    if(page==Sheet.HQ||page==Sheet.SERVICES||page==Sheet.WINGS)controls.get(key).setMessage(label(key));
                    place(key,pages.indexOf(page)*tabWidth,28,tabWidth-2,true);
                }
                if(page==sheet)select(key);
            }
            if(sheet==Sheet.BRIEFING)return;
            if(desk==Desk.HIVE)place("minds",tabWidth,28,tabWidth-2,true);
            if(sheet==Sheet.HQ)formation.bind(post());
            controls.get("city_fit").setMessage(sheet==Sheet.WINGS?CommandDesk.txt("back_group"):label(sheet==Sheet.HQ?"home_unit":atlasPage()?"atlas_back":"city_fit"));
            int fitBtnW=fitButtonWidth(split);
            place("city_fit",0,height-25,fitBtnW,state!=null);
            if(desk!=Desk.HIVE){
                boolean atlas=desk!=Desk.ARMY;
                controls.get("locate").setMessage(CommandDesk.txt(atlas?"open_post":"locate_sector"));
                if(!atlas||desk==Desk.MILITARY_CITY&&atlasPage()&&sectorPost()!=null)place("locate",inner-tabWidth,28,tabWidth,atlas||cityMap.selected()!=null);
            }
            detailBottom=height-31;
            if(sheet==Sheet.ATLAS){controls.get("expand_atlas").setMessage(CommandDesk.txt(full?"vis_split":"vis_expand"));int expandW=full?Math.min(118,inner-fitBtnW-5):Math.min(split-fitBtnW-5,108);place("expand_atlas",fitBtnW+3,height-25,expandW,true);if(!full){controls.get("survey_records").setMessage(CommandDesk.txt(atlasRecords?"vis_overview":"vis_records"));place("survey_records",inner-sidebar,height-25,sidebar,true);}}
            if(sheet==Sheet.SOCIETY)place("civil_find",fitBtnW+3,height-25,Math.min(96,split-fitBtnW-3),atlasCanvas.hasAlerts(cityMap.board()));
            if(sheet==Sheet.SOCIETY&&desk==Desk.CITY&&cityMap.board().theater().atlas().lens()==com.codex.blacklight.network.CensusAtlas.Lens.PROTOTYPE){
                int half=sidebar/2;place("next_trace",inner-sidebar,height-45,half-1,!cityMap.board().theater().traces().isEmpty());
                place("trace_scout",inner-sidebar+half,height-45,half-1,atlasCanvas.scoutPoint()!=null&&pending==null);detailBottom=height-49;return;
            }
            if(sheet==Sheet.SOCIETY&&desk==Desk.MILITARY_CITY){
                var origin=adminPost();var sector=atlasCanvas.sectorCenter();
                 var station=origin==null?null:cityMap.board().theater().posts().stream().filter(p->p.id().equals(origin.id())).findFirst().orElse(null);
                 if(station!=null&&station.crisis()){place("survey_notes",inner-sidebar,height-25,sidebar,true);return;}
                boolean local=origin!=null&&atlasCanvas.selectedSector(origin.pos());
                boolean canIssue=station!=null&&pending==null&&(local||station.grade()==6);
                 var policy=atlasCanvas.policy(cityMap.board());int i=0,half=sidebar/2,side=inner-sidebar;
                 controls.get("batch").setMessage(CommandDesk.txt(pair?"batch_two":"batch_all"));place("batch",0,height-45,Math.min(split/2,80),canIssue);
                  if(policy!=null&&policy.remaining()>=0)place("civil_more",83,height-45,Math.min(80,split-84),canIssue&&policy.remaining()==0);
                  int netX=policy!=null&&policy.remaining()>=0?165:83;place("civil_network",netX,height-45,Math.min(85,split-netX),canIssue&&(policy==null||policy.network().isEmpty()||policy.npc()!=null));
                for(var rule:com.codex.blacklight.network.TheaterView.CivilRule.values()){
                    String key="civil_"+rule.name().toLowerCase(java.util.Locale.ROOT);
                     boolean selected=sector!=null&&(policy==null||policy.network().isEmpty())&&rule==(policy==null?com.codex.blacklight.network.TheaterView.CivilRule.ROUTINE:policy.rule());
                     boolean change=(rule==com.codex.blacklight.network.TheaterView.CivilRule.CAMP||rule==com.codex.blacklight.network.TheaterView.CivilRule.EVACUATE)&&(atlasCanvas.receiver()!=null&&!atlasCanvas.receiver().equals(policy==null?null:policy.receiver())||policy!=null&&pair!=(policy.remaining()>=0));
                    controls.get(key).setMessage(selected&&!change?Component.literal("✓ ").append(label(key)):label(key));
                    place(key,side+(i%2)*half,height-83+i/2*19,half-1,canIssue&&(!selected||change));
                    if(selected&&!change)select(key);
                    i++;
                }
                place("civil_rations",side,height-45,half-1,local&&canIssue&&!station.foodRequested());
                place("choose_camp",side+half,height-45,half-1,canIssue);
                if(station!=null){var next=station.nextDelivery();controls.get("civil_rations").setTooltip(Tooltip.create(next==null?CommandDesk.txt("food_unassigned"):CommandDesk.txt("food_change",next.getX(),next.getZ(),origin.pos().getX(),origin.pos().getZ())));}
                controls.get("survey_notes").setMessage(label(showSurvey?"live_board":"survey_notes"));
                 place("survey_notes",side,height-25,half-1,true);
                 if(policy!=null&&atlasCanvas.receiver()!=null)place("civil_fallback",side+half,height-25,half-1,canIssue&&(policy.rule()==com.codex.blacklight.network.TheaterView.CivilRule.CAMP||policy.rule()==com.codex.blacklight.network.TheaterView.CivilRule.EVACUATE));
                detailBottom=height-86;return;
            }
            if(sheet==Sheet.ADMIN){
                var origin=adminPost();boolean local=origin!=null&&atlasCanvas.selectedSector(origin.pos()),free=origin!=null&&pending==null;
                int side=inner-sidebar,half=sidebar/2;
                 boolean crisisAdmin=origin!=null&&cityMap.board().theater().posts().stream().anyMatch(p->p.id().equals(origin.id())&&p.crisis());
                 if(crisisAdmin)return;
                 int i=0;for(String key:java.util.List.of("hq_ward","hq_works","hq_recon","hq_sweep","hq_outside")){
                     boolean field=key.equals("hq_recon")||key.equals("hq_sweep");
                     place(key,side+(i%2)*half,height-83+i/2*19,half-1,free&&(field||local));i++;
                }
                 var trip=cityMap.board().theater().relief();if(trip.to()!=null&&trip.stage()!=4&&trip.stage()!=6&&trip.stage()!=7){
                     place("hq_reroute",side+half,height-45,half-1,free&&local&&!origin.pos().equals(trip.to()));
                     place("hq_return",side,height-25,half-1,free&&local);}
                 detailBottom=height-86;return;
             }
             if(atlasPage())return;
            boolean cycle=sheet==Sheet.HQ||sheet==Sheet.WINGS?cityMap.board().theater().posts().size()>1:!cityMap.board().markers().isEmpty();
            place("city_previous",inner-sidebar,51,20,cycle);
            place("city_next",inner-20,51,20,cycle);
            detailBottom=height-31;
            int side=inner-sidebar,half=sidebar/2;
            if(sheet==Sheet.RADIO)return;
            var mark=cityMap.selected();var route=route();
             if(sheet==Sheet.WINGS){joint.bind(post()==null?null:post().id());var v=joint.selected(cityMap.board().theater());boolean free=post()!=null&&pending==null;
                  if(post()!=null&&post().crisis()){if(post().grade()>=3){place("request_patrol",side,height-85,sidebar,free);place("request_strike",side,height-65,sidebar,free);place("request_gunship",side,height-45,sidebar,free&&post().watch());detailBottom=height-89;}return;}
                 if(v!=null){String key=v.fighter()?"hq_cover":"hq_air";controls.get(key).setMessage(CommandDesk.txt("dispatch_serial",v.id().toString().substring(0,8)));place(key,side,height-64,sidebar,free&&(v.status().equals("berth")||v.status().equals("shore"))&&v.pilot()!=null);}
                place("hq_guns",side,height-44,sidebar,free);detailBottom=height-67;return;}
            if(sheet==Sheet.HQ){
                var post=mark==null?null:cityMap.board().theater().posts().stream().filter(p->p.id().equals(mark.id())).findFirst().orElse(null);
                if(post!=null&&post.grade()>=0){
                      int i=0;for(String key:java.util.List.of("hq_auto","hq_hold","hq_relief","hq_clear")){
                           if(post.grade()>0||!key.equals("hq_auto"))place(key,side+i%2*half,height-62+i/2*19,half-1,pending==null);i++;
                     }
                        if(!post.crisis()&&post.grade()>0)place("hq_works",side,height-24,sidebar,pending==null);
                      if(formation.editable()){int slot=fitButtonWidth(split)+3;place("refit",slot,height-25,Math.min(96,split-69-slot),pending==null);}
                      controls.get("muster_roll").setMessage(CommandDesk.txt(formation.peoplePage()?"roll_back":"roll_open"));place("muster_roll",split-67,height-25,67,true);
                     detailBottom=height-81;
                }return;
            }
            if(sheet==Sheet.SERVICES){
                if(route==null)return;
                var player=net.minecraft.client.Minecraft.getInstance().player;
                boolean editing=route.manageable() && !route.retiring() && !route.moving() && pending==null && player!=null;
                boolean depot=editing && route.depot().closerToCenterThan(player.position(),12);
                controls.get("pause_line").setMessage(label(route.paused()?"resume_line":"pause_line"));
                place("pause_line",side,height-65,half-1,depot);
                place("move_line",side+half,height-65,sidebar-half,depot&&route.transit()!=CityFrontView.Transit.LOST);
                place("remove_stop",side,height-45,half-1,isPost(mark)&&editing&&(depot||mark.pos().closerToCenterThan(player.position(),12)));
                place("retire_line",side+half,height-45,sidebar-half,depot);
                detailBottom=height-69;return;
            }
            if(desk!=Desk.HIVE||state==null||!state.unlocked())return;
            boolean free=state!=null && state.unlocked() && state.battleEnabled() && pending==null && cityMap.board().forces().size()<4 && state.horde().ready()>0;
            boolean send=free && cityMap.selected()!=null && cityMap.selected().targetable();
            var garrison=garrison();
            boolean station=state.battleEnabled() && pending==null && (garrison!=null && garrison.canStation()
                    ||isPost(mark)&&cityMap.board().forces().stream().anyMatch(f->f.order().equals(mark.id())));
            boolean docReady=pending==null && state.battleEnabled() && (state.horde().ready()>0 || !cityMap.board().forces().isEmpty());
            int docCell=sidebar/3;
            place("doctrine_overwhelm",side,height-105,docCell-1,docReady);
            place("doctrine_starve",side+docCell,height-105,docCell-1,docReady);
            place("doctrine_consolidate",side+2*docCell,height-105,sidebar-2*docCell,docReady);
            activeDoctrine = resolveDisplayedDoctrine(state, cityMap.board(), recallId());
            if (!activeDoctrine.isEmpty()) select("doctrine_"+activeDoctrine);
            if(station){
                place("elites",side,height-85,sidebar,isPost(mark)&&pending==null);
                int cell=sidebar/3;
                place("station_one",side,height-65,cell-1,true);
                place("station_eight",side+cell,height-65,cell-1,true);
                place("station_many",side+2*cell,height-65,sidebar-2*cell,true);
                detailBottom=height-109;
            }else {
            place("city_half",side,height-85,half-1,send);
            place("city_guard",side+half,height-85,sidebar-half,free && state.horde().hatch()!=null
                     && cityMap.board().forces().stream().noneMatch(f->f.guarding()&&f.to().equals(state.horde().hatch())));
            place("city_scout",side,height-65,half-1,send);
             place("city_march",side+half,height-65,sidebar-half,send);
              int fitWidth=fitButtonWidth(split);
              int musterW=musterButtonWidth(split,fitWidth);
              if(musterW>0)place("muster_custom",fitWidth+3,height-25,musterW,send);
            detailBottom=height-109;
            }
            place("horde_recall",side,height-45,sidebar,pending==null && recallId()!=null);
            return;
        }
        width = Math.min(412, screenWidth - 10);
        left = (screenWidth - width) / 2;
        top = Math.max(2, (screenHeight - 181) / 2);
        int inner = width - 20;
        place("back", inner - 52, 5, 52, true);
        int quarter = inner / 4, cell = inner / 3, fifth=inner/5;
        place("reserve", 0, 40, fifth - 2, true);
        place("targets", fifth, 40, fifth - 2, true);
        place("missions", fifth * 2, 40, fifth - 2, true);
        place("horde", fifth * 3, 40, fifth - 2, true);
        place("city", fifth * 4, 40, inner - fifth * 4, true);
        select(tab.name().toLowerCase(java.util.Locale.ROOT));
        boolean ready = state != null && state.unlocked() && pending == null;
        if (tab == Tab.HORDE) {
            var h = state == null ? SwarmCampaignStatePayload.Horde.EMPTY : state.horde();
            place("horde_link", inner - 80, 63, 80, ready && (state.battleEnabled() || h.hatch() != null));
            controls.get("horde_link").setMessage(label(h.hatch() == null ? "horde_link" : "horde_unlink"));
            boolean choose = ready && state.targets().size() > 1;
            place("previous", inner - 49, 86, 23, choose);
            place("next", inner - 24, 86, 23, choose);
            boolean depart = ready && state.battleEnabled() && h.ready() > 0;
            place("horde_rally", 0, 129, quarter - 2, depart);
            place("horde_vanguard", quarter, 129, quarter - 2, depart && currentTarget() != null);
            place("horde_march", 2 * quarter, 129, quarter - 2, depart && currentTarget() != null);
            place("horde_recall", 3 * quarter, 129, inner - 3 * quarter, ready && h.mission() != null);
            return;
        }
        if (tab == Tab.RESERVE) {
            place("gather", 0, 82, cell - 2, ready && state.home() + state.away() < state.capacity());
            place("auto", cell, 82, cell - 2, ready);
            controls.get("auto").setMessage(label(state != null && state.recruiting() ? "auto_stop" : "auto"));
            if (state != null && state.recruiting()) select("auto");
            place("call", cell * 2, 82, inner - 2 * cell,
                    ready && state.home() > 0 && roster != null && roster.usedPoints() < roster.capacity());
            return;
        }
        for (int i = 1; i <= 4; i++) {
            place("group" + i, inner - (5 - i) * 24, 64, 22, pending == null);
            if (i == group) select("group" + i);
        }
        if (tab == Tab.MISSIONS) {
            place("recall_squad", inner - 65, 89, 65, ready && state.squadMission() != null
                    && !state.squadMission().equals(state.hostMission()));
            place("recall_host", inner - 65, 115, 65, ready && state.hostMission() != null);
        } else {
            boolean canPage = state != null && state.targets().size() > 1;
            place("previous", inner - 49, 89, 23, canPage);
            place("next", inner - 24, 89, 23, canPage);
            boolean dispatch = ready && state.battleEnabled() && currentTarget() != null;
            boolean availableSquad = roster != null && roster.members().stream().anyMatch(m -> m.group() == group);
            place("dispatch_squad", 0, 129, inner / 2 - 2, dispatch && state.squadMission() == null && availableSquad);
            place("dispatch_host", inner / 2, 129, inner - inner / 2, dispatch && state.home() > 0 && state.hostMission() == null);
            controls.get("dispatch_squad").setMessage(label("dispatch_squad", group));
        }
    }

    private void place(String id, int x, int y, int w, boolean enabled) {
        var b = controls.get(id);
        b.setX(left + 10 + x);
        b.setY(top + y);
        b.setWidth(w);
        b.setHeight(17);
        b.visible = true;
        b.active = enabled;
        SwarmHudVisuals.style(b, false, null, 0, -1);
    }

    private void select(String id) { SwarmHudVisuals.style(controls.get(id), true, null, 0, -1); }

    void render(GuiGraphics g, Font font,int mouseX,int mouseY) {
        int inner = width - 20;
        int x = left + 10;
        if(tab==Tab.CITY) {
            var branch=sheet==Sheet.HQ?formation.style():sheet==Sheet.WINGS?joint.style(cityMap.board().theater()):null;
            if(sheet==Sheet.BRIEFING){
                g.fill(left,top,left+width,top+height,0xe4121e1c);
                g.fill(left+6,top+6,left+width-6,top+25,0xff33463b);
                CommandArt.HQ.draw(g,x,top+7,16,0xfff1c486);
                CommandDesk.clipped(g,font,CommandDesk.txt("army_room").getString(),x+23,top+11,width-90,CommandDesk.INK);
                CommandDesk.clipped(g,font,CommandDesk.txt("brief_choose").getString(),x,top+49,inner,0xffe8c387);
                CommandDesk.clipped(g,font,CommandDesk.txt("return_hint",ClientSwarmCommands.RETURN_TO_BODY.getTranslatedKeyMessage()).getString(),x,top+height-17,inner,CommandDesk.MUTED);
                return;
            }
            CommandDesk.shell(g,font,left,top,width,height,wideAtlas&&sheet==Sheet.ATLAS?0:sidebar,desk,cityMap.board(),branch);
            var h=state==null?SwarmCampaignStatePayload.Horde.EMPTY:state.horde();
            var view=cityMap.board();
            if(sheet==Sheet.HQ)formation.draw(g,font,x,top+51,inner-sidebar-8,height-81,mouseX,mouseY,view.theater(),id->{cityMap.selectPost(id);sheet=Sheet.WINGS;joint.bind(id);scroll=0;refresh.run();});
            else if(sheet==Sheet.WINGS)joint.draw(g,font,x,top+51,inner-sidebar-8,height-81,view.theater(),mouseX,mouseY);
            else if(atlasPage())atlasCanvas.draw(g,font,x,top+51,wideAtlas&&sheet==Sheet.ATLAS?inner:inner-sidebar-8,mapHeight(),view,mouseX,mouseY,sheet==Sheet.SOCIETY,wideAtlas&&sheet==Sheet.ATLAS);
            else cityMap.draw(g,font,h,desk==Desk.HIVE);
            int right=x+inner-sidebar;
            if(wideAtlas&&sheet==Sheet.ATLAS){
                atlasCanvas.drawFloatingCard(g,font,view);
                return;
            }
            var m=cityMap.selected();
            var title=m==null?label("city_no_sites"):m.occupied()?label("city_occupied",CityOperationsMap.name(m.kind())):CityOperationsMap.name(m.kind());
            boolean hasNavArrows=controls.get("city_previous")!=null&&controls.get("city_previous").visible;
            boolean musterVisible=controls.get("muster_custom")!=null&&controls.get("muster_custom").visible;
            var bar=cityBottomBarLayout(inner-sidebar-8,musterVisible,hasNavArrows);
            CommandDesk.title(g,font,right,top+51,sidebar,sheet==Sheet.WINGS?joint.title(view.theater()):atlasPage()?atlasCanvas.title():title,branch!=null?branch.accent:m==null?CommandDesk.INK:CityOperationsMap.color(m.kind()),bar.titleInset());
            drawSheet(g,font,right,m,view,h);
               if(sheet==Sheet.WINGS&&bar.statusRoom()>=28)CommandDesk.clipped(g,font,CommandDesk.txt("asset_help").getString(),x+bar.statusX(),top+height-20,bar.statusRoom(),0xffb9c2b8);
               else if(sheet!=Sheet.SOCIETY&&sheet!=Sheet.HQ&&sheet!=Sheet.ATLAS&&bar.statusRoom()>=28)line(g,font,atlasPage()?CommandDesk.txt("atlas_help"):
                    label("city_fronts",view.routes().size(),view.forces().size()),x+bar.statusX(),top+height-20,bar.statusRoom(),0xffb9c2b8);
              if(sheet==Sheet.HQ&&post()!=null&&post().grade()>=0){int yy=top+height-78;
                  g.fill(right,yy,right+sidebar,yy+14,0xffe8b45a);
                  CommandDesk.clipped(g,font,CommandDesk.txt("scope",formation.commandScope()).getString(),right+4,yy+3,sidebar-8,0xff25382f);
                  controls.get("hq_works").setMessage(CommandDesk.txt("post_works",m.pos().getX(),m.pos().getZ()));}
              if(feedback!=null||pending!=null){boolean half=sheet==Sheet.SOCIETY&&desk==Desk.MILITARY_CITY;
                  int yy=sheet==Sheet.HQ?top+height-93:top+height-20;if(sheet==Sheet.HQ)g.fill(right,yy-2,right+sidebar,yy+10,0xff263936);
                  line(g,font,pending!=null?label("pending"):feedback,right+(half?sidebar/2:0),yy,half?sidebar/2:sidebar,0xffeed2a2);}
            return;
        }
        SwarmHudVisuals.panel(g, left, top, left + width, top + 181);
        g.drawString(font, label("title"), x, top + 10, 0xFFFFC6A5);
        line(g, font, state == null ? label("loading") : tab == Tab.HORDE ? label("horde_strength",
                        state.horde().ready(), state.horde().marching(), state.horde().field()) : label("strength", state.home(), state.away(), state.capacity()),
                x, top + 27, inner, 0xFFE4D8D1);
        if (tab == Tab.HORDE) {
            var h = state == null ? SwarmCampaignStatePayload.Horde.EMPTY : state.horde();
            line(g, font, h.hatch() == null ? label("horde_near") : label("horde_source", h.hatch().toShortString()),
                    x, top + 67, inner - 83, 0xFFE4D8D1);
            var target = currentTarget();
            Component route = h.target() != null ? label("horde_destination", h.target().toShortString())
                    : target != null ? label("target", state.targets().indexOf(target) + 1, state.targets().size(), target.pos().toShortString())
                    : label("no_targets");
            line(g, font, route, x, top + 90, inner - 51, 0xFFF3C381);
            line(g, font, label("horde_losses", h.wounded(), h.losses(), h.fieldLimit()), x, top + 111, inner, 0xFFC5B4AC);
            if (h.lastRetreat() >= 0) line(g, font, label("horde_report", h.lastRetreat(), h.lastBattleLoss()), x, top + 149, inner, 0xFFE4D8D1);
        } else if (tab == Tab.RESERVE) {
            line(g, font, label("field_recruitment"), x, top + 68, inner, 0xFFE4D8D1);
            line(g, font, label("gather_note"), x, top + 109, inner, 0xFFCDC0BB);
            line(g, font, label("call_note"), x, top + 123, inner, 0xFFCDC0BB);
        } else {
            line(g, font, label("squad", group), x, top + 68, inner - 100, 0xFFF3C381);
            if (tab == Tab.TARGETS) {
                var target = currentTarget();
                if (target == null) {
                    line(g, font, label(state == null ? "loading" : "no_targets"), x, top + 93, inner - 51, 0xFFE4D8D1);
                    if (state != null) line(g, font, label(state.battleEnabled() ? "target_hint" : "battle_off"),
                            x, top + 111, inner, 0xFFC5B4AC);
                } else {
                    int index = state.targets().indexOf(target) + 1;
                    line(g, font, label("target", index, state.targets().size(), target.pos().toShortString()),
                            x, top + 93, inner - 51, 0xFFE4D8D1);
                     line(g, font, label("forces", target.frontline(), target.reserves()<0?"?":target.reserves()), x, top + 111, inner, 0xFFC5B4AC);
                }
            } else {
                line(g, font, label("squad_mission", group, location(state == null ? null : state.squadPos())), x, top + 93, inner - 69, 0xFFE4D8D1);
                line(g, font, label("host_mission", location(state == null ? null : state.hostPos())), x, top + 119, inner - 69, 0xFFE4D8D1);
            }
        }
        Component message = pending != null ? label("pending")
                : state != null && !state.unlocked() ? label("locked") : feedback;
        if (message != null) line(g, font, message, x, top + 160, inner, success && pending == null ? 0xFFB0E6CD : 0xFFF3C381);
    }
    private void drawSheet(GuiGraphics g,Font font,int x,CityFrontView.Marker m,CityFrontView view,SwarmCampaignStatePayload.Horde h){
        final int ink=0xffe9e5db,muted=0xffb6c0b7,mint=0xffa4d4b7,amber=0xffeac58a;
        int start=top+74, end=top+detailBottom;
        if(end<=start)return;
        int[] y={start-scroll};
        java.util.function.BiConsumer<Component,Integer> row=(message,color)->{
            for(var text:font.split(message,sidebar-8)){g.drawString(font,text,x+2,y[0],color,false);y[0]+=font.lineHeight+2;}
            y[0]+=4;
        };
        g.enableScissor(x,start,x+sidebar,end);
        var graph=(java.util.function.Consumer<int[]>)counts->{var v=new SurveyDisplay(g,font,x+2,y[0],sidebar-7);v.activity(counts);y[0]=v.y;};
        try{
            if(sheet==Sheet.ADMIN){
                var origin=adminPost();
                if(origin==null)row.accept(CommandDesk.txt("admin_choose"),muted);
                else{
                    var p=view.theater().posts().stream().filter(v->v.id().equals(origin.id())).findFirst().orElseThrow();
                    row.accept(CommandDesk.txt("dispatch_post",origin.pos().getX(),origin.pos().getZ()),mint);
                    var aid=view.theater().relief();row.accept(CommandDesk.txt("outside_pool",aid.lots()),amber);
                    if(aid.to()!=null){row.accept(CommandDesk.txt("outside_trip",CommandDesk.txt("aid_stage"+aid.stage()),aid.arrived(),aid.lost()),ink);
                        row.accept(CommandDesk.txt("outside_position",aid.gate().getX(),aid.gate().getZ(),aid.last().getX(),aid.last().getZ()),muted);
                        row.accept(CommandDesk.txt("outside_receipt",aid.food(),aid.walls()),ink);}
                    row.accept(CommandDesk.txt("ward_plan",CommandDesk.txt("ward_plan"+p.wardPlan())),ink);
                     row.accept(CommandDesk.txt("construction",p.built(),CommandDesk.txt("work"+p.workState()),CommandDesk.txt("plan"+p.workMode())),amber);
                     if(p.workMode()==3)row.accept(CommandDesk.txt("fort_progress",p.fortBuilt()),amber);
                     row.accept(label("hq_strategy",label("strategy_"+p.strategy().toLowerCase(java.util.Locale.ROOT))),mint);
                     row.accept(label("hq_supply_state",label("supply_"+p.supplyState().toLowerCase(java.util.Locale.ROOT))),supplyColor(p.supplyState(),mint,amber));
                    row.accept(CommandDesk.txt("mission_hint"),muted);
                }
            }else if(sheet==Sheet.SOCIETY){
                if(desk==Desk.MILITARY_CITY){if(showSurvey)atlasCanvas.daily(view.theater().atlas(),row,graph);else atlasCanvas.civilDesk(view,adminPost(),row,(station,food)->{
                    int w=(sidebar-6)/3,yy=y[0];String[] labels={"on_site","en_route","food_store"};
                    String[] values={station.arrived()+"/"+(station.campCapacity()<0?"?":station.campCapacity()),""+station.travelling(),food<0?"?":""+food};
                    for(int i=0;i<3;i++){int xx=x+2+i*w;g.fill(xx,yy,xx+w-1,yy+30,0xff172928);
                        g.drawString(font,values[i],xx+3,yy+4,i==0?mint:ink,false);CommandDesk.clipped(g,font,CommandDesk.txt(labels[i]).getString(),xx+3,yy+17,w-5,muted);}
                     y[0]+=33;int cap=station.campCapacity(),area=sidebar-9;CommandDesk.clipped(g,font,CommandDesk.txt("vis_berths").getString(),x+3,y[0],area,muted);y[0]+=12;
                     g.fill(x+3,y[0],x+3+area,y[0]+6,0xff485950);if(cap>0){int a=area*Math.min(cap,station.arrived())/cap,b=area*Math.min(cap,station.arrived()+station.travelling())/cap;
                         if(a>0)g.fill(x+3,y[0],x+3+a,y[0]+6,mint);if(b>a)g.fill(x+3+a,y[0],x+3+b,y[0]+6,amber);}y[0]+=13;
                });}
                else{if(view.theater().atlas().lens()==com.codex.blacklight.network.CensusAtlas.Lens.PROTOTYPE)atlasCanvas.impressions(view,row);
                    atlasCanvas.daily(view.theater().atlas(),row,graph);}
            }
            else if(sheet==Sheet.LEGEND){for(int i=0;i<PlaceSign.values().length;i++){var sign=PlaceSign.values()[i];int xx=x+(i%2)*(sidebar/2),yy=y[0]+(i/2)*17;sign.draw(g,xx,yy,14);CommandDesk.clipped(g,font,sign.label(),xx+17,yy+3,sidebar/2-20,ink);}y[0]+=90;atlasCanvas.legend(view,row);}
            else if(sheet==Sheet.ATLAS){
                boolean compactAtlas=(end-start)<220;
                y[0]=atlasCanvas.drawDistrictCard(g,font,x+2,y[0],sidebar-6,view,compactAtlas);
                var visual=atlasRecords?null:new SurveyDisplay(g,font,x+1,y[0],sidebar-5,compactAtlas);atlasCanvas.details(view,row,(red,count,lo,hi,scale)->{
                int startX=x+5,room=sidebar-12,accent=red?0xfff1a095:0xff96d6c2;
                String actual=CommandDesk.txt(red?"infected_count":"resident_count",count).getString(),estimate=lo+"–"+hi;
                CommandDesk.clipped(g,font,actual,startX,y[0],room-font.width(estimate)-5,ink);
                g.drawString(font,estimate,startX+room-font.width(estimate),y[0],accent,false);
                int bar=y[0]+12;
                int a=startX+(int)((long)lo*(room-1)/scale),b=startX+(int)((long)hi*(room-1)/scale);
                int point=startX+(int)((long)count*(room-1)/scale);
                g.hLine(startX,startX+room-1,bar,0xff4d6570);
                g.fill(a,bar-1,b+1,bar+2,accent);g.vLine(a,bar-2,bar+2,accent);g.vLine(b,bar-2,bar+2,accent);
                g.fill(point-1,bar-2,point+2,bar+3,0xfff5edce);
                y[0]+=24;
            },visual);if(visual!=null)y[0]=visual.y;}
            else if(sheet==Sheet.WINGS){joint.details(view.theater(),row);}
            else if(sheet==Sheet.HQ){
                var p=m==null?null:view.theater().posts().stream().filter(post->post.id().equals(m.id())).findFirst().orElse(null);
                if(p==null)row.accept(label("no_observations"),muted);
                else{
                    y[0]=formation.insignia(g,font,x+2,y[0],sidebar-6);
                    formation.details(row);
                    var station=view.theater().station(p.id());if(station!=null)row.accept(CommandDesk.txt("muster_roll",station.people().size()),mint);
                    row.accept(CommandDesk.txt("garrison").copy().append("  "+m.strength()),muted);
                    if(p.grade()>=0)row.accept(CommandDesk.txt("reinforced").copy().append("  "+p.forward()),muted);
                     if(p.living()>=0)row.accept(label("hq_strength",p.living(),p.available(),p.lost()),ink);
                     row.accept(CommandDesk.txt("construction",p.built(),CommandDesk.txt("work"+p.workState()),CommandDesk.txt("plan"+p.workMode())),amber);
                     if(p.workMode()==3)row.accept(CommandDesk.txt("fort_progress",p.fortBuilt()),amber);
                    if(p.grade()>=0)row.accept(label("hq_stores",p.armor(),p.ammunition()),ink);
                    if(p.grade()>=0)row.accept(label("hq_policy",label("hq_"+p.policy().toLowerCase(java.util.Locale.ROOT))),muted);
                    if(p.grade()>=0){
                        row.accept(label("hq_strategy",label("strategy_"+p.strategy().toLowerCase(java.util.Locale.ROOT))),mint);
                        row.accept(label("hq_supply_state",label("supply_"+p.supplyState().toLowerCase(java.util.Locale.ROOT))),supplyColor(p.supplyState(),mint,amber));
                    }
                }
            }else if(sheet==Sheet.RADIO){
                var q=view.chapter();
                row.accept(label("chapter_title"),mint);
                if(q.step().isEmpty())row.accept(label("chapter_unknown"),muted);
                else {
                    row.accept(label("chapter_"+q.step(),q.goal().getX(),q.goal().getZ()),ink);
                    if(q.required()>0)row.accept(Component.literal(Math.min(q.required(),q.progress())+" / "+q.required()),amber);
                }
                y[0]+=4;row.accept(label("reports_title"),mint);
                for(var r:view.reports().reversed())row.accept(label("report_"+r.event().name().toLowerCase(java.util.Locale.ROOT),
                        r.to().getX()+", "+r.to().getZ(),r.amount()),ink);
            }else if(m!=null){
                row.accept(Component.literal("X "+m.pos().getX()+"    Z "+m.pos().getZ()),muted);
                if(sheet==Sheet.FRONT){
                     row.accept(label("city_units",m.strength()<0?"?":m.strength(),m.hostile()<0?"?":m.hostile(),m.losses()<0?"?":m.losses()),ink);
                    for(var chain:view.chains())if(chain.post().equals(m.id())){
                        y[0]+=3;
                        row.accept(label(chain.infected()?"swarm_intent":"human_intent",label("intent_"+chain.intent().name().toLowerCase(java.util.Locale.ROOT))),chain.infected()?0xffe69b8d:mint);
                        var chief=Component.translatable(chain.chiefName());
                        if(chain.chief().equals(chain.captain()))row.accept(label("local_chain",chief,chain.followers()),ink);
                        else{
                            row.accept(label("chain_chief",chief),ink);
                            row.accept(label("chain_captain",Component.translatable(chain.captainName()),chain.followers()),ink);
                        }
                        if(chain.acting())row.accept(label("acting"),muted);
                    }
                    var garrison=garrison();if(garrison!=null)row.accept(label("occupants",garrison.ranks()),amber);
                    for(var community:view.communities())if(community.post().equals(m.id())){
                        row.accept(label("community",community.residents(),community.hungry(),community.sheltering()),ink);
                        if(!community.vehicle().isEmpty()){
                            var vehicle=Component.translatable("civil.blacklight."+community.vehicle());
                            boolean plain=community.vehicle().equals("apc")||community.vehicle().equals("tank");
                            row.accept(plain?label("support_chassis",vehicle):label("support",vehicle,community.supplies()),mint);
                        }
                    }
                    if(desk==Desk.HIVE&&state!=null&&state.unlocked())row.accept(label("city_horde",h.ready(),h.marching()+h.field()),muted);
                }else {
                    var route=route();
                    if(route==null)row.accept(label("city_select_convoy"),muted);
                    else {
                        if(m.kind()==CityFrontView.Kind.TRUCK){CommandArt.chassis(g,2,x+2,y[0],86,0xffc5d7c5);y[0]+=42;row.accept(Component.literal("MTVR MK23 / MK25"),mint);row.accept(CommandDesk.txt("mtvr_size"),ink);}
                        row.accept(CityOperationsMap.name(route.transit()),mint);
                        row.accept(label("city_logistics",route.depotStock(),route.cargo(),route.delivered()),ink);
                        if(isPost(m)&&m.stock()>=0)row.accept(label("city_stock",m.stock()),amber);
                        if(route.destination()!=null)row.accept(label("route_destination",route.destination().getX(),route.destination().getZ()),ink);
                        var player=net.minecraft.client.Minecraft.getInstance().player;
                        if(!route.manageable())row.accept(label("read_only"),muted);
                        else if(player!=null)row.accept(label("distance_depot",(int)Math.sqrt(route.depot().distToCenterSqr(player.position()))),muted);
                    }
                }
            }else row.accept(label("city_no_sites"),muted);
        }finally{g.disableScissor();}
        scrollMax=Math.max(0,y[0]+scroll-end);scroll=Math.min(scroll,scrollMax);
        if(scrollMax>0){
            int track=end-start,thumb=Math.max(8,track*track/(track+scrollMax)),bar=start+(track-thumb)*scroll/scrollMax;
            g.fill(x+sidebar-2,bar,x+sidebar-1,bar+thumb,0xff89ab9a);
        }
    }
    private int mapHeight(){return height-(sheet==Sheet.SOCIETY&&desk==Desk.MILITARY_CITY?101:81);}
    boolean mapClick(double x,double y,int button) {
        if(sheet==Sheet.BRIEFING)return false;
        if(isCity()&&cityMap.inside(x,y)){
            if(atlasPage()){
                if(button==0){
                    if(atlasCanvas.clickLayerTab(x,y)){refresh.run();return true;}
                    var post=atlasCanvas.postAt(cityMap.board(),x,y);
                    if(atlasCanvas.choosing()){if(post!=null){atlasCanvas.finishChoice(post.id());refresh.run();}return true;}
                    if((sheet==Sheet.ADMIN||sheet==Sheet.SOCIETY)&&post!=null){cityMap.selectPost(post.id());refresh.run();return true;}
                      if(post!=null&&desk==Desk.MILITARY_CITY&&net.minecraft.client.Minecraft.getInstance().screen instanceof FieldDeskScreen screen){screen.openPost(post.id());return true;}
                      if(atlasCanvas.inspectPlace(x,y)){wideAtlas=false;refresh.run();return true;}
                     atlasCanvas.click(x,y);
                     if(atlasCanvas.sectorCenter()!=null)wideAtlas=false;
                 }else if(button==1){atlasCanvas.press(x,y);return true;}else if(button==2)atlasCanvas.reset();
                scroll=0;refresh.run();return true;
            }
            if(sheet==Sheet.HQ){if(button==0)formation.click(x,y);scroll=0;refresh.run();return true;}
            if(sheet==Sheet.WINGS){if(button==0)joint.click(x,y);else if(button==1)joint.back();scroll=0;refresh.run();return true;}
        }
        boolean hasReady=state!=null && state.horde().ready()>0;
        if(tab!=Tab.CITY || button!=0 || !cityMap.click(x,y,desk==Desk.HIVE,hasReady))return false;
        lastBannerX=x;lastBannerY=y;
        if(desk==Desk.HIVE && cityMap.consumeDoubleClick() && zoomBackToOverhead!=null){
            zoomBackToOverhead.run();
            return true;
        }
        scroll=0;refresh.run(); return true;
    }
    boolean mapKey(int key) {
        if(tab!=Tab.CITY)return false;
        var mc=net.minecraft.client.Minecraft.getInstance();
        if(key==org.lwjgl.glfw.GLFW.GLFW_KEY_P&&mc.player!=null&&mc.player.level().dimension().location().getPath().equals("crisis_sandbox")){
            var mark=atlasPage()?atlasCanvas.inspectedPlace():cityMap.selected();var member=sheet==Sheet.HQ?formation.inspectedOfficer():null;
            var at=atlasPage()?atlasCanvas.street():mark!=null?mark.pos():mc.player.blockPosition();
            String arg=member!=null?"officer "+member:mark!=null&&mark.kind()==CityFrontView.Kind.TRUCK?"truck "+mark.id():mark!=null&&mark.kind()==CityFrontView.Kind.DETACHMENT?"wing "+mark.id():
                    "street "+(at==null?mc.player.blockPosition():at).toShortString().replace(",","");mc.player.connection.sendCommand("blacklightcity crisis watch "+arg);return true;
        }
        String control=switch(key) {
            case org.lwjgl.glfw.GLFW.GLFW_KEY_1 -> "front";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_2 -> "services";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_3 -> "radio";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_4 -> "hq";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_6 -> "atlas";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT -> "city_previous";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT -> "city_next";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_V -> "city_scout";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_H -> "city_half";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_B -> "city_guard";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_R -> "horde_recall";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_HOME -> "city_fit";
            default -> "";
        };
        var button=controls.get(control);
        if(button==null || !button.active)return false;
        button.onPress(); return true;
    }
    boolean mapRelease(int button){
        if(tab==Tab.CITY && desk==Desk.HIVE && button==0 && cityMap.draggingArrow()){
            var drop=cityMap.finishBannerArrow(lastBannerX,lastBannerY);
            if(drop!=null && state!=null && state.unlocked() && state.battleEnabled() && pending==null){
                if(drop.sourceWing()!=null){
                    submit(Action.HORDE_REROUTE,drop.targetPost(),drop.sourceWing());
                }else if(state.horde().ready()>0){
                    submit(Action.HORDE_MARCH,drop.targetPost());
                }
            }
            refresh.run();
            return true;
        }
        if(tab!=Tab.CITY||!atlasPage()||button!=1||!atlasCanvas.release())return false;scroll=0;refresh.run();return true;
    }
    boolean mapDrag(double x,double y,int button,double dx,double dy){
        if(sheet==Sheet.BRIEFING)return false;
        if(tab==Tab.CITY && desk==Desk.HIVE && button==0 && cityMap.draggingArrow()){
            lastBannerX=x;lastBannerY=y;
            return cityMap.dragBannerArrow(x,y);
        }
        if(tab==Tab.CITY&&atlasPage()&&button==1)return atlasCanvas.drag(x,y,dx,dy);
        if(sheet==Sheet.HQ||sheet==Sheet.WINGS||atlasPage())return false;
        if(tab!=Tab.CITY || button!=1 || !cityMap.inside(x,y))return false;
        cityMap.pan(dx,dy); return true;
    }
    boolean mapScroll(double x,double y,double delta){
        if(sheet==Sheet.BRIEFING)return false;
        if(tab==Tab.CITY && !(wideAtlas&&sheet==Sheet.ATLAS)&& x>=left+width-sidebar-10 && x<left+width-10 && y>=top+72 && y<top+detailBottom){
            scroll=Math.clamp(scroll-(int)Math.round(delta*18),0,scrollMax);return true;
        }
        if(tab!=Tab.CITY || !cityMap.inside(x,y))return false;
        if(atlasPage()){
            if(!atlasCanvas.inPlot(x,y))return false;
            if(delta>0 && atlasCanvas.isAtDeepestZoom() && zoomBackToOverhead!=null){
                zoomBackToOverhead.run();
                return true;
            }
            atlasCanvas.wheel(x,y,delta);return true;
        }
        if(sheet==Sheet.HQ){formation.wheel(delta);return true;}
        if(sheet==Sheet.WINGS){joint.wheel(delta);return true;}
        if(desk==Desk.HIVE && delta>0 && cityMap.scale()>=7.5 && zoomBackToOverhead!=null){
            zoomBackToOverhead.run();
            return true;
        }
        cityMap.zoom(x,y,delta);return true;
    }

    private static int supplyColor(String supplyState,int mint,int amber){
        if("CRITICAL_BOTH".equals(supplyState))return 0xfff18b80;
        if("LOW_RATIONS".equals(supplyState)||"LOW_AMMO".equals(supplyState))return amber;
        return mint;
    }

    private Component location(BlockPos pos) {
        if (state == null) return label("loading");
        return pos == null ? label("idle") : Component.literal(pos.toShortString());
    }

    private static void line(GuiGraphics g, Font font, Component text, int x, int y, int room, int color) {
        String value = text.getString();
        if (font.width(value) > room) value = font.plainSubstrByWidth(value, Math.max(0, room - font.width("…"))) + "…";
        g.drawString(font, value, x, y, color);
    }
}
