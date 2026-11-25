package com.codex.blacklight.city;

import java.util.*;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.network.FormationBook;
import static com.codex.blacklight.network.FormationBook.*;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/** Only the selected battalion crosses the wire. A refit requires authority over both units. */
public final class FormationDesk {
    private FormationDesk(){}
    public static void handle(ServerPlayer viewer,Query q){
        var book=inspect(viewer,q);if(book!=null)PacketDistributor.sendToPlayer(viewer,book);
    }
    static FormationBook inspect(ServerPlayer viewer,Query q){
        var l=viewer.serverLevel();if(!viewer.isAlive()||viewer.isSpectator()||!CommandAccess.commandEnabled(l))return null;
        var d=MilitaryCampaignData.get(l);var p=DistrictOperations.post(d,q.post());if(p==null)return null;
        var a=d.theaters.get(p.watch);if(a==null)return null;var f=a.fronts.get(p.id);if(f==null)return null;
        var grade=TheaterCommand.permission(viewer,a,f,p.watch);
         if(grade==null||grade==TheaterArmy.Grade.SECTION)return null;
        int b=q.battalion();if(b<0||b>=a.packages.length)return null;
        boolean authorized=covers(a,grade,f.leaf,b);int exchanged=-1;
        if(!authorized&&b!=f.leaf/64)return null;
        if(q.kit()>=0&&q.kit()<Kit.values().length&&authorized&&a.idleKit(b)&&Kit.ofPackage(a.packages[b]).ordinal()!=q.kit()){
            for(int i=0;i<a.packages.length;i++)if(covers(a,grade,f.leaf,i)&&Kit.ofPackage(a.packages[i]).ordinal()==q.kit()&&a.idleKit(i)){
                int old=a.packages[b];a.packages[b]=a.packages[i];a.packages[i]=old;exchanged=i;d.setDirty();break;}
        }
        var rows=new ArrayList<Hull>();int pack=a.packages[b];var slots=Kit.ofPackage(pack).slots;
        for(int j=0;j<slots.size();j++){
            int id=pack*8+j,hp=-1,max=-1,ammo=-1,crew=-1;UUID body=null;
            Station state=!authorized?Station.PAPER:a.destroyedVehicles.get(id)?Station.LOST:a.depot.serials.get(id)?Station.DEPOT:Station.UNKNOWN;
            for(var front:a.fronts.values()){
                if(front.arms.serials.get(id)&&authorized)state=Station.ASSIGNED;
                if(front.serial!=id||front.vehicle==null)continue;
                if(l.getEntity(front.vehicle) instanceof MilitaryVehicle vehicle&&(authorized||
                        vehicle.distanceToSqr(viewer)<=48*48&&viewer.hasLineOfSight(vehicle))){
                    state=Station.FIELD;hp=(int)Math.ceil(vehicle.health());max=(int)vehicle.maxHealth();
                    ammo=vehicle.inventory().ammunition(front.gun.profile().ammoId());crew=vehicle.getPassengers().size();body=vehicle.getUUID();
                }else if(authorized&&front.parked!=null){
                    var tag=front.parked;state=Station.PARKED;body=front.vehicle;
                    hp=(int)Math.ceil(tag.getFloat("VehicleHealth"));max=(int)CorpsStores.maximum(front.gun);
                    ammo=tag.getCompound("VehicleInventory").getCompound("Ammunition").getInt(front.gun.profile().ammoId());crew=tag.getList("Passengers",10).size();
                }
            }
            rows.add(new Hull(id,slots.get(j),state,hp,max,ammo,crew,body));
        }
        int deployed=a.fronts.values().stream().mapToInt(front->front.reinforcements[b]).sum();
        int next=-1;
        if(authorized&&a.idleKit(b)){
            int current=Kit.ofPackage(pack).ordinal(),best=4;
            for(int i=0;i<a.packages.length;i++){
                int kind=Kit.ofPackage(a.packages[i]).ordinal(),steps=Math.floorMod(kind-current,4);
                if(steps>0&&steps<best&&covers(a,grade,f.leaf,i)&&a.idleKit(i)){best=steps;next=kind;}
            }
        }
        return new FormationBook(p.id,b,Kit.ofPackage(pack),rows,authorized?a.reserve[b]:-1,authorized?deployed:-1,next,exchanged);
    }
    private static boolean covers(TheaterArmy army,TheaterArmy.Grade g,int leaf,int b){
        return g!=null&&g.ordinal()>=TheaterArmy.Grade.BATTALION.ordinal()&&army.covers(g,leaf,b*64);
    }
}
