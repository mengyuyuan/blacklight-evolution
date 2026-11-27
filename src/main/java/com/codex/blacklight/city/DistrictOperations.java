package com.codex.blacklight.city;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.vehicle.VehicleDefinition;
import com.codex.blacklight.military.vehicle.VehicleFleetSystem;
import com.codex.blacklight.military.vehicle.VehicleKinematics;
import com.codex.blacklight.network.CityFrontView;
import com.codex.blacklight.network.CityFrontView.Kind;
import com.codex.blacklight.network.CityFrontView.Marker;
import com.codex.blacklight.network.CityFrontView.Transit;
import com.codex.blacklight.network.CityFrontView.Event;
import com.codex.blacklight.swarm.SwarmController;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class DistrictOperations {
    static final String CARGO = "BlacklightConvoyRations";
    static final String AMMO_CARGO = "BlacklightConvoyAmmo";
    static final String AMMO_THEATER = "BlacklightConvoyAmmoTheater";
    static final int CONVOY_AMMO_LOAD = 360;
    private DistrictOperations() {}

    static Container box(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos) || !(level.getBlockState(pos).getBlock() instanceof BarrelBlock)) return null;
        return level.getBlockEntity(pos) instanceof Container barrel ? barrel : null;
    }
    static boolean bake(ServerLevel level,BlockPos pos){
        var box=box(level,pos);if(box==null)return false;
        int wheat=0,slot=-1;
        for(int i=0;i<box.getContainerSize();i++){var stack=box.getItem(i);
            if(stack.is(Items.WHEAT)&&stack.getComponentsPatch().isEmpty())wheat+=stack.getCount();
            if(stack.isEmpty())slot=i;
        }
        if(wheat<3||slot<0)return false;
        int left=3;for(int i=0;i<box.getContainerSize()&&left>0;i++)
            if(box.getItem(i).is(Items.WHEAT)&&box.getItem(i).getComponentsPatch().isEmpty())left-=box.removeItem(i,left).getCount();
        box.setItem(slot,new ItemStack(Items.BREAD));box.setChanged();return true;
    }

    private static boolean ration(ItemStack stack) {
        return stack.is(Items.BREAD) && stack.getComponentsPatch().isEmpty();
    }

    static int stock(Container box) {
        return stockOf(box, Items.BREAD);
    }

    static int stockOf(Container box, net.minecraft.world.item.Item item) {
        if (box == null || item == null) return -1;
        int n = 0;
        for (int i = 0; i < box.getContainerSize(); i++) {
            var stack = box.getItem(i);
            if (stack.is(item) && stack.getComponentsPatch().isEmpty()) n += stack.getCount();
        }
        return n;
    }

    static int transfer(Container box, int offered, boolean deposit) {
        return transferItem(box, Items.BREAD, offered, deposit);
    }

    static int transferItem(Container box, net.minecraft.world.item.Item item, int offered, boolean deposit) {
        if (box == null || item == null || offered == 0) return 0;
        int left = offered;
        for (int i = 0; i < box.getContainerSize() && left > 0; i++) {
            var stack = box.getItem(i);
            boolean matches = stack.is(item) && stack.getComponentsPatch().isEmpty();
            if (!deposit) {
                if (matches) left -= box.removeItem(i, left).getCount();
            } else if (stack.isEmpty() || matches) {
                var unit = item.getDefaultInstance();
                int n = Math.min(left, box.getMaxStackSize(unit) - stack.getCount());
                if (n <= 0 || !box.canPlaceItem(i, unit)) continue;
                box.setItem(i, unit.copyWithCount(stack.getCount() + n));
                left -= n;
            }
        }
        if (left != offered) box.setChanged();
        return offered - left;
    }

    static DistrictCampaign.Post post(MilitaryCampaignData data, UUID id) {
        var c=data.lineFor(id);return c==null?data.crisisPosts.get(id):c.post(id);
    }
    static List<DistrictCampaign.Post> sector(MilitaryCampaignData data,BlockPos pos){
        long cell=DistrictTerritory.cell(pos);
        return data.posts().filter(p->DistrictTerritory.cell(p.box)==cell).toList();
    }

    static CityFrontView snapshot(ServerLevel level,MilitaryCampaignData data,ServerPlayer viewer,CommandAccess.Office office) {
        UUID owner=viewer.getUUID();
        var theater=TheaterCommand.view(level,data,viewer,office);
        var atlas=theater.atlas();
        var marks = new ArrayList<Marker>();
        if(level.dimension()==CrisisDistrict.SANDBOX)CrisisDistrict.get(level).freight.markers(viewer,marks);
        for(var post:data.crisisPosts.values()){
             if(office!=null?!office.commands(post):!data.survey.knownPost(viewer,post))continue;
            marks.add(new Marker(post.watch?Kind.WATCH_POST:Kind.ARMY_POST,post.id,post.box,
                     office==null?-1:post.living(post.guards),-1,office==null?-1:post.stock,-1,office==null&&!data.occupied(post.box)&&post.retreat==0&&post.living(post.guards)>0,false,data.occupied(post.box)));
        }
        var bases = CityMilitaryData.get(level).bases;
        for (var base : bases.values()) {
            var at=BlockPos.containing(MilitaryHomeSystem.center(base));
            if(office!=null?base.site.blackwatch()!=office.watch()||!office.sector(data,at):!UrbanSurvey.sees(viewer,at))continue;
            int people = 0;
            for (int i=0; i<base.slots.length; i++) if (base.slots[i]!=null && (base.losses & (1<<i))==0) people++;
            marks.add(new Marker(base.site.blackwatch() ? Kind.WATCH_BASE : Kind.ARMY_BASE, null,
                    at,office==null?-1:people,-1,-1,office==null?-1:Integer.bitCount(base.losses),
                    false,base.health.inactive()));
        }
        for (var op : data.operations.values()) {
            var base=bases.get(op.base);
            int side=base!=null ? (base.site.blackwatch() ? 2 : 1) : op.side;
            if (side==0) for (var id : op.members) if (level.getEntity(id) instanceof MilitarySoldier soldier) {
                side=soldier.faction()==com.codex.blacklight.military.MilitaryFaction.BLACKWATCH ? 2 : 1; break;
            }
            var kind = side==1 ? Kind.ARMY_ORDER : side==2 ? Kind.WATCH_ORDER : Kind.UNKNOWN_ORDER;
            if(office!=null?(side!=(office.watch()?2:1)||!office.sector(data,op.origin)||!data.survey.reconAt(data,office,op.target)):
                    !knowsOperation(viewer,data,op))continue;
            marks.add(new Marker(kind, op.id, op.target, office==null?-1:op.formation.soldiers(op)+op.formation.reserves.size(),
                    -1, -1, office==null?-1:op.lost.size(),
                    SwarmCampaignSystem.available(data,op),op.phase==MilitaryCampaignData.Phase.RETURN));
        }
        if(office==null){
            if(SwarmController.active(viewer)){
                for(var id:com.codex.blacklight.swarm.SwarmRoster.get(level).members(owner)){
                    if(level.getEntity(id) instanceof net.minecraft.world.entity.Mob mob&&mob.isAlive()&&SwarmController.bound(mob))
                        marks.add(new Marker(Kind.SWARM_UNIT,id,mob.blockPosition(),-1,1,-1,-1,false,false));
                }
                var host=data.hordes.get(owner);
                if(host!=null&&host.hatch!=null)marks.add(new Marker(Kind.HIVE,null,host.hatch,-1,-1,-1,-1,false,false));
            }
            data.hives.forEach((id,pos)->{if(UrbanSurvey.sees(viewer,pos))marks.add(new Marker(Kind.HIVE,id,pos,0,0,-1,0,false,false));});
            if(CityTravel.isCity(level.dimension()))for(int i=0;i<2;i++){
                var hatch=CitySystem.port(level,i,0);
                if(UrbanSurvey.sees(viewer,hatch)&&level.getBlockState(hatch).is(CityBlocks.HATCH.get()))
                    marks.add(new Marker(Kind.HIVE,null,hatch,0,0,-1,0,false,false));
            }
        }
        var routes=new ArrayList<CityFrontView.Route>();
        var chains=new ArrayList<CityFrontView.Chain>();
        var communities=new ArrayList<CityFrontView.Community>();
        long now=level.getGameTime();
        for(var c:data.lines){
         for (var p:c.posts) {
            boolean sight=UrbanSurvey.sees(viewer,p.box);
            if(office!=null?!office.commands(p):!sight&&!data.survey.knownPost(viewer,p)&&!owner.equals(c.manager))continue;
            var intel=atlas.at(Math.floorDiv(p.box.getX(),256),Math.floorDiv(p.box.getZ(),256));
            boolean occupied=intel!=null&&intel.occupied();
            int hostile=intel==null?-1:intel.infected();
            int guards=office!=null?p.living(p.guards):sight?(int)p.guards.stream().map(level::getEntity).filter(e->e instanceof MilitarySoldier s&&s.isAlive()&&viewer.hasLineOfSight(s)).count():-1;
            int stock=office!=null||owner.equals(c.manager)||sight&&p.box.closerToCenterThan(viewer.position(),5)?p.stock:-1;
            marks.add(new Marker(p.watch?Kind.WATCH_POST:Kind.ARMY_POST,p.id,p.box,guards,hostile,stock,office==null?-1:p.guards.size()-p.living(p.guards),
                    office==null&&!StrategicHordeSystem.committed(data,p.id),office!=null&&p.retreat>0,occupied));
            if(office!=null&&p.censusAt>=now-65)communities.add(new CityFrontView.Community(p.id,p.residents,p.waiting,p.sheltered,p.equipment,p.serviceStock));
            if(office!=null&&p.human!=null&&p.human.until()>=now)chains.add(p.human.view(p.id,false));
            if(office==null&&sight&&p.swarm!=null&&p.swarm.until()>=now&&UrbanSurvey.sees(viewer,p.swarm.goal()))chains.add(p.swarm.view(p.id,true));
        }
        boolean shared=office!=null&&c.posts.stream().anyMatch(office::commands);
        boolean manifest=office==null?owner.equals(c.manager):shared&&(!office.watch()||c.posts.stream().allMatch(office::commands));
        if(!manifest)continue;
        var donor=c.relief==null?null:c.post(c.donor);
        var recipient=c.relief==null?null:c.post(c.recipient);
        marks.add(new Marker(Kind.DEPOT,c.fleet,c.depot,0,0,c.depotStock,0,false,false));
        marks.add(new Marker(Kind.TRUCK,c.fleet,c.position,0,0,c.cargo,c.lostCargo,false,false));
        var stops=c.posts.stream().filter(p->office==null||office.commands(p)).toList();
        var goal=c.goal();
        if(office!=null&&goal!=null&&!goal.equals(c.depot)&&stops.stream().noneMatch(p->p.box.equals(c.goal())))goal=null;
        routes.add(new CityFrontView.Route(c.fleet,stops.stream().map(p->p.id).toList(),c.depot,c.position,goal,c.depotStock,c.cargo,c.deliveredTotal,c.lostCargo,
                c.retiring?Transit.RETIRING:c.transit,stops.contains(donor)?donor.box:null,stops.contains(recipient)?recipient.box:null,c.id,c.paused,c.retiring,c.movingTo!=null,
                  ConvoyManagement.manager(viewer,c)));
        }
        var forces=office==null?StrategicHordeSystem.fronts(data,owner):List.<CityFrontView.Force>of();
        for(var f:forces)marks.add(new Marker(Kind.DETACHMENT,f.order(),f.at(),0,f.strength(),-1,0,false,false));
        var garrisons=new ArrayList<CityFrontView.Garrison>();
        for(var t:data.territories.values())if(t.occupied&&t.anchor!=null){
            if(office!=null||!owner.equals(t.victor)&&!UrbanSurvey.sees(viewer,t.anchor))continue;
            var guard=StrategicHordeSystem.garrison(data,t);int count=guard==null?0:guard.held();
            garrisons.add(new CityFrontView.Garrison(t.post,t.anchor,count,owner.equals(t.victor)||
                    t.victor==null&&t.anchor.closerToCenterThan(viewer.position(),16)));
            if(data.lineFor(t.post)==null)marks.add(new Marker(Kind.OCCUPATION,t.post,t.anchor,0,count,-1,0,false,false,true));
        }
        var chapter=office==null?data.chapters.get(owner):null;
        var reports=data.reports.stream().filter(r->office==null?
                 data.hasRead(r,owner):office.receives(data,r))
                .toList();
        for(var report:reports)if(report.event()==Event.SOURCE_SIGHTED&&marks.stream().noneMatch(m->m.kind()==Kind.HIVE&&m.pos().equals(report.to())))
            marks.add(new Marker(Kind.HIVE,null,report.to(),-1,-1,-1,-1,false,false));
        var briefing=CrisisDistrict.lab(level.dimension())?CrisisDistrict.get(level).assignment(level,viewer.blockPosition()):
                chapter==null?CityFrontView.Briefing.NONE:chapter.view();
        return new CityFrontView(marks,routes,forces,reports,chains,garrisons,briefing,communities,theater);
    }
    static boolean knowsOperation(ServerPlayer p,MilitaryCampaignData data,MilitaryCampaignData.Operation op){
        if(op==null)return false;
        var sortie=data.sorties.get(op.id);
        if(sortie!=null&&p.getUUID().equals(sortie.owner))return true;
        var army=data.hordes.get(p.getUUID());
        if(army!=null&&army.ordered(op.id)!=null)return true;
        return data.survey.knows(p.getUUID(),op.id,p.serverLevel().getGameTime())||UrbanSurvey.witnessed(p,op);
    }
    static boolean knowsPost(ServerPlayer p,MilitaryCampaignData data,DistrictCampaign.Post post){
        var line=data.lineFor(post.id);
        return data.survey.knownPost(p,post)||line!=null&&p.getUUID().equals(line.manager);
    }

    static int applyStarveDrain(ServerLevel level, MilitaryCampaignData data, DistrictCampaign.Post post, int postAmount, int depotAmount) {
        int applied = 0;
        if (post != null && postAmount > 0) {
            if (data.occupied(post.box)) {
                post.pendingSiegeDrain = 0;
            } else {
                var bin = box(level, post.box);
                if (bin != null) {
                    int want = post.pendingSiegeDrain + postAmount;
                    int taken = transfer(bin, want, false);
                    post.pendingSiegeDrain = 0;
                    post.stock = stock(bin);
                    applied += taken;
                } else if (!level.hasChunkAt(post.box)) {
                    int room = Math.max(0, 1728 - post.pendingSiegeDrain);
                    int available = post.stock >= 0 ? post.stock : room;
                    int add = Math.min(postAmount, Math.min(room, Math.max(0, available)));
                    if (add > 0) {
                        post.pendingSiegeDrain += add;
                        if (post.stock > 0) post.stock = Math.max(0, post.stock - add);
                        applied += add;
                    }
                } else {
                    post.pendingSiegeDrain = 0;
                    post.stock = -1;
                }
            }
        }
        var route = post == null ? null : data.lineFor(post.id);
        if (route != null && depotAmount > 0) {
            if (data.occupied(route.depot) || data.occupied(post.box)) {
                if (data.occupied(route.depot)) route.pendingDepotDrain = 0;
            } else {
                var depot = box(level, route.depot);
                if (depot != null) {
                    int want = route.pendingDepotDrain + depotAmount;
                    int taken = transfer(depot, want, false);
                    route.pendingDepotDrain = 0;
                    route.depotStock = stock(depot);
                    applied += taken;
                } else if (!level.hasChunkAt(route.depot)) {
                    int room = Math.max(0, 1728 - route.pendingDepotDrain);
                    int available = route.depotStock >= 0 ? route.depotStock : room;
                    int add = Math.min(depotAmount, Math.min(room, Math.max(0, available)));
                    if (add > 0) {
                        route.pendingDepotDrain += add;
                        if (route.depotStock > 0) route.depotStock = Math.max(0, route.depotStock - add);
                        applied += add;
                    }
                } else {
                    route.pendingDepotDrain = 0;
                    route.depotStock = -1;
                }
            }
        }
        return applied;
    }

    private static boolean flushPostDrain(ServerLevel level, MilitaryCampaignData data, DistrictCampaign.Post p) {
        if (p.pendingSiegeDrain <= 0) return false;
        if (data.occupied(p.box)) {
            p.pendingSiegeDrain = 0;
            return true;
        }
        if (!level.hasChunkAt(p.box)) return false;
        var bin = box(level, p.box);
        if (bin == null) {
            // Barrel missing in a loaded chunk: clear stale siege debt so a later replacement barrel is never taxed.
            p.pendingSiegeDrain = 0;
            p.stock = -1;
            return true;
        }
        transfer(bin, p.pendingSiegeDrain, false);
        p.pendingSiegeDrain = 0;
        p.stock = stock(bin);
        return true;
    }

    static void tick(ServerLevel level, MilitaryCampaignData data) {
        if(CityTravel.isCity(level.dimension()))data.survey.observe(level,data);
        DistrictScenarios.explore(level,data);
        ConvoyChapter.tick(level,data);
        if(!MilitaryCampaignSystem.enabled(level)||level.getDifficulty()==net.minecraft.world.Difficulty.PEACEFUL)return;
        data.outside.step(level,data);
        data.evacuees.tick(level,data);
        for(var cp:data.crisisPosts.values()){
            if(flushPostDrain(level,data,cp))data.setDirty();
        }
        for(var line:data.lines){
            if(line.pendingDepotDrain>0&&data.occupied(line.depot)){line.pendingDepotDrain=0;data.setDirty();}
            for(var lp:line.posts)if(lp.pendingSiegeDrain>0&&data.occupied(lp.box)){lp.pendingSiegeDrain=0;data.setDirty();}
        }
        if(!data.territories.isEmpty()&&data.lastTerritoryStep!=level.getGameTime()){
            data.lastTerritoryStep=level.getGameTime();DistrictTerritory.step(level,data);
        }
        for(var c:List.copyOf(data.lines)){
        if(c.lastTick==level.getGameTime()||!c.natural&&!c.civilianSupply&&!SwarmCampaignSystem.battleEnabled(level))continue;
        c.lastTick=level.getGameTime();
        var depot=box(level,c.depot);
        if(c.pendingDepotDrain>0&&data.occupied(c.depot)){
            c.pendingDepotDrain=0;
        }
        if(level.hasChunkAt(c.depot)){
            if(depot!=null&&c.pendingDepotDrain>0){
                transfer(depot,c.pendingDepotDrain,false);
                c.pendingDepotDrain=0;
            }else if(depot==null&&c.pendingDepotDrain>0){
                c.pendingDepotDrain=0;
            }
            c.depotStock=stock(depot);
        }
        for(var p:c.posts) {
            p.raiders.removeIf(id -> level.getEntity(id) instanceof BlacklightCommonInfected mob && SwarmController.bound(mob));
            p.mobileSquad.retainAll(p.raiders);
            var bin=box(level,p.box);
            if(p.pendingSiegeDrain>0&&data.occupied(p.box)){
                p.pendingSiegeDrain=0;
            }
            if(level.hasChunkAt(p.box)){
                if(bin!=null&&p.pendingSiegeDrain>0){
                    transfer(bin,p.pendingSiegeDrain,false);
                    p.pendingSiegeDrain=0;
                }else if(bin==null&&p.pendingSiegeDrain>0){
                    p.pendingSiegeDrain=0;
                }
            }
            if(p.retreat>0)p.retreat=Math.max(0,p.retreat-20);
            if(bin!=null && !data.occupied(p.box) && p.living(p.guards)>0 && c.lastTick%1200==0&&stock(bin)>p.promisedMeals())transfer(bin,1,false);
            if(level.hasChunkAt(p.box))p.stock=stock(bin);
            p.hunger=p.stock==0 ? Math.min(480,p.hunger+1) : 0;
            TheaterCommand.prepare(level,data,c,p);
            DistrictCommand.decide(level,data,c,p);
             DistrictEngineers.step(level,data,c,p);
             p.company.maintain(level,p);
            fieldOrders(level,data,c,p);
            if(!data.occupied(p.box)&&!StrategicHordeSystem.committed(data,p.id)&&p.living(p.raiders)>0&&p.living(p.guards)==0 && seen(level,p.box)){
                var sector=sector(data,p.box);
                if(sector.stream().allMatch(s->s.living(s.guards)==0) && p.raiders.stream().anyMatch(id->
                        level.getEntity(id) instanceof BlacklightCommonInfected unit && unit.isAlive() && unit.distanceToSqr(p.box.getCenter())<=12*12))
                    DistrictTerritory.capture(level,data,p,p.living(p.raiders),0);
            }
        }
        reinforce(level,data,c);
        if(!c.destroyed)advanceTruck(level,data,c,depot);
        else if(!c.retiring&&(c.natural||c.civilianSupply))DistrictScenarios.naturalReplacement(level,data,c);
        ConvoyManagement.close(level,data,c);
        data.setDirty();
        }
    }

    static boolean seen(ServerLevel level, BlockPos pos) {
        return level.players().stream().anyMatch(p->p.isAlive() && p.distanceToSqr(pos.getCenter())<80*80);
    }

    private static void reinforce(ServerLevel level,MilitaryCampaignData data,DistrictCampaign c) {
        if(c.posts.size()<2)return;
        if(c.relief!=null){
            var from=c.post(c.donor);
            var to=c.post(c.recipient);
            if(from==null || to==null || from.lost.contains(c.relief) || data.occupied(to.box)||data.occupied(from.box)||to.retreat>0 || from.retreat>0){c.relief=null;return;}
            if(!(level.getEntity(c.relief) instanceof MilitarySoldier soldier) || !soldier.tacticsAvailable()
                    || soldier.getTarget()!=null || MilitaryHomeSystem.ordered(soldier))return;
            if(soldier.distanceToSqr(to.box.getCenter())<49){
                from.guards.remove(c.relief);to.guards.add(c.relief);c.relief=null;
            }else if(level.hasChunkAt(to.box))soldier.marchForDistrict(to.box,5);
            return;
        }
        if(level.getGameTime()%100!=0)return;
        for(var to:c.posts)for(var from:c.posts){
            if(from==to||data.occupied(to.box)||data.occupied(from.box))continue;
            if(to.retreat>0||from.retreat>0||from.stock<2||to.living(to.guards)>=to.living(to.raiders)
                    || from.living(from.guards)<=Math.max(2,from.living(from.raiders)))continue;
            for(var id:from.guards)if(!from.lost.contains(id)&&!DistrictTerritory.assigned(data,id)&&level.getEntity(id) instanceof MilitarySoldier s
                    && s.tacticsAvailable() && !s.isPassenger() && s.getTarget()==null && !MilitaryHomeSystem.ordered(s)
                    && s.distanceToSqr(from.box.getCenter())<=16*16) {
                var bin=box(level,from.box);
                if(stock(bin)<2)return;
                transfer(bin,2,false);from.stock=stock(bin);
                c.relief=id;c.donor=from.id;c.recipient=to.id;return;
            }
        }
    }

    private static void fieldOrders(ServerLevel level,MilitaryCampaignData data,DistrictCampaign c,DistrictCampaign.Post p) {
        if(!seen(level,p.box))return;
        boolean escort=p.id.equals(c.target) && !c.destroyed && c.position.distSqr(p.box)<64*64;
        var guards = p.guards.stream().filter(id->!p.lost.contains(id)).map(level::getEntity)
                .filter(MilitarySoldier.class::isInstance).map(MilitarySoldier.class::cast).toList();
        int index=0;
        var army=data.theaters.get(p.watch);var front=army==null?null:army.fronts.get(p.id);
        for(var guard:guards) {
            if(DistrictEngineers.working(front,guard))continue;
            if(guard.getUUID().equals(c.relief)||DistrictTerritory.assigned(data,guard.getUUID())||guard.isPassenger()||!guard.tacticsAvailable()
                    ||MilitaryHomeSystem.ordered(guard)||MilitaryCampaignSystem.active(guard))continue;
            var anchor=p.retreat>0||data.occupied(p.box) ? c.depot : escort && index>=2 ? c.position : p.box;
            if(!data.occupied(p.box)&&p.retreat<=0)anchor=DistrictCommand.station(level,p,guard,anchor,index);
            int slot=index++;
            if(escort&&slot>=2&&p.retreat<=0&&!data.occupied(p.box)){
                // Heading-aligned bilateral infantry flank cohesion around the moving supply truck.
                double hx=p.box.getX()-c.position.getX(),hz=p.box.getZ()-c.position.getZ();
                if(level.getEntity(c.truck) instanceof MilitaryVehicle tv){
                    var vm=tv.getDeltaMovement();
                    if(vm.horizontalDistanceSqr()>1.0e-4){hx=vm.x;hz=vm.z;}
                }
                double hLen=Math.hypot(hx,hz);
                double ux=hLen>1.0e-3?hx/hLen:0.0,uz=hLen>1.0e-3?hz/hLen:1.0;
                double px=-uz,pz=ux;
                double side=((slot&1)==0?1.0:-1.0)*3.2;
                double back=-2.0-((slot-2)/2)*3.0;
                var escortSpot=BlockPos.containing(c.position.getX()+0.5+ux*back+px*side,c.position.getY(),c.position.getZ()+0.5+uz*back+pz*side);
                if(level.hasChunkAt(escortSpot)){
                    var ground=com.codex.blacklight.military.MilitaryFormationSystem.standing(guard,escortSpot.getBottomCenter());
                    if(ground!=null){guard.holdDistrictSlot(ground,false);continue;}
                }
            }
            if(front!=null&&front.worksPlan==3&&front.fortBuilt==FortWorks.PLAN.size()&&slot<2&&!escort&&p.retreat==0&&!data.occupied(p.box)&&guard.getTarget()==null&&(p.human==null||p.human.intent()==CityFrontView.Intent.HOLD||p.human.intent()==CityFrontView.Intent.SCREEN)){
                var booth=p.box.offset(slot==0?-7:7,0,-3);if(level.isEmptyBlock(booth)&&level.isEmptyBlock(booth.above())){guard.marchForDistrict(booth,1);continue;}}
            boolean formed=(c.natural||c.headquarters)&&guards.size()>=4;
            if(formed){
                boolean fallingBack=p.retreat>0||data.occupied(p.box)||p.human!=null&&p.human.intent()==CityFrontView.Intent.FALLBACK;
                var center=fallingBack?c.depot:p.human!=null&&p.human.intent()==CityFrontView.Intent.CLEAR?p.box:anchor;
                BlockPos activeThreat=!fallingBack&&p.human!=null&&p.human.intent()==CityFrontView.Intent.CLEAR&&!p.human.goal().equals(p.box)
                        ?p.human.goal():null;
                var cell=activeThreat!=null
                        ?DistrictCommand.slotFacingThreat(center,p.box,c.depot,activeThreat,slot)
                        :DistrictCommand.slot(center,p.box,c.depot,slot);
                var ground=com.codex.blacklight.military.MilitaryFormationSystem.standing(guard,cell.getBottomCenter());
                if(ground!=null){guard.holdDistrictSlot(ground,fallingBack);continue;}
            }
            if(guard.getTarget()!=null){
                if(p.human!=null && p.human.intent()==CityFrontView.Intent.FALLBACK && anchor.equals(p.human.goal()))
                    guard.withdrawForDistrict(anchor);
                continue;
            }
            if(level.hasChunkAt(anchor))guard.marchForDistrict(anchor,8);
        }
        for(UUID id:p.raiders) {
            if(p.lost.contains(id) || !(level.getEntity(id) instanceof BlacklightCommonInfected mob)
                    || SwarmController.bound(mob) || mob.chorusActive() || !mob.combatAvailable() || mob.getTarget()!=null)continue;
            // A reduced group falls back to its own rally position. An intact group advances on its post.
            boolean mobile=p.mobileSquad.contains(id);
            var anchor=p.box;
            if(p.living(p.raiders)*2<p.raiders.size() || p.retreat>0)anchor=p.box.south(12);
            else if(mobile && level.getEntity(c.truck) instanceof MilitaryVehicle vehicle && mob.distanceToSqr(vehicle)<48*48
                    && mob.hasLineOfSight(vehicle)) {
                anchor=c.position;
                if(vehicle.occupant(VehicleDefinition.Job.DRIVER) instanceof MilitarySoldier driver
                        && mob.validTarget(driver) && mob.hasLineOfSight(driver))mob.setTarget(driver);
            } else if(mobile)anchor=p.box.north(10);
            if(mob.distanceToSqr(anchor.getCenter())>8*8 && level.hasChunkAt(anchor))
                mob.getNavigation().moveTo(anchor.getX()+.5,anchor.getY(),anchor.getZ()+.5,.95);
        }
    }

    static BlockPos dock(BlockPos box) { return box.south(5); }

    static boolean controllable(MilitaryVehicle truck,DistrictCampaign c) {
        return truck.playerOwner()==null && !truck.controlLocked()
                && truck.occupant(VehicleDefinition.Job.DRIVER) instanceof MilitarySoldier driver
                && driver.getUUID().equals(c.driver) && MilitaryVehicle.crewOperational(driver)
                && truck.getPassengers().stream().allMatch(e->e instanceof MilitarySoldier && !e.isVehicle());
    }

    private static void advanceTruck(ServerLevel level,MilitaryCampaignData data,DistrictCampaign c,Container depot) {
        if(!c.civilianSupply&&c.ammoCargo>0&&c.ammoSourceTheater<0){
            CompoundTag liveHold=level.getEntity(c.truck) instanceof MilitaryVehicle tv?tv.getPersistentData():null;
            int latched=resolveAmmoSourceTheater(data,c,liveHold);
            if(latched>=0){
                c.ammoSourceTheater=latched;
                if(liveHold!=null)liveHold.putInt(AMMO_THEATER,latched);
            }
        }
        var old=c.post(c.target);
        if(old!=null && (data.occupied(old.box)||old.retreat>0||old.living(old.guards)==0||old.stock<0&&level.hasChunkAt(old.box))){
            var alternative=c.dispatchChoice(data);
            if(alternative!=null){c.target=alternative.id;c.returning=false;VehicleFleetSystem.setMission(level,c.fleet,"MOVE",dock(alternative.box));}
            else headHome(level,c);
            c.transit=Transit.DIVERTED;data.report(Event.REROUTED,old.box,c.goal(),c.cargo,level.getGameTime());
        }
        if(c.travellingBody!=null) { travel(level,c); return; }
        if(!(level.getEntity(c.truck) instanceof MilitaryVehicle truck)) { c.transit=Transit.UNLOADED; return; }
        c.position=truck.blockPosition();
        var hold=truck.getPersistentData();
        c.cargo=hold.getInt(CARGO);
        c.ammoCargo=Math.max(0,hold.getInt(AMMO_CARGO));
        if(c.ammoCargo<=0){
            c.ammoSourceTheater=-1;
            hold.remove(AMMO_THEATER);
        }else{
            int resolved=resolveAmmoSourceTheater(data,c,hold);
            if(resolved>=0){
                c.ammoSourceTheater=resolved;
                hold.putInt(AMMO_THEATER,resolved);
            }
        }
        if(!controllable(truck,c)) { c.transit=Transit.NO_DRIVER; return; }
        if(c.movingTo!=null){
            ConvoyManagement.migrate(level,data,c,truck,depot);
            if(c.movingTo!=null && !ConvoyManagement.docked(c,c.goal())&&!seen(level,c.position)
                    && !VehicleFleetSystem.status(level,c.fleet).equals("BLOCKED"))parkOffscreen(c,truck);
            return;
        }
        if(c.paused&&!c.returning&&c.cargo==0){c.transit=c.retiring?Transit.RETIRING:Transit.PAUSED;return;}
        if(c.goal()==null) {
            if(c.position.distSqr(c.depot)>64) { headHome(level,c); return; }
            var post=c.dispatchChoice(data);
            if(post==null||depot==null){c.transit=Transit.WAITING;return;}
            boolean warehouse=c.civilianSupply&&level.getBlockState(c.depot.below()).is(net.minecraft.world.level.block.Blocks.HAY_BLOCK)
                    &&DistrictTerritory.cell(c.depot)!=DistrictTerritory.cell(post.box);
            long sourceDistrict=DistrictTerritory.cell(c.depot);
            if(c.depotStock<=0&&(!warehouse||data.households.exportable(sourceDistrict,512)==0)){c.transit=Transit.WAITING;return;}
            if(!VehicleFleetSystem.setMission(level,c.fleet,"MOVE",dock(post.box))) { c.transit=Transit.BLOCKED; return; }
            int order=Math.min(warehouse?512:DistrictCampaign.LOAD,c.demand(data,post));
            int load=transfer(depot,order,false);
            if(warehouse&&load<order)load+=data.households.loadSurplus(sourceDistrict,order-load);
            if(load==0)return;
            int existingSource=c.ammoCargo>0?resolveAmmoSourceTheater(data,c,hold):-1;
            int destTheater=post.watch?1:0;
            if(c.civilianSupply&&c.ammoCargo>0){
                if(existingSource>=0)c.ammoSourceTheater=existingSource;
                returnConvoyAmmo(data,c,hold);
            }else if(!c.civilianSupply&&c.ammoCargo>0&&existingSource!=destTheater){
                if(existingSource>=0)c.ammoSourceTheater=existingSource;
                returnConvoyAmmo(data,c,hold);
            }
            c.target=post.id; c.cargo=load; hold.putInt(CARGO,load); c.depotStock=stock(depot); c.transit=Transit.OUTBOUND;
            // Draw dedicated small-arms ammunition from the target post's theater depot and persist its exact source theater.
            if(!c.civilianSupply){
                int ammoRoom=Math.max(0,CONVOY_AMMO_LOAD-c.ammoCargo);
                var army=data.theaters.get(post.watch);
                if(army!=null&&ammoRoom>0){
                    int drawn=army.depot.draw(CorpsStores.Asset.RIFLE,ammoRoom);
                    if(drawn>0){
                        c.ammoCargo+=drawn;
                        c.ammoSourceTheater=destTheater;
                    }
                }
                hold.putInt(AMMO_CARGO,c.ammoCargo);
                if(c.ammoCargo>0&&c.ammoSourceTheater>=0)hold.putInt(AMMO_THEATER,c.ammoSourceTheater);
                else hold.remove(AMMO_THEATER);
            }
            if(post.id.equals(c.requestedPost))c.requestedPost=null;
            c.trip++;
            ConvoyChapter.departed(data,c);
            if(post.waiting>0 && truck.fieldEquipment()==com.codex.blacklight.military.vehicle.FieldEquipment.KITCHEN){
                int ration=transfer(depot,Math.min(post.waiting,com.codex.blacklight.military.vehicle.FieldEquipment.CAPACITY-truck.serviceStock()),false);
                truck.loadServiceStock(ration);c.depotStock=stock(depot);
            }
            data.report(Event.DEPARTED,c.depot,post.box,load,level.getGameTime());
        }
        var goal=c.goal();
        if(goal==null)return;
        var p=c.post(c.target);
        if(c.position.distSqr(dock(goal))<=12 && c.position.distSqr(goal)<=64) {
            var bin=box(level,goal);
            if(bin==null) { c.transit=Transit.BLOCKED; return; }
            int delivered=transfer(bin,c.cargo,true);
            c.cargo-=delivered; hold.putInt(CARGO,c.cargo);
            if(p!=null) { p.delivered+=delivered; c.deliveredTotal+=delivered;p.stock=stock(bin); if(delivered>0)data.report(Event.DELIVERED,c.depot,p.box,delivered,level.getGameTime()); } else c.depotStock=stock(bin);
            if(p!=null&&delivered>0){
                if(c.civilianSupply&&!data.occupied(p.box)&&p.retreat==0)shareDelivery(data,p,bin,delivered);
                ConvoyChapter.outcome(level,data,c,p.box,false);
            }
            if(c.cargo>0) { c.transit=Transit.FULL; return; }
            if(c.returning) {
                if(!c.civilianSupply&&c.ammoCargo>0){
                    returnConvoyAmmo(data,c,hold);
                }
                data.report(Event.RETURNED,c.depot,c.depot,delivered,level.getGameTime());
                c.returning=false; c.transit=Transit.WAITING; VehicleFleetSystem.setMission(level,c.fleet,"GUARD",dock(c.depot));
            } else headHome(level,c);
            return;
        }
        var status=VehicleFleetSystem.status(level,c.fleet);
        c.transit=status.equals("BLOCKED") ? Transit.BLOCKED : c.returning ? Transit.RETURNING : Transit.OUTBOUND;
        if(c.transit==Transit.BLOCKED && level.getGameTime()%100==0)VehicleFleetSystem.setMission(level,c.fleet,"MOVE",dock(goal));
        if(!seen(level,c.position) && c.transit!=Transit.BLOCKED)parkOffscreen(c,truck);
    }
    /**
     * Resolve the authoritative source theater for convoy ammo (0 = Regular, 1 = Blackwatch, -1 = ambiguous):
     * explicit ledger/NBT tag -> active target post -> latest persisted DELIVERED/DEPARTED report from this depot ->
     * unique delivered faction on this route -> homogeneous route faction. Handles legacy R2 returning NBT cleanly.
     */
    static int resolveAmmoSourceTheater(MilitaryCampaignData data, DistrictCampaign c, CompoundTag hold) {
        if (c == null) return -1;
        if (c.ammoSourceTheater == 0 || c.ammoSourceTheater == 1) return c.ammoSourceTheater;
        if (hold != null && hold.contains(AMMO_THEATER)) {
            int v = Math.clamp(hold.getInt(AMMO_THEATER), -1, 1);
            if (v == 0 || v == 1) return v;
        }
        if (c.travellingBody != null) {
            for (String key : new String[]{"NeoForgeData", "ForgeData"}) {
                if (c.travellingBody.contains(key, Tag.TAG_COMPOUND)) {
                    var pd = c.travellingBody.getCompound(key);
                    if (pd.contains(AMMO_THEATER)) {
                        int v = Math.clamp(pd.getInt(AMMO_THEATER), -1, 1);
                        if (v == 0 || v == 1) return v;
                    }
                }
            }
        }
        var targetPost = c.post(c.target);
        if (targetPost != null) return targetPost.watch ? 1 : 0;
        if (data != null && !data.reports.isEmpty()) {
            // Prefer latest DEPARTED (when ammo was actually drawn, even if later REROUTED); fall back to DELIVERED if DEPARTED aged out.
            int deliveredFallback = -1;
            for (var it = data.reports.descendingIterator(); it.hasNext(); ) {
                var r = it.next();
                if (!r.from().equals(c.depot)) continue;
                if (r.event() == Event.DEPARTED) {
                    for (var p : c.posts) {
                        if (p.box.equals(r.to())) return p.watch ? 1 : 0;
                    }
                } else if (deliveredFallback < 0 && r.event() == Event.DELIVERED) {
                    for (var p : c.posts) {
                        if (p.box.equals(r.to())) {
                            deliveredFallback = p.watch ? 1 : 0;
                            break;
                        }
                    }
                }
            }
            if (deliveredFallback >= 0) return deliveredFallback;
        }
        int deliveredTheater = -1;
        boolean deliveredMixed = false;
        for (var p : c.posts) {
            if (p.delivered > 0) {
                int th = p.watch ? 1 : 0;
                if (deliveredTheater < 0) deliveredTheater = th;
                else if (deliveredTheater != th) { deliveredMixed = true; break; }
            }
        }
        if (deliveredTheater >= 0 && !deliveredMixed) return deliveredTheater;
        if (!c.posts.isEmpty()) {
            boolean firstWatch = c.posts.getFirst().watch;
            if (c.posts.stream().allMatch(p -> p.watch == firstWatch)) return firstWatch ? 1 : 0;
        }
        return -1;
    }

    static void returnConvoyAmmo(MilitaryCampaignData data, DistrictCampaign c, CompoundTag hold) {
        if (c.ammoCargo > 0) {
            int src = resolveAmmoSourceTheater(data, c, hold);
            TheaterArmy army = null;
            if (src == 0) {
                army = data.theaters.get(false);
            } else if (src == 1) {
                army = data.theaters.get(true);
            } else {
                var fallback = c.posts.stream().findFirst().orElse(null);
                if (fallback != null) army = data.theaters.get(fallback.watch);
            }
            if (army != null) {
                long nextRounds = (long) army.depot.rounds[CorpsStores.Asset.RIFLE.ordinal()] + c.ammoCargo;
                army.depot.rounds[CorpsStores.Asset.RIFLE.ordinal()] = (int) Math.min(Integer.MAX_VALUE / 2, nextRounds);
            }
        }
        c.ammoCargo = 0;
        c.ammoSourceTheater = -1;
        if (hold != null) {
            hold.putInt(AMMO_CARGO, 0);
            hold.remove(AMMO_THEATER);
        }
    }

    static void shareDelivery(MilitaryCampaignData data,DistrictCampaign.Post post,Container bin,int delivered){
        long cell=DistrictTerritory.cell(post.box);
        int surplus=stock(bin)-post.promisedMeals()-DistrictCampaign.LOAD;
        int need=data.households.nextMealShortfall(cell,Math.clamp(surplus,0,delivered));
        if(need>0){int received=transfer(bin,need,false);data.households.provision(cell,received);post.stock=stock(bin);data.setDirty();}
    }
    static void parkOffscreen(DistrictCampaign c,MilitaryVehicle truck){
        if(!truck.isPassenger()){
            var saved=new CompoundTag();
            if(truck.save(saved)) {
                c.travellingBody=saved; c.transit=Transit.REMOTE;
                for(var passenger:List.copyOf(truck.getPassengers()))passenger.remove(Entity.RemovalReason.UNLOADED_WITH_PLAYER);
                truck.remove(Entity.RemovalReason.UNLOADED_WITH_PLAYER);
            }
        }
    }

    private static void headHome(ServerLevel level,DistrictCampaign c) {
        c.target=null; c.returning=true; c.transit=Transit.RETURNING;
        VehicleFleetSystem.setMission(level,c.fleet,"MOVE",dock(c.depot));
    }

    private static void travel(ServerLevel level,DistrictCampaign c) {
        if(c.goal()==null)return;
        travel(level,c,dock(c.goal()));
    }
    static void travel(ServerLevel level,DistrictCampaign c,BlockPos end) {
        var from=c.position.getCenter(); var delta=end.getCenter().subtract(from);
        var next=delta.lengthSqr()<=16 ? end : BlockPos.containing(from.add(delta.normalize().scale(4)));
        if(!seen(level,c.position) && !seen(level,next)) {
            c.position=next; c.transit=Transit.REMOTE;
            // The real destination barrel owns delivery. An unloaded endpoint waits with its original cargo.
            if(!next.equals(end) || !level.isPositionEntityTicking(end))return;
        }
        if(!level.isPositionEntityTicking(c.position) || !level.hasChunkAt(c.position))return;
        if(SwarmCampaignSystem.existing(level,c.truck)!=null || SwarmCampaignSystem.existing(level,c.driver)!=null)return;
        for(var row:c.travellingBody.getList("Passengers",Tag.TAG_COMPOUND)) {
            var person=(CompoundTag)row;
            if(!person.hasUUID("UUID")||SwarmCampaignSystem.existing(level,person.getUUID("UUID"))!=null)return;
        }
        for(var offset:new int[][]{{0,0},{2,0},{-2,0},{0,2},{0,-2}}) {
            var at=c.position.offset(offset[0],0,offset[1]);
            if(!VehicleKinematics.loaded(level,new AABB(at).inflate(5)) || !level.getBlockState(at.below()).isFaceSturdy(level,at.below(),Direction.UP))continue;
            var body=c.travellingBody.copy();
            var coords=new net.minecraft.nbt.ListTag();
            var center=at.getBottomCenter();
            for(double d:new double[]{center.x,center.y,center.z})coords.add(net.minecraft.nbt.DoubleTag.valueOf(d));
            body.put("Pos",coords);
            for(var row:body.getList("Passengers",Tag.TAG_COMPOUND))((CompoundTag)row).put("Pos",coords.copy());
            var restored=EntityType.loadEntityRecursive(body,level,e->{e.setPos(at.getBottomCenter());return e;});
            if(!(restored instanceof MilitaryVehicle truck) || !truck.getUUID().equals(c.truck)
                    || !level.noCollision(truck) || !level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,truck.getBoundingBox()).isEmpty())continue;
            if(!level.tryAddFreshEntityWithPassengers(truck))return;
            c.travellingBody=null; c.position=truck.blockPosition();
            VehicleFleetSystem.setMission(level,c.fleet,"MOVE",end);
            c.transit=c.returning?Transit.RETURNING:Transit.OUTBOUND;
            return;
        }
        c.transit=Transit.BLOCKED;
    }

    static void removed(MilitaryCampaignData data,Entity entity) {
        if(entity instanceof MilitarySoldier){data.outside.removed(entity.getUUID());data.setDirty();}
        var army=entity instanceof MilitarySoldier s?data.theaters.get(s.faction()==com.codex.blacklight.military.MilitaryFaction.BLACKWATCH):null;
        boolean fromReserve=army!=null&&army.field.containsKey(entity.getUUID());
        TheaterCommand.removed(data,entity);
        if(entity instanceof MilitaryVehicle v)SiegeVehicles.removed(data,v);
        UUID id=entity.getUUID();
        for(var c:data.lines){
        if(c.truck.equals(id) && !c.destroyed) {
            ConvoyChapter.outcome((ServerLevel)entity.level(),data,c,c.goal()==null?c.depot:c.goal(),true);
            c.destroyed=true; c.lostCargo+=entity.getPersistentData().getInt(CARGO); c.cargo=0; c.ammoCargo=0; c.ammoSourceTheater=-1;
            c.position=entity.blockPosition(); c.target=null; c.returning=false; c.transit=Transit.LOST; data.setDirty();
            c.replaceAfter=entity.level().getGameTime()+1200;data.report(Event.TRUCK_LOST,c.depot,c.position,entity.getPersistentData().getInt(CARGO),entity.level().getGameTime());
        }
         for(var p:c.posts){
            if(p.company.knows(id)&&entity.getRemovalReason()!=null&&entity.getRemovalReason().shouldDestroy()&&p.company.lost.add(id))data.setDirty();
            if((p.aircraft.containsKey(id)||id.equals(p.specialist))&&entity.getRemovalReason()!=null&&entity.getRemovalReason().shouldDestroy()){p.lost.add(id);data.setDirty();}
            if(fromReserve&&p.guards.remove(id)){data.setDirty();continue;}
            if((p.guards.contains(id)||p.raiders.contains(id)) && p.lost.add(id))data.setDirty();
        }
        }
    }
}
