package com.codex.blacklight.city;

import com.codex.blacklight.entity.CivilianVehicle;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.vehicle.FieldEquipment;
import java.util.Comparator;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/** A city household owns its food and keeps its identity through work, shelter and supply interruptions. */
public final class CityResident extends PathfinderMob implements net.minecraft.world.entity.npc.Npc {
    public enum Job { NEIGHBOUR, COURIER, CARETAKER }
    public enum Activity { HOME, WORK, MEET, QUEUE, SHARE, SHELTER, EVACUATE, DISPLACED }
    private static final net.minecraft.network.syncher.EntityDataAccessor<Boolean> PANICKED =
            net.minecraft.network.syncher.SynchedEntityData.defineId(CityResident.class, net.minecraft.network.syncher.EntityDataSerializers.BOOLEAN);
    private BlockPos home, common;
    private UUID post;
    private UUID reception;
    private UUID camp;
    private boolean returningHome;
    private BlockPos safeHouse;
    private boolean parkedForJourney;
    private int civicState;
    private int rosterSlot=-1;
    private void account(MilitaryCampaignData d,int state){if(home!=null&&state!=civicState&&(civicState!=0||state!=CityHouseholds.REMOVED)&&d.households.move(DistrictTerritory.cell(home),civicState,state)){civicState=state;d.setDirty();}}
    private UUID blockedCamp;
    private long retryCamp;
    void parkForJourney(){parkedForJourney=true;discard();}
    private long nextBake;
    private int bread;
    private long nextMeal, alarmUntil, lastGaspAt;
    private Activity activity = Activity.HOME;
    private com.codex.blacklight.network.TheaterView.Phase obstruction;
    com.codex.blacklight.network.TheaterView.Phase obstruction(){return obstruction;}
    UUID camp(){return camp;}

    public CityResident(EntityType<? extends PathfinderMob> type, Level level) { super(type, level); }
    @Override protected void defineSynchedData(net.minecraft.network.syncher.SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(PANICKED, false);
    }
    public boolean isPanicked() { return entityData.get(PANICKED); }
    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH,20).add(Attributes.MOVEMENT_SPEED,.29);
    }
    public Job job() { return Job.values()[Math.floorMod(getUUID().hashCode(), Job.values().length)]; }
    public boolean hungry() { return level().getGameTime() >= nextMeal && bread == 0; }
    public boolean alarmed(long now) { return now < alarmUntil; }
    public boolean sheltering() { return activity == Activity.SHELTER || activity==Activity.EVACUATE || activity==Activity.DISPLACED; }
    public int provisions() { return bread; }
    Activity activity(){return activity;}
    boolean registeredAt(UUID station) { return station.equals(post); }
    BlockPos residence() { return home==null?blockPosition():home; }
    public boolean feed() {
        if (!hungry() || !isAlive()) return false;
        nextMeal = level().getGameTime() + 2400;
        return true;
    }
    @Override protected void registerGoals() {
        if(getNavigation() instanceof net.minecraft.world.entity.ai.navigation.GroundPathNavigation ground)ground.setCanOpenDoors(true);
        goalSelector.addGoal(0,new FloatGoal(this));
        goalSelector.addGoal(1,new net.minecraft.world.entity.ai.goal.OpenDoorGoal(this,true));
        goalSelector.addGoal(5,new LookAtPlayerGoal(this, Player.class,6));
        goalSelector.addGoal(6,new RandomLookAroundGoal(this));
    }
    public boolean isTrafficCrew() { return getPersistentData().getBoolean(UrbanTrafficDisasterSystem.TAG_TRAFFIC_CREW); }
    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        if(Math.floorMod(tickCount+getId(),8)==0){
            if(isPassenger()||isLeashed()||BlacklightInfectionSystem.isInfected(this)){
                if(entityData.get(PANICKED))entityData.set(PANICKED,false);
            }else if (isTrafficCrew()) {
                // Dismounted traffic crew flee locally without mutating CivicStreet cordons, UrbanSurvey, or StreetTrails
                var sl = (ServerLevel) level();
                var threat = sl.getEntitiesOfClass(Mob.class, getBoundingBox().inflate(16),
                        m -> m.isAlive() && BlacklightInfectionSystem.isInfected(m))
                        .stream().min(Comparator.comparingDouble(this::distanceToSqr)).orElse(null);
                if (threat != null) {
                    boolean newlyAlarmed = !alarmed(sl.getGameTime());
                    alarmUntil = Math.max(alarmUntil, sl.getGameTime() + 140);
                    if (newlyAlarmed && sl.getGameTime() >= lastGaspAt) {
                        lastGaspAt = sl.getGameTime() + 200L;
                        UrbanTrafficDisasterSystem.reportCivicIncident(sl, threat.blockPosition());
                        sl.playSound(null, blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.NEUTRAL, 0.45F, 1.25F);
                    }
                    var away = position().subtract(threat.position()).multiply(1, 0, 1);
                    if (away.lengthSqr() > 0.01) {
                        away = away.normalize();
                        getNavigation().moveTo(getX() + away.x * 11.0, getY(), getZ() + away.z * 11.0, 1.26);
                    }
                } else {
                    avoidOncomingVehicle(sl);
                    if (getPersistentData().getBoolean(UrbanTrafficDisasterSystem.TAG_STADIUM_SHELTERED)) {
                        if (blockPosition().distSqr(CivicStadiumLayout.HUB_CENTER) > 22 * 22) {
                            getNavigation().moveTo(CivicStadiumLayout.CX + 0.5, 64.0, CivicStadiumLayout.CZ + 0.5, 1.0);
                        } else if (getHealth() < getMaxHealth() && Math.floorMod(tickCount + getId(), 40) == 0) {
                            tryStadiumHospitalCare(sl);
                        }
                    }
                }
                boolean panicState = alarmed(sl.getGameTime());
                if (entityData.get(PANICKED) != panicState) entityData.set(PANICKED, panicState);
            }else{
                var sl = (ServerLevel) level();
                panicReaction(sl);
                if (!alarmed(sl.getGameTime())) {
                    avoidOncomingVehicle(sl);
                }
                if (getHealth() < getMaxHealth() && Math.floorMod(tickCount + getId(), 40) == 0) {
                    tryStadiumHospitalCare(sl);
                }
                boolean panicState=alarmed(sl.getGameTime())||activity==Activity.EVACUATE;
                if(entityData.get(PANICKED)!=panicState)entityData.set(PANICKED,panicState);
            }
        }
        if (Math.floorMod(tickCount + getId(),40) == 0 && !isPassenger() && !isLeashed()){
            var server=(ServerLevel)level();
            if (isTrafficCrew()) {
                // Traffic drivers/passengers do not inflate CityHouseholds/EvacuationRoll; Stadium-sheltered refugees persist inside the refuge!
                if (!getPersistentData().getBoolean(UrbanTrafficDisasterSystem.TAG_STADIUM_SHELTERED)
                        && server.getNearestPlayer(this, 64.0) == null) {
                    parkedForJourney = true;
                    discard();
                }
                return;
            }
            var d=MilitaryCampaignData.get(server);if(!BlacklightInfectionSystem.isInfected(this)){day(server);if(!isRemoved()){account(d,camp==null?CityHouseholds.LOCAL:safeHouse!=null?CityHouseholds.CAMP:CityHouseholds.ROAD);d.evacuees.note(d,this,server.getGameTime(),obstruction==com.codex.blacklight.network.TheaterView.Phase.ROAD?EvacuationRoll.State.ROAD:camp==null?EvacuationRoll.State.WAIT:safeHouse!=null?EvacuationRoll.State.CAMP:EvacuationRoll.State.WALK);}}
            else {account(d,CityHouseholds.REMOVED);d.evacuees.note(d,this,server.getGameTime(),EvacuationRoll.State.LOST);if(camp!=null)leaveCamp(d);}
        }
    }
    private void panicReaction(ServerLevel level){
        var threat=level.getEntitiesOfClass(Mob.class,getBoundingBox().inflate(18),
                m->m.isAlive()&&BlacklightInfectionSystem.isInfected(m)&&hasLineOfSight(m))
                .stream().min(Comparator.comparingDouble(this::distanceToSqr)).orElse(null);
        if(threat==null)return;
        long now=level.getGameTime();
        boolean newlyAlarmed=!alarmed(now);
        alarmUntil=Math.max(alarmUntil,now+180);
        if(newlyAlarmed&&now>=lastGaspAt){
            lastGaspAt=now+200L;
            UrbanTrafficDisasterSystem.reportCivicIncident(level,threat.blockPosition());
            level.playSound(null,blockPosition(),SoundEvents.VILLAGER_NO,SoundSource.NEUTRAL,0.45F,1.25F);
            level.sendParticles(ParticleTypes.ANGRY_VILLAGER,getX(),getY()+2.05,getZ(),1,0.15,0.1,0.15,0.0);
        }
        var nearbyResidents=level.getEntitiesOfClass(CityResident.class,getBoundingBox().inflate(14),
                r->r!=this&&r.isAlive()&&!BlacklightInfectionSystem.isInfected(r)&&hasLineOfSight(r));
        var fleeingHeadings=new java.util.ArrayList<EmbodiedTactics.Point2D>();
        for(var other:nearbyResidents){
            if(other.distanceToSqr(this)<=100.0)other.alarmUntil=Math.max(other.alarmUntil,alarmUntil);
            var dm=other.getDeltaMovement();
            if((other.alarmed(now)||other.activity==Activity.EVACUATE)&&dm.horizontalDistanceSqr()>0.001){
                fleeingHeadings.add(new EmbodiedTactics.Point2D(dm.x,dm.z));
            }
        }
        var ward=CrisisDistrict.neighborhood(level,this);
        var primaryRefuges=new java.util.ArrayList<EmbodiedTactics.Point2D>();
        var secondaryRefuges=new java.util.ArrayList<EmbodiedTactics.Point2D>();
        if(ward!=null&&ward.shelter!=null)primaryRefuges.add(new EmbodiedTactics.Point2D(ward.shelter.getX()+0.5,ward.shelter.getZ()+0.5));
        double selfThreatDistSq=distanceToSqr(threat);
        for(var officer:level.getEntitiesOfClass(com.codex.blacklight.entity.MilitarySoldier.class,getBoundingBox().inflate(28),
                s->s.isAlive()&&!s.isTrafficCrew()&&!BlacklightInfectionSystem.isInfected(s)&&s.tacticsAvailable())){
            boolean visibleOfficer=hasLineOfSight(officer);
            if(distanceToSqr(officer)<=256.0&&visibleOfficer){
                if(officer.getTarget()==null)officer.holdDistrictSlot(threat.blockPosition(),false);
                if(ward!=null)ward.street.hearReport(officer,threat.blockPosition());
            }
            if(visibleOfficer&&officer.distanceToSqr(threat)>selfThreatDistSq){
                secondaryRefuges.add(new EmbodiedTactics.Point2D(officer.getX(),officer.getZ()));
            }
        }
        var data=MilitaryCampaignData.get(level);
        var station=DistrictOperations.post(data,post);
        if(station!=null&&!data.occupied(station.box)&&station.living(station.guards)>0){
            primaryRefuges.add(new EmbodiedTactics.Point2D(station.box.getX()+0.5,station.box.getZ()+0.5));
        }
        // Funnel panicked civilians toward nearby operational Military Checkpoints & Stadium Safe Zone!
        var mcs=MilitaryConstructionSystem.getIfPresent(level);
        if(mcs!=null){
            for(var site:mcs.allSites()){
                if((site.kind==EngineerBlueprintCatalog.BlueprintKind.CHECKPOINT_LINE
                        ||site.kind==EngineerBlueprintCatalog.BlueprintKind.FIELD_HOSPITAL
                        ||site.kind==EngineerBlueprintCatalog.BlueprintKind.EVAC_TENT_CAMP)
                        &&site.percentComplete()>=65){
                    BlockPos sc=site.center();
                    if(sc.distSqr(blockPosition())<=96*96&&sc.distToCenterSqr(threat.getX(),threat.getY(),threat.getZ())>selfThreatDistSq){
                        primaryRefuges.add(new EmbodiedTactics.Point2D(sc.getX()+0.5,sc.getZ()+0.5));
                    }
                }
            }
        }
        if(selfThreatDistSq<=18*18){
            boolean eastWest=ReliefRoads.roadAxis(blockPosition())==net.minecraft.core.Direction.Axis.X;
            var evac=EmbodiedTactics.selectCivilianEvacuationVector(
                    getX(),getZ(),threat.getX(),threat.getZ(),primaryRefuges,secondaryRefuges,fleeingHeadings,eastWest);
            var targetPos=BlockPos.containing(evac.x(),getY(),evac.z());
            double sprint=selfThreatDistSq<=12*12?1.28:1.18;
            walk(Activity.EVACUATE,targetPos,sprint);
        }
    }

    /** Calm pedestrians step smoothly out of an oncoming moving vehicle's lane onto the curb. */
    private void avoidOncomingVehicle(ServerLevel level) {
        if (isPassenger() || !isAlive()) return;
        for (CivilianVehicle car : level.getEntitiesOfClass(CivilianVehicle.class, getBoundingBox().inflate(8.5, 2.0, 8.5),
                c -> c.isAlive() && !c.isWrecked() && Math.abs(c.forwardSpeed()) >= 0.12F)) {
            double rad = Math.toRadians(car.getYRot());
            double sign = car.forwardSpeed() >= 0.0F ? 1.0 : -1.0;
            double fx = -Math.sin(rad) * sign, fz = Math.cos(rad) * sign;
            double rx = -Math.cos(rad), rz = -Math.sin(rad);
            double relX = getX() - car.getX();
            double relZ = getZ() - car.getZ();
            double ahead = relX * fx + relZ * fz;
            double lateral = relX * rx + relZ * rz;
            if (ahead > 1.2 && ahead < 8.5 && Math.abs(lateral) < 2.2) {
                double side = lateral >= 0.0 ? 1.0 : -1.0;
                getNavigation().moveTo(getX() + rx * side * 3.2, getY(), getZ() + rz * side * 3.2, 1.18);
                return;
            }
        }
    }

    /** Injured uninfected citizens sheltering near a completed Field Hospital receive gentle medical stabilization. */
    private void tryStadiumHospitalCare(ServerLevel level) {
        var mcs = MilitaryConstructionSystem.getIfPresent(level);
        if (mcs == null) return;
        for (var site : mcs.allSites()) {
            if (site.kind == EngineerBlueprintCatalog.BlueprintKind.FIELD_HOSPITAL && site.percentComplete() >= 65
                    && site.center().distSqr(blockPosition()) <= 15 * 15) {
                heal(1.5F);
                level.sendParticles(ParticleTypes.HEART, getX(), getY() + 1.85, getZ(), 2, 0.2, 0.15, 0.2, 0.02);
                return;
            }
        }
    }
    private void day(ServerLevel level) {
        long now=level.getGameTime();
        obstruction=null;
        if (home==null) {
            home=blockPosition();common=home;
            for(var at:BlockPos.betweenClosed(home.offset(-6,-1,-6),home.offset(6,1,6))){
                if(!level.hasChunkAt(at))continue;
                var block=level.getBlockState(at);
                if(block.is(net.minecraft.world.level.block.Blocks.BELL))common=at.immutable();
                else if(block.is(net.minecraft.tags.BlockTags.BEDS))home=at.immutable();
            }
            nextMeal=now + 160 + Math.floorMod(getUUID().hashCode(),240);
        }
        var data=MilitaryCampaignData.get(level);
        var station=DistrictOperations.post(data,post);
        if (station==null) {
            station=data.lines.stream().flatMap(r->r.posts.stream()).filter(p->p.box.distSqr(home)<=96*96)
                    .min(Comparator.comparingDouble(p->p.box.distSqr(home))).orElse(null);
            post=station==null?null:station.id;
        }
        var meeting=station==null?common:station.box;
        boolean civicTrial=CrisisDistrict.lab(level.dimension());
        if (bread>0 && now>=nextMeal) { bread--; nextMeal=now+2400; }
        var neighbours=level.getEntitiesOfClass(CityResident.class,getBoundingBox().inflate(12),
                other->other!=this && other.isAlive() && !BlacklightInfectionSystem.isInfected(other) && hasLineOfSight(other));
        boolean saw=!level.getEntitiesOfClass(Mob.class,getBoundingBox().inflate(15),
                m->m.isAlive() && BlacklightInfectionSystem.isInfected(m) && hasLineOfSight(m)).isEmpty();
        if (saw) {
            alarmUntil=now+180;
            for (var other:neighbours) other.alarmUntil=Math.max(other.alarmUntil,alarmUntil);
        }
        boolean unsafe = data.occupied(home) || CityEcology.zone(level,home)==DistrictThreat.Zone.RED
                 ||DistrictOperations.sector(data,home).stream().anyMatch(p->DistrictCommand.ward(p,now)==2&&p.box.distSqr(home)<=48*48);
        if(civilPolicy(level,data,unsafe,saw,neighbours))return;
        if(civicTrial&&!unsafe&&!returningHome&&reception==null){
            var ward=CrisisDistrict.neighborhood(level,this);
            if(ward!=null&&ward.street.routine(level,ward,this,now<alarmUntil))return;
        }
        if(unsafe){
            var refuge=DistrictOperations.post(data,reception);
            if(refuge==null||data.occupied(refuge.box)||refuge.living(refuge.guards)==0||!level.hasChunkAt(refuge.box)
                    ||CityEcology.zone(level,refuge.box)==DistrictThreat.Zone.RED||DistrictCommand.ward(refuge,now)==2){
                refuge=data.posts().filter(p->!data.occupied(p.box)&&p.living(p.guards)>0
                        &&p.stock>p.promisedMeals()&&home.distSqr(p.box)<=192*192&&level.isPositionEntityTicking(p.box)
                        &&(!civicTrial||hasRefugePlace(level,data,p))
                        &&CityEcology.zone(level,p.box)!=DistrictThreat.Zone.RED&&DistrictCommand.ward(p,now)!=2)
                        .min(Comparator.comparing((DistrictCampaign.Post p)->DistrictCommand.ward(p,now)!=1)
                                .thenComparingDouble(p->p.box.distToCenterSqr(position()))).orElse(null);
                if(reception!=null){var old=DistrictOperations.post(data,reception);if(old!=null)old.campBeds.remove(getUUID());}
                reception=refuge==null?null:refuge.id;safeHouse=null;
                if(civicTrial&&refuge!=null){refuge.campBeds.put(getUUID(),false);data.setDirty();}
            }
            if(refuge!=null){
                var district=civicTrial?CrisisDistrict.get(level):null;
                var receiving=civicTrial?district.known(refuge.box):null;
                var intake=receiving!=null&&receiving.shelter!=null?receiving.shelter:refuge.box;
                if(!intake.closerToCenterThan(position(),5)){walk(Activity.EVACUATE,intake,1.1);return;}
                if(civicTrial&&!UrbanSurvey.sees(this,intake)){walk(Activity.EVACUATE,intake.south(),1);return;}
                safeHouse=intake;post=refuge.id;if(civicTrial&&!Boolean.TRUE.equals(refuge.campBeds.put(getUUID(),true)))data.setDirty();
                if(hungry()&&!saw){
                    if(!civicTrial)bread+=unreserved(level,refuge,1);
                    else if(DistrictOperations.transfer(DistrictOperations.box(level,intake),1,false)==1)feed();
                }
                walk(Activity.DISPLACED,safeHouse,1);return;
            }
        }else if(reception!=null){
            var old=DistrictOperations.post(data,reception);if(old!=null&&old.campBeds.remove(getUUID())!=null)data.setDirty();
            reception=null;safeHouse=null;post=null;returningHome=true;
        }
        if(returningHome&&!unsafe){
            if(!home.closerToCenterThan(position(),3)){walk(Activity.HOME,home,1);return;}
            returningHome=false;
        }
        if (unsafe || now<alarmUntil || station!=null && data.occupied(meeting)) {
            walk(Activity.SHELTER,home,1.12); return;
        }
        if (bread>0 && job()!=Job.NEIGHBOUR) {
            var other=neighbours.stream().filter(CityResident::hungry).min(Comparator.comparingDouble(this::distanceToSqr)).orElse(null);
            if (other!=null) {
                walk(Activity.SHARE,other.blockPosition(),1);
                if (distanceToSqr(other)<=9 && other.feed()) {
                    bread--;
                    if (job()==Job.CARETAKER) other.heal(2);
                }
                return;
            }
        }
        long hour=Math.floorMod(level.getDayTime()+(rosterSlot<0?0:(rosterSlot%3)*8000L),24000L);
        if (hungry() || station!=null && job()==Job.COURIER && bread==0 && hour<12000) {
            var kitchen=level.getEntitiesOfClass(MilitaryVehicle.class,getBoundingBox().inflate(18),
                    v->v.fieldEquipment()==FieldEquipment.KITCHEN && v.serviceStock()>0 && hasLineOfSight(v))
                    .stream().min(Comparator.comparingDouble(this::distanceToSqr)).orElse(null);
            if (kitchen!=null && hungry()) { walk(Activity.QUEUE,kitchen.blockPosition(),1); return; }
            if(station!=null && hour<12500){
                walk(Activity.QUEUE,meeting,1);
                if(meeting.closerToCenterThan(position(),3.5)){
                    if(job()==Job.COURIER&&now>=nextBake&&DistrictOperations.stock(DistrictOperations.box(level,meeting))==0){
                        DistrictOperations.bake(level,meeting);nextBake=now+200;
                    }
                    bread+=unreserved(level,station,job()==Job.COURIER?3:1);
                }
                return;
            }
        }
        if (hour>=12500) walk(Activity.HOME,home,.85);
        else if(civicTrial&&hungry())walk(Activity.QUEUE,meeting,1);
        else if (hour>=9500) walk(Activity.MEET,neighbours.isEmpty()?meeting.south(2):neighbours.getFirst().blockPosition(),.85);
        else if(station!=null&&CityEcology.zone(level,meeting)==DistrictThreat.Zone.YELLOW)walk(Activity.MEET,meeting.north(2),.95);
        else walk(Activity.WORK,meeting.offset(job().ordinal()*2-2,0,-2),.9);
    }
    private boolean civilPolicy(ServerLevel level,MilitaryCampaignData data,boolean unsafe,boolean saw,java.util.List<CityResident> neighbours){
        var order=data.civil.at(home);
        var current=DistrictOperations.post(data,camp);
        if(current!=null){
            boolean stillAssigned=order!=null&&(!order.network().isEmpty()?order.network().contains(current.id):current.id.equals(order.fallback())||(order.receiver()==null||order.receiver().equals(current.id))&&switch(order.rule()){
                case CAMP -> (order.receiver()==null?order.post():order.receiver()).equals(current.id);
                case EVACUATE -> DistrictTerritory.cell(home)!=DistrictTerritory.cell(current.box);
                default -> false;
            });
            if(!stillAssigned||!CivilProtection.honors(level,data,current,getUUID())){
                leaveCamp(data);current=null;
            }
        }else if(camp!=null)leaveCamp(data);
        if(order==null)return false;
        if(order.rule()==com.codex.blacklight.network.TheaterView.CivilRule.HOME){
            if(unsafe)return false;
            walk(Activity.SHELTER,home,1);return true;
        }
        if(current==null){
            current=CivilProtection.destination(level,data,order,home,level.getGameTime()<retryCamp?blockedCamp:null);
            if(current==null){
                var preferred=DistrictOperations.post(data,order.receiver()!=null?order.receiver():order.rule()==com.codex.blacklight.network.TheaterView.CivilRule.CAMP?order.post():null);
                obstruction=com.codex.blacklight.network.TheaterView.Phase.NO_CAMP;
                int capacity=CivilProtection.capacity(level,data,preferred);
                if(capacity>0&&home.distSqr(preferred.box)<=384*384)obstruction=preferred.campBeds.size()>=capacity?com.codex.blacklight.network.TheaterView.Phase.FULL:com.codex.blacklight.network.TheaterView.Phase.NO_FOOD;
                walk(Activity.SHELTER,home,1);return true;
            }
            if(!data.civil.pass(home,getUUID())){walk(Activity.SHELTER,home,1);return true;}
            current.campBeds.put(getUUID(),false);camp=current.id;reception=null;returningHome=false;data.setDirty();
        }
        if(!current.box.closerToCenterThan(position(),6)||!UrbanSurvey.sees(this,current.box)){
            var next=waypoint(current.box);
            var path=level.hasChunkAt(next)?getNavigation().createPath(next,2):null;
            var end=path==null?null:path.getEndNode();
            if(end==null||!path.canReach()||new BlockPos(end.x,end.y,end.z).distSqr(current.box)>=blockPosition().distSqr(current.box)){
                 blockedCamp=current.id;retryCamp=level.getGameTime()+200;obstruction=com.codex.blacklight.network.TheaterView.Phase.ROAD;leaveCamp(data);walk(Activity.SHELTER,home,1);return true;
            }
            activity=Activity.EVACUATE;account(data,CityHouseholds.ROAD);if(!saw&&!order.network().isEmpty()&&data.evacuees.depart(level,data,this,current))return true;getNavigation().moveTo(path,1.1);return true;
        }
        boolean justArrived=!Boolean.TRUE.equals(current.campBeds.put(getUUID(),true));
        if(justArrived)data.setDirty();
        post=current.id;safeHouse=current.box;
        if(!saw&&job()!=Job.NEIGHBOUR&&!justArrived){
            var recipient=neighbours.stream().filter(n->n.hungry()&&currentCampMate(n)).min(Comparator.comparingDouble(this::distanceToSqr)).orElse(null);
            if(recipient!=null){
                if(bread==0&&job()==Job.COURIER){var box=DistrictOperations.box(level,current.box);
                    long promised=current.campBeds.values().stream().filter(b->!b).count();
                    if(DistrictOperations.stock(box)>promised)bread+=DistrictOperations.transfer(box,1,false);}
                if(bread>0){walk(Activity.SHARE,recipient.blockPosition(),1);if(distanceToSqr(recipient)<=9&&recipient.feed()){bread--;if(job()==Job.CARETAKER)recipient.heal(2);}return true;}
            }
        }
        if(bread==0&&!saw&&(justArrived||hungry())&&unreserved(level,current,1)==1){
            if(!feed())bread++;
        }
        int slot=Math.floorMod(getUUID().hashCode(),8);
        walk(Activity.DISPLACED,current.box.offset(slot%4-1,0,2+slot/4),.85);return true;
    }
    private void leaveCamp(MilitaryCampaignData data){
        var station=DistrictOperations.post(data,camp);
        if(station!=null&&station.campBeds.remove(getUUID())!=null)data.setDirty();
        camp=null;safeHouse=null;post=null;returningHome=true;
    }
    private static boolean hasRefugePlace(ServerLevel l,MilitaryCampaignData data,DistrictCampaign.Post p){
        var w=CrisisDistrict.get(l).known(p.box);
        if(w==null||w.shelter==null||!l.isPositionEntityTicking(w.shelter))return false;
        int beds=0;for(var at:BlockPos.betweenClosed(w.shelter.offset(-4,0,-4),w.shelter.offset(4,1,4))){
            var s=l.getBlockState(at);if(s.getBlock() instanceof net.minecraft.world.level.block.BedBlock&&s.getValue(net.minecraft.world.level.block.BedBlock.PART)==net.minecraft.world.level.block.state.properties.BedPart.HEAD)beds++;
        }
        int reserved=0,walking=0;
        for(var site:data.crisisPosts.values())if(site.box.equals(p.box)){reserved+=site.campBeds.size();walking+=site.promisedMeals();}
        return beds>w.houses.size()+reserved&&DistrictOperations.stock(DistrictOperations.box(l,w.shelter))>walking;
    }
    private boolean currentCampMate(CityResident r){return camp!=null&&camp.equals(r.camp)&&r.safeHouse!=null;}
    private static int unreserved(ServerLevel level,DistrictCampaign.Post p,int count){var bin=DistrictOperations.box(level,p.box);return DistrictOperations.transfer(bin,Math.clamp(DistrictOperations.stock(bin)-p.promisedMeals(),0,count),false);}
    @Override public void remove(Entity.RemovalReason reason){
        if(!parkedForJourney&&!isTrafficCrew()&&level() instanceof ServerLevel server&&(reason.shouldDestroy()||reason==Entity.RemovalReason.CHANGED_DIMENSION)){
            var d=MilitaryCampaignData.get(server);account(d,CityHouseholds.REMOVED);d.evacuees.note(d,this,server.getGameTime(),EvacuationRoll.State.LOST);if(camp!=null)leaveCamp(d);
            var refuge=DistrictOperations.post(d,reception);if(refuge!=null&&refuge.campBeds.remove(getUUID())!=null)d.setDirty();}
        super.remove(reason);
    }
    private BlockPos waypoint(BlockPos destination){
        var direction=destination.getBottomCenter().subtract(position());
        // Leave room in the resident's 16-block navigation search for turns and doorways.
        if(direction.lengthSqr()<=12*12)return destination;
        if(level() instanceof ServerLevel){
            var roadStep=ReliefRoads.nextStep(blockPosition(),destination,12);
            if(roadStep!=null)return roadStep;
        }
        return BlockPos.containing(position().add(direction.normalize().scale(10)));
    }
    void walk(Activity next, BlockPos pos,double speed) {
        activity=next;
        if(!isTrafficCrew()&&level() instanceof ServerLevel l&&CrisisDistrict.lab(l.dimension())){
            var ward=CrisisDistrict.neighborhood(l,this);
            var gate=CrisisDistrict.get(l).crossing(position(),waypoint(pos).getBottomCenter());
            if(gate!=null)ward=gate;
            if(ward!=null)pos=waypoint(ward.street.path(l,ward,this,pos));
        }
        if(returningHome||next==Activity.EVACUATE)pos=waypoint(pos);
        if (!level().hasChunkAt(pos)) {getNavigation().stop();return;}
        if (pos.closerToCenterThan(position(),2.5)) getNavigation().stop();
        else getNavigation().moveTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5,speed);
    }
    @Override public void move(net.minecraft.world.entity.MoverType type,net.minecraft.world.phys.Vec3 motion){
        if(!isTrafficCrew()&&type==net.minecraft.world.entity.MoverType.SELF&&(motion.x!=0||motion.z!=0)&&level() instanceof ServerLevel l&&CrisisDistrict.lab(l.dimension())){
            var w=CrisisDistrict.get(l).crossing(position(),position().add(motion));
            if(w!=null&&!w.street.mayWalk(l,w,this)){
                motion=w.street.cordonAxis()==net.minecraft.core.Direction.Axis.X
                        ?new net.minecraft.world.phys.Vec3(0,motion.y,motion.z)
                        :new net.minecraft.world.phys.Vec3(motion.x,motion.y,0);
            }
        }
        super.move(type,motion);
    }
    @Override protected InteractionResult mobInteract(Player p, InteractionHand hand) {
        if(hand!=InteractionHand.MAIN_HAND || p.isSpectator())return InteractionResult.PASS;
        if(!level().isClientSide) {
            var stack=p.getItemInHand(hand);
            if(hand==InteractionHand.MAIN_HAND&&p.isShiftKeyDown()&&stack.isEmpty()&&level() instanceof ServerLevel l&&l.dimension()==CrisisDistrict.SANDBOX&&reception!=null&&safeHouse!=null&&safeHouse.closerToCenterThan(position(),5)){
                var city=CrisisDistrict.get(l);var from=CrisisDistrict.neighborhood(l,this);var to=city.known(safeHouse);var d=MilitaryCampaignData.get(l);
                BlockPos bed=null;if(from!=null&&to!=null&&from!=to&&!d.occupied(safeHouse))for(var at:BlockPos.betweenClosed(safeHouse.offset(-4,0,-4),safeHouse.offset(4,1,4))){
                    var state=l.getBlockState(at);if(state.getBlock() instanceof net.minecraft.world.level.block.BedBlock&&state.getValue(net.minecraft.world.level.block.BedBlock.PART)==net.minecraft.world.level.block.state.properties.BedPart.HEAD&&!to.houses.containsValue(at.asLong())){bed=at.immutable();break;}}
                if(bed!=null){to.houses.put(getUUID(),bed.asLong());from.houses.remove(getUUID());from.street.moved(getUUID());to.street.enroll(this);
                    var site=DistrictOperations.post(d,reception);if(site!=null)site.campBeds.remove(getUUID());home=bed;common=to.market;camp=reception=post=null;safeHouse=null;returningHome=true;
                    getPersistentData().putLong(CrisisDistrict.HOME,to.center.asLong());city.setDirty();d.setDirty();p.displayClientMessage(Component.translatable("street.blacklight.rehoused",bed.toShortString()),true);return InteractionResult.SUCCESS;}
            }
            if(stack.is(Items.BREAD)&&bread<3){
                if(hungry())feed();else bread++;
                stack.shrink(1);p.getInventory().setChanged();
            }
            var role=CrisisDistrict.lab(level().dimension())&&getCustomName()!=null?getCustomName():Component.translatable("civil.blacklight."+job().name().toLowerCase(java.util.Locale.ROOT));
            p.displayClientMessage(Component.translatable("civil.blacklight.status",role,
                    Component.translatable("civil.blacklight."+activity.name().toLowerCase(java.util.Locale.ROOT)),bread),true);
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }
    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if(home!=null)tag.putLong("Residence",home.asLong());
        if(common!=null)tag.putLong("MeetingPlace",common.asLong());
        if(post!=null)tag.putUUID("RationPost",post);
        if(reception!=null)tag.putUUID("Reception",reception);
        if(camp!=null)tag.putUUID("CivilCamp",camp);
        tag.putBoolean("ReturningHome",returningHome);
        tag.putInt("CityRegisterState",civicState);
        if(rosterSlot>=0)tag.putInt("CityRosterSlot",rosterSlot);
        if(safeHouse!=null)tag.putLong("SafeHouse",safeHouse.asLong());
        tag.putLong("NextBake",nextBake);
        tag.putInt("Pantry",bread);tag.putLong("NextMeal",nextMeal);tag.putLong("HeardAlarmUntil",alarmUntil);
    }
    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        home=tag.contains("Residence")?BlockPos.of(tag.getLong("Residence")):null;
        common=tag.contains("MeetingPlace")?BlockPos.of(tag.getLong("MeetingPlace")):home;
        post=tag.hasUUID("RationPost")?tag.getUUID("RationPost"):null;
        reception=tag.hasUUID("Reception")?tag.getUUID("Reception"):null;
        camp=tag.hasUUID("CivilCamp")?tag.getUUID("CivilCamp"):null;
        returningHome=tag.getBoolean("ReturningHome");
        civicState=Math.clamp(tag.getInt("CityRegisterState"),0,CityHouseholds.REMOVED);
        rosterSlot=tag.contains("CityRosterSlot")?tag.getInt("CityRosterSlot"):-1;
        safeHouse=tag.contains("SafeHouse")?BlockPos.of(tag.getLong("SafeHouse")):null;nextBake=tag.getLong("NextBake");
        bread=Math.clamp(tag.getInt("Pantry"),0,3);nextMeal=tag.getLong("NextMeal");alarmUntil=tag.getLong("HeardAlarmUntil");
    }
}
