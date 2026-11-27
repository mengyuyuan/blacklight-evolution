package com.codex.blacklight.city;

import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.vehicle.VehicleFleetSystem;
import com.codex.blacklight.network.CityFrontView.Event;
import com.codex.blacklight.network.CityFrontView.Transit;
import com.codex.blacklight.network.SwarmCampaignRequestPayload.Action;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;

/** Changes destinations and reservations while the original truck retains its own cargo. */
final class ConvoyManagement {
    private static final String MOVE="BlacklightMoveDepot";
    static boolean handles(Action action){
        return switch(action){case ROUTE_PAUSE,ROUTE_RESUME,ROUTE_MOVE_DEPOT,ROUTE_REMOVE_POST,ROUTE_RETIRE -> true; default->false;};
    }
    static boolean manager(ServerPlayer p,DistrictCampaign c){
        if(p.isSpectator()||!p.mayBuild())return false;
        if(c.manager!=null)return c.manager.equals(p.getUUID())||p.hasPermissions(2);
        if(c.natural||c.headquarters)return c.posts.stream().anyMatch(post->TheaterCommand.controls(p,post));
        return p.hasPermissions(2);
    }
    private static boolean access(ServerPlayer p,BlockPos at){
        return at.closerToCenterThan(p.position(),12)&&p.serverLevel().hasChunkAt(at)&&p.serverLevel().mayInteract(p,at);
    }
    static int edit(ServerPlayer p,Action action,UUID id){
        var l=p.serverLevel();var d=MilitaryCampaignData.get(l);
        var c=action==Action.ROUTE_REMOVE_POST?d.lineFor(id):d.line(id);
        if(c==null||!manager(p,c)||(!access(p,c.depot)&&!(action==Action.ROUTE_REMOVE_POST&&access(p,c.post(id).box))))return 0;
        if(c.manager==null&&(c.natural||c.headquarters)){
            if(action==Action.ROUTE_REMOVE_POST&&!TheaterCommand.controls(p,c.post(id)))return 0;
            // Shared routes belong to the convoy's faction. A receiving officer can manage only their own stop.
            if(action!=Action.ROUTE_REMOVE_POST&&c.posts.stream().noneMatch(s->!s.watch&&TheaterCommand.controls(p,s)))return 0;
        }
        switch(action){
            case ROUTE_PAUSE -> {
                if(c.paused||c.retiring||c.movingTo!=null)return 0;
                c.paused=true;sendHome(l,d,c);
                d.report(Event.SERVICE_PAUSED,c.position,c.depot,c.cargo,l.getGameTime());
            }
            case ROUTE_RESUME -> {
                if(!c.paused||c.retiring||c.movingTo!=null)return 0;
                c.paused=false;d.report(Event.SERVICE_RESUMED,c.depot,c.depot,0,l.getGameTime());
            }
            case ROUTE_RETIRE -> {
                if(c.retiring||c.movingTo!=null)return 0;
                c.retiring=c.paused=true;sendHome(l,d,c);
            }
            case ROUTE_REMOVE_POST -> {
                var post=c.post(id);
                if(c.retiring||c.movingTo!=null)return 0;
                latchAmmoTheaterIfNeeded(l,d,c);
                post.pendingSiegeDrain=0;
                TheaterCommand.release(d,post);c.posts.remove(post);
                if(id.equals(c.donor)||id.equals(c.recipient))c.relief=null;
                if(id.equals(c.requestedPost))c.requestedPost=null;
                if(id.equals(c.target)){
                    var next=c.dispatchChoice(d);
                    if(next==null||c.paused)sendHome(l,d,c);
                    else {c.target=next.id;c.returning=false;VehicleFleetSystem.setMission(l,c.fleet,"MOVE",DistrictOperations.dock(next.box));}
                }
                d.report(Event.STOP_REMOVED,post.box,c.goal()==null?c.depot:c.goal(),c.cargo,l.getGameTime());
            }
            case ROUTE_MOVE_DEPOT -> {
                if(c.retiring||c.movingTo!=null||c.destroyed)return 0;
                var tag=new CompoundTag();tag.putUUID("line",c.id);tag.putString("dimension",l.dimension().location().toString());
                p.getPersistentData().put(MOVE,tag);
                p.sendSystemMessage(net.minecraft.network.chat.Component.translatable("screen.blacklight.swarm.reserve.move_compass"));
            }
            default -> {return 0;}
        }
        d.setDirty();return 1;
    }
    static void latchAmmoTheaterIfNeeded(ServerLevel l,MilitaryCampaignData d,DistrictCampaign c){
        if(c==null||c.civilianSupply||c.ammoCargo<=0||c.ammoSourceTheater>=0)return;
        CompoundTag liveHold=l!=null&&c.truck!=null&&l.getEntity(c.truck) instanceof MilitaryVehicle tv
                ?tv.getPersistentData():null;
        int latched=DistrictOperations.resolveAmmoSourceTheater(d,c,liveHold);
        if(latched>=0){
            c.ammoSourceTheater=latched;
            if(liveHold!=null)liveHold.putInt(DistrictOperations.AMMO_THEATER,latched);
        }
    }
    static boolean finishSurvey(ServerPlayer p,BlockPos to){
        var tag=p.getPersistentData().getCompound(MOVE);
        if(!tag.hasUUID("line"))return false;
        var l=p.serverLevel();var d=MilitaryCampaignData.get(l);
        if(!l.dimension().location().toString().equals(tag.getString("dimension"))){p.getPersistentData().remove(MOVE);return false;}
        var c=d.line(tag.getUUID("line"));p.getPersistentData().remove(MOVE);
        if(c==null||!manager(p,c)||c.manager==null&&(c.natural||c.headquarters)&&c.posts.stream().noneMatch(s->!s.watch&&TheaterCommand.controls(p,s))
                ||!access(p,to)||c.depot.equals(to)||c.movingTo!=null||c.retiring||c.destroyed
                ||DistrictScenarios.taken(d,to)||DistrictOperations.box(l,to)==null||c.depot.distSqr(to)>512*512
                ||c.posts.stream().anyMatch(s->s.box.distSqr(to)>512*512)){
            p.sendSystemMessage(net.minecraft.network.chat.Component.translatable("screen.blacklight.swarm.reserve.move_refused"));return true;
        }
        latchAmmoTheaterIfNeeded(l,d,c);
        c.movingTo=to.immutable();c.target=null;c.returning=c.cargo==0;
        VehicleFleetSystem.setMission(l,c.fleet,"MOVE",DistrictOperations.dock(c.goal()));c.transit=Transit.MOVING_DEPOT;
        d.setDirty();p.sendSystemMessage(net.minecraft.network.chat.Component.translatable("screen.blacklight.swarm.reserve.move_started"));return true;
    }
    static void sendHome(ServerLevel l,DistrictCampaign c){
        sendHome(l,l==null?null:MilitaryCampaignData.get(l),c);
    }
    static void sendHome(ServerLevel l,MilitaryCampaignData d,DistrictCampaign c){
        if(d!=null)latchAmmoTheaterIfNeeded(l,d,c);
        c.target=null;c.returning=true;c.transit=Transit.RETURNING;
        if(!c.destroyed&&l!=null)VehicleFleetSystem.setMission(l,c.fleet,"MOVE",DistrictOperations.dock(c.depot));
    }
    static boolean docked(DistrictCampaign c,BlockPos box){return c.position.distSqr(DistrictOperations.dock(box))<=12&&c.position.distSqr(box)<=64;}
    static void migrate(ServerLevel l,MilitaryCampaignData d,DistrictCampaign c,MilitaryVehicle truck,Container old){
        var goal=c.goal();c.transit=Transit.MOVING_DEPOT;
        if(!docked(c,goal))return;
        var next=DistrictOperations.box(l,c.movingTo);
        if(c.returning){
            if(old==null){c.transit=Transit.BLOCKED;return;}
            c.cargo+=DistrictOperations.transfer(old,DistrictCampaign.LOAD-c.cargo,false);c.depotStock=DistrictOperations.stock(old);
            truck.getPersistentData().putInt(DistrictOperations.CARGO,c.cargo);c.returning=false;
            VehicleFleetSystem.setMission(l,c.fleet,"MOVE",DistrictOperations.dock(c.movingTo));return;
        }
        if(next==null){c.transit=Transit.BLOCKED;return;}
        c.cargo-=DistrictOperations.transfer(next,c.cargo,true);truck.getPersistentData().putInt(DistrictOperations.CARGO,c.cargo);
        if(c.cargo>0){c.transit=Transit.FULL;return;}
        if(c.depotStock!=0){sendHome(l,d,c);return;}
        var from=c.depot;c.depot=c.movingTo;c.movingTo=null;c.pendingDepotDrain=0;c.depotStock=DistrictOperations.stock(next);
        c.transit=c.paused?Transit.PAUSED:Transit.WAITING;VehicleFleetSystem.setMission(l,c.fleet,"GUARD",DistrictOperations.dock(c.depot));
        d.report(Event.DEPOT_MOVED,from,c.depot,c.depotStock,l.getGameTime());
    }
    static void close(ServerLevel l,MilitaryCampaignData d,DistrictCampaign c){
        if(c.retiring && c.travellingBody==null && c.cargo==0 && (c.destroyed || docked(c,c.depot)
                && l.getEntity(c.truck) instanceof MilitaryVehicle)){
            if(!c.destroyed && c.ammoCargo>0 && l.getEntity(c.truck) instanceof MilitaryVehicle truck){
                DistrictOperations.returnConvoyAmmo(d,c,truck.getPersistentData());
            }
            c.posts.forEach(p->TheaterCommand.release(d,p));ConvoyChapter.retired(l,d,c);VehicleFleetSystem.remove(l,c.fleet);d.lines.remove(c);d.report(Event.ROUTE_RETIRED,c.depot,c.depot,0,l.getGameTime());
        }
    }
    private ConvoyManagement(){}
}
