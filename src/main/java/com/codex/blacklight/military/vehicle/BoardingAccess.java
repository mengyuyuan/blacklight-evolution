package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/** A grab selects an exterior rail on a crewed vehicle or an ordinary driving
 * seat on an empty one. It cannot claim a player-owned or occupied player seat. */
public final class BoardingAccess {
    private BoardingAccess() {}
    public enum Offer { NONE, DRIVER, GRIP }

    static Offer classify(UUID actor,UUID owner,boolean locked,boolean empty,boolean crew){
        if(locked||owner!=null&&!owner.equals(actor))return Offer.NONE;
        if(empty)return Offer.DRIVER;
        return crew&&owner==null?Offer.GRIP:Offer.NONE;
    }
    public static Offer offer(Entity actor,Entity vehicle){
        if(vehicle==null||actor==null||vehicle.isRemoved()||actor.level()!=vehicle.level()||actor.isPassenger())return Offer.NONE;
        UUID owner;
        boolean locked;
        if(vehicle instanceof MilitaryVehicle v){
            owner=v.playerOwner();
            locked=v.health()<=0||v.boarding()!=null||v.controlLocked()||actor.distanceToSqr(v)>12*12;
        }else if(vehicle instanceof BlackwatchHelicopter c){
            owner=c.pilot().owner();
            locked=c.health()<=0||c.pilot().hijack().active()||c.phase()==BlackwatchHelicopter.Phase.CRASH;
        }else return Offer.NONE;
        var occupants=vehicle.getPassengers();
        boolean soldiers=!occupants.isEmpty();
        for(var passenger:occupants)if(!(passenger instanceof MilitarySoldier)||!passenger.isAlive()||passenger.isRemoved()){
            soldiers=false;break;
        }
        return classify(actor.getUUID(),owner,locked,occupants.isEmpty(),soldiers);
    }

    /** Check a real, unobstructed contact on both sides. An unoccupied aircraft may
     * also be reached at its usual side door even when its centre lies farther away. */
    public static boolean emptyReach(Entity rider,Entity vehicle){
        if(BoardingReach.surface(rider,vehicle)!=null)return true;
        if(!(vehicle instanceof BlackwatchHelicopter craft) || rider.distanceToSqr(craft)>144)return false;
        var eye=rider.getEyePosition();
        var door=craft.local(BoardingContact.local(craft,eye).x<0?-1.8:1.8,1.6,2.1);
        return eye.distanceToSqr(door)<=3.5*3.5 && BoardingContact.visible(rider,eye,door);
    }

    /** Only the grab binding sends this command. Never use the ordinary item-use path
     * to start a hostile takeover. No position, crew member or seat is sent by the client. */
    public static boolean mount(ServerPlayer p,Entity vehicle){
        if(p==null||vehicle==null||p.isShiftKeyDown()||p.isPassenger()||p.level()!=vehicle.level()
                ||!VehicleHijackSystem.hijackEligible(p,false)||VehicleHijackSystem.active(p)
                ||!p.level().mayInteract(p,vehicle.blockPosition()))return false;
        var offer=offer(p,vehicle);
        if(offer==Offer.DRIVER)return emptyReach(p,vehicle)&&p.startRiding(vehicle);
        if(offer!=Offer.GRIP)return false;
        if(vehicle instanceof MilitaryVehicle v)return VehicleHijackSystem.request(p,v);
        return vehicle instanceof BlackwatchHelicopter c&&c.pilot().hijack().request(p);
    }
}
