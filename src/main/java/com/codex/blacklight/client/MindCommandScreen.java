package com.codex.blacklight.client;

import com.codex.blacklight.network.MindWeb;
import com.codex.blacklight.network.SwarmCommandPayload;
import com.codex.blacklight.network.SwarmStatePayload;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;
import static com.codex.blacklight.client.CommandDesk.*;

/** Player-facing hive command. Only the observed neural graph and the player's own roster are requested here. */
public final class MindCommandScreen extends LiveCommandScreen {
    private static final int BONE=0xffffe1cc, PINK=0xffd69c9c, BORDER=0xff76414a;
    private final MindWebCanvas canvas=new MindWebCanvas();
    private MindWeb web=MindWeb.EMPTY;
    private SwarmStatePayload roster;
    private final Screen parent;
    private Button local,horde,locate,back,previous,more,follow,hold,numbers,species,recruit,rescue;
    private UUID rescuer;
    private boolean catalog;private int speciesScroll,speciesMax;
    private record KindHit(int x,int y,int w,int h,List<MindWeb.Node> nodes){}
    private final java.util.ArrayList<KindHit> kindHits=new java.util.ArrayList<>();
    private java.util.Map<SwarmFieldGuide,java.util.Map<String,List<MindWeb.Node>>> guide=java.util.Map.of();
    private boolean counting;
    private int wingPage,rollScroll,rollMax;
    private static final String[] SPECIAL={"blacklight_stalker","blacklight_spitter","spine_beast","blacklight_brute","lurker","choir_arbiter","reclaimer","relay_host","trail_seer"};
    private final Button[] peers=new Button[3];
    private final Button[] lenses=new Button[3];
    private int lens;
    private boolean chosenLens;
    private List<MindWeb.Edge> links=List.of();
    private UUID inspected;
    private boolean received;
    private int left,top,w,h,graphW,side,rows,firstLink,ticks;

    MindCommandScreen(Screen parent){super(txt("mind_room"));this.parent=parent;}
    private Button button(Component name,String icon,Runnable action){
        var b=addRenderableWidget(SwarmHudVisuals.button(name,unused->action.run(),icon));
        SwarmHudVisuals.organic(b,true);return b;
    }
    @Override protected void init(){
        w=Math.min(800,width-8);h=Math.min(460,height-8);left=(width-w)/2;top=(height-h)/2;
        side=Math.clamp((w-22)/3,108,220);graphW=w-side-22;
        local=button(txt("swarm_local"),"body",()->openLocal(false));
        horde=button(txt("horde_board"),"attack",()->openLocal(true));
        locate=button(txt("locate_sector"),"atlas",this::locate);
        back=button(txt("close_desk"),"",this::onClose);
        previous=button(txt("previous_mind"),"link",()->{if(counting){wingPage=(wingPage+1)%(web.wings().size()+1);rollScroll=0;layout();}else{canvas.back(web);afterNavigation();}});
        more=button(Component.empty(),"",()->{firstLink=firstLink+rows>=links.size()?0:firstLink+rows;layout();});
        follow=button(CityOperationsMap.text("mind_follow"),"follow",()->order("follow"));
        hold=button(CityOperationsMap.text("mind_hold"),"hold",()->order("hold"));
        numbers=button(txt("count_room"),"group",()->{counting=!counting;catalog=false;layout();});
        species=button(txt("species_book"),"body",()->{catalog=!catalog;counting=false;layout();});
        recruit=button(txt("claim_focus"),"link",()->{var n=canvas.selected(web);if(n!=null&&n.recruitable())SwarmCommandPayload.send("recruit",ClientSwarmCommands.group,n.entity(),null,List.of());ticks=27;});
        rescue=button(txt("pick_patient"),"link",()->{var n=canvas.selected(web);if(!owned(n))return;if(CommandArt.body(n) instanceof com.codex.blacklight.entity.Reclaimer){rescuer=n.id();catalog=false;counting=false;filter(2);}else if(rescuer!=null){var m=web.nodes().stream().filter(v->v.id().equals(rescuer)&&owned(v)).findFirst().orElse(null);if(m!=null)SwarmCommandPayload.send("rescue",m.group(),n.entity(),null,List.of(m.entity()));rescuer=null;layout();}});
        for(int i=0;i<peers.length;i++){int index=i;peers[i]=button(Component.empty(),"link",()->followLink(index));}
        for(int i=0;i<lenses.length;i++){int filter=i;lenses[i]=button(Component.empty(),"",()->filter(filter));}
        observe();layout();
    }
    private void openLocal(boolean map){minecraft.setScreen(new SwarmCommandScreen(ClientSwarmCommands.bodyAim(minecraft),this,map));}
    private void locate(){var n=canvas.selected(web);if(n!=null)minecraft.setScreen(new FieldDeskScreen(SwarmReservePanel.Desk.CITY,this,n.pos(),null));}
    private void observe(){
        PacketDistributor.sendToServer(MindWeb.Query.INSTANCE);
        SwarmCommandPayload.send("status",ClientSwarmCommands.group,-1,null,List.of());
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void onClose(){minecraft.setScreen(parent);}
    @Override public void tick(){
        if(!ClientSwarmCommands.canCommand(minecraft)){minecraft.setScreen(null);return;}
        if(++ticks%30==0)observe();
    }
    void update(MindWeb value){web=value;guide=SwarmFieldGuide.entries(value);received=true;showSquad();}
    void update(SwarmStatePayload value){roster=value;showSquad();}
    private void showSquad(){
        if(!chosenLens&&received&&roster!=null&&!visible(1).isEmpty()){filter(1);return;}
        layout();
    }
    private void followLink(int row){
        if(inspected!=null&&firstLink+row<links.size()){canvas.select(web,MindWebCanvas.peer(links.get(firstLink+row),inspected));afterNavigation();}
    }
    private boolean owned(MindWeb.Node n){
        if(n==null||n.group()==0||roster==null||!roster.active()||minecraft.level==null)return false;
        var body=minecraft.level.getEntity(n.entity());
        return body!=null&&body.getUUID().equals(n.id())&&roster.members().stream().anyMatch(m->m.entityId()==n.entity());
    }
    private List<MindWeb.Node> visible(int filter){return switch(filter){
        case 1->web.nodes().stream().filter(this::owned).toList();
        case 2->web.nodes().stream().filter(n->n.hp()>0&&n.hp()<n.max()).sorted(java.util.Comparator.comparingDouble(n->(double)n.hp()/n.max())).toList();
        default->web.nodes();};}
    private void filter(int filter){chosenLens=true;lens=filter;var list=visible(lens);canvas.roster(list,true);
        if(!list.isEmpty()&&!list.contains(canvas.selected(web)))canvas.select(web,list.getFirst().id());layout();}
    private void afterNavigation(){if(lens!=0&&!visible(lens).contains(canvas.selected(web)))lens=0;layout();}
    private void order(String action){
        var n=canvas.selected(web);if(!owned(n)||action.equals("hold")&&roster.tier()==0)return;
        SwarmCommandPayload.send(action,n.group(),-1,null,List.of(n.entity()));ticks=27;
    }
    private static void place(Button b,int x,int y,int width,int height,boolean enabled){
        b.setX(x);b.setY(y);b.setWidth(width);b.setHeight(height);b.visible=true;b.active=enabled;
    }
    private int sx(){return left+w-side-8;}
    private int linksY(){return top+151;}
    private void layout(){
        if(local==null)return;
        var itemsInLens=visible(lens);if(!itemsInLens.isEmpty()&&!itemsInLens.contains(canvas.selected(web)))canvas.select(web,itemsInLens.getFirst().id());
        var n=itemsInLens.isEmpty()?null:canvas.selected(web);UUID id=n==null?null:n.id();
        if(!java.util.Objects.equals(inspected,id)){firstLink=0;inspected=id;}
        links=id==null?List.of():MindWebCanvas.links(web,id);
        int nav=Math.min(96,(w-24)/3),y=top+32;
        place(local,left+8,y,nav-3,18,roster!=null&&roster.active());
        place(horde,left+8+nav,y,nav-3,18,roster!=null&&roster.tactical());
        boolean city=minecraft.level!=null&&(com.codex.blacklight.city.CityTravel.isCity(minecraft.level.dimension())||com.codex.blacklight.city.CrisisDistrict.lab(minecraft.level.dimension())
                ||minecraft.player!=null&&(com.codex.blacklight.disguise.DisguiseSystem.active(minecraft.player)||minecraft.player.getMainHandItem().is(net.minecraft.world.item.Items.COMPASS)));
        place(locate,left+w-nav-8,y,nav,18,n!=null&&(city||roster!=null&&roster.tactical()));
        place(back,left+w-55,top+7,47,17,true);
        for(int i=0;i<lenses.length;i++){var items=visible(i);int xx=left+8+i*graphW/3;
            if(lens==i)canvas.roster(items,false);
            var b=lenses[i];place(b,xx,top+73,left+8+(i+1)*graphW/3-xx-2,17,true);
            b.setMessage(txt("lens"+i,!received||i==1&&roster==null?"?":items.size()));SwarmHudVisuals.style(b,i==lens,null,0,-1);}
        int third=graphW/3;if(wingPage>web.wings().size())wingPage=0;
        previous.setMessage(txt(counting?"next_wing":"previous_mind"));place(previous,left+8,top+h-24,third-2,17,counting?!web.wings().isEmpty():canvas.canBack(web));
        place(species,left+8+third,top+h-24,third-2,17,received);species.setMessage(txt(catalog?"nerve_return":"species_book"));
        place(numbers,left+8+third*2,top+h-24,graphW-2*third,17,received);numbers.setMessage(txt(counting?"nerve_return":"count_room"));
        int bottom=top+h-30;rows=Math.clamp((bottom-linksY()-16)/17,1,peers.length);
        if(firstLink>=links.size())firstLink=0;
        place(more,sx()+side-38,linksY()-3,35,15,links.size()>rows);more.visible=links.size()>rows;
        more.setMessage(Component.literal((firstLink/rows+1)+"/"+Math.max(1,Math.ceilDiv(links.size(),rows))));
        for(int i=0;i<peers.length;i++){
            var b=peers[i];b.active=b.visible=false;if(i>=rows||firstLink+i>=links.size())continue;
            var edge=links.get(firstLink+i);var peer=MindWebCanvas.peer(edge,id);
            var other=web.nodes().stream().filter(node->node.id().equals(peer)).findFirst().orElse(null);if(other==null)continue;
            var name=Component.literal(edge.from().equals(id)?"→ ":"← ").append(MindWebCanvas.label(edge.tie())).append(" · ").append(Component.translatable(other.name()));
            place(b,sx()+3,linksY()+13+i*17,side-6,16,true);b.setMessage(name);b.setTooltip(Tooltip.create(name));
        }
        boolean root=CommandArt.body(n) instanceof net.minecraft.world.entity.Mob mob&&com.codex.blacklight.swarm.SwarmUnits.anchored(mob);
        place(follow,sx(),top+h-24,side/2-1,17,owned(n)&&!root);
        place(hold,sx()+side/2+1,top+h-24,side-side/2-1,17,owned(n)&&roster.tier()>0);
        place(recruit,sx(),top+h-24,side,17,n!=null&&n.recruitable()&&roster!=null&&roster.active()&&n.pos().closerToCenterThan(minecraft.player.position(),8.5));
        recruit.visible=n!=null&&!n.id().equals(minecraft.player.getUUID())&&!owned(n);if(recruit.visible){follow.visible=hold.visible=false;recruit.setMessage(txt(n.recruitable()?"claim_focus":"claim_"+n.claim()));recruit.setTooltip(Tooltip.create(recruit.getMessage()));}
        boolean hauler=owned(n)&&CommandArt.body(n) instanceof com.codex.blacklight.entity.Reclaimer;
        boolean patient=owned(n)&&rescuer!=null&&CommandArt.body(n) instanceof com.codex.blacklight.entity.BlacklightHunter&&n.hp()*5<=n.max()*2;
        place(rescue,left+8+2*nav,top+32,Math.min(90,w-3*nav-20),17,hauler||patient);rescue.visible=hauler||patient;rescue.setMessage(txt(hauler?"pick_patient":"return_patient"));
    }
    @Override public boolean keyPressed(int key,int scan,int mods){
        if(ClientSwarmCommands.PANEL.matches(key,scan)||key==GLFW.GLFW_KEY_ESCAPE){onClose();return true;}
        if(key==GLFW.GLFW_KEY_LEFT||key==GLFW.GLFW_KEY_RIGHT){canvas.cycle(web,key==GLFW.GLFW_KEY_LEFT?-1:1);layout();return true;}
        if(key==GLFW.GLFW_KEY_BACKSPACE){canvas.back(web);afterNavigation();return true;}
        if((key==GLFW.GLFW_KEY_G||ClientSwarmCommands.ATLAS.matches(key,scan))&&locate.active){locate();return true;}
        return super.keyPressed(key,scan,mods);
    }
    private boolean inside(double x,double y){return !counting&&!catalog&&x>=left+8&&x<left+8+graphW&&y>=top+93&&y<top+h-29;}
    private static Component activity(MindWeb.Node node){
        var entity=CommandArt.body(node);
        if(entity instanceof com.codex.blacklight.entity.BlacklightCommonInfected unit&&unit.aggregateSlot()>=0)
            return txt(unit.aggregateClosure(0)<1?"aggregate_closing":"aggregate_linked",unit.aggregateSlot()+1);
        if(!(entity instanceof com.codex.blacklight.entity.HiveVariant variant))return null;
        int phase=variant.action();
        if(variant instanceof com.codex.blacklight.entity.SpineBeast)
            return phase>=1&&phase<=3?txt("quills",phase):txt(phase==4?"quill_recover":"quill_ready");
        if(variant instanceof com.codex.blacklight.entity.Reclaimer)return txt("rescue_"+phase);
        if(variant instanceof com.codex.blacklight.entity.RelayHost)return txt("relay_"+phase);
        if(variant instanceof com.codex.blacklight.entity.Lurker)return txt("perch_"+phase);
        return null;
    }
    @Override public boolean mouseClicked(double x,double y,int button){
        if(catalog&&button==0&&x>=left+8&&x<left+8+graphW&&y>=top+93&&y<top+h-29){for(var hit:kindHits)if(x>=hit.x&&x<hit.x+hit.w&&y>=hit.y&&y<hit.y+hit.h&&!hit.nodes.isEmpty()){
            var list=hit.nodes;var cur=canvas.selected(web);int i=cur==null?-1:list.indexOf(cur);lens=0;canvas.select(web,list.get((i+1)%list.size()).id());layout();break;}return true;}
        if(inspected!=null&&inside(x,y)&&button==0&&canvas.click(web,x,y)){afterNavigation();return true;}
        return super.mouseClicked(x,y,button);
    }
    @Override public boolean mouseScrolled(double x,double y,double h,double v){
        if(counting&&x>=left+8&&x<left+8+graphW&&y>=top+93&&y<top+this.h-29){rollScroll=Math.clamp(rollScroll-(int)Math.signum(v)*24,0,rollMax);return true;}
        if(catalog&&x>=left+8&&x<left+8+graphW&&y>=top+93&&y<top+this.h-29){speciesScroll=Math.clamp(speciesScroll-(int)Math.signum(v)*27,0,speciesMax);return true;}
        if(inside(x,y)&&v!=0){canvas.page(web,v>0?-1:1);return true;}
        return super.mouseScrolled(x,y,h,v);
    }
    @Override public void renderBackground(GuiGraphics g,int x,int y,float partial){}
    @Override public void render(GuiGraphics g,int mx,int my,float partial){
        g.fill(left,top,left+w,top+h,0xff1a1015);
        g.fillGradient(left,top,left+w,top+29,0xff651b2b,0xff3b1721);g.hLine(left,left+w-1,top,0xffe25250);
        CommandArt.PROTOTYPE.draw(g,left+8,top+3,24,0xffffc9ac);
        g.drawString(font,title,left+39,top+10,BONE,false);
        if(w>=410&&roster!=null){int xx=left+49+font.width(title);g.vLine(xx,top+6,top+22,BORDER);
            var mode=roster.active()?txt("direct_capacity",roster.usedPoints(),roster.capacity()):txt("observation_mode");
            clipped(g,font,mode.getString(),xx+8,top+10,left+w-65-xx,PINK);}
        var tierTip=SwarmTierRibbon.drawRibbon(g,font,left+8,top+53,graphW,roster==null?0:roster.tier(),roster!=null&&roster.active(),mx,my);
        if(catalog)drawSpecies(g);else if(counting){int x=left+8,y=top+93,limit=top+h-30;var s=web.strength();
            g.fill(x,y,x+graphW,limit,0xff301c23);var rows=new java.util.ArrayList<Component>();rows.add(txt("count_seen",s.seen()+(s.limited()?"+":"")));
            if(s.owned()>=0){rows.add(txt("count_owned",s.owned(),roster==null?"?":roster.members().size()));rows.add(txt("count_reserve",s.reserve(),s.away()));rows.add(txt("count_horde",String.format(Locale.ROOT,"%,d",s.horde())));rows.add(txt("count_ready",s.ready(),s.marching()));rows.add(txt("count_field",s.field(),s.wounded()));}
            int kinds=SPECIAL.length;
            if(s.owned()>=0&&s.special().size()==kinds*2){
                rows.add(txt("mixed_roll",s.special().subList(0,kinds).stream().mapToInt(Integer::intValue).sum(),s.special().get(5)));
                rows.add(txt("mixed_loss",s.special().subList(kinds,kinds*2).stream().mapToInt(Integer::intValue).sum(),s.special().get(kinds+5)));
            }
            List<Integer> current=s.special(),lost=current.size()==kinds*2?current.subList(kinds,kinds*2):List.of();
            if(wingPage>0&&wingPage<=web.wings().size()){
                rows.clear();var wing=web.wings().get(wingPage-1);current=wing.types();lost=wing.fallen();
                rows.add(txt("wing_roll",wingPage,shortId(wing.assignment()),txt("mandate_"+wing.order())));
                if(wing.goal()!=null)rows.add(Component.literal(wing.goal().toShortString()));
                rows.add(txt("wing_chief",wing.captain()==null?txt("own_mind"):shortId(wing.captain()),txt(wing.ended()?"wing_ended":wing.cut()?"wing_cut":"wing_ordered")));
                if(wing.previous()!=null)rows.add(txt("former_chief",shortId(wing.previous())));
                rows.add(txt("wing_strength",wing.ranks(),wing.lost()));
            }
            if(s.owned()>=0&&!lost.isEmpty()){int nRows=Math.min(kinds,Math.min(current.size(),lost.size()));for(int i=0;i<nRows;i++)rows.add(txt("strain_roll",Component.translatable("entity.blacklight."+SPECIAL[i]),current.get(i),lost.get(i)));}
            var lines=rows.stream().flatMap(r->font.split(r,graphW-14).stream()).toList();int dy=font.lineHeight+4;
            rollMax=Math.max(0,lines.size()*dy+7-(limit-y));rollScroll=Math.min(rollScroll,rollMax);
            g.enableScissor(x,y,x+graphW,limit);try{int yy=y+4-rollScroll;for(var line:lines){g.drawString(font,line,x+7,yy,BONE,false);yy+=dy;}}finally{g.disableScissor();}}
        else if(inspected==null&&lens!=0)clipped(g,font,txt("empty_lens").getString(),left+14,top+106,graphW-12,PINK);
        else canvas.draw(g,font,left+8,top+93,graphW,h-122,web,mx,my,received,firstLink);
        g.fill(sx(),top+55,sx()+side,top+h-29,0xff2e1b22);g.hLine(sx(),sx()+side-1,top+55,BORDER);
        var n=inspected==null?null:canvas.selected(web);
        if(n!=null){
            int x=sx()+5,y=top+61,room=side-10;
            if(catalog&&CommandArt.body(n) instanceof net.minecraft.world.entity.Mob body){int size=Math.clamp((int)(25/Math.max(body.getBbHeight(),body.getBbWidth())),2,17);
                net.minecraft.client.gui.screens.inventory.InventoryScreen.renderEntityInInventoryFollowsMouse(g,x,y-2,x+30,y+29,size,0,x+12,y+9,body);}
            else CommandArt.of(n).draw(g,x,y,27,0xffefa396);
            boolean self=minecraft.player.getUUID().equals(n.id());
            clipped(g,font,self?txt("own_mind").getString():Component.translatable(n.name()).getString(),x+32,y+2,room-32,BONE);
            clipped(g,font,Component.translatable("mind.blacklight."+n.mind().name().toLowerCase(Locale.ROOT)).getString(),x+32,y+15,room-32,PINK);
            clipped(g,font,txt("vital",n.hp(),n.max()).getString(),x,y+34,room,BONE);
            meter(g,x,y+46,room,n.hp(),n.max(),n.hp()*4<=n.max()?0xffee5b50:0xffd78681);
            var behavior=activity(n);
            if(behavior!=null)clipped(g,font,behavior.getString(),x,y+56,room,PINK);
            else if(n.changing()||n.organs()>=0){
                var growth=n.changing()?CityOperationsMap.text("metamorphosis"):txt("tissue",n.mature(),n.organs(),n.meals());
                clipped(g,font,growth.getString(),x,y+56,room,PINK);
            }else clipped(g,font,"X "+n.pos().getX()+"   Y "+n.pos().getY()+"   Z "+n.pos().getZ(),x,y+56,room,PINK);
            var order=self&&roster!=null?txt("direct_bodies",roster.members().size()):owned(n)?txt("mind_order",n.group(),Component.translatable("screen.blacklight.swarm."+n.order())):txt("observed_body");
            clipped(g,font,order.getString(),x,y+72,room,BONE);
            g.hLine(sx()+3,sx()+side-4,linksY()-7,BORDER);
            var allRealPeers = links.stream().map(e -> MindWebCanvas.peer(e, n.id())).distinct().toList();
            var vHubs = MindWebCanvas.buildVirtualHubs(web, n, allRealPeers, Math.max(0, 6 - allRealPeers.size()));
            int totalLiveLinks = links.size() + vHubs.size();
            clipped(g,font,txt("peers",totalLiveLinks).getString(),x,linksY(),room-36,PINK);
            if(totalLiveLinks==0){
                clipped(g,font,CityOperationsMap.text("no_links").getString(),x,linksY()+16,room,PINK);
            }else if(!vHubs.isEmpty()){
                int visiblePeerBtns = 0;
                for (var pb : peers) if (pb != null && pb.visible) visiblePeerBtns++;
                int ly = linksY() + 14 + visiblePeerBtns * 17 + (visiblePeerBtns > 0 ? 2 : 0);
                int limitY = top + h - 34;
                for (int vi = 0; vi < vHubs.size() && ly + 11 <= limitY; vi++) {
                    var vh = vHubs.get(vi);
                    String line = "→ " + vh.tieLabel() + " · " + vh.label() + " ×" + MindWebCanvas.formatCompactCount(vh.count());
                    clipped(g, font, line, x, ly, room, 0xfff2d2bf);
                    ly += 12;
                }
            }
        }
        super.render(g,mx,my,partial);
        if(!tierTip.isEmpty())g.renderComponentTooltip(font,tierTip,mx,my);
        else if(inspected!=null&&inside(mx,my)&&canvas.hover()!=null)g.renderTooltip(font,canvas.hover(),mx,my);
    }
    private void drawSpecies(GuiGraphics g){
        int x=left+8,y=top+93,bottom=top+h-29,cols=graphW>=310?3:2,ww=graphW/cols;kindHits.clear();
        var sections=guide;
        int content=sections.values().stream().mapToInt(kinds->15+Math.ceilDiv(kinds.size(),cols)*27).sum();
        speciesMax=Math.max(0,content+16-(bottom-y));speciesScroll=Math.min(speciesMax,speciesScroll);
        g.fill(x,y,x+graphW,bottom,0xff23121b);g.enableScissor(x,y,x+graphW,bottom);
        try{int row=y+16-speciesScroll;
        for(var section:sections.entrySet()){
            var kinds=section.getValue();int count=kinds.values().stream().mapToInt(List::size).sum();
            clipped(g,font,txt("family_"+section.getKey().key,count).getString(),x+4,row+3,graphW-8,0xffffc598);
            row+=15;
            var ordered=kinds.entrySet().stream().sorted(java.util.Comparator.comparing(e->e.getValue().isEmpty())).toList();
            int i=0;for(var entry:ordered){int xx=x+(i%cols)*ww,yy=row+(i/cols)*27;i++;if(yy+25<=y+15||yy>=bottom)continue;var list=entry.getValue();boolean on=list.stream().anyMatch(n->n.id().equals(inspected));
            g.fill(xx+1,yy,xx+ww-2,yy+25,on?0xff823342:list.isEmpty()?0xff2e2026:0xff482831);
            clipped(g,font,Component.translatable(entry.getKey()).getString(),xx+4,yy+3,ww-8,list.isEmpty()?PINK:BONE);
            clipped(g,font,list.isEmpty()?txt("not_sighted").getString():txt("sample_count",list.size()).getString(),xx+4,yy+14,ww-8,on?0xffffc598:PINK);
             kindHits.add(new KindHit(xx,Math.max(y+15,yy),ww-2,Math.min(bottom,yy+25)-Math.max(y+15,yy),list));}
            row+=Math.ceilDiv(kinds.size(),cols)*27;
        }
            g.fill(x,y,x+graphW,y+15,0xff40222b);clipped(g,font,txt("species_hint").getString(),x+4,y+3,graphW-8,BONE);
        }finally{g.disableScissor();}
    }
    private static String shortId(UUID id){return id.toString().substring(0,8);}
}
