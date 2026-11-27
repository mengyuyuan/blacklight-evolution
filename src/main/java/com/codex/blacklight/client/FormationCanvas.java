package com.codex.blacklight.client;

import com.codex.blacklight.network.FormationBook;
import com.codex.blacklight.city.FutianForce;
import com.codex.blacklight.network.TheaterView;
import java.util.*;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import static com.codex.blacklight.client.CommandDesk.*;

/** One expanded branch and all its siblings. Indices are absolute within each echelon. */
public final class FormationCanvas {
    public record BranchEntry(int grade,int id,int size){}
    private record Hit(int x,int y,int w,int h,Runnable select){}
    private static final String[] GRADES={"section","platoon","company","battalion","brigade","division","corps"};
    private final List<Hit> hits=new ArrayList<>();
    private TheaterView.Post post;
    private FormationBook book;
    private int level=6,index,battalion,vehicle,scroll,scrollMax;
    private int mouseX,mouseY;
    private boolean peoplePage;private UUID selectedPerson;private TheaterView.Person dossier;
    private UUID listedPost;private int listedGrade=-1,listedLeaf=-1;private Component directUnits;
    boolean peoplePage(){return peoplePage;}
    UUID inspectedOfficer(){return peoplePage&&dossier!=null&&dossier.grade()>=0?dossier.id():null;}
    void togglePeople(){peoplePage=!peoplePage;scroll=0;selectedPerson=null;dossier=null;}
    private static final int BOARD=0xffe5e2cf, LINE=0xff839485, DARK=0xff263e35;
    public void bind(TheaterView.Post p){
        boolean changed=!Objects.equals(p==null?null:p.id(),post==null?null:post.id());
        if(changed||p!=null&&post.grade()!=p.grade()){
            level=p==null?6:p.grade();index=p==null?0:node(p,level,p.leaf());battalion=p==null?0:p.leaf()/64;vehicle=scroll=0;book=null;peoplePage=false;selectedPerson=null;dossier=null;
        }
        post=p;
        if(changed&&post!=null)query(-1);
    }
    void accept(FormationBook incoming){
        if(post!=null&&incoming.post().equals(post.id())&&incoming.battalion()==battalion)book=incoming;
    }
    void query(int kit){
        if(post==null)return;
        var mc=net.minecraft.client.Minecraft.getInstance();
        if(mc!=null&&mc.getConnection()!=null)PacketDistributor.sendToServer(new FormationBook.Query(post.id(),battalion,kit));
    }
    public int focusedLevel(){return level;}
    public int focusedIndex(){return index;}
    public int focusedBattalion(){return battalion;}
    public int currentEstablishment(){return establishment();}
    public void drillInto(int g,int i){focus(g,i);}
    void refreshBook(){if(level==3)query(-1);}
    void home(){if(post!=null){int grade=Math.min(3,post.grade());focus(grade,post.leaf()>>(2*grade));}}
    boolean click(double x,double y){
        for(var box:hits)if(x>=box.x&&x<box.x+box.w&&y>=box.y&&y<box.y+box.h){box.select.run();return true;}return false;
    }
    void wheel(double delta){scroll=Math.clamp(scroll-(int)Math.round(delta*22),0,scrollMax);}
    private void focus(int g,int i){
        level=g;index=i;vehicle=scroll=0;
        if(g<=3){int b=i>>(2*(3-g));if(b!=battalion)book=null;battalion=b;query(-1);}
    }
    private Component name(int g,int i){
        if(reference()&&g==5&&i>=baseDivisions())return txt("reserve_div",i-baseDivisions()+1);
        if(reference()&&post.watch()){if(g==6)return txt("bw_command");if(g==4&&i<layout().groupCount())return txt("bw_group_"+i);if(g==3&&i<layout().pools)return txt(i==layout().pools-1?"bw_hq_detail":"bw_detail",i+1);}
        else if(reference()){if(g==6)return txt("field_command");if(g==5&&i==0)return txt("field_division");if(g==4&&i==FutianForce.MARINES)return txt("field_regiment");if(g==4&&i==FutianForce.SUPPORT)return txt("field_support");if(g==3&&i==FutianForce.POOLS-1)return txt("field_reg_hq");if(g==3&&i<layout().pools&&layout().group(i)==FutianForce.SUPPORT)return txt("field_detail",i-layout().first(FutianForce.SUPPORT)+1);}
        var n=txt("unit_"+GRADES[g]);
        if(joint()&&g==4&&i>=40)return txt("marine_bde",i-39);
        if(g==5&&i>=4&&!joint())return txt("reserve_div",i-3);
        return Component.literal(String.format(Locale.ROOT,"%02d ",i+1)).append(n);
    }
    private boolean joint(){return post!=null&&!post.watch()&&post.establishment()==102400;}
    private FutianForce.Layout layout(){return post==null?null:FutianForce.layout(post.establishment());}
    private boolean reference(){return layout()!=null;}
    private int totalAuthorized(){return post==null?0:Math.max(post.establishment(),post.authorized());}
    private int totalPools(){
        if(post==null)return 0;
        if(post.pools()>0)return post.pools();
        return reference()?layout().pools:Math.max(1,totalAuthorized()/512);
    }
    private int extraPools(){return reference()?Math.max(0,totalPools()-layout().pools):0;}
    private int baseDivisions(){return reference()&&layout().hasDivision()?1:0;}
    private int poolStrength(int b){
        if(!reference())return 512;
        var l=layout();
        if(b>=0&&b<l.pools)return l.size(3,b);
        int extraIdx=b-l.pools;
        if(extraIdx<0||extraIdx>=extraPools())return 0;
        int extraTotal=Math.max(0,totalAuthorized()-l.total);
        if(extraTotal==0)return 512;
        return Math.clamp(extraTotal-extraIdx*512,0,512);
    }
    private int unitSize(int g,int i){
        if(!reference())return g==6?totalAuthorized():size(g);
        var l=layout();
        if(g==6)return totalAuthorized();
        if(g==5){
            if(i==0&&l.hasDivision())return l.size(5,0);
            int dIdx=i-baseDivisions();
            if(dIdx<0)return 0;
            int start=l.pools+dIdx*16,end=Math.min(totalPools(),start+16),sum=0;
            for(int p=start;p<end;p++)sum+=poolStrength(p);
            return sum;
        }
        if(g==4){
            if(i<l.groupCount())return l.size(4,i);
            int bdeIdx=i-l.groupCount();
            int start=l.pools+bdeIdx*4,end=Math.min(totalPools(),start+4),sum=0;
            for(int p=start;p<end;p++)sum+=poolStrength(p);
            return sum;
        }
        int b=i>>(2*(3-g));
        if(b>=0&&b<l.pools)return l.size(g,i);
        int strength=poolStrength(b);
        if(g==3)return strength;
        int slots=1<<(2*g),firstLeaf=i<<(2*g),start=firstLeaf%64;
        return (start+slots)*strength/64-start*strength/64;
    }
    /** Ordered clickable child echelons for reference-mode CORPS/DIVISION/BRIGADE drill-down (including escalated reinforcement pools). */
    public List<BranchEntry> visibleBranches(){
        if(post==null||!reference()||level<4)return List.of();
        var l=layout();
        var out=new ArrayList<BranchEntry>();
        if(level==6){
            int baseCount=post.watch()?4:2;
            for(int j=0;j<baseCount;j++){
                int grade=(post.watch()||j==1)?4:5;
                int id=post.watch()?j:(j==1?FutianForce.MARINES:0);
                out.add(new BranchEntry(grade,id,l.size(grade,id)));
            }
            int extraDivs=Math.ceilDiv(extraPools(),16);
            for(int d=0;d<extraDivs;d++){
                int id=baseDivisions()+d;
                out.add(new BranchEntry(5,id,unitSize(5,id)));
            }
            return List.copyOf(out);
        }
        if(level==5){
            if(index==0&&l.hasDivision()){
                for(int j=0;j<4;j++)out.add(new BranchEntry(4,j,l.size(4,j)));
                return List.copyOf(out);
            }
            int dIdx=index-baseDivisions();
            if(dIdx<0)return List.of();
            int firstPool=l.pools+dIdx*16;
            int poolCount=Math.max(0,Math.min(16,totalPools()-firstPool));
            int bdeCount=Math.ceilDiv(poolCount,4);
            for(int j=0;j<bdeCount;j++){
                int id=l.groupCount()+dIdx*4+j;
                out.add(new BranchEntry(4,id,unitSize(4,id)));
            }
            return List.copyOf(out);
        }
        if(index<l.groupCount()){
            int cnt=l.count(index);
            for(int j=0;j<cnt;j++){
                int id=l.first(index)+j;
                out.add(new BranchEntry(3,id,l.size(3,id)));
            }
            return List.copyOf(out);
        }
        int bdeIdx=index-l.groupCount();
        int firstPool=l.pools+bdeIdx*4;
        int bnCount=Math.max(0,Math.min(4,totalPools()-firstPool));
        for(int j=0;j<bnCount;j++){
            int id=firstPool+j;
            out.add(new BranchEntry(3,id,unitSize(3,id)));
        }
        return List.copyOf(out);
    }
    private static int node(TheaterView.Post p,int grade,int leaf){
        var l=FutianForce.layout(p.establishment());
        if(l==null)return grade==6?0:leaf>>(2*grade);
        int b=leaf/64;
        if(b>=0&&b<l.pools)return l.node(grade,leaf);
        int extra=Math.max(0,b-l.pools);
        return switch(grade){case 6->0;case 5->(l.hasDivision()?1:0)+extra/16;case 4->l.groupCount()+extra/4;default->leaf>>(2*grade);};
    }
    private int ancestor(int grade){
        if(!reference())return grade==6?0:index>>(2*(grade-level));
        var l=layout();
        if(level==6)return 0;
        if(level==5)return grade==6?0:index;
        if(level==4){
            if(index<l.groupCount())return l.node(grade,l.firstLeaf(level,index));
            int extraBde=index-l.groupCount();
            return grade==6?0:grade==5?(l.hasDivision()?1:0)+extraBde/4:index;
        }
        int leaf=index<<(2*level);
        return node(post,grade,leaf);
    }
    private boolean skipsDivision(){return level<=4&&(reference()?(post.watch()?ancestor(4)<layout().groupCount():ancestor(4)==FutianForce.MARINES):joint()&&(index>>(2*(4-level)))>=40);}
    public boolean skipsDivisionInBreadcrumbs(){return skipsDivision();}
    ServiceStyle style(){if(post==null)return ServiceStyle.ARMY;if(post.watch())return ServiceStyle.WATCH;return skipsDivision()?ServiceStyle.MARINES:ServiceStyle.ARMY;}
    private static int size(int g){return 8<<(g*2);}
    static String key(Enum<?> e){return e.name().toLowerCase(Locale.ROOT);}
    private static String model(FormationBook.Type type){return switch(type){case TANK->"M1A2 Abrams";case APC->"M2A3 Bradley";case AA->"M2A3 · "+txt("hull_aa").getString();case SPG->"M1A2 · "+txt("hull_spg").getString();case AIR->txt("hull_air").getString();};}
    private int establishment(){
        return unitSize(level,index);
    }
    Component commandScope(){return name(post.grade(),node(post,post.grade(),post.leaf()));}
    private boolean over(int x,int y,int w,int h){return mouseX>=x&&mouseX<x+w&&mouseY>=y&&mouseY<y+h;}
    private static void badge(GuiGraphics g,int x,int y,int grade,int ink){
        g.renderOutline(x,y+4,13,8,ink);
        for(int i=0;i<4;i++){g.fill(x+2+i*2,y+5+i,x+4+i*2,y+6+i,ink);g.fill(x+2+i*2,y+9-i,x+4+i*2,y+10-i,ink);}
        for(int i=0;i<1+grade%3;i++)g.fill(x+2+i*3,y,x+4+i*3,y+(grade>=3?3:1),ink);
        if(grade==6)g.hLine(x+1,x+10,y+2,ink);
    }
    private int trail(GuiGraphics g,Font f,int x,int y,int w){
        int px=x,required=0,highest=level;
        for(int grade=level;grade<=post.grade();grade++){
            if(grade==5&&skipsDivision())continue;
            int number=ancestor(grade);
            int step=f.width(name(grade,number))+10;
            if(required+step>w-8)break;
            required+=step;highest=grade;
        }
        if(highest<post.grade()){g.drawString(f,"‹",px,y+3,DARK,false);px+=8;}
        for(int grade=highest;grade>=level;grade--){
            if(grade==5&&skipsDivision())continue;
            int number=ancestor(grade),target=grade;
            String title=name(grade,number).getString();int step=f.width(title)+8;
            if(px+step>x+w)break;
            boolean on=grade==level;
            g.fill(px,y,px+step,y+13,on?DARK:0xffc6cdbb);
            g.drawString(f,title,px+4,y+3,on?INK:DARK,false);
            if(!on)hits.add(new Hit(px,y,step,13,()->focus(target,number)));
            px+=step+2;
        }return y+18;
    }
    void draw(GuiGraphics g,Font f,int x,int y,int w,int h,int mx,int my,TheaterView theater,java.util.function.Consumer<UUID> openAir){
        mouseX=mx;mouseY=my;
        var style=style();hits.clear();g.fill(x,y,x+w,y+h,style.paper);g.enableScissor(x,y,x+w,y+h);
        try{
            if(post==null||post.grade()<0){clipped(g,f,txt("find_post").getString(),x+7,y+8,w-14,DARK);return;}
            if(peoplePage){var station=theater.station(post.id());if(station==null)return;var people=station.people();dossier=people.stream().filter(p->p.id().equals(selectedPerson)).findFirst().orElse(people.isEmpty()?null:people.getFirst());
                int yy=y+4-scroll;style.heading(g,f,x+4,yy,w-8,txt("org_"+style.key).getString(),txt("muster_roll",people.size()).getString());yy+=38;
                 for(var p:people){boolean on=p==dossier;g.fill(x+4,yy,x+w-4,yy+17,on?DARK:over(x+4,yy,w-8,17)?0xfff5edcb:0xffd5d8c6);clipped(g,f,duty(p).getString(),x+8,yy+4,w/2-8,on?INK:DARK);clipped(g,f,"#"+p.id().toString().substring(0,8)+(p.present()?"":" ?"),x+w/2,yy+4,w/2-9,on?JADE:DARK);hits.add(new Hit(x+4,yy,w-8,17,()->selectedPerson=p.id()));yy+=19;}
                scrollMax=Math.max(0,yy+scroll-y-h);scroll=Math.min(scroll,scrollMax);return;}
            int top=trail(g,f,x+5,y+5-scroll,w-10);
            style.heading(g,f,x+4,top,w-8,name(level,index).getString(),txt("org_"+style.key).getString()+"   /   "+txt("authorized_size",String.format(Locale.ROOT,"%,d",establishment())).getString());
            hits.add(new Hit(x+4,top,w-8,32,()->{if(level<post.grade()){if(level==4&&skipsDivision())focus(6,0);else focus(level+1,ancestor(level+1));}}));
            int end=top+36;
            if(level!=3)end=branches(g,f,x,end,w);
            if(level==6&&!post.watch()){int cell=(w-14)/2;for(int i=0;i<2;i++){String service=i==0?"air":"navy";int xx=x+5+i*(cell+3);var unit=theater.stations().stream().filter(s->service.equals(s.service())).findFirst().orElse(null);
                g.fill(xx,end,xx+cell,end+21,unit==null?0xffd7d9cc:over(xx,end,cell,21)?0xfffff4cf:0xffbdd0cd);g.fill(xx,end,xx+2,end+21,i==0?0xff7398ae:0xff486777);
                clipped(g,f,txt("org_"+service).getString()+"  /  "+txt(unit==null?"no_station_report":"open_formation").getString(),xx+4,end+6,cell-7,DARK);if(unit!=null)hits.add(new Hit(xx,end,cell,21,()->openAir.accept(unit.post())));}end+=27;}
            if(level>3&&book!=null&&book.battalion()==post.leaf()/64){
                end+=9;
                g.fill(x+4,end,x+w-4,end+35,0xffcbd2c1);
                g.hLine(x+4,x+w-5,end,LINE);
                int sw=Math.min(24,(w-14)/16),sx=x+w-9-book.hulls().size()*sw;
                clipped(g,f,txt("home_path").getString(),x+10,end+5,w-20,DARK);
                clipped(g,f,name(3,book.battalion()).getString()+"  ›",x+10,end+20,sx-x-13,DARK);
                for(var hull:book.hulls()){
                    CommandArt.vehicle(g,hull.kind(),sx,end+15,sw,0xff4d6b5e);
                    sx+=sw;
                }
                hits.add(new Hit(x+4,end,w-8,35,this::home));end+=35;
            }
            if(level==3&&book!=null){
                end+=8;
                clipped(g,f,txt("manifest",txt("kit_"+key(book.kit())),book.hulls().size()).getString(),x+5,end,w-9,DARK);
                end+=14;var grid=ManifestLayout.fit(w-8,book.hulls().size(),Math.max(45,h-65));
                for(int i=0;i<book.hulls().size();i++){
                    var hull=book.hulls().get(i);int sx=x+4+grid.left(i),sy=end+grid.top(i),id=i,cell=grid.right(i)-grid.left(i),ch=grid.height()-2;
                    boolean hover=over(sx,sy,cell,ch);
                    g.fill(sx,sy,sx+cell,sy+ch,vehicle==i?style.ink:hover?0xfff5edcb:style.panel);
                    int color=hull.hp()>=0||hull.state()==FormationBook.Station.LOST?hullColor(hull):vehicle==i?0xffc4cebb:0xff566760;
                    int sw=Math.min(cell-3,(ch-14)*2);CommandArt.vehicle(g,hull.kind(),sx+(cell-sw)/2,sy,sw,color);
                    String mark=hull.state()==FormationBook.Station.LOST?"×":hull.hp()<0?"?":hull.hp()<hull.max()?"!":"";
                    g.drawString(f,mark,sx+2,sy+1,vehicle==i?INK:DARK,false);
                    String serial=String.format(Locale.ROOT,"#%03d",hull.serial()+1);
                    clipped(g,f,serial+"  "+model(hull.kind()),sx+3,sy+ch-12,cell-6,vehicle==i?INK:DARK);
                    if(hull.max()>0&&hull.hp()>0)g.fill(sx,sy+ch-2,sx+Math.max(1,cell*hull.hp()/hull.max()),sy+ch,color);
                    hits.add(new Hit(sx,sy,cell,ch,()->vehicle=id));
                }
                end+=grid.rows()*grid.height();
            }
            if(level==3)end=branches(g,f,x,end+6,w);
            scrollMax=Math.max(0,end+scroll+3-(y+h));scroll=Math.min(scroll,scrollMax);
            if(scrollMax>0){int thumb=Math.max(8,h*h/(h+scrollMax)),sy=y+(h-thumb)*scroll/scrollMax;g.fill(x+w-2,sy,x+w,sy+thumb,LINE);}
        }finally{g.disableScissor();}
    }
    private int branches(GuiGraphics g,Font f,int x,int y,int w){
        if(level==0)return y;
        if(reference()&&level>=4){
            var entries=visibleBranches();
            var style=style();clipped(g,f,txt("col_unit").getString(),x+10,y+3,w-97,style.ink);
            String label=txt("col_size").getString();g.drawString(f,label,x+w-12-f.width(label),y+3,style.ink,false);y+=16;
            int total=Math.max(1,establishment());
            for(var entry:entries){
                int grade=entry.grade(),id=entry.id(),qty=entry.size();
                g.fill(x+6,y,x+w-6,y+17,over(x+6,y,w-12,17)?0xfffff4cf:style.panel);clipped(g,f,name(grade,id).getString(),x+10,y+4,w-78,style.ink);
                g.fill(x+6,y+15,x+6+(int)((long)(w-12)*qty/total),y+17,style.ink);
                String quantity=String.format(Locale.ROOT,"%,d",qty);g.drawString(f,quantity,x+w-12-f.width(quantity),y+4,style.ink,false);
                hits.add(new Hit(x+6,y,w-12,17,()->focus(grade,id)));y+=20;}return y;}
        int count=level==6?(joint()?20:post.establishment()/size(5)):4;
        boolean jointRoot=joint()&&level==6;int cols=Math.min(count,jointRoot?10:Math.max(2,w/48)),cell=(w-12)/cols;
        for(int start=0;start<count;start+=cols){boolean marine=jointRoot&&start>=10;int n=Math.min(cols,count-start),grade=marine?4:level-1;
            clipped(g,f,(jointRoot?txt(marine?"marine_band":"army_band"):txt("subunits",count)).getString(),x+6,y+2,w-12,DARK);
            int yy=y+21;g.hLine(x+6+cell/2,x+6+(n-1)*cell+cell/2,yy-5,LINE);g.vLine(x+w/2,y+13,yy-5,LINE);
            for(int j=0;j<n;j++){int offset=start+j;int id=branchChildId(marine,offset);int xx=x+6+j*cell;boolean home=id==node(post,grade,post.leaf());
                g.vLine(xx+cell/2,yy-5,yy,home?DARK:LINE);g.fill(xx,yy,xx+cell-2,yy+25,over(xx,yy,cell-2,25)?0xfffff4cf:home?0xffaec6af:0xffcfd2bf);
                g.fill(xx,yy,xx+cell-2,yy+2,marine?0xffa34234:post.watch()?0xff7799a8:0xff73835d);
                String label=jointRoot?String.format(Locale.ROOT,"%02d",marine?id-39:id+1):name(grade,id).getString();
                clipped(g,f,label,xx+3,yy+5,cell-6,DARK);for(int k=0;grade>0&&k<4;k++)g.fill(xx+3+k*4,yy+18,xx+6+k*4,yy+21,home&&k==(post.leaf()>>(2*(grade-1))&3)?DARK:LINE);
                hits.add(new Hit(xx,yy,cell-2,25,()->focus(grade,id)));}y=yy+29;
        }return y;
    }
    private int branchChildId(boolean marine,int offset){
        if(marine)return 40+offset-10;
        if(reference()){
            var l=layout();
            if(level==5){
                int baseDivs=l.hasDivision()?1:0;
                if(index>=baseDivs)return l.groupCount()+(index-baseDivs)*4+offset;
            }
            if(level==4&&index>=l.groupCount()){
                return l.pools+(index-l.groupCount())*4+offset;
            }
        }
        return index*4+offset;
    }
    static int hullColor(FormationBook.Hull h){
        return h.state()==FormationBook.Station.LOST||h.hp()*4<=h.max()?0xffee6053:h.hp()*2<=h.max()?0xffe19a46:0xff71b798;
    }
    int insignia(GuiGraphics g,Font font,int x,int y,int width){
        if(post==null)return y;
        if(level==3&&book!=null&&!book.hulls().isEmpty()){
            var h=book.hulls().get(Math.min(vehicle,book.hulls().size()-1));
            int color=h.hp()>=0||h.state()==FormationBook.Station.LOST?hullColor(h):0xffc7c8ab;
            g.fill(x,y,x+width,y+44,0xff182c28);
            for(int px=x+5;px<x+width-4;px+=10)g.vLine(px,y+33,y+35,0xff456052);
            int sw=Math.min(79,width/2);
            CommandArt.vehicle(g,h.kind(),x+2,y+1,sw,color);
            int xx=x+sw+5;
            clipped(g,font,"#"+String.format(Locale.ROOT,"%03d",h.serial()+1),xx,y+4,width-sw-8,INK);
            clipped(g,font,model(h.kind()),xx,y+15,width-sw-8,color);
            String dmgKey=h.state()==FormationBook.Station.LOST?"hull_status_lost":h.hp()<0?"hull_status_unknown":h.hp()*4<=h.max()?"hull_status_crit":h.hp()<h.max()?"hull_status_dmg":"hull_status_ready";
            clipped(g,font,txt(dmgKey).getString(),xx,y+26,width-sw-8,color);
            if(h.max()>0)meter(g,x+3,y+38,width-6,h.hp(),h.max(),color);
            return y+49;
        }
        var style=style();g.fill(x,y,x+width,y+31,style.ink);
        style.badge(g,x+3,y+2,26);
        clipped(g,font,txt("org_"+style.key).getString(),x+34,y+4,width-37,INK);
        clipped(g,font,txt(post.grade()>=0?"authorized":"observed").getString(),x+34,y+18,width-37,MUTED);
        return y+36;
    }
    void details(java.util.function.BiConsumer<Component,Integer> row){
        if(post==null)return;
        if(peoplePage&&dossier!=null&&dossier.grade()>=0){
            if(dossier.base()!=null)row.accept(txt("officer_base",dossier.base().getX(),dossier.base().getZ()),JADE);
            if(dossier.leaf()>=0)row.accept(txt("scope",name(dossier.grade(),node(post,dossier.grade(),dossier.leaf()))),INK);
            if(dossier.leaf()>=0&&dossier.grade()>0){
                if(!post.id().equals(listedPost)||listedGrade!=dossier.grade()||listedLeaf!=dossier.leaf()){
                    listedPost=post.id();listedGrade=dossier.grade();listedLeaf=dossier.leaf();
                    var units=new java.util.LinkedHashSet<String>();int child=listedGrade-1;
                    int maxLeaves=reference()?totalPools()*64:post.establishment()/8;
                    for(int leaf=0;leaf<maxLeaves;){
                        int b=leaf/64,lb=listedLeaf/64;
                        boolean inBase=reference()&&b<layout().pools;
                        int sub=child==5&&(reference()?(inBase&&!layout().covers(5,leaf,leaf)):joint()&&leaf>=10240)?4:child;
                        boolean covers;
                        if(!reference())covers=node(post,listedGrade,listedLeaf)==node(post,listedGrade,leaf);
                        else if(listedGrade==6)covers=true;
                        else if(inBase&&lb<layout().pools)covers=layout().covers(listedGrade,listedLeaf,leaf);
                        else if(!inBase&&lb>=layout().pools)covers=node(post,listedGrade,listedLeaf)==node(post,listedGrade,leaf);
                        else covers=false;
                        if(covers)units.add(name(sub,node(post,sub,leaf)).getString());
                        leaf+=1<<(2*Math.min(sub,3));
                    }
                    directUnits=txt("direct_units",String.join(" · ",units));
                }
                row.accept(directUnits,MUTED);
            }
            if(dossier.previous()!=null)row.accept(txt("former_chief",dossier.previous().toString().substring(0,8)),AMBER);
            if(!dossier.career().isEmpty()){
                row.accept(txt("career_history"),JADE);
                for(String entry:dossier.career())row.accept(Component.literal("· "+entry),MUTED);
            }
        }
        if(peoplePage){if(dossier==null){row.accept(txt("wing_unknown"),MUTED);return;}var p=dossier;row.accept(duty(p).copy().append(" #"+p.id().toString().substring(0,8)),JADE);if(!p.rank().isEmpty())row.accept(Component.translatable("rank.blacklight."+p.rank()),INK);if(p.present()){row.accept(txt("vital",p.health(),p.max()),INK);if(p.rounds()>=0){row.accept(txt("roll_rounds",p.rounds(),p.reserve()),AMBER);row.accept(Component.translatable("file.blacklight."+p.decision()),MUTED);}}else row.accept(txt("wing_unknown"),MUTED);return;}
        if(level==3&&book!=null&&!book.hulls().isEmpty()){var type=book.hulls().get(Math.min(vehicle,book.hulls().size()-1)).kind();if(type==FormationBook.Type.TANK||type==FormationBook.Type.APC)row.accept(txt(type==FormationBook.Type.TANK?"m1_size":"m2_size"),INK);}
        row.accept(name(level,index),JADE);
        row.accept(txt("authorized_size",String.format(Locale.ROOT,"%,d",establishment())),INK);
        if(level==3&&book!=null){
            if(book.ready()>=0)row.accept(txt("men",book.ready(),book.deployed()),MUTED);
            if(!book.hulls().isEmpty()){var h=book.hulls().get(Math.min(vehicle,book.hulls().size()-1));
                row.accept(txt("state_"+key(h.state())),AMBER);
                if(h.hp()>=0)row.accept(txt("condition",h.hp(),h.max(),h.rounds(),h.crew()),INK);}
            if(book.exchanged()>=0)row.accept(txt("swapped",book.exchanged()+1),JADE);
        }else if(level>0)row.accept(txt("tree_help"),MUTED);
        if(index==node(post,level,post.leaf())&&post.staffed().contains(level))row.accept(txt("staffed"),JADE);
        if(post.grade()>=0)row.accept(txt("posting",Component.translatable("war.blacklight."+(post.watch()?"watch_":"army_")+GRADES[post.grade()])),AMBER);
    }
    private Component duty(TheaterView.Person p){
        if(p.grade()>=0&&p.grade()<GRADES.length)
            return Component.translatable("war.blacklight."+(post.watch()?"watch_":"army_")+GRADES[p.grade()]);
        return personRole(p);
    }
    static Component personRole(TheaterView.Person p){return p.role().equals("specialist")?Component.translatable("entity.blacklight.super_soldier"):p.role().equals("unknown")?txt("role_unknown"):Component.translatable("role.blacklight."+p.role());}
    boolean editable(){return !peoplePage&&level==3&&book!=null&&book.nextKit()>=0;}
    void nextKit(){if(editable())query(book.nextKit());}
}
