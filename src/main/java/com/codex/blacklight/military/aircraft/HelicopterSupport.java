package com.codex.blacklight.military.aircraft;

import com.codex.blacklight.entity.*;
import com.codex.blacklight.military.MilitaryFaction;
import com.codex.blacklight.registry.ModEntities;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** One transport per local call; six-person source waves use loaded-space and local population budgets. */
public final class HelicopterSupport {
    public static boolean request(MilitarySoldier caller){
        if(!(caller.level() instanceof ServerLevel level)||caller.faction()!=MilitaryFaction.BLACKWATCH||!caller.tacticsAvailable())return false;
        var target=caller.getTarget();
        boolean observed=target!=null && caller.validTarget(target) && caller.hasLineOfSight(target);
        return request(caller,observed?target.position():caller.position(),observed?target:null);
    }
    public static boolean request(MilitaryUav scanner,net.minecraft.world.entity.LivingEntity target){
        if(scanner==null||!scanner.confirmedForSupport(target))return false;
        return request(scanner,target.position(),target);
    }
    public static boolean requestAt(ServerLevel level,net.minecraft.world.entity.Entity caller,Vec3 reference,net.minecraft.world.entity.LivingEntity observed){
        if(level==null||caller==null||caller.level()!=level||reference==null)return false;
        return request(caller,reference,observed);
    }
    public static UUID lastCraft(net.minecraft.world.entity.Entity caller){
        if(caller==null)return null;
        var tag=caller.getPersistentData();
        return tag.hasUUID("AirSupportCraft")?tag.getUUID("AirSupportCraft"):null;
    }
    public static String lastResult(net.minecraft.world.entity.Entity caller){
        return caller==null?"":caller.getPersistentData().getString("AirSupportLastResult");
    }
    private static boolean request(net.minecraft.world.entity.Entity caller,Vec3 reference,net.minecraft.world.entity.LivingEntity observed){
        if(!(caller.level() instanceof ServerLevel level))return false;
        long now=level.getGameTime();var tag=caller.getPersistentData();
        if(tag.getLong("AirSupportReady")>now)return false;
        tag.putLong("AirSupportReady",now+200);tag.putString("AirSupportLastResult","local_budget");
        var airBox=new net.minecraft.world.phys.AABB(reference,reference).inflate(96);
        var troopBox=new net.minecraft.world.phys.AABB(reference,reference).inflate(64);
        if(!level.getEntitiesOfClass(BlackwatchHelicopter.class,caller.getBoundingBox().inflate(96),
                        h->h.phase()!=BlackwatchHelicopter.Phase.IDLE&&h.phase()!=BlackwatchHelicopter.Phase.REARM).isEmpty()
                ||!level.getEntitiesOfClass(BlackwatchHelicopter.class,airBox,
                        h->h.phase()!=BlackwatchHelicopter.Phase.IDLE&&h.phase()!=BlackwatchHelicopter.Phase.REARM).isEmpty()
                ||level.getEntitiesOfClass(MilitarySoldier.class,caller.getBoundingBox().inflate(64),s->!s.isTrafficCrew()).size()>16
                ||level.getEntitiesOfClass(MilitarySoldier.class,troopBox,s->!s.isTrafficCrew()).size()>16)return false;
        // Verify real operational airbase & ordnance availability when a theater logistics network is active
        String homeBaseId = "";
        Vec3 homeBaseVec = null;
        boolean futian = level.dimension().equals(com.codex.blacklight.city.CityTravel.CITY)
                && com.codex.blacklight.city.CitySystem.futian(level);
        var ledger = futian
                ? com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.get(level)
                : com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.getIfPresent(level);
        if (ledger != null && ledger.hasNodes()) {
            ledger.syncStrategicStates(level);
            var dispatchBase = ledger.findDispatchAirbase(BlockPos.containing(reference),
                    AirDiversionPolicy.AirframeClass.HELICOPTER, true);
            if (dispatchBase == null) {
                var anyBase = ledger.findDispatchAirbase(BlockPos.containing(reference),
                        AirDiversionPolicy.AirframeClass.HELICOPTER, false);
                tag.putString("AirSupportLastResult", anyBase == null ? "no_operational_airbase" : "no_air_ordnance");
                return false;
            }
            homeBaseId = dispatchBase.id;
            homeBaseVec = Vec3.atBottomCenterOf(dispatchBase.pos.above(1));
        }
        var helicopter=ModEntities.BLACKWATCH_HELICOPTER.get().create(level);if(helicopter==null)return false;
        Vec3 landing=helicopter.deployment().findSite(reference);
        if(landing==null && observed!=null && caller instanceof MilitarySoldier)landing=helicopter.deployment().findSite(caller.position());
        if(landing==null){tag.putString("AirSupportLastResult","no_supported_rappel_site");return false;}
        Vec3 origin=null;
        // Prefer ingress angle coming from the real dispatching airbase/carrier when known
        double preferredAngle = homeBaseVec != null
                ? Math.atan2(homeBaseVec.z - landing.z, homeBaseVec.x - landing.x)
                : 0.0;
        for(int distance:new int[]{40,32,24}){
            for(int direction=0;direction<8;direction++){
                double angle=preferredAngle + direction*Math.PI/4;
                Vec3 candidate=landing.add(Math.cos(angle)*distance,20,Math.sin(angle)*distance);
                if(level.isPositionEntityTicking(BlockPos.containing(candidate))&&helicopter.clearAt(candidate,0)){origin=candidate;break;}
            }
            if(origin!=null)break;
        }
        if(origin==null){tag.putString("AirSupportLastResult","no_loaded_ingress");return false;}
        // Atomically debit sortie ordnance ONLY AFTER all flight/rappel/ingress preconditions pass!
        int[] granted = new int[3];
        boolean debitedLedger = false;
        boolean conserving = false;
        if (ledger != null && !homeBaseId.isEmpty()) {
            var baseNode = ledger.node(homeBaseId);
            conserving = baseNode != null && baseNode.isConservingAmmo();
            int req30 = conserving ? 120 : 240;
            int reqHf = conserving ? 4 : 8;
            int req70 = conserving ? 70 : 150;
            ledger.rearmHelicopterFromNode(homeBaseId, req30, reqHf, req70, granted);
            if (granted[0] < 30 && granted[1] < 1 && granted[2] < 8) {
                refundGranted(ledger, homeBaseId, granted);
                tag.putString("AirSupportLastResult", "no_air_ordnance");
                return false;
            }
            debitedLedger = true;
            helicopter.combat().setFiniteStores(granted[0], granted[1], granted[2]);
        }
        helicopter.setPos(origin);
        if(!helicopter.deployRappellingTo(landing)){
            if(debitedLedger)refundGranted(ledger,homeBaseId,granted);
            return false;
        }
        if(!homeBaseId.isEmpty()){
            helicopter.assignHomeBase(homeBaseId, homeBaseVec);
        }
        if(!level.addFreshEntity(helicopter)){
            if(debitedLedger)refundGranted(ledger,homeBaseId,granted);
            return false;
        }
        var created=new ArrayList<MilitarySoldier>();
        for(int slot=0;slot<2;slot++){
            var soldier=ModEntities.BLACKWATCH_SOLDIER.get().create(level);
            if(soldier==null){rollback(helicopter,created,debitedLedger?ledger:null,homeBaseId,granted);return false;}
            soldier.setPos(origin);soldier.getPersistentData().putBoolean("BlacklightAmbientSoldier",true);soldier.setAutomaticUnitJoin(false);
            soldier.issueCrewKit("air-support:"+helicopter.getUUID()+":"+slot);
            soldier.getPersistentData().putBoolean("HelicopterTroop",false);
            // Native passengers receive their own bounded inventory and cannot act while riding.
            if(!level.addFreshEntity(soldier)){soldier.discard();rollback(helicopter,created,debitedLedger?ledger:null,homeBaseId,granted);return false;}
            created.add(soldier);if(!soldier.startRiding(helicopter,true)){rollback(helicopter,created,debitedLedger?ledger:null,homeBaseId,granted);return false;}
        }
        if(caller instanceof MilitaryUav scanner){
            if(!helicopter.combat().supportScan(scanner,observed)){rollback(helicopter,created,debitedLedger?ledger:null,homeBaseId,granted);return false;}
        }else if(caller instanceof MilitarySoldier soldier){
            helicopter.combat().supportCall(soldier);
        }else if(!helicopter.combat().supportCommand(observed)){
            rollback(helicopter,created,debitedLedger?ledger:null,homeBaseId,granted);return false;
        }
        tag.putUUID("AirSupportCraft",helicopter.getUUID());tag.putLong("AirSupportReady",now+(conserving?5400:3600));tag.putString("AirSupportLastResult","dispatched");return true;
    }
    private static void refundGranted(com.codex.blacklight.military.logistics.TheaterOrdnanceLedger ledger,String baseId,int[] granted){
        if(ledger==null||baseId==null||baseId.isEmpty()||granted==null)return;
        if(granted[0]>0)ledger.refundToNode(baseId,com.codex.blacklight.military.logistics.OrdnanceType.HELI_30MM,granted[0]);
        if(granted[1]>0)ledger.refundToNode(baseId,com.codex.blacklight.military.logistics.OrdnanceType.HELI_HELLFIRE,granted[1]);
        if(granted[2]>0)ledger.refundToNode(baseId,com.codex.blacklight.military.logistics.OrdnanceType.HELI_70MM,granted[2]);
    }
    private static void rollback(BlackwatchHelicopter craft,List<MilitarySoldier> crew,
                                 com.codex.blacklight.military.logistics.TheaterOrdnanceLedger ledger,String baseId,int[] granted){
        refundGranted(ledger,baseId,granted);
        crew.forEach(MilitarySoldier::discard);craft.discard();
    }
    private HelicopterSupport(){}
}
