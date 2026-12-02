package com.codex.blacklight.military.aircraft;

import com.codex.blacklight.city.UrbanSurvey;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.MilitaryFaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** NPC sortie. A physical berth, one riding pilot and one issued signal rocket belong to the same airframe. */
public final class WingAircraft extends PathfinderMob {
    private enum Leg { BERTH, LAUNCH, OUT, HOME, LAND }
    private Leg leg=Leg.BERTH;
    private final boolean fighter;
    private static final net.minecraft.network.syncher.EntityDataAccessor<Boolean> DECK=net.minecraft.network.syncher.SynchedEntityData.defineId(WingAircraft.class,net.minecraft.network.syncher.EntityDataSerializers.BOOLEAN);
    private static final net.minecraft.network.syncher.EntityDataAccessor<Integer> GEAR=net.minecraft.network.syncher.SynchedEntityData.defineId(WingAircraft.class,net.minecraft.network.syncher.EntityDataSerializers.INT);
    private int lastGear=12;
    @Override protected void defineSynchedData(net.minecraft.network.syncher.SynchedEntityData.Builder b){super.defineSynchedData(b);b.define(DECK,false);b.define(GEAR,12);}
    public float gear(float partial){return net.minecraft.util.Mth.lerp(partial,lastGear,entityData.get(GEAR))/12f;}
    private boolean afloat,loaded;
    private BlockPos berth,goal,alternate;
    private static FlightDeck decks;
    public static void installDecks(FlightDeck provider){decks=provider;}
    private java.util.UUID hull;private BlockPos slot;
    public java.util.UUID hull(){return hull;}
    public boolean boardDeck(ServerLevel level,java.util.UUID ship,BlockPos pad){
        if(hull!=null||!afloat||leg!=Leg.BERTH||pilot()==null||decks==null||berth==null)return false;
        var deck=decks.locate(level,ship,pad,getUUID());if(deck==null||position().distanceToSqr(deck.touchdown())>128*128)return false;
        if(position().distanceToSqr(deck.touchdown())>9){var at=BlockPos.containing(deck.touchdown());double high=clearance(level,at,position());if(!Double.isFinite(high))return false;goal=at;cruiseY=high;leg=Leg.HOME;}
        hull=ship;slot=pad.immutable();return true;
    }
    private FlightDeck.Frame deck(ServerLevel l){
        if(alternate!=null)return new FlightDeck.Frame(alternate.above().getBottomCenter(),getYRot(),alternate.east());
        return hull==null?new FlightDeck.Frame(berth.above().getBottomCenter(),getYRot(),berth.east()):decks==null?null:decks.locate(l,hull,slot,getUUID());
    }
    public String report(ServerLevel l){
        if(crewId()==null)return "uncrewed";
        if(alternate!=null&&(leg==Leg.HOME||leg==Leg.LAND))return "divert";
        if(berth==null)return "unknown";
        var frame=deck(l);if(frame==null)return "no_contact";
        if(!operational(l,frame))return "closed";
        if(leg==Leg.BERTH){
            if(!frame.laneOpen())return "queued";
            if(!loaded&&(!(l.getBlockEntity(frame.store()) instanceof Container bin)||!bin.hasAnyMatching(s->s.is(Items.FIREWORK_ROCKET))))return "no_stores";
        }
        return alternate!=null&&leg==Leg.BERTH?"shore":status();
    }
    private double cruiseY;
    public WingAircraft(EntityType<? extends WingAircraft> type,Level level,boolean fighter){super(type,level);this.fighter=fighter;setNoGravity(true);setPersistenceRequired();}
    public static AttributeSupplier.Builder attributes(){return Mob.createMobAttributes().add(Attributes.MAX_HEALTH,80).add(Attributes.MOVEMENT_SPEED,0).add(Attributes.KNOCKBACK_RESISTANCE,1);}
    public boolean fighter(){return fighter;}
    public boolean fleet(){return entityData!=null&&entityData.get(DECK);}
    public Airframe airframe(){return Airframe.of(fighter,fleet());}
    public java.util.UUID crewId(){return pilot()==null?null:pilot().getUUID();}
    public boolean store(){return loaded;}
    public BlockPos berth(){return berth;}
    public String status(){return leg.name().toLowerCase(java.util.Locale.ROOT);}
    private MilitarySoldier pilot(){return getFirstPassenger() instanceof MilitarySoldier s&&s.isAlive()&&!s.isRemoved()?s:null;}
    @Override public void die(net.minecraft.world.damagesource.DamageSource source){
        var person=pilot();
        if(level() instanceof ServerLevel l&&person!=null&&leg!=Leg.BERTH&&!isInWaterOrBubble()
                &&l.noCollision(this,getBoundingBox().move(0,-3,0))){
            person.stopRiding();
            person.setPos(getX(),getBoundingBox().maxY+.25,getZ());
            person.setDeltaMovement(0,.12,0);
            person.openCanopy();
        }
        if(alternate!=null&&level() instanceof ServerLevel l)com.codex.blacklight.city.ReliefAirfield.release(l,getUUID());
        super.die(source);
    }
    public boolean belongs(boolean watch){return pilot()!=null&&(pilot().faction()==MilitaryFaction.BLACKWATCH)==watch;}
    /** A registered flight-line member can service one stationary aircraft with actual carried spares. */
    public boolean serviceAtBerth(ServerLevel l,MilitarySoldier mechanic){if(berth==null||leg!=Leg.BERTH||getHealth()>=getMaxHealth()||!mechanic.tacticsAvailable()||mechanic.getTarget()!=null)return false;
        var deck=deck(l);if(deck==null||!operational(l,deck)||position().distanceToSqr(deck.touchdown())>9||mechanic.distanceToSqr(this)>18*18||!mechanic.hasLineOfSight(this)||!(l.getBlockEntity(deck.store()) instanceof Container bin))return false;
        var parts=com.codex.blacklight.military.vehicle.VehicleRegistry.item("vehicle_repair_parts");int slot=0;while(slot<bin.getContainerSize()&&!bin.getItem(slot).is(parts))slot++;if(slot==bin.getContainerSize())return false;
        if(getBoundingBox().inflate(1).distanceToSqr(mechanic.position())>16){var edge=com.codex.blacklight.combat.CombatTargeting.positionNear(mechanic.position(),this);mechanic.walkToWork(BlockPos.containing(edge));return false;}
        bin.removeItem(slot,1);bin.setChanged();heal(8);return true;}
    public boolean prepareStore(ServerLevel l,MilitarySoldier crew){if(loaded||berth==null||leg!=Leg.BERTH||!crew.tacticsAvailable()||crew.getTarget()!=null||getBoundingBox().inflate(1).distanceToSqr(crew.position())>16||!crew.hasLineOfSight(this))return false;
        var deck=deck(l);if(deck==null||!operational(l,deck)||position().distanceToSqr(deck.touchdown())>9||!(l.getBlockEntity(deck.store()) instanceof Container bin))return false;
        for(int i=0;i<bin.getContainerSize();i++)if(bin.getItem(i).is(Items.FIREWORK_ROCKET)){bin.removeItem(i,1);bin.setChanged();loaded=true;return true;}return false;}
    @Override protected boolean canAddPassenger(Entity e){return getPassengers().isEmpty()&&e instanceof MilitarySoldier;}
    @Override public LivingEntity getControllingPassenger(){return null;}
    @Override public void travel(Vec3 input){setDeltaMovement(Vec3.ZERO);}
    @Override protected void positionRider(Entity passenger,Entity.MoveFunction move){
        var frame=airframe();float s=com.codex.blacklight.military.vehicle.VehicleDisplayScale.WING_JET;
        var offset=new Vec3(0,frame.height*s*.76-passenger.getBbHeight()-.15,frame.length*s*.232).yRot((float)Math.toRadians(-getYRot()));
        move.accept(passenger,getX()+offset.x,getY()+offset.y,getZ()+offset.z);
    }
    @Override protected net.minecraft.world.phys.AABB makeBoundingBox(){var frame=airframe();double a=Math.toRadians(getYRot()),c=Math.abs(Math.cos(a)),s=Math.abs(Math.sin(a));
        double w=(frame.span*c+frame.length*s)*.5,d=(frame.length*c+frame.span*s)*.5;return new net.minecraft.world.phys.AABB(getX()-w,getY(),getZ()-d,getX()+w,getY()+frame.height,getZ()+d);}
    @Override public net.minecraft.world.phys.AABB getBoundingBoxForCulling(){return getBoundingBox().inflate(4.5);}
    @Override public boolean isPushable(){return false;}
    public boolean issue(ServerLevel l,BlockPos destination){
        if(leg!=Leg.BERTH||pilot()==null||berth==null||destination==null||!l.isPositionEntityTicking(destination))return false;
        var deck=deck(l);if(deck==null||!deck.laneOpen()||position().distanceToSqr(deck.touchdown())>9||!operational(l,deck))return false;
        var box=l.getBlockEntity(deck.store()) instanceof Container bin?bin:null;if(box==null)return false;
        // The whole MC airframe must clear the island beside the receiving post. A heightmap
        // sample at its center alone used to strand the expanded wingtip against the bridge.
        double high=clearance(l,destination,deck.touchdown());if(!Double.isFinite(high))return false;
        if(!loaded){int slot=0;while(slot<box.getContainerSize()&&!box.getItem(slot).is(Items.FIREWORK_ROCKET))slot++;
            if(slot==box.getContainerSize())return false;box.removeItem(slot,1);box.setChanged();loaded=true;}
        goal=destination.immutable();cruiseY=high;leg=Leg.LAUNCH;return true;
    }
    private double clearance(ServerLevel l,BlockPos to,Vec3 start){var space=HelicopterAirspace.forLevel(l);double highest=start.y+12;
        var end=to.getCenter();int steps=Math.max(1,(int)Math.ceil(start.distanceTo(end)/10));float width=(float)Math.ceil(Math.hypot(airframe().length,airframe().span))+2;
        for(int i=0;i<=steps;i++){float floor=space.areaHeight(start.lerp(end,i/(double)steps),width);if(!Float.isFinite(floor))return Double.NaN;highest=Math.max(highest,floor+8);}return highest;}
    private boolean operational(ServerLevel l,FlightDeck.Frame deck){
        if(alternate!=null)return com.codex.blacklight.city.ReliefAirfield.accepts(l,alternate,getUUID());
        return deck.operational()&&l.isPositionEntityTicking(BlockPos.containing(deck.touchdown()))&&(hull!=null||!com.codex.blacklight.city.HarborCondition.deckClosed(l,berth)&&l.getBlockState(berth).is(Blocks.LODESTONE)
            &&l.getBlockState(berth.below()).is(afloat?Blocks.BLUE_CONCRETE:Blocks.GREEN_CONCRETE))
            &&!com.codex.blacklight.city.MilitaryCampaignData.get(l).occupied(berth);}
    @Override public void tick(){lastGear=entityData.get(GEAR);super.tick();if(!(level() instanceof ServerLevel l)||!isAlive())return;
        if(berth==null){var at=blockPosition().below();if(l.getBlockState(at).is(Blocks.LODESTONE)){berth=at;afloat=l.getBlockState(at.below()).is(Blocks.BLUE_CONCRETE);entityData.set(DECK,afloat);}return;}
        var deck=deck(l);
        boolean down=leg==Leg.BERTH||leg==Leg.LAND||leg==Leg.HOME&&deck!=null&&position().subtract(deck.touchdown()).horizontalDistanceSqr()<24*24
            ||leg==Leg.LAUNCH&&deck!=null&&getY()-deck.touchdown().y<3;
        entityData.set(GEAR,Math.clamp(lastGear+(down?1:-1),0,12));
        if(leg!=Leg.BERTH&&pilot()!=null&&alternate==null&&tickCount%20==0&&(deck==null||!operational(l,deck))){
            var spare=com.codex.blacklight.city.ReliefAirfield.reserve(l,this);
            if(spare!=null){
                double safe=clearance(l,spare,position());
                if(Double.isFinite(safe)){alternate=spare;goal=spare;leg=Leg.HOME;cruiseY=Math.max(getY(),safe);deck=deck(l);}
                else com.codex.blacklight.city.ReliefAirfield.release(l,getUUID());
            }
        }
        if(deck==null)return;var home=deck.touchdown();
        if(leg==Leg.BERTH){if(hull!=null&&position().distanceToSqr(home)<9){setPos(home);setYRot(deck.yaw());yBodyRot=yHeadRot=getYRot();}return;}
        if(pilot()==null||goal==null)return;
        if(!operational(l,deck)&&leg!=Leg.LAND&&leg!=Leg.HOME){leg=Leg.HOME;}
        var space=HelicopterAirspace.forLevel(l);if(cruiseY==0){double value=clearance(l,goal,home);if(!Double.isFinite(value))return;cruiseY=value;}double height=cruiseY;
        Vec3 next=switch(leg){case LAUNCH,HOME->new Vec3(home.x,height,home.z);case OUT->new Vec3(goal.getX()+.5,height,goal.getZ()+.5);default->home;};
        if(leg==Leg.LAND&&!operational(l,deck))return;
        var delta=next.subtract(position());if(delta.lengthSqr()<.3){
            switch(leg){case LAUNCH->leg=Leg.OUT;case OUT->{observe(l);leg=Leg.HOME;}case HOME->{if(deck.laneOpen())leg=Leg.LAND;}case LAND->{leg=Leg.BERTH;goal=null;space.releaseVolume(this);}default->{}}
            return;
        }
        Vec3 step=delta.normalize().scale(Math.min(fighter?.72:.52,delta.length()));var dest=position().add(step);var point=BlockPos.containing(dest);
        if(!l.isPositionEntityTicking(point)||!l.getWorldBorder().isWithinBounds(point)||!space.pointAvailable(dest,2,this)||!l.noCollision(this,getBoundingBox().move(step)))return;
        if(!space.reservePosition(this,dest,2))return;
        if(step.horizontalDistanceSqr()>.001){setYRot((float)Math.toDegrees(Math.atan2(-step.x,step.z)));yBodyRot=yHeadRot=getYRot();}
        move(MoverType.SELF,step);
    }
    private void observe(ServerLevel l){
        var pilot=pilot();if(pilot==null)return;
        UrbanSurvey.reportRecon(l,berth,blockPosition(),1,belongs(true));
        if(!loaded)return;
        var enemy=l.getEntitiesOfClass(Mob.class,getBoundingBox().inflate(44,64,44),
                        m->m.isAlive()&&BlacklightInfectionSystem.isInfected(m)
                                &&(hasLineOfSight(m)||l.canSeeSky(m.blockPosition().above())))
                .stream().min(java.util.Comparator.comparingDouble(this::distanceToSqr)).orElse(null);
        if(enemy!=null){
            boolean watch=belongs(true);
            com.codex.blacklight.military.ReconFireNet.publish(l,enemy,watch,pilot.getUUID(),95);
            boolean launched;
            if(fighter){
                launched=com.codex.blacklight.military.ArtilleryFireSupport.scheduleF35Jdam(l,enemy.position(),watch,pilot);
            }else{
                Vec3 runDir=Vec3.directionFromRotation(0F,getYRot());
                launched=com.codex.blacklight.military.ArtilleryFireSupport.scheduleA10Strafe(l,enemy.position(),runDir,watch,pilot)>0;
            }
            if(launched)loaded=false;
        }
    }
    @Override public void addAdditionalSaveData(CompoundTag n){super.addAdditionalSaveData(n);n.putInt("WingGear",entityData.get(GEAR));if(alternate!=null)n.putLong("WingAlternate",alternate.asLong());if(hull!=null){n.putUUID("WingHull",hull);n.putLong("WingSlot",slot.asLong());}if(berth!=null)n.putLong("WingBerth",berth.asLong());if(goal!=null)n.putLong("WingGoal",goal.asLong());n.putDouble("WingCruise",cruiseY);n.putString("WingLeg",leg.name());n.putBoolean("WingDeck",afloat);n.putBoolean("WingStore",loaded);}
    @Override public void readAdditionalSaveData(CompoundTag n){super.readAdditionalSaveData(n);berth=n.contains("WingBerth")?BlockPos.of(n.getLong("WingBerth")):null;goal=n.contains("WingGoal")?BlockPos.of(n.getLong("WingGoal")):null;
        alternate=n.contains("WingAlternate",4)?BlockPos.of(n.getLong("WingAlternate")):null;
        lastGear=n.contains("WingGear")?Math.clamp(n.getInt("WingGear"),0,12):"OUT".equals(n.getString("WingLeg"))?0:12;entityData.set(GEAR,lastGear);
        hull=n.hasUUID("WingHull")&&n.contains("WingSlot",4)?n.getUUID("WingHull"):null;slot=hull==null?null:BlockPos.of(n.getLong("WingSlot"));leg=Leg.BERTH;for(var v:Leg.values())if(goal!=null&&v.name().equals(n.getString("WingLeg")))leg=v;cruiseY=n.getDouble("WingCruise");afloat=n.getBoolean("WingDeck");entityData.set(DECK,afloat);loaded=n.getBoolean("WingStore");}
}
