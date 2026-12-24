package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.combat.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.*;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
/** On-foot takeover of the original vehicle. Only the marked tank driver is consumed. */
@EventBusSubscriber(modid="blacklight")
public final class VehicleHijackSystem {
    private static final class Session {
        final UUID player,vehicle;
        final List<UUID> crew;
        final long started;
        boolean attached,extracted;
        final PullQueue inputs=new PullQueue();
        int last=-1;
        double coast;
        Session(UUID player,UUID vehicle,List<UUID> crew,long started,double travel){
            coast=Double.isFinite(travel)?travel:0;
            this.player=player;this.vehicle=vehicle;this.crew=crew;this.started=started;
        }
    }
    /** Distinct physical edges can arrive together in a slow server tick.
     * The serial only filters duplicates. A jump in serial can never award
     * more than one press. Only the server advances the latch, once per tick. */
    static final class PullQueue {
        private int lastId,pending;
        boolean offer(VehicleBoarding b,long now,int id){
            if(!b.tank()||!b.gripReady(now)||id<=lastId||pending>=6)return false;
            lastId=id;
            ++pending;
            return true;
        }
        boolean drain(VehicleBoarding b,long now){
            if(pending<=0||!b.canTakeover(now))return false;
            --pending;
            return true;
        }
    }
    // No retained player/world/entity references and no durable claim to strand after restart.
    private static final Map<ServerLevel,Map<UUID,Session>> ACTIVE=new WeakHashMap<>();
    private VehicleHijackSystem(){}
    public static boolean claimed(MilitaryVehicle vehicle){
        return vehicle!=null&&vehicle.level() instanceof ServerLevel level&&ACTIVE.getOrDefault(level,Map.of()).containsKey(vehicle.getUUID());
    }
    public static boolean active(ServerPlayer player){
        return player!=null&&ACTIVE.getOrDefault(player.serverLevel(),Map.of()).values().stream().anyMatch(s->s.player.equals(player.getUUID()));
    }
    private static boolean ready(ServerPlayer p){return hijackEligible(p,false);}
    public static boolean hijackEligible(ServerPlayer p,boolean allowPassenger){
        var state=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE);
        return p.isAlive()&&!p.isRemoved()&&!p.isSpectator()&&(!p.isPassenger()||allowPassenger)&&state.isInfected()&&state.isPrototypeMode()
                &&p.getMainHandItem().isEmpty()&&!com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.CONSUMING)&&!WeaponCombatSystem.busy(p)
                &&com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.CLAW_COMBAT).action()==ClawCombatState.Action.IDLE
                &&!com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.MOVEMENT_STATE).wallTraversal().attached()
                &&ModAttachments.peekData(p,ModAttachments.GRAB_STAGE,0)==0
                &&(allowPassenger||BlockThrowSystem.held(p)==null)
                &&!ConsumeControl.ownsMotion(p)&&!ConsumeControl.protectedEntity(p)
                &&!com.codex.blacklight.disguise.DisguiseSystem.morphing(p)
                &&!com.codex.blacklight.power.BiomassSystem.active(p)&&!com.codex.blacklight.city.HydraTransport.active(p);
    }
    private static VehicleBoarding plan(ServerPlayer p,MilitaryVehicle vehicle,Entity driver){
        var mount=vehicle.definition().seats().stream().filter(s->s.job()==VehicleDefinition.Job.DRIVER).findFirst().orElse(null);
        if(mount==null)return null;
        var seat=vehicle.definition().mountWorld(mount.anchorId(),new VehicleDefinition.Vec3(0,0,0),0,vehicle.turretYaw(),vehicle.gunPitch());
        return VehicleBoarding.ground(p.getUUID(),driver.getUUID(),vehicle.chassisId(),BoardingContact.local(vehicle,p.position()),
                new Vec3(seat.x(),seat.y(),seat.z()),vehicle.turretYaw(),vehicle.level().getGameTime()).awaitTakeover();
    }
    private static List<Entity> members(MilitaryVehicle v){
        return v.getPassengers().stream().filter(e->!v.onGrip(e.getUUID())).toList();
    }
    private static List<UUID> crew(MilitaryVehicle v){
        var members=members(v);
        if(members.isEmpty()||members.stream().anyMatch(e->!(e instanceof MilitarySoldier s)||!s.isAlive()||s.isRemoved()
                ||com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(s)||ConsumeControl.protectedEntity(s)))return List.of();
        return members.stream().map(Entity::getUUID).sorted().toList();
    }
    public static boolean request(ServerPlayer player,MilitaryVehicle vehicle){
        if(player==null||vehicle==null||!ready(player)||active(player)||claimed(vehicle)||vehicle.playerOwner()!=null
                ||player.level()!=vehicle.level()||vehicle.isRemoved()||vehicle.health()<=0)return false;
        var crew=crew(vehicle);
        if(crew.isEmpty()||!(vehicle.occupant(VehicleDefinition.Job.DRIVER) instanceof MilitarySoldier driver))return false;
        var b=plan(player,vehicle,driver);
        if(b==null || b.absorbs() && !com.codex.blacklight.combat.ConsumeSystem.boardingTarget(driver)
                || !BoardingContact.reach(player,vehicle,b))return false;
        var level=player.serverLevel();
        var sessions=ACTIVE.computeIfAbsent(level,ignored->new HashMap<>());
        if(sessions.size()>=64)return false;
        sessions.put(vehicle.getUUID(),new Session(player.getUUID(),vehicle.getUUID(),crew,level.getGameTime(),vehicle.recentTravel()));
        // Accept the legacy sneak + interact chord without immediately triggering vanilla dismount.
        if(player.isShiftKeyDown())player.displayClientMessage(net.minecraft.network.chat.Component.translatable("hud.blacklight.board.release"),true);
        return true;
    }
    private static boolean eligibleGrip(ServerPlayer p,MilitaryVehicle v,VehicleBoarding b,long began){
        return b!=null&&b.actor(p.getUUID())&&b.began()==began&&p.getVehicle()==v&&claimed(v)
                &&hijackEligible(p,true)&&!p.isShiftKeyDown()&&v.health()>0&&v.playerOwner()==null;
    }
    public static boolean pull(ServerPlayer p,MilitaryVehicle v,long began,int id){
        var b=v.boarding();
        if(id<=0||!eligibleGrip(p,v,b,began))return false;
        var session=ACTIVE.get(p.serverLevel()).get(v.getUUID());
        long now=v.level().getGameTime();
        if(!session.inputs.offer(b,now,id))return false;
        // Take one immediately. Any other unique edges received during
        // this tick are drained by the same session on later ticks.
        if(session.inputs.drain(b,now))applyPress(v,b,now);
        return true;
    }
    public static boolean takeover(ServerPlayer p,MilitaryVehicle v,long began){
        var b=v.boarding();
        if(!eligibleGrip(p,v,b,began))return false;
        if(b.tank())return false; // Tanks only accept numbered edges. No anonymous repeats.
        return applyPress(v,b,v.level().getGameTime());
    }
    private static boolean applyPress(MilitaryVehicle v,VehicleBoarding b,long now){
        var next=b.takeover(now);
        if(next==b)return false;
        v.boarding(next);
        // A fresh tug against a settled latch must still be audible when
        // there is not yet enough force to move to the next pull.
        if(b.tank()&&b.pulls()>0&&!b.pulling(now)&&next.awaitingTakeover()&&!next.pulling(now))
            BoardingContact.resisted(v,next);
        return true;
    }
    public static boolean detach(ServerPlayer p,MilitaryVehicle v,long began){
        var b=v.boarding();
        if(b==null||!b.awaitingTakeover()||!b.actor(p.getUUID())||b.began()!=began||p.getVehicle()!=v||!claimed(v))return false;
        ACTIVE.get(p.serverLevel()).remove(v.getUUID());
        interrupt(v,p);
        return true;
    }
    public static boolean press(ServerPlayer p,MilitaryVehicle v,long began){
        var b=v.boarding();
        if(b==null||!b.actor(p.getUUID())||b.began()!=began||!claimed(v)||p.getVehicle()!=v||!hijackEligible(p,true))return false;
        var next=b.press(v.level().getGameTime());
        if(next==b)return false;
        v.boarding(next);
        return true;
    }
    /** Decelerate once per game tick, with no driver input or access to the steering lease. */
    private static void brake(Session session,MilitaryVehicle v,ServerPlayer player,VehicleBoarding b,int tick){
        if(tick==0||session.coast==0)return;
        double limit=v.definition().maxSpeed();
        double ticks=switch(v.chassisId()){case "tank" -> 10;case "apc" -> 8;default -> 6;};
        double speed=Math.max(0,Math.min(Math.abs(session.coast),limit)-limit/ticks);
        double travel=Math.copySign(speed,session.coast);
        session.coast=0;
        if(speed<1e-5)return;
        var step=new Vec3(0,0,travel).yRot((float)Math.toRadians(v.getYRot()));
        if(!BoardingContact.clearCarry(player,v,b,tick,step))return;
        var motion=VehicleKinematics.advance(v,travel,0);
        if(motion.reason()==VehicleKinematics.StopReason.NONE)session.coast=motion.distance();
    }
    private static Optional<List<Vec3>> exits(MilitaryVehicle vehicle,List<Entity> crew,VehicleBoarding b){
        var result=new ArrayList<Vec3>();
        var boxes=new ArrayList<AABB>();
        for(var member:crew){
            Vec3 chosen=null;
            // Search around the actual release side, not a fixed world direction.
            for(int n=0;n<24&&chosen==null;n++){
                // The operator follows the throw. Unseat the transport detail
            // at the rear door first; keep every fallback on blocked terrain.
            int spoke=(n+1)/2*(n%2==0?1:-1);
            if(!b.tank()&&!b.driver(member.getUUID()))spoke-=6;
            double angle=2*Math.PI*spoke/24;
                double x=b.side()*Math.cos(angle)*(vehicle.definition().width()/2+1.3);
                double z=Math.sin(angle)*(vehicle.definition().length()/2+1.3);
                if(spoke==0)z=b.port().z+.66;
                for(int dy:new int[]{0,1,-1}){
                    var at=BoardingContact.world(vehicle,new Vec3(x,Math.floor(vehicle.getY())-vehicle.getY()+dy,z));
                    var box=member.getDimensions(member.getPose()).makeBoundingBox(at);
                    var level=vehicle.level();
                    if(!VehicleKinematics.loaded(level,box.inflate(1))||!level.getWorldBorder().isWithinBounds(box)
                            ||boxes.stream().anyMatch(other->other.inflate(.1).intersects(box))
                            ||!level.noCollision(member,box)
                            ||!level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,box,
                                  e->e!=member&&e.isAlive()&&!vehicle.hasPassenger(e)).isEmpty())continue;
                    var below=BlockPos.containing(at.x,at.y-.05,at.z);
                    if(!level.getBlockState(below).isFaceSturdy(level,below,net.minecraft.core.Direction.UP)
                            ||!level.getFluidState(below.above()).isEmpty())continue;
                    var origin=b.driver(member.getUUID())?BoardingContact.world(vehicle,b.port()):member.position();
                    if(!BoardingContact.visible(member,origin.add(0,.3,0),at.add(0,.85,0)))continue;
                    chosen=at;boxes.add(box);break;
                }
            }
            if(chosen==null)return Optional.empty();
            result.add(chosen);
        }
        return Optional.of(List.copyOf(result));
    }
    private static boolean extract(ServerPlayer player,MilitaryVehicle vehicle,VehicleBoarding b){
        var people=new ArrayList<>(members(vehicle));
        people.sort(Comparator.comparing(e->!b.driver(e.getUUID())));
        var operator=b.absorbs()?people.remove(0):null;
        var safe=exits(vehicle,people,b);
        if(safe.isEmpty())return false;
        if(b.absorbs() && (!(operator instanceof MilitarySoldier driver)
                || !com.codex.blacklight.combat.ConsumeSystem.finishBoarding(player,driver,b)))return false;
        // Validate every exit before moving anyone. Never spawn a duplicate or refill a magazine.
        for(int i=0;i<people.size();i++){
            var e=people.get(i);var at=safe.get().get(i);
            boolean thrown=b.driver(e.getUUID());
            if(thrown){
                var raised=at.add(0,b.roof()?1.06:.48,0);
                if(vehicle.level().noCollision(e,e.getDimensions(e.getPose()).makeBoundingBox(raised)))at=raised;
            }
            e.stopRiding();
            e.moveTo(at.x,at.y,at.z,e.getYRot(),e.getXRot());
            e.fallDistance=0;
            var out=at.subtract(vehicle.position()).multiply(1,0,1).normalize();
            // Continue the descent instead of bouncing up at detachment.
            e.setDeltaMovement(out.scale(thrown?.23:.065).add(0,thrown?(b.roof()?-.23:-.12):0,0));
            e.hasImpulse=true;
            BoardingContact.released(e,out,thrown,false);
        }
        return true;
    }
    private static void interrupt(MilitaryVehicle vehicle,ServerPlayer p){
        if(vehicle==null)return;
        if(p!=null&&p.getVehicle()==vehicle&&vehicle.onGrip(p.getUUID()))p.stopRiding();
        vehicle.boarding(null);
    }
    public static void tick(ServerLevel level){
        var sessions=ACTIVE.get(level);
        if(sessions==null)return;
        long now=level.getGameTime();
        for(var session:List.copyOf(sessions.values())){
            var p=level.getEntity(session.player) instanceof ServerPlayer player?player:null;
            var v=level.getEntity(session.vehicle) instanceof MilitaryVehicle vehicle?vehicle:null;
            if(p==null||v==null||v.isRemoved()||v.health()<=0||v.playerOwner()!=null||!level.mayInteract(p,v.blockPosition())
                    ||now-session.started>120+2*VehicleBoarding.GRIP_TIMEOUT||!hijackEligible(p,session.attached)
                    ||(session.extracted?!members(v).isEmpty():!session.crew.equals(crew(v)))){
                sessions.remove(session.vehicle);interrupt(v,p);continue;
            }
            v.setDeltaMovement(Vec3.ZERO);
            if(!session.attached){
                var driver=v.occupant(VehicleDefinition.Job.DRIVER);
                var b=driver instanceof MilitarySoldier?plan(p,v,driver):null;
                if(b==null||!BoardingContact.reach(p,v,b)||now-session.started>30){sessions.remove(session.vehicle);continue;}
                if(p.isShiftKeyDown()){session.coast=0;continue;}
                v.boarding(b);
                if(!p.startRiding(v,true)){
                    sessions.remove(session.vehicle);interrupt(v,p);continue;
                }
                session.attached=true;
                com.codex.blacklight.disguise.DisguiseSystem.vehicleHostileAct(p,(MilitarySoldier)driver);
            }
            var b=v.boarding();
            int tick=b==null?0:b.tick(now);
            if(b==null||b.gripExpired(now)||!b.actor(p.getUUID())||!BoardingContact.passage(p,v,b,session.last,tick)
                    ||!session.extracted&&(v.occupant(VehicleDefinition.Job.DRIVER)==null
                    ||!b.driver(v.occupant(VehicleDefinition.Job.DRIVER).getUUID()))){
                sessions.remove(session.vehicle);interrupt(v,p);continue;
            }
            if(!p.isShiftKeyDown()&&session.inputs.drain(b,now)){
                applyPress(v,b,now);
                b=v.boarding(); // The accepted edge never changes this tick's contact position.
            }
            brake(session,v,p,b,tick);
            BoardingContact.beats(v,b,session.last,tick);
            session.last=tick;
            if(b.awaitingTakeover())continue;
            if(!session.extracted&&tick>=b.extract()){
                session.extracted=true;
                if(!extract(p,v,b)){sessions.remove(session.vehicle);interrupt(v,p);continue;}
            }
            if(tick>=b.complete()){
                sessions.remove(session.vehicle);
                v.boarding(null);
                if(p.getVehicle()==v&&v.occupant(VehicleDefinition.Job.DRIVER)==p){
                    v.setPlayerOwner(p.getUUID());v.positionRider(p);v.syncVehicleState();
                    if(!v.isSilent())com.codex.blacklight.registry.ModWeaponSounds.spatial(p,"vehicle.boarding_ready",p.position(),.44F,1F);
                }else if(p.getVehicle()==v)p.stopRiding();
            }
        }
        if(sessions.isEmpty())ACTIVE.remove(level);
    }
    public static void clearLevel(ServerLevel level) { if (level != null) ACTIVE.remove(level); }
    public static void clearAll() { ACTIVE.clear(); }
    @SubscribeEvent public static void afterTick(net.minecraftforge.event.TickEvent.LevelTickEvent event){if(event.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;if(event.level instanceof ServerLevel level)tick(level);}
}
