package com.codex.blacklight.city;

import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.military.vehicle.VehicleDefinition;
import com.codex.blacklight.registry.ModEntities;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.phys.Vec3;

/** The roster records people's identities even while their chunks are out of sight. */
final class CivicStreet {
    private final List<UUID> residents=new ArrayList<>();
    private final Map<UUID,Integer> officers=new LinkedHashMap<>();
    private final Set<UUID> dead=new HashSet<>(),called=new HashSet<>(),volunteers=new LinkedHashSet<>();
    private final Set<UUID> moved=new HashSet<>();
    private final int[] inherited=new int[6];
    private BlockPos depot,lastCall;
    private Direction.Axis cordonAxis=Direction.Axis.Z;
    private boolean ownsBar;
    Direction.Axis cordonAxis(){return cordonAxis;}
    void setCordonAxis(Direction.Axis axis){if(axis==Direction.Axis.X||axis==Direction.Axis.Z)cordonAxis=axis;}
    private long passed,turnedBack,delivered;
    long turnedBack(){return turnedBack;}
    /** Pure workflow classification for the 3 civic emergency services (Police, Armed Police, Militia). */
    public static String responderWorkflow(int type,int slotIndex,int stage,boolean hasShelter,boolean hasThreat){
        if(type==1){
            if(stage<=0)return "patrol";
            if(stage>=2&&hasShelter)return "evac_guide";
            return hasThreat?"cordon_alert":"respond";
        }
        if(type==2){
            if(slotIndex==0)return "checkpoint_inspect";
            return hasThreat?"breakout_suppress":hasShelter?"shelter_guard":"checkpoint_inspect";
        }
        if(type==3){
            if(stage<3)return "demobilized";
            return slotIndex>=1&&hasShelter?"ration_shuttle":"civilian_escort";
        }
        return "garrison";
    }
    private static final String DUTY="CrisisDuty";
    private static final String SERVICE="CivicService";
    private static final String CARGO="CivicConsignment";
    private static Component name(String key){return Component.translatable("street.blacklight."+key);}
    private static boolean healthy(Mob mob){return mob.isAlive()&&!com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(mob);}

    void prepare(ServerLevel l,CrisisDistrict.Ward w){
        if(depot!=null||w.market==null)return;
        var origin=w.market.north(9);
        for(int i=0;i<13;i++){
            var p=CrisisDistrict.space(l,origin,i);
            if(p==null||p.distSqr(w.market)<25||!l.isEmptyBlock(p.east())||!l.isEmptyBlock(p.west()))continue;
            if(!l.setBlockAndUpdate(p,Blocks.BARREL.defaultBlockState()))continue;
            depot=p;var bin=DistrictOperations.box(l,p);
            if(bin!=null){bin.setItem(0,new ItemStack(Items.WHEAT,60));bin.setItem(1,new ItemStack(Items.BREAD,8));bin.setChanged();}
            l.setBlockAndUpdate(p.west(),Blocks.SMOKER.defaultBlockState());break;
        }
    }
    void enroll(CityResident person){moved.remove(person.getUUID());if(!residents.contains(person.getUUID()))residents.add(person.getUUID());}
    boolean vendorLost(){return !residents.isEmpty()&&dead.contains(residents.getFirst());}
    MilitarySoldier availableDriver(ServerLevel level,BlockPos market){
        return officers.entrySet().stream().filter(e->e.getValue()==1&&!dead.contains(e.getKey())).map(e->level.getEntity(e.getKey()))
                .filter(MilitarySoldier.class::isInstance).map(MilitarySoldier.class::cast)
                .filter(s->healthy(s)&&s.getHealth()*2>=s.getMaxHealth()&&!s.isPassenger()&&s.getTarget()==null&&s.distanceToSqr(market.getCenter())<=16*16)
                .reduce((first,second)->second).orElse(null);
    }
    boolean residentsLost(){return !residents.isEmpty()&&dead.containsAll(residents);}
    boolean localResident(Mob m){return m instanceof CityResident&&residents.contains(m.getUUID())&&!moved.contains(m.getUUID())&&healthy(m);}
    void moved(UUID id){moved.add(id);volunteers.remove(id);}
    boolean localOfficer(Mob m){return officers.containsKey(m.getUUID())&&!dead.contains(m.getUUID())&&healthy(m);}
    boolean hearReport(Mob m,BlockPos seen){
        int kind=officers.getOrDefault(m.getUUID(),0);
        if(!(m instanceof MilitarySoldier officer)||kind<1||kind>5
                ||dead.contains(m.getUUID())||!officer.tacticsAvailable())return false;
        lastCall=seen;
        if(officer.getTarget()==null)officer.holdDistrictSlot(seen,false);
        return true;
    }
    void loss(UUID id){if(officers.containsKey(id)||residents.contains(id)){dead.add(id);volunteers.remove(id);}}
    void transferGuard(CrisisDistrict.Ward dest,MilitarySoldier soldier,boolean watch){
        UUID id=soldier.getUUID();officers.remove(id);dest.street.officers.put(id,watch?5:4);
        dest.street.called.add(id);soldier.getPersistentData().putLong(CrisisDistrict.HOME,dest.center.asLong());
        soldier.getPersistentData().remove(TheaterCommand.POSTING);
    }
    boolean onCall(Mob m){return healthy(m)&&(m.getPersistentData().getBoolean(SERVICE)||volunteers.contains(m.getUUID()));}

    private void collectLegacy(CrisisDistrict.Ward w,List<Mob> near){
        for(var m:near){
            var tag=m.getPersistentData();if(!tag.contains(CrisisDistrict.HOME)||tag.getLong(CrisisDistrict.HOME)!=w.center.asLong())continue;
            if(m instanceof CityResident r)enroll(r);
            int type=tag.getInt(DUTY);
            if(m instanceof MilitarySoldier&&type>=1&&type<=5&&!officers.containsKey(m.getUUID())){
                officers.put(m.getUUID(),type);
                if(inherited[type]>0){inherited[type]--;called.add(m.getUUID());}
            }
        }
    }
    void staff(ServerLevel l,CrisisDistrict.Ward w,List<Mob> near,BlockPos incident){
        collectLegacy(w,near);
        if(incident!=null)lastCall=incident;
        else if(l.dimension()==CrisisDistrict.SANDBOX&&w.heardAt>=0&&l.getGameTime()-w.heardAt>600)lastCall=null;
        // Positions in the roster are duties. Only replace confirmed vacancies; an
        // unloaded shopkeeper still owns the counter. Swapping keeps both identities.
        for(int job=0;job<Math.min(3,residents.size());job++)if(dead.contains(residents.get(job))||moved.contains(residents.get(job))){
            for(int i=3;i<residents.size();i++)if(!dead.contains(residents.get(i))&&!moved.contains(residents.get(i))&&!volunteers.contains(residents.get(i))
                    &&l.getEntity(residents.get(i)) instanceof CityResident r&&healthy(r)&&r.getHealth()*2>=r.getMaxHealth()&&!r.isPassenger()&&!r.sheltering()){
                Collections.swap(residents,i,job);break;
            }
        }
        for(int type=1;type<=Math.max(1,w.stage);type++){
            if(type==3)continue;
            int available=inherited[type],issued=available;
            for(var e:officers.entrySet())if(e.getValue()==type){issued++;if(!dead.contains(e.getKey()))available++;}
            if(available>=2||issued>=4)continue;
            TheaterArmy civicArmy=null;int pool=0;
            if(type>=4&&CrisisDistrict.lab(l.dimension())&&MilitaryCampaignConfig.ENABLED.get()){
                if(w.base==null)continue;
                var data=MilitaryCampaignData.get(l);boolean watch=type==5;var id=postId(l,w.base,type);
                if(data.occupied(w.base)||!data.roomForPost(id))continue;
                civicArmy=data.theaters.computeIfAbsent(watch,TheaterArmy::new);pool=civicArmy.register(id,w.base).leaf/64;
                if(civicArmy.reserve[pool]<=0)continue;
            }
            MilitarySoldier member=type==5?CrisisDistrict.spawn(l,w,ModEntities.BLACKWATCH_SOLDIER.get(),24+issued):CrisisDistrict.spawn(l,w,ModEntities.MILITARY_SOLDIER.get(),24+issued);
            if(member==null)continue;
            if(civicArmy!=null){civicArmy.reserve[pool]--;civicArmy.field.put(member.getUUID(),pool);civicArmy.seated++;MilitaryCampaignData.get(l).setDirty();}
            member.getPersistentData().putLong(CrisisDistrict.HOME,w.center.asLong());member.getPersistentData().putInt(DUTY,type);
            member.setAutomaticUnitJoin(false);member.issueCrewKit("civic:"+type);member.setCivicUniform(type<4?type:0);
            if(type==1)member.setEquipped(false);
            officers.put(member.getUUID(),type);
            break;
        }
        if(w.stage<3)volunteers.clear();
        volunteers.removeIf(id->l.getEntity(id) instanceof CityResident r&&!healthy(r));
        for(int i=3;w.stage>=3&&i<residents.size()&&volunteers.size()+inherited[3]+activeLegacyMilitia()<2;i++){
            var id=residents.get(i);
            if(l.getEntity(id) instanceof CityResident r&&healthy(r)&&!dead.contains(id)&&!moved.contains(id))volunteers.add(id);
        }
        for(var id:volunteers)activate(w,id);
        var regular=commandPost(l,w,4);
        var watchPost=commandPost(l,w,5);
        int policeIndex=0,constabIndex=0;long shift=l.getDayTime()/12000L;
        for(var e:officers.entrySet()){
            int type=e.getValue();if(dead.contains(e.getKey()))continue;
            boolean watch=type==1&&policeIndex++%2==Math.floorMod(shift,2);
            int cSlot=type==2?constabIndex++:0;
            if(!(l.getEntity(e.getKey()) instanceof MilitarySoldier m)||!healthy(m)||m.isPassenger()
                    ||DistrictTerritory.assigned(MilitaryCampaignData.get(l),m.getUUID()))continue;
            boolean call=w.stage>=type;
            m.getPersistentData().putBoolean(SERVICE,call);
            if(call)activate(w,m.getUUID());
            BlockPos post=w.market==null?w.center:w.market;
            String task="standby";
            if(call&&type==1){
                post=lastCall==null?w.center:lastCall;task="respond";
                for(var civ:near)if(civ instanceof CityResident r&&healthy(r)&&r.distanceToSqr(m)<=16*16&&m.hasLineOfSight(r)&&(r.alarmed(l.getGameTime())||w.stage>=2)){
                    r.getPersistentData().putLong("CivicEscortUntil",l.getGameTime()+200);
                }
                if(lastCall!=null)for(var ally:near)if(ally instanceof MilitarySoldier s&&s!=m&&!s.isPassenger()&&!s.isTrafficCrew()&&healthy(s)&&s.equipped()&&s.getTarget()==null&&s.distanceToSqr(m)<=24*24&&m.hasLineOfSight(s)){
                    s.holdDistrictSlot(lastCall,false);
                }
                if(w.stage>=2&&w.shelter!=null){post=w.shelter;task="guide";}
            }else if(call&&type==2&&w.cordon!=null){
                if(cSlot==0){post=w.cordon.south();task="inspect";}
                else{
                    BlockPos keyPoint=w.shelter!=null?w.shelter:w.market!=null?w.market:w.cordon;
                    post=lastCall!=null&&lastCall.distSqr(keyPoint)<=24*24?lastCall:keyPoint.south();
                    task=lastCall!=null&&lastCall.distSqr(keyPoint)<=24*24?"suppress":"guard_point";
                }
            }else if(call&&type>=4){
                post=w.base==null?w.center:w.base;task="garrison";
                var policy=type==5?watchPost:regular;
                if(policy==TheaterArmy.Policy.CLEAR&&lastCall!=null){post=lastCall;task="respond";}
                if(policy==TheaterArmy.Policy.RELIEF&&w.shelter!=null){post=w.shelter;task="guide";}
            }
            else if(watch){post=(w.elapsed/240%2==0||depot==null)?post:depot;task="patrol";}
            else if(depot!=null)post=depot;
            var posting=m.getPersistentData().getCompound(TheaterCommand.POSTING);
            int grade=posting.getInt("grade");
            var label=type>=4&&posting.hasUUID("army")&&grade>=0&&grade<TheaterArmy.Grade.values().length
                    ?Component.translatable(TheaterArmy.Grade.values()[grade].key(type==5)):CrisisDistrict.label(type);
            m.setCustomName(label.copy().append(" · ").append(name(task)));m.setCustomNameVisible(true);
            if(m.getTarget()==null)m.holdDistrictSlot(post.south(),false);
            else if(call&&type==5&&w.stage>=5&&w.observedThreats>=3&&m.tacticsAvailable()&&m.validTarget(m.getTarget())&&m.hasLineOfSight(m.getTarget()))
                com.codex.blacklight.military.aircraft.HelicopterSupport.request(m);
        }
    }
    private TheaterArmy.Policy commandPost(ServerLevel level,CrisisDistrict.Ward ward,int service){
        if(!CrisisDistrict.lab(level.dimension())||ward.stage<service||ward.base==null||!MilitaryCampaignConfig.ENABLED.get())
            return TheaterArmy.Policy.AUTO;
        var personnel=officers.entrySet().stream().filter(e->e.getValue()==service&&!dead.contains(e.getKey()))
                .map(Map.Entry::getKey).toList();
        if(personnel.isEmpty())return TheaterArmy.Policy.AUTO;
        boolean watch=service==5;
        var data=MilitaryCampaignData.get(level);
        var id=postId(level,ward.base,service);
        if(!data.roomForPost(id))return TheaterArmy.Policy.AUTO;
        var post=data.crisisPosts.computeIfAbsent(id,k->new DistrictCampaign.Post(k,ward.base,watch));
        if(data.occupied(post.box))return TheaterArmy.Policy.HOLD;
        post.guards.addAll(personnel);post.lost.addAll(post.guards.stream().filter(dead::contains).toList());
        post.stock=DistrictOperations.stock(DistrictOperations.box(level,ward.base));
        TheaterCommand.prepare(level,data,post);
        var army=data.theaters.get(watch);
        data.setDirty();
        var order=TheaterCommand.standingOrder(level,army,army.fronts.get(id),watch);
        if(order!=TheaterArmy.Policy.AUTO)return order;
        return watch&&lastCall!=null?TheaterArmy.Policy.CLEAR:TheaterArmy.Policy.HOLD;
    }
    private static UUID postId(ServerLevel l,BlockPos base,int service){
        return UUID.nameUUIDFromBytes((l.dimension().location()+"/"+base.asLong()+"/"+service).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    private void activate(CrisisDistrict.Ward w,UUID id){if(called.add(id))w.issued++;}
    private long activeLegacyMilitia(){
        return officers.entrySet().stream().filter(e->e.getValue()==3&&!dead.contains(e.getKey())).count();
    }
    private boolean openHours(ServerLevel l,CrisisDistrict.Ward w){
        long hour=Math.floorMod(l.getDayTime(),24000L);return w.stage<3&&hour<(w.stage>=2?9500:12500);
    }
    boolean isOpen(ServerLevel l,CrisisDistrict.Ward w){
        if(w.market==null||!openHours(l,w)||residents.isEmpty())return false;
        return l.getEntity(residents.getFirst()) instanceof CityResident seller&&localResident(seller)&&w.market.closerToCenterThan(seller.position(),4);
    }
    boolean atDepot(ServerLevel l){
        return depot!=null&&residents.size()>2&&l.getEntity(residents.get(2)) instanceof CityResident baker
                &&healthy(baker)&&depot.closerToCenterThan(baker.position(),4);
    }
    BlockPos depot(){return depot;}
    boolean inspector(ServerLevel l,CrisisDistrict.Ward w){
        if(w.cordon==null)return false;
        for(var e:officers.entrySet())if(e.getValue()==2&&!dead.contains(e.getKey())&&l.getEntity(e.getKey()) instanceof MilitarySoldier m&&onCall(m)&&w.cordon.closerToCenterThan(m.position(),7)&&m.tacticsAvailable())return true;
        return false;
    }
    // Street crossing oriented along the road's travel axis (Z for north-south streets, X for east-west avenues).
    static boolean crosses(BlockPos gate,Vec3 from,Vec3 to){return crosses(gate,Direction.Axis.Z,from,to);}
    static boolean crosses(BlockPos gate,Direction.Axis axis,Vec3 from,Vec3 to){
        if(gate==null||Math.abs(from.y-gate.getY())>4)return false;
        if(axis==Direction.Axis.X){
            double line=gate.getX()+2.5,start=from.x-line,end=to.x-line;
            if((start<0)==(end<0)||from.x==to.x)return false;
            double z=from.z+(to.z-from.z)*(-start/(to.x-from.x));
            return Math.abs(z-gate.getZ()-.5)<=5;
        }
        double line=gate.getZ()+2.5,start=from.z-line,end=to.z-line;
        if((start<0)==(end<0)||from.z==to.z)return false;
        double x=from.x+(to.x-from.x)*(-start/(to.z-from.z));
        return Math.abs(x-gate.getX()-.5)<=5;
    }
    private boolean inspect(ServerLevel l,CrisisDistrict.Ward w,Entity actor,boolean supply){
        var tag=actor.getPersistentData();long now=l.getGameTime();
        boolean curfew=Math.floorMod(l.getDayTime(),24000L)>=12500;
        if((!supply&&(w.stage>=3||curfew))||!inspector(l,w)){
            tag.remove("CivicQueueAt");tag.remove("CivicClearanceAt");return false;
        }
        if(tag.contains("CivicClearanceAt")&&tag.getLong("CivicClearanceAt")==w.center.asLong()&&tag.getLong("CivicClearanceEnd")>=now)return true;
        if(!tag.contains("CivicQueueAt")||tag.getLong("CivicQueueAt")!=w.center.asLong()||now-tag.getLong("CivicQueueStart")>200){
            tag.putLong("CivicQueueAt",w.center.asLong());tag.putLong("CivicQueueStart",now);return false;
        }
        if(now-tag.getLong("CivicQueueStart")<40)return false;
        tag.remove("CivicQueueAt");tag.putLong("CivicClearanceAt",w.center.asLong());tag.putLong("CivicClearanceEnd",now+100);passed++;
        CrisisDistrict.get(l).setDirty();return true;
    }
    static boolean mayDrive(MilitaryVehicle vehicle,Vec3 from,Vec3 to){
        if(!(vehicle.level() instanceof ServerLevel l)||!CrisisDistrict.lab(l.dimension()))return true;
        var w=CrisisDistrict.get(l).crossing(from,to);if(w==null)return true;
        var driver=vehicle.occupant(VehicleDefinition.Job.DRIVER);
        boolean convoy=MilitaryCampaignData.get(l).lines.stream().anyMatch(c->vehicle.getUUID().equals(c.truck)&&driver!=null&&driver.getUUID().equals(c.driver)&&!c.destroyed&&(c.cargo>0||c.returning));
        boolean supply=convoy||driver!=null&&(CrisisDistrict.get(l).freight.carrier(vehicle.getUUID(),driver.getUUID())||vehicle.fieldEquipment()==com.codex.blacklight.military.vehicle.FieldEquipment.KITCHEN&&vehicle.serviceStock()>0);
        boolean ok=w.street.inspect(l,w,vehicle,supply);
        if(!ok&&driver instanceof ServerPlayer p&&l.getGameTime()%10==0)p.displayClientMessage(name(w.stage>=3&&!supply?"divert":"wait"),true);
        return ok;
    }
    private boolean official(CityResident person){
        return volunteers.contains(person.getUUID())||person.getPersistentData().getInt(CARGO)>0&&person.getOffhandItem().is(Items.BREAD);
    }
    boolean mayWalk(ServerLevel l,CrisisDistrict.Ward w,CityResident person){
        return inspect(l,w,person,official(person));
    }
    BlockPos path(ServerLevel l,CrisisDistrict.Ward w,CityResident person,BlockPos goal){
        boolean supply=official(person);
        var tag=person.getPersistentData();
        long center=w.center.asLong();
        int direction=tag.getInt("CivicDetourDirection");
        if(tag.contains("CivicDetour")&&tag.getLong("CivicDetour")==center&&direction!=0&&w.cordon!=null){
            if(cordonAxis==Direction.Axis.X){
                double line=w.cordon.getX()+2.5;
                if(w.stage<2||supply||(person.getX()-line)*direction>=1||(goal.getX()+.5-line)*direction<=0){
                    tag.remove("CivicDetourDirection");
                }else{
                    int z=tag.getInt("CivicDetourX");
                    int x=Math.abs(person.getZ()-z-.5)<2?w.cordon.getX()+2+6*direction:w.cordon.getX()+2-3*direction;
                    return new BlockPos(x,w.cordon.getY(),z);
                }
            }else{
                double line=w.cordon.getZ()+2.5;
                if(w.stage<2||supply||(person.getZ()-line)*direction>=1||(goal.getZ()+.5-line)*direction<=0){
                    tag.remove("CivicDetourDirection");
                }else{
                    int x=tag.getInt("CivicDetourX");
                    int z=Math.abs(person.getX()-x-.5)<2?w.cordon.getZ()+2+6*direction:w.cordon.getZ()+2-3*direction;
                    return new BlockPos(x,w.cordon.getY(),z);
                }
            }
        }
        if(w.stage<2||!crosses(w.cordon,cordonAxis,person.position(),goal.getBottomCenter()))return goal;
        if(supply||w.stage==2&&Math.floorMod(l.getDayTime(),24000L)<12500){
            if(w.cordon.closerToCenterThan(person.position(),7))return inspect(l,w,person,supply)?goal:person.blockPosition();
            if(cordonAxis==Direction.Axis.X)return w.cordon.offset(person.getX()<w.cordon.getX()+2.5?-1:5,0,0);
            return w.cordon.offset(0,0,person.getZ()<w.cordon.getZ()+2.5?-1:5);
        }
        if(cordonAxis==Direction.Axis.X){
            int side=person.getZ()<w.cordon.getZ()+.5?-1:1;
            int z=w.cordon.getZ()+9*side;
            direction=person.getX()<w.cordon.getX()+2.5?1:-1;
            tag.putLong("CivicDetour",center);tag.putInt("CivicDetourDirection",direction);tag.putInt("CivicDetourX",z);
            turnedBack++;CrisisDistrict.get(l).setDirty();
            return new BlockPos(w.cordon.getX()+2-3*direction,w.cordon.getY(),z);
        }
        int side=person.getX()<w.cordon.getX()+.5?-1:1;
        int x=w.cordon.getX()+9*side;
        direction=person.getZ()<w.cordon.getZ()+2.5?1:-1;
        tag.putLong("CivicDetour",center);tag.putInt("CivicDetourDirection",direction);tag.putInt("CivicDetourX",x);
        turnedBack++;CrisisDistrict.get(l).setDirty();
        return new BlockPos(x,w.cordon.getY(),w.cordon.getZ()+2-3*direction);
    }
    private void title(CityResident r,String key){
        Component text=name(key);if(!text.equals(r.getCustomName()))r.setCustomName(text);
    }
    boolean routine(ServerLevel l,CrisisDistrict.Ward w,CityResident r,boolean alarm){
        int slot=residents.indexOf(r.getUUID());if(slot<0||w.market==null)return false;
        if(volunteers.contains(r.getUUID())){
            title(r,"volunteer");var refuge=w.shelter==null?w.market:w.shelter;
            int vIdx=0;for(var vid:volunteers){if(vid.equals(r.getUUID()))break;vIdx++;}
            var group=l.getEntitiesOfClass(CityResident.class,r.getBoundingBox().inflate(8),p->healthy(p)&&!volunteers.contains(p.getUUID())&&residents.contains(p.getUUID()));
            for(var p:group)if(r.hasLineOfSight(p)){
                p.getPersistentData().putLong("CivicEscortUntil",l.getGameTime()+200);
                if(w.shelter!=null&&p.getHealth()<p.getMaxHealth()&&w.shelter.closerToCenterThan(p.position(),6))p.heal(1.0F);
            }
            if(vIdx>=1&&w.stage>=3&&w.shelter!=null&&w.market!=null){
                var mBox=DistrictOperations.box(l,w.market);var sBox=DistrictOperations.box(l,w.shelter);
                var tag=r.getPersistentData();var parcel=r.getOffhandItem();
                int carrying=tag.contains("MilitiaRation")&&parcel.is(Items.BREAD)?parcel.getCount():0;
                if(carrying>0){
                    r.walk(CityResident.Activity.WORK,w.shelter.south(),1.05);
                    if(w.shelter.closerToCenterThan(r.position(),3.5)&&sBox!=null){
                        int moved=DistrictOperations.transfer(sBox,carrying,true);
                        parcel.shrink(moved);tag.putInt("MilitiaRation",carrying-moved);
                        if(carrying-moved<=0)tag.remove("MilitiaRation");
                    }
                    return true;
                }else if(parcel.isEmpty()&&mBox!=null&&sBox!=null&&DistrictOperations.stock(sBox)<6&&DistrictOperations.stock(mBox)>10){
                    r.walk(CityResident.Activity.WORK,w.market.south(),1.05);
                    if(w.market.closerToCenterThan(r.position(),3.5)){
                        int taken=DistrictOperations.transfer(mBox,2,false);
                        if(taken>0){r.setItemSlot(EquipmentSlot.OFFHAND,new ItemStack(Items.BREAD,taken));r.setDropChance(EquipmentSlot.OFFHAND,1);tag.putInt("MilitiaRation",taken);}
                    }
                    return true;
                }
            }
            r.walk(CityResident.Activity.EVACUATE,(group.isEmpty()&&w.elapsed/240%2==0?w.market:refuge).south(2),1);return true;
        }
        boolean open=openHours(l,w);
        title(r,slot==0?"vendor":slot==1?"carrier":slot==2?"baker":slot==3?"carer":"neighbor");
        if(slot==1&&depot!=null){
            var to=w.stage>=3?w.shelter:w.market;
            if(to!=null&&(open||w.stage>=2)&&(!alarm||w.stage>=3)){
                var tag=r.getPersistentData();var parcel=r.getOffhandItem();
                int carrying=tag.contains(CARGO)&&parcel.is(Items.BREAD)?parcel.getCount():0;
                if(carrying==0&&!parcel.isEmpty())return false;
                var goal=carrying==0?depot:to;
                if(carrying==0&&DistrictOperations.stock(DistrictOperations.box(l,to))>=28){r.walk(CityResident.Activity.WORK,depot.south(),.9);return true;}
                r.walk(CityResident.Activity.WORK,goal.south(),1);
                boolean reception=w.stage>=3||isOpen(l,w);
                if(goal.closerToCenterThan(r.position(),3.5)){
                    if(carrying==0){
                        int n=DistrictOperations.transfer(DistrictOperations.box(l,depot),4,false);
                        if(n>0){r.setItemSlot(EquipmentSlot.OFFHAND,new ItemStack(Items.BREAD,n));r.setDropChance(EquipmentSlot.OFFHAND,1);tag.putInt(CARGO,n);}
                    }else if(reception){
                        int n=DistrictOperations.transfer(DistrictOperations.box(l,to),carrying,true);
                        parcel.shrink(n);tag.putInt(CARGO,carrying-n);delivered+=n;CrisisDistrict.get(l).setDirty();
                    }
                }
                return true;
            }
        }
        if(w.stage>=3||alarm||r.getPersistentData().getLong("CivicEscortUntil")>l.getGameTime()){
            var goal=w.shelter==null?r.residence():w.shelter;
            if(r.hungry()&&goal.equals(w.shelter)&&goal.closerToCenterThan(r.position(),3.5)&&DistrictOperations.transfer(DistrictOperations.box(l,goal),1,false)==1)r.feed();
            r.walk(CityResident.Activity.SHELTER,goal.south(),1);return true;
        }
        if(!open){r.walk(CityResident.Activity.HOME,r.residence(),.9);return true;}
        if(slot==0){r.walk(CityResident.Activity.WORK,w.market.south(),1);}
        else if(slot==2&&depot!=null){
            r.walk(CityResident.Activity.WORK,depot.south(),1);
            var geo=FutianDistricts.at(depot);
            int restockTarget=geo!=null&&geo.supplyHub()?14:10;
            if(depot.closerToCenterThan(r.position(),3.5)&&DistrictOperations.stock(DistrictOperations.box(l,depot))<restockTarget)DistrictOperations.bake(l,depot);
        }else if(r.hungry()){r.walk(CityResident.Activity.QUEUE,w.market.south(2),1);}
        else if(UrbanDrivingLogic.shouldSeekRainShelter(l.isRaining(),alarm,w.stage)){
            // Non-essential citizens (slot >= 3) hurry toward home or covered market awning when it rains
            BlockPos cover=r.residence().distSqr(r.blockPosition())<=w.market.distSqr(r.blockPosition())?r.residence():w.market.south();
            r.walk(CityResident.Activity.HOME,cover,1.12);
        }
        else if(Math.floorMod(l.getDayTime(),24000L)<9500){r.walk(CityResident.Activity.WORK,(slot%2==0&&depot!=null?depot:w.market).offset(slot%3-1,0,3),.95);}
        else{
            r.walk(CityResident.Activity.MEET,w.market.south(3),.9);
            // Plaza social interaction: nearby calm residents face each other naturally during daytime/evening meetups
            for(var peer:l.getEntitiesOfClass(CityResident.class,r.getBoundingBox().inflate(4.5),p->p!=r&&healthy(p)&&!p.alarmed(l.getGameTime()))){
                r.getLookControl().setLookAt(peer,18.0F,18.0F);
                break;
            }
        }
        if(r.hungry()&&isOpen(l,w)&&w.market.closerToCenterThan(r.position(),3.5)&&DistrictOperations.transfer(DistrictOperations.box(l,w.market),1,false)==1)r.feed();
        return true;
    }
    void signage(ServerLevel l,CrisisDistrict.Ward w){
        if(w.market!=null)sign(l,w.market,isOpen(l,w)?"open":"closed");
        if(w.cordon==null)return;
        var at=cordonAxis==Direction.Axis.X?w.cordon.east(2).south(3):w.cordon.east(3).south(2);
        if(w.stage>=2&&!ownsBar&&l.isPositionEntityTicking(at)&&l.isEmptyBlock(at)&&l.getBlockState(at.below()).isFaceSturdy(l,at.below(),Direction.UP)){
            var gate=Blocks.ACACIA_FENCE_GATE.defaultBlockState();
            if(cordonAxis==Direction.Axis.X)gate=gate.setValue(net.minecraft.world.level.block.FenceGateBlock.FACING,Direction.EAST);
            ownsBar=l.setBlockAndUpdate(at,gate);
        }else if(w.stage<2&&ownsBar&&l.isPositionEntityTicking(at)){
            if(l.getBlockState(at).is(Blocks.ACACIA_FENCE_GATE))l.removeBlock(at,false);ownsBar=false;
        }
        sign(l,w.cordon,w.stage<2?"road_open":w.stage>=3?"supplies_only":"inspection");
    }
    private static void sign(ServerLevel l,BlockPos post,String key){
        if(!l.hasChunkAt(post.north()))return;
        if(l.getBlockEntity(post.north()) instanceof SignBlockEntity sign){
            Component message=name(key);var text=sign.getFrontText();
            if(!text.getMessage(2,false).equals(message)){var changed=text.setMessage(2,message);sign.setText(changed,true);sign.setText(changed,false);}
        }
    }
    void report(ServerPlayer player,CrisisDistrict.Ward w){
        var l=player.serverLevel();int present=0,unreported=0,active=0;
        var d=MilitaryCampaignData.get(l);if(w.base!=null&&w.stage>=4&&!d.crisisPosts.containsKey(postId(l,w.base,w.stage==5?5:4))&&d.crisisPosts.size()>=64)
            player.sendSystemMessage(Component.translatable("street.blacklight.post_full",d.retiredPosts.size()));
        for(var id:officers.keySet())if(!dead.contains(id)){if(l.getEntity(id) instanceof MilitarySoldier m&&m.isAlive()){present++;if(onCall(m))active++;}else unreported++;}
        player.sendSystemMessage(Component.translatable("street.blacklight.report",name(isOpen(l,w)?"open":"closed"),present,active,unreported,volunteers.size(),dead.size(),delivered,passed,turnedBack));
    }
    CompoundTag save(){
        var n=new CompoundTag();putIds(n,"residents",residents);putIds(n,"dead",dead);putIds(n,"called",called);putIds(n,"volunteers",volunteers);
        putIds(n,"moved",moved);
        var staff=new CompoundTag();officers.forEach((id,kind)->staff.putInt(id.toString(),kind));n.put("staff",staff);
        n.putIntArray("inherited",inherited);if(depot!=null)n.putLong("depot",depot.asLong());if(lastCall!=null)n.putLong("call",lastCall.asLong());
        n.putString("cordonAxis",cordonAxis.getName());
        n.putBoolean("ownsBar",ownsBar);n.putLong("passed",passed);n.putLong("turned",turnedBack);n.putLong("delivered",delivered);return n;
    }
    private static void putIds(CompoundTag n,String key,Collection<UUID> ids){var list=new ListTag();for(var id:ids)list.add(NbtUtils.createUUID(id));n.put(key,list);}
    private static void ids(CompoundTag n,String key,Collection<UUID> target){for(var t:n.getList(key,Tag.TAG_INT_ARRAY))target.add(NbtUtils.loadUUID(t));}
    void load(CompoundTag n,int oldIssued){
        ids(n,"residents",residents);ids(n,"dead",dead);ids(n,"called",called);ids(n,"volunteers",volunteers);
        ids(n,"moved",moved);
        var staff=n.getCompound("staff");for(var id:staff.getAllKeys())officers.put(UUID.fromString(id),staff.getInt(id));
        var old=n.getIntArray("inherited");for(int i=1;i<=5;i++)inherited[i]=old.length==6?old[i]:Math.clamp(oldIssued-(i-1)*2,0,2);
        if(n.contains("depot"))depot=BlockPos.of(n.getLong("depot"));if(n.contains("call"))lastCall=BlockPos.of(n.getLong("call"));
        cordonAxis="x".equalsIgnoreCase(n.getString("cordonAxis"))?Direction.Axis.X:Direction.Axis.Z;
        passed=n.getLong("passed");turnedBack=n.getLong("turned");delivered=n.getLong("delivered");ownsBar=n.getBoolean("ownsBar");
    }
}
