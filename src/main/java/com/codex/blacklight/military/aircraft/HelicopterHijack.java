package com.codex.blacklight.military.aircraft;

import com.codex.blacklight.entity.*;
import com.codex.blacklight.military.vehicle.*;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.phys.*;

/** The attacker stays outside until the paired operator is absorbed and the other riders have clear exits. */
public final class HelicopterHijack {
    private final BlackwatchHelicopter craft;
    private final HelicopterPilot pilot;
    private List<UUID> crew=List.of();
    private VehicleBoarding boarding;
    private CompoundTag clientState;
    private int previous;
    private boolean extracted;
    private BlackwatchHelicopter.Phase resume;

    public HelicopterHijack(BlackwatchHelicopter craft,HelicopterPilot pilot){this.craft=craft;this.pilot=pilot;}
    public VehicleBoarding boarding(){
        if(craft.level().isClientSide){
            var data=craft.controlData();
            if(data!=clientState){
                clientState=data;
                boarding=data.contains("Boarding")?VehicleBoarding.read(data.getCompound("Boarding")):null;
            }
        }
        return boarding;
    }
    public boolean active(){return boarding()!=null;}
    public boolean actor(UUID id){return active()&&boarding.actor(id);}
    public int ticks(){return active()?boarding.tick(craft.level().getGameTime()):0;}
    public int side(){return active()?boarding.side():-1;}
    public float openness(float partial){return active()?boarding.open(boarding.time(craft.level().getGameTime(),partial)):0;}
    public Vec3 actorPoint(){return BoardingContact.world(craft,BoardingPath.actor(boarding(),ticks()));}
    public boolean takeover(ServerPlayer p,long began){
        if(!controls(p,began)||p.isShiftKeyDown()||craft.health()<=0||pilot.owned())return false;
        var next=boarding.takeover(craft.level().getGameTime());
        if(next==boarding)return false;
        boarding=next;pilot.sync();return true;
    }
    public boolean press(ServerPlayer p,long began){
        if(!controls(p,began))return false;
        var next=boarding.press(craft.level().getGameTime());
        if(next==boarding)return false;
        boarding=next;pilot.sync();return true;
    }
    private boolean controls(ServerPlayer p,long began){
        return actor(p.getUUID())&&p.getVehicle()==craft&&began==boarding.began()
                &&craft.phase()==BlackwatchHelicopter.Phase.HIJACK&&VehicleHijackSystem.hijackEligible(p,true);
    }
    public boolean hold(ServerPlayer p,long began,boolean down){
        if(!controls(p,began))return false;
        var next=boarding.hold(craft.level().getGameTime(),down);
        if(next==boarding)return false;
        boarding=next;pilot.sync();return true;
    }
    public boolean leap(ServerPlayer p,long began){
        if(!controls(p,began))return false;
        var next=boarding.leap(craft.level().getGameTime());
        if(next==boarding)return false;
        if(!BoardingContact.clearLeap(p,craft,next)){
            p.displayClientMessage(net.minecraft.network.chat.Component.translatable("hud.blacklight.board.blocked"),true);
            return false;
        }
        boarding=next;pilot.sync();return true;
    }
    public boolean leaving(UUID id){
        return actor(id)&&boarding.departing()&&ticks()>=boarding.leapAt()+boarding.leapLength();
    }
    private void jumpTick(ServerPlayer p,int tick){
        // A jump queued before contact still catches the rail first. A blocked request never reaches this branch.
        BoardingContact.beats(craft,boarding,previous,tick);
        if(previous<boarding.leapAt()+2&&tick>=boarding.leapAt()+2&&!craft.isSilent())
            com.codex.blacklight.registry.ModWeaponSounds.spatial(p,"vehicle.boarding_kick",p.position(),.55F,1F);
        previous=tick;
        if(!leaving(p.getUUID()))return;
        var end=actorPoint();
        var start=BoardingContact.world(craft,BoardingPath.actor(boarding,boarding.leapAt()));
        var outward=end.subtract(start).multiply(1,0,1).normalize();
        var carry=craft.getDeltaMovement();
        boolean clear=craft.boardingExitClear(p,end);
        cancel(p);
        if(!clear||p.isPassenger()||p.distanceToSqr(end)>1)return;
        p.setDeltaMovement(outward.scale(.42).add(0,.16,0).add(carry));
        p.fallDistance=0;p.hasImpulse=true;p.hurtMarked=true;
    }
    private List<Entity> members(){return craft.getPassengers().stream().filter(e->!actor(e.getUUID())).toList();}
    private static boolean validCrew(List<Entity> members){
        return !members.isEmpty()&&members.stream().allMatch(e->e instanceof MilitarySoldier s&&s.isAlive()&&!s.isRemoved()
                &&!com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(s)
                &&!com.codex.blacklight.combat.ConsumeControl.protectedEntity(s));
    }
    private static List<UUID> manifest(List<Entity> members){return members.stream().map(Entity::getUUID).sorted().toList();}
    public boolean request(ServerPlayer player){
        if(!(craft.level() instanceof ServerLevel level)||player==null||active()||pilot.owned()||craft.health()<=0
                ||craft.phase()==BlackwatchHelicopter.Phase.CRASH||player.level()!=level
                ||!VehicleHijackSystem.hijackEligible(player,false)||VehicleHijackSystem.active(player))return false;
        var members=members();
        if(!validCrew(members))return false;
        var from=BoardingContact.local(craft,player.position());
        var target=pilot.occupant(from.x<=0?0:1);
        if(target==null)target=pilot.occupant(from.x<=0?1:0);
        if(!(target instanceof MilitarySoldier pilotBody)
                ||!com.codex.blacklight.combat.ConsumeSystem.boardingTarget(pilotBody))return false;
        var action=VehicleBoarding.air(player.getUUID(),target.getUUID(),from,level.getGameTime(),
                pilot.slot(target.getUUID())==1).awaitTakeover();
        if(!BoardingContact.reach(player,craft,action))return false;
        boarding=action;crew=manifest(members);previous=-1;extracted=false;resume=craft.phase();
        craft.setFlightPhase(BlackwatchHelicopter.Phase.HIJACK);
        if(!player.startRiding(craft,true)){var old=resume;reset();craft.setFlightPhase(old);return false;}
        com.codex.blacklight.disguise.DisguiseSystem.vehicleHostileAct(player,pilotBody);
        pilot.reconcile();pilot.sync();craft.positionRider(player);
        return true;
    }
    public void tick(){
        if(!(craft.level() instanceof ServerLevel level)||boarding==null)return;
        var player=level.getEntity(boarding.actor()) instanceof ServerPlayer p?p:null;
        var members=members();
        int tick=ticks();
        if(player==null||boarding.gripExpired(level.getGameTime())||!VehicleHijackSystem.hijackEligible(player,true)||craft.health()<=0||craft.phase()!=BlackwatchHelicopter.Phase.HIJACK
                ||!level.mayInteract(player,craft.blockPosition())||!BoardingContact.passage(player,craft,boarding,previous,tick)
                ||(extracted?!members.isEmpty():!validCrew(members)||!crew.equals(manifest(members)))){
            cancel(player);return;
        }
        if(tick>0)craft.brakeForBoarding(player);
        if(boarding.departing()){jumpTick(player,tick);return;}
        BoardingContact.beats(craft,boarding,previous,tick);
        previous=tick;
        if(boarding.awaitingTakeover())return;
        if(!extracted&&tick>=boarding.extract()){
            members=new ArrayList<>(members);
            members.sort(Comparator.comparing(e->!boarding.driver(e.getUUID())));
            var operator=members.remove(0);
            var exits=exits(members);
            if(exits==null || !(operator instanceof MilitarySoldier soldier)){cancel(player);return;}
            extracted=true;
            if(!com.codex.blacklight.combat.ConsumeSystem.finishBoarding(player,soldier,boarding)){
                extracted=false;cancel(player);return;
            }
            boolean ground=craft.safeLanding(craft.position());
            for(int i=0;i<members.size();i++){
                var member=members.get(i);
                var at=exits.get(i);
                member.stopRiding();member.setPos(at);member.fallDistance=0;
                var out=at.subtract(craft.position()).multiply(1,0,1).normalize();
                member.setDeltaMovement(out.scale(ground?.09:.18).add(0,.08,0));
                member.hasImpulse=true;
                BoardingContact.released(member,out,false,!ground);
            }
        }
        if(tick>=boarding.complete()){
            reset();pilot.captured(player);craft.positionRider(player);
            if(player.getVehicle()==craft&&pilot.occupant(0)==player&&!craft.isSilent())
                com.codex.blacklight.registry.ModWeaponSounds.spatial(player,"vehicle.boarding_ready",player.position(),.44F,1F);
        }
    }
    private List<Vec3> exits(List<Entity> members){
        var level=craft.level();var points=new ArrayList<Vec3>();var occupied=new ArrayList<AABB>();
        boolean grounded=craft.safeLanding(craft.position());
        for(var member:members){
            Vec3 selected=null;
            for(int n=0;n<12;n++){
                int direction=n%2==0?side():-side();
                // Prefer the troop doors, away from the open cockpit. The
                // same six stations on each side remain available.
                int station=(n/2+2)%6;
                Vec3 at=craft.local(direction*4.1,.05,2.4-station*1.35);
                var box=member.getDimensions(member.getPose()).makeBoundingBox(at);
                if(!VehicleKinematics.loaded(level,box.inflate(.2))||!level.getWorldBorder().isWithinBounds(box)||!level.noCollision(member,box)
                        ||occupied.stream().anyMatch(b->b.inflate(.1).intersects(box))
                        ||!level.getEntitiesOfClass(LivingEntity.class,box,e->e!=member&&e.isAlive()&&!craft.hasPassenger(e)).isEmpty()
                        ||!BoardingContact.visible(member,member.getEyePosition(),at.add(0,.8,0)))continue;
                var below=net.minecraft.core.BlockPos.containing(at.add(0,-.1,0));
                if(grounded&&(!level.getBlockState(below).isFaceSturdy(level,below,net.minecraft.core.Direction.UP)
                        ||!level.getFluidState(below).isEmpty()))continue;
                selected=at;occupied.add(box);break;
            }
            if(selected==null)return null;
            points.add(selected);
        }
        return points;
    }
    private void cancel(ServerPlayer player){
        if(player!=null&&player.getVehicle()==craft)player.stopRiding();
        var prior=resume;boolean already=extracted;reset();
        if (craft.health() > 0 && craft.phase() == BlackwatchHelicopter.Phase.HIJACK) {
            if (already) {
                // An interrupted takeover on a landing pad must not detonate the parked aircraft.
                craft.combat().finish();
                boolean supported = craft.onGround() || craft.safeLanding(craft.position());
                craft.setFlightPhase(supported ? BlackwatchHelicopter.Phase.IDLE : BlackwatchHelicopter.Phase.CRASH);
            } else {
                craft.setFlightPhase(prior == null ? BlackwatchHelicopter.Phase.IDLE : prior);
            }
        }
        pilot.reconcile();pilot.sync();
    }
    public void reset(){boarding=null;clientState=null;crew=List.of();previous=-1;extracted=false;resume=null;}
    public void sync(CompoundTag data){if(boarding!=null)data.put("Boarding",boarding.write());}
}
