package com.codex.blacklight.sailing;

import com.codex.blacklight.military.aircraft.*;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

/** Two real Sable structures; the saved record contains no block copies, passengers or cargo. */
public final class SeaGroup extends SavedData {
    record Ship(UUID id,UUID station,BlockPos slot,double waterline,UUID plane){}
    Ship carrier,escort;BlockPos destination;double offsetX,offsetZ;
    BlockPos secondSlot;
    UUID secondPlane;
    BlockPos escortHome;
    private boolean fullDeck;
    private final Map<BlockPos,UUID> extraPads=new LinkedHashMap<>();
    private final Map<UUID,Ship> escorts=new LinkedHashMap<>();
    private final Map<UUID,Vec3> offsets=new HashMap<>();
    private final Map<UUID,BlockPos> harbors=new HashMap<>();
    private final Set<UUID> rescued=new HashSet<>();
    private List<UUID> booked(){var ids=new ArrayList<UUID>();if(carrier!=null)ids.add(carrier.plane);if(secondPlane!=null)ids.add(secondPlane);for(var id:extraPads.values())if(id!=null)ids.add(id);return ids;}
    boolean hasAuthority(net.minecraft.server.level.ServerPlayer p){return escorts.values().stream().allMatch(ship->com.codex.blacklight.city.NavalAuthority.controls(p,ship.station));}
    int survivors(){return rescued.size();}
    final Map<UUID,HullSurvey> surveys=new HashMap<>();
    final Map<UUID,ShipRooms> rooms=new HashMap<>();
    private boolean disabled(Ship ship){return ship!=null&&surveys.containsKey(ship.id)&&surveys.get(ship.id).disabled();}
    private final Map<UUID,UUID> deckCrew=new LinkedHashMap<>();
    public boolean muster(ServerLevel l,Ship ship,com.codex.blacklight.entity.MilitarySoldier sailor){var s=body(l,ship.id);if(s==null||sailor.isPassenger()||!sailor.tacticsAvailable()||deckCrew.containsKey(sailor.getUUID())||!aboard(l,s,ship,sailor))return false;
        var job=com.codex.blacklight.city.NavalAuthority.duty(l,ship.station,sailor.getUUID());if(!job.equals("LINE")&&!job.equals("STATION"))return false;deckCrew.put(sailor.getUUID(),ship.id);setDirty();return true;}
    private boolean aboard(ServerLevel l,ServerSubLevel s,Ship ship,com.codex.blacklight.entity.MilitarySoldier sailor){var feet=s.logicalPose().transformPositionInverse(sailor.position());var at=BlockPos.containing(feet.add(0,-.15,0));return s.getPlot().contains(at.getX()+.5,at.getZ()+.5)&&l.getBlockState(at).isFaceSturdy(l,at,Direction.UP);}
    static SeaGroup get(ServerLevel l){return l.getDataStorage().computeIfAbsent(new Factory<>(SeaGroup::new,SeaGroup::load),"blacklight_sea_group");}
    static ServerSubLevel body(ServerLevel l,UUID id){var c=SubLevelContainer.getContainer(l);return c!=null&&c.getSubLevel(id) instanceof ServerSubLevel s&&!s.isRemoved()?s:null;}
    public static FlightDeck.Frame locate(ServerLevel l,UUID id,BlockPos slot,UUID plane){var group=get(l);var ship=group.carrier;if(ship==null||!id.equals(ship.id))return null;
        boolean first=slot.equals(ship.slot)&&plane.equals(ship.plane);
        if(!first&&!(slot.equals(group.secondSlot)&&plane.equals(group.secondPlane))&&!plane.equals(group.extraPads.get(slot)))return null;
        var s=body(l,id);if(s==null||!l.getBlockState(slot).is(Blocks.LODESTONE)||!l.getBlockState(slot.east()).is(Blocks.BARREL))return null;
        boolean laneOpen=group.booked().stream().allMatch(other->other.equals(plane)||com.codex.blacklight.city.NavalAuthority.lost(l,ship.station,other)
                ||l.getEntity(other) instanceof WingAircraft wing&&!wing.status().equals("land")&&!wing.status().equals("launch"));
        var pose=s.logicalPose();var axis=pose.transformNormal(new Vec3(0,0,1));return new FlightDeck.Frame(pose.transformPosition(slot.above().getBottomCenter()),(float)Math.toDegrees(Math.atan2(-axis.x,axis.z)),slot.east(),laneOpen&&!group.disabled(ship),!group.disabled(ship));}

    boolean embark(ServerLevel l,WingAircraft craft){
        if(carrier==null||!com.codex.blacklight.city.NavalAuthority.assigned(l,carrier.station,craft.getUUID()))return false;
        return book(l,craft);
    }
    boolean book(ServerLevel l,WingAircraft craft){
        if(carrier==null||disabled(carrier)||booked().contains(craft.getUUID()))return false;
        if(com.codex.blacklight.city.NavalAuthority.lost(l,carrier.station,carrier.plane)){
            var previous=carrier;carrier=new Ship(previous.id,previous.station,previous.slot,previous.waterline,craft.getUUID());
            if(!craft.boardDeck(l,carrier.id,carrier.slot)){carrier=previous;return false;}
            setDirty();return true;
        }
        if(secondSlot==null||secondPlane!=null&&!com.codex.blacklight.city.NavalAuthority.lost(l,carrier.station,secondPlane)){
            for(var entry:extraPads.entrySet()){
                var old=entry.getValue();if(old!=null&&!com.codex.blacklight.city.NavalAuthority.lost(l,carrier.station,old))continue;
                entry.setValue(craft.getUUID());if(craft.boardDeck(l,carrier.id,entry.getKey())){setDirty();return true;}
                entry.setValue(old);
            }
            return false;
        }
        var previous=secondPlane;
        secondPlane=craft.getUUID();
        if(!craft.boardDeck(l,carrier.id,secondSlot)){secondPlane=previous;return false;}
        setDirty();return true;
    }

    // Assemble only a connected player-built hull, not the surrounding harbor or arbitrary terrain.
    private static boolean material(ServerLevel l,BlockPos p){var b=l.getBlockState(p);return b.is(BlockTags.PLANKS)||b.is(Blocks.IRON_BLOCK)||b.is(Blocks.BLUE_CONCRETE)||b.is(Blocks.LODESTONE)||b.is(Blocks.BARREL)||b.is(Blocks.SEA_LANTERN)||b.is(BlockTags.DOORS);}
    public boolean assemble(ServerLevel l,UUID station,BlockPos mark,WingAircraft craft,boolean flagship){
        if(flagship&&carrier!=null||!l.isPositionEntityTicking(mark)||!l.getBlockState(mark).is(Blocks.LODESTONE))return false;
        if(flagship&&(craft==null||!craft.fleet()||craft.hull()!=null||craft.crewId()==null||!"berth".equals(craft.status())||!mark.closerToCenterThan(craft.position(),128)||!l.getBlockState(mark.east()).is(Blocks.BARREL)))return false;
        var blocks=new LinkedHashSet<BlockPos>();var queue=new ArrayDeque<BlockPos>();queue.add(mark);blocks.add(mark);
        while(!queue.isEmpty()){var p=queue.removeFirst();for(var f:Direction.values()){var n=p.relative(f);if(blocks.contains(n))continue;if(!l.hasChunkAt(n))return false;if(!material(l,n))continue;
            if(Math.abs(n.getX()-mark.getX())>32||Math.abs(n.getZ()-mark.getZ())>48||Math.abs(n.getY()-mark.getY())>12||blocks.size()>=4096)return false;blocks.add(n);queue.addLast(n);}}
        return launch(l,station,mark,craft,flagship,blocks);
    }
    boolean launchFord(ServerLevel l,UUID station,WingAircraft craft){
        var mark=com.codex.blacklight.city.FordDeparture.primary();
        if(carrier!=null||craft==null||!craft.fleet()||craft.hull()!=null||craft.crewId()==null||!craft.status().equals("berth")||!mark.equals(craft.berth())||!mark.closerToCenterThan(craft.position(),3)||!l.getBlockState(mark).is(Blocks.LODESTONE)||!l.getBlockState(mark.east()).is(Blocks.BARREL))return false;
        var blocks=com.codex.blacklight.city.FordDeparture.blocks(l);
        if(!launch(l,station,mark,craft,true,blocks))return false;
        fullDeck=true;com.codex.blacklight.city.HarborCondition.afloat(l,85);
        for(var unit:l.getEntitiesOfClass(WingAircraft.class,new net.minecraft.world.phys.AABB(mark).inflate(110),v->com.codex.blacklight.city.NavalAuthority.assigned(l,station,v.getUUID())))if(unit!=craft)embark(l,unit);
        setDirty();return true;
    }
    private boolean launch(ServerLevel l,UUID station,BlockPos mark,WingAircraft craft,boolean flagship,Collection<BlockPos> blocks){
        if(blocks.size()<8)return false;
        var min=mark.mutable();var max=mark.mutable();for(var p:blocks){min.set(Math.min(min.getX(),p.getX()),Math.min(min.getY(),p.getY()),Math.min(min.getZ(),p.getZ()));max.set(Math.max(max.getX(),p.getX()),Math.max(max.getY(),p.getY()),Math.max(max.getZ(),p.getZ()));}
        var pads=new ArrayList<BlockPos>();
        if(flagship)for(var p:blocks.stream().filter(p->p.getY()==mark.getY()&&p.distSqr(mark)>=24*24&&l.getBlockState(p).is(Blocks.LODESTONE)&&l.getBlockState(p.east()).is(Blocks.BARREL)).sorted().toList())if(pads.stream().noneMatch(old->old.distSqr(p)<24*24))pads.add(p);
        var lamps=blocks.stream().filter(p->l.getBlockState(p).is(Blocks.SEA_LANTERN)).toList();
        var s=SubLevelAssemblyHelper.assembleBlocks(l,mark,blocks,new BoundingBox3i(min,max));if(s==null)return false;
        var pos=s.logicalPose().position();var ship=new Ship(s.getUniqueId(),station,s.getPlot().getCenterBlock(),pos.y(),flagship?craft.getUUID():null);
        surveys.put(ship.id,new HullSurvey(blocks.stream().map(p->ship.slot.offset(p.subtract(mark))).toList()));
        if(!lamps.isEmpty())rooms.put(ship.id,new ShipRooms(lamps.stream().map(p->ship.slot.offset(p.subtract(mark))).toList()));
        if(flagship){carrier=ship;extraPads.clear();secondPlane=null;secondSlot=pads.isEmpty()?null:ship.slot.offset(pads.removeFirst().subtract(mark));for(var pad:pads)extraPads.put(ship.slot.offset(pad.subtract(mark)),null);craft.boardDeck(l,ship.id,ship.slot);}
        else if(escort==null){escort=ship;escortHome=mark.immutable();}
        else{escorts.put(ship.id,ship);harbors.put(ship.id,mark.immutable());destination=null;}
        setDirty();return true;
    }
    public boolean course(ServerLevel l,BlockPos target){if(carrier==null||escort==null||disabled(carrier)||disabled(escort))return false;var a=body(l,carrier.id);var b=body(l,escort.id);if(a==null||b==null||!l.getWorldBorder().isWithinBounds(target))return false;
        var p=a.logicalPose().position();var q=b.logicalPose().position();if(Math.hypot(target.getX()+.5-p.x(),target.getZ()+.5-p.z())>2048)return false;
        for(var ship:escorts.values()){
            var s=body(l,ship.id);if(s==null||disabled(ship))return false;
            var at=s.logicalPose().position();offsets.put(ship.id,new Vec3(at.x()-p.x(),0,at.z()-p.z()));
        }
        offsetX=q.x()-p.x();offsetZ=q.z()-p.z();destination=target.immutable();setDirty();return true;}
    void step(ServerLevel l){if(carrier==null&&escort==null)return;var a=carrier==null?null:body(l,carrier.id);var b=escort==null?null:body(l,escort.id);
        if(l.getGameTime()%20==0){inspect(l,carrier,a);inspect(l,escort,b);for(var ship:escorts.values())inspect(l,ship,body(l,ship.id));
            if(fullDeck&&a!=null){var h=surveys.get(carrier.id);int report=0;for(int i=0;i<4;i++)report|=((h.failed()&(1<<i))==0?1:3)<<(2*i);com.codex.blacklight.city.HarborCondition.afloat(l,report|(h.state()==3?256:0));}
            if(destination!=null&&(disabled(carrier)||disabled(escort))){destination=null;setDirty();}}
        if(disabled(carrier)&&b!=null&&!disabled(escort))recoverCrew(l,b);
        if(a!=null&&l.getGameTime()%20==0&&l.getEntity(carrier.plane) instanceof WingAircraft craft&&craft.hull()==null)craft.boardDeck(l,carrier.id,carrier.slot);
        if(l.getGameTime()%100==0)for(var it=deckCrew.entrySet().iterator();it.hasNext();){var entry=it.next();var sailor=l.getEntity(entry.getKey());if(!(sailor instanceof com.codex.blacklight.entity.MilitarySoldier m))continue;var ship=carrier!=null&&entry.getValue().equals(carrier.id)?carrier:escort!=null&&entry.getValue().equals(escort.id)?escort:escorts.get(entry.getValue());if(ship==null)continue;var s=body(l,ship.id);if(s==null)continue;
             if(!m.isAlive()){it.remove();setDirty();continue;}
             if(!m.tacticsAvailable()||m.getTarget()!=null||!aboard(l,s,ship,m)&&!(disabled(ship)&&m.isInWaterOrBubble()))continue;
             var hull=surveys.get(ship.id);
             if(hull!=null&&hull.failed()!=0&&com.codex.blacklight.city.NavalAuthority.duty(l,ship.station,m.getUUID()).equals("STATION")
                      &&l.getBlockEntity(ship.slot.east()) instanceof net.minecraft.world.Container bin){
                 var feet=BlockPos.containing(s.logicalPose().transformPositionInverse(m.position()));
                 if(feet.distSqr(ship.slot.east())<=8*8&&hull.patch(l,feet,bin))continue;
              }
              var fireParty=rooms.get(ship.id);
              if(fireParty!=null&&com.codex.blacklight.city.NavalAuthority.duty(l,ship.station,m.getUUID()).equals("STATION")&&l.getBlockEntity(ship.slot.east()) instanceof net.minecraft.world.Container locker){
                  var feet=BlockPos.containing(s.logicalPose().transformPositionInverse(m.position()));
                  if(feet.distSqr(ship.slot.east())<=64&&fireParty.attend(l,feet,locker))continue;
              }
              if(disabled(ship))continue;
             var job=com.codex.blacklight.city.NavalAuthority.duty(l,ship.station,m.getUUID());if(job.equals("LINE")&&ship==carrier){
                  var craft=booked().stream().map(l::getEntity).filter(WingAircraft.class::isInstance).map(WingAircraft.class::cast).filter(p->p.isAlive()&&ship.id.equals(p.hull())).sorted(Comparator.comparingDouble(p->p.getHealth()/p.getMaxHealth())).toList();
                 if(craft.stream().noneMatch(p->p.serviceAtBerth(l,m)))for(var p:craft)if(p.prepareStore(l,m))break;
             }else if(job.equals("STATION"))m.getLookControl().setLookAt(m.getX()+Math.sin(l.getGameTime()*.015)*8,m.getEyeY(),m.getZ()+Math.cos(l.getGameTime()*.015)*8);}
        boolean moving=destination!=null&&a!=null&&b!=null;
        var p=a==null?null:a.logicalPose().position();double x=moving?destination.getX()+.5:0,z=moving?destination.getZ()+.5:0;
        if(b!=null){
            boolean recovering=disabled(carrier)&&!disabled(escort)&&a!=null&&deckCrew.entrySet().stream().anyMatch(e->e.getValue().equals(carrier.id)&&l.getEntity(e.getKey()) instanceof com.codex.blacklight.entity.MilitarySoldier m&&m.isAlive()&&m.position().distanceToSqr(b.logicalPose().transformPosition(escort.slot.getCenter()))<64*64);
            boolean returnToPort=disabled(carrier)&&!disabled(escort)&&escortHome!=null&&!recovering;
            steer(l,b,escort,moving||returnToPort,moving?p.x()+offsetX:returnToPort?escortHome.getX()+.5:0,moving?p.z()+offsetZ:returnToPort?escortHome.getZ()+.5:0);
        }
        boolean together=true;
        for(var ship:escorts.values()){
            var s=body(l,ship.id);if(s==null){together=false;continue;}
            var off=offsets.getOrDefault(ship.id,Vec3.ZERO);var port=harbors.get(ship.id);
            if(moving&&!disabled(ship)){steer(l,s,ship,true,p.x()+off.x,p.z()+off.z);var at=s.logicalPose().position();together&=Math.hypot(x+off.x-at.x(),z+off.z-at.z())<1;}
            else steer(l,s,ship,disabled(carrier)&&!disabled(ship)&&port!=null,port==null?0:port.getX()+.5,port==null?0:port.getZ()+.5);
        }
        if(a!=null)steer(l,a,carrier,moving,x,z);
        if(moving&&together&&Math.hypot(x-p.x(),z-p.z())<.5&&Math.hypot(x+offsetX-b.logicalPose().position().x(),z+offsetZ-b.logicalPose().position().z())<1){destination=null;setDirty();}}
    private void recoverCrew(ServerLevel level,ServerSubLevel receivingHull){
        Vec3 deck=receivingHull.logicalPose().transformPosition(escort.slot.above().getBottomCenter());
        for(var entry:deckCrew.entrySet()){
            if(!entry.getValue().equals(carrier.id))continue;
            if(!(level.getEntity(entry.getKey()) instanceof com.codex.blacklight.entity.MilitarySoldier sailor)
                    ||!sailor.tacticsAvailable()||sailor.getTarget()!=null||sailor.distanceToSqr(deck)>40*40)continue;
            if(aboard(level,receivingHull,escort,sailor)){
                entry.setValue(escort.id);rescued.add(sailor.getUUID());sailor.getNavigation().stop();setDirty();continue;
            }
            Vec3 local=receivingHull.logicalPose().transformPositionInverse(sailor.position());
            var near=BlockPos.containing(local).atY(escort.slot.getY());
            BlockPos landing=null;double nearest=Double.POSITIVE_INFINITY;
            for(var at:BlockPos.betweenClosed(near.offset(-3,0,-3),near.offset(3,0,3))){
                if(!level.getBlockState(at).isFaceSturdy(level,at,Direction.UP)||!level.isEmptyBlock(at.above())||!level.isEmptyBlock(at.above(2)))continue;
                double dist=at.above().distToCenterSqr(local);if(dist<nearest){nearest=dist;landing=at.immutable();}
            }
            Vec3 target=landing==null?deck:receivingHull.logicalPose().transformPosition(landing.above().getBottomCenter());
            Vec3 toward=target.subtract(sailor.position()),across=new Vec3(toward.x,0,toward.z);
            // The receiving crew hauls the swimmer above the edge, then draws them over
            // a specific clear deck block. Every movement still goes through collision.
            boolean lift=landing!=null&&nearest<25&&toward.y>-.22;
            sailor.getNavigation().stop();
            if(lift){sailor.move(net.minecraft.world.entity.MoverType.SELF,new Vec3(0,.25,0));sailor.setDeltaMovement(0,.08,0);}
            if(!lift||toward.y<.05)sailor.move(net.minecraft.world.entity.MoverType.SELF,across.scale(Math.min(1,.20/Math.max(.001,across.length()))));
        }
    }
    private void inspect(ServerLevel l,Ship ship,ServerSubLevel body){
        if(body==null||!l.isPositionEntityTicking(BlockPos.containing(body.logicalPose().transformPosition(ship.slot.getCenter()))))return;
        var hull=surveys.get(ship.id);
        if(hull==null){
            // Upgrade a saved ship from the blocks still aboard today.
            var blocks=new ArrayList<BlockPos>();
            for(var p:BlockPos.betweenClosed(ship.slot.offset(-32,-12,-48),ship.slot.offset(32,12,48))){
                if(material(l,p))blocks.add(p.immutable());
            }
            if(blocks.isEmpty())return;hull=new HullSurvey(blocks);surveys.put(ship.id,hull);setDirty();
        }
        var above=body.logicalPose().transformPosition(ship.slot.getCenter());
        var spaces=rooms.get(ship.id);if(spaces!=null){int wet=spaces.wet(),burning=spaces.burning();spaces.inspect(l,body);if(wet!=spaces.wet()||burning!=spaces.burning())setDirty();}
        hull.sound(l,BlockPos.containing(above).below());
        if(hull.inspect(l))setDirty();
    }
    private void steer(ServerLevel l,ServerSubLevel s,Ship ship,boolean moving,double x,double z){var pose=s.logicalPose();var p=pose.position();var handle=RigidBodyHandle.of(s);if(!handle.isValid())return;
        double dx=moving?x-p.x():0,dz=moving?z-p.z():0,len=Math.hypot(dx,dz);var v=handle.getLinearVelocity();var w=handle.getAngularVelocity();
        if(!l.isPositionEntityTicking(BlockPos.containing(p.x()+Math.signum(dx)*8,p.y(),p.z()+Math.signum(dz)*8))){dx=dz=len=0;}
        var fore=pose.transformNormal(new Vec3(0,0,1));var up=pose.transformNormal(new Vec3(0,1,0));double turn=len<.4?0:Math.atan2(dx*fore.z-dz*fore.x,dx*fore.x+dz*fore.z);
        // Velocity feedback to the native rigid body, not block replacement or teleport-per-tick.
        var hull=surveys.get(ship.id);double depth=hull==null?0:hull.depth();
        double scale=1/Math.max(1,len/2.0);handle.addLinearAndAngularVelocity(new Vector3d((dx*scale-v.x())*.4,Math.clamp((ship.waterline-depth-p.y())*2-v.y(),-2,2)*.5,(dz*scale-v.z())*.4),
            new Vector3d((-up.z*2-w.x())*.45,(Math.clamp(turn,-.35,.35)-w.y())*.45,(up.x*2-w.z())*.45));}
    private static CompoundTag pack(Ship s){var n=new CompoundTag();n.putUUID("id",s.id);n.putUUID("station",s.station);n.putLong("slot",s.slot.asLong());n.putDouble("waterline",s.waterline);if(s.plane!=null)n.putUUID("plane",s.plane);return n;}
    private static Ship unpack(CompoundTag n){return n.hasUUID("id")?new Ship(n.getUUID("id"),n.getUUID("station"),BlockPos.of(n.getLong("slot")),n.getDouble("waterline"),n.hasUUID("plane")?n.getUUID("plane"):null):null;}
    @Override public CompoundTag save(CompoundTag n,HolderLookup.Provider regs){
        n.putBoolean("fullDeck",fullDeck);
        var survivors=new ListTag();rescued.forEach(id->survivors.add(NbtUtils.createUUID(id)));n.put("rescued",survivors);
        var compartments=new CompoundTag();rooms.forEach((id,v)->compartments.put(id.toString(),v.save()));n.put("compartments",compartments);
        var pads=new ListTag();extraPads.forEach((pos,id)->{var r=new CompoundTag();r.putLong("pos",pos.asLong());if(id!=null)r.putUUID("plane",id);pads.add(r);});n.put("extraPads",pads);
        var ships=new ListTag();escorts.forEach((id,ship)->{var r=pack(ship);var v=offsets.getOrDefault(id,Vec3.ZERO);r.putDouble("ox",v.x);r.putDouble("oz",v.z);r.putLong("port",harbors.get(id).asLong());ships.add(r);});n.put("escorts",ships);
        if(escortHome!=null)n.putLong("escortHome",escortHome.asLong());var surveysTag=new CompoundTag();surveys.forEach((id,h)->surveysTag.put(id.toString(),h.save()));n.put("hullSurveys",surveysTag);if(secondSlot!=null)n.putLong("secondSlot",secondSlot.asLong());if(secondPlane!=null)n.putUUID("secondPlane",secondPlane);if(carrier!=null)n.put("carrier",pack(carrier));if(escort!=null)n.put("escort",pack(escort));if(destination!=null)n.putLong("destination",destination.asLong());n.putDouble("ox",offsetX);n.putDouble("oz",offsetZ);var names=new CompoundTag();deckCrew.forEach((who,ship)->names.putUUID(who.toString(),ship));n.put("watchBill",names);return n;}
    static SeaGroup load(CompoundTag n,HolderLookup.Provider regs){var g=new SeaGroup();
        g.fullDeck=n.getBoolean("fullDeck");
        for(var tag:n.getList("rescued",Tag.TAG_INT_ARRAY))g.rescued.add(NbtUtils.loadUUID(tag));
        var compartments=n.getCompound("compartments");for(var id:compartments.getAllKeys())g.rooms.put(UUID.fromString(id),ShipRooms.load(compartments.getCompound(id)));
        for(var v:n.getList("extraPads",Tag.TAG_COMPOUND)){var r=(CompoundTag)v;g.extraPads.put(BlockPos.of(r.getLong("pos")),r.hasUUID("plane")?r.getUUID("plane"):null);}
        for(var v:n.getList("escorts",Tag.TAG_COMPOUND)){var r=(CompoundTag)v;var ship=unpack(r);if(ship!=null){g.escorts.put(ship.id,ship);g.offsets.put(ship.id,new Vec3(r.getDouble("ox"),0,r.getDouble("oz")));g.harbors.put(ship.id,BlockPos.of(r.getLong("port")));}}
        if(n.contains("escortHome",4))g.escortHome=BlockPos.of(n.getLong("escortHome"));var surveysTag=n.getCompound("hullSurveys");for(var k:surveysTag.getAllKeys())g.surveys.put(UUID.fromString(k),HullSurvey.load(surveysTag.getCompound(k)));if(n.contains("secondSlot",4))g.secondSlot=BlockPos.of(n.getLong("secondSlot"));if(n.hasUUID("secondPlane"))g.secondPlane=n.getUUID("secondPlane");g.carrier=unpack(n.getCompound("carrier"));g.escort=unpack(n.getCompound("escort"));if(n.contains("destination"))g.destination=BlockPos.of(n.getLong("destination"));g.offsetX=n.getDouble("ox");g.offsetZ=n.getDouble("oz");var names=n.getCompound("watchBill");for(var k:names.getAllKeys())if(names.hasUUID(k))g.deckCrew.put(UUID.fromString(k),names.getUUID(k));return g;}
}
