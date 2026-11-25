package com.codex.blacklight.city;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;

/** The origin ward owns a single aid request shared by all players in the story. */
final class CrisisRelief {
    static final int PORTIONS=4;
    BlockPos supplier;
    long waybill;
    int waiting;
    boolean arrived, received, finished;
    BlockPos finalWard;
    int ending;
    java.util.List<BlockPos> incidentSites=java.util.List.of();
    int visits, reopened, sheltered, lost;

    private static Component text(String key,Object...args){
        return Component.translatable("crisis.blacklight.relief."+key,args);
    }
    Component objective(CrisisDistrict.Ward home){
        if(ending==4)return text("city_complete",reopened,sheltered,lost);
        if(ending!=0)return text(ending==1?"resolved":ending==2?"evacuated":"lost");
        if(finished){
            var at=finalWard==null?home.center:finalWard;
            if(incidentSites.size()>1)return text("city_check",visits+1,incidentSites.size(),at.getX(),at.getZ());
            return text("last_check",at.getX(),at.getZ());
        }
        if(supplier==null)return text("find_road");
        if(waybill==0)return text("supplier",supplier.getX(),supplier.getZ(),PORTIONS);
        if(!received)return text(arrived?"unload":"transit",waybill,home.center.getX(),home.center.getZ());
        var at=reception(home);
        return at==null?text("await_site"):text("meet",at.getX(),at.getZ());
    }
    static BlockPos reception(CrisisDistrict.Ward home){return home.stage>=3?home.shelter:home.market;}

    void step(ServerLevel level,CrisisDistrict district,CrisisDistrict.Ward home){
        boolean sandbox=level.dimension()==CrisisDistrict.SANDBOX;
        if(!home.reported&&!home.aidRequested||ending!=0)return;
        if(!finished&&home.street.residentsLost()&&home.civilians>=8&&(sandbox||playerAt(level,home.center))){
            ending=3;announce(level,home);return;
        }
        if(finished){finishResponse(level,district,home);return;}
        if(sandbox&&waybill==0&&district.freight.demand(home)<=0){
            // A confirmed incident can resolve locally without first requiring a food quest.
            if(home.assessedAt>=0&&home.observedThreats==0&&home.stage<=1&&home.street.isOpen(level,home)){
                finished=true;finishResponse(level,district,home);
            }
            return;
        }
        var assigned=supplier==null?null:district.known(supplier);
        if(waybill==0&&assigned!=null&&(assigned.stage>=2||assigned.street.vendorLost()))supplier=null;
        if(supplier==null){
            supplier=district.aidSource(home);
            if(supplier==null)return;
            announce(level,home);
        }
        var source=district.known(supplier);
        if(waybill==0&&source!=null&&source.market!=null&&level.isPositionEntityTicking(source.market)
                &&(sandbox||playerAt(level,source.market))&&source.street.isOpen(level,source)){
            if(district.freight.requestRelief(level,source,home)!=0)announce(level,home);
        }
        var at=reception(home);
        if(received&&at!=null&&level.isPositionEntityTicking(at)&&(sandbox||playerAt(level,at))
                &&!level.getEntitiesOfClass(CityResident.class,new AABB(at).inflate(5),home.street::localResident).isEmpty()){
            finished=true;announce(level,home);
        }
    }
    private void finishResponse(ServerLevel level,CrisisDistrict district,CrisisDistrict.Ward home){
        long now=level.getGameTime();
        if(finalWard==null){
            incidentSites=level.dimension()==CrisisDistrict.SANDBOX?java.util.List.of(home.center):district.reportedSites(now);
            if(incidentSites.isEmpty())incidentSites=java.util.List.of(home.center);
            finalWard=incidentSites.getFirst();
            announce(level,home);
        }
        var ward=district.known(finalWard);
        if(ward==null||ward.assessedAt<0||now-ward.assessedAt>200)return;
        int outcome=0;
        boolean local=level.dimension()==CrisisDistrict.SANDBOX;
        if(ward.stage<=1&&ward.observedThreats==0&&ward.market!=null&&(local||playerAt(level,ward.market))
                &&ward.street.isOpen(level,ward))outcome=1;
        if(ward.stage>=3&&ward.shelter!=null&&(local||playerAt(level,ward.shelter))){
            var present=level.getEntitiesOfClass(CityResident.class,new AABB(ward.shelter).inflate(6),ward.street::localResident);
            if(present.stream().anyMatch(ward.street::onCall)&&present.stream().anyMatch(r->!ward.street.onCall(r))
                    &&DistrictOperations.stock(DistrictOperations.box(level,ward.shelter))>0)outcome=2;
        }
        if(ward.civilians>=8&&ward.street.residentsLost()&&(local||playerAt(level,ward.center)))outcome=3;
        if(outcome==0)return;
        if(outcome==1)reopened++;else if(outcome==2)sheltered++;else lost++;
        visits++;
        if(visits<incidentSites.size())finalWard=incidentSites.get(visits);
        else ending=incidentSites.size()>1?4:outcome;
        announce(level,home);
    }
    private static boolean playerAt(ServerLevel level,BlockPos at){
        return level.players().stream().anyMatch(p->p.isAlive()&&!p.isSpectator()&&at.closerToCenterThan(p.position(),9));
    }
    void announce(ServerLevel level,CrisisDistrict.Ward home){
        for(ServerPlayer player:level.players())if(level.dimension()!=CrisisDistrict.SANDBOX||CrisisDistrict.sector(player.blockPosition())==CrisisDistrict.sector(home.center))player.sendSystemMessage(objective(home));
    }
    void save(CompoundTag tag){
        if(supplier!=null)tag.putLong("supplier",supplier.asLong());
        tag.putLong("waybill",waybill);tag.putInt("waiting",waiting);
        tag.putBoolean("arrived",arrived);tag.putBoolean("received",received);tag.putBoolean("finished",finished);
        if(finalWard!=null)tag.putLong("finalWard",finalWard.asLong());
        if(ending!=0)tag.putInt("ending",ending);
        if(!incidentSites.isEmpty())tag.putLongArray("sites",incidentSites.stream().mapToLong(BlockPos::asLong).toArray());
        tag.putIntArray("outcomes",new int[]{reopened,sheltered,lost});
    }
    void load(CompoundTag tag){
        supplier=tag.contains("supplier")?BlockPos.of(tag.getLong("supplier")):null;
        waybill=tag.getLong("waybill");waiting=tag.getInt("waiting");
        arrived=tag.getBoolean("arrived");received=tag.getBoolean("received");finished=tag.getBoolean("finished");
        finalWard=tag.contains("finalWard")?BlockPos.of(tag.getLong("finalWard")):null;ending=tag.getInt("ending");
        incidentSites=java.util.Arrays.stream(tag.getLongArray("sites")).mapToObj(BlockPos::of).toList();
        var outcomes=tag.getIntArray("outcomes");
        if(outcomes.length==3){reopened=outcomes[0];sheltered=outcomes[1];lost=outcomes[2];visits=reopened+sheltered+lost;}
    }
}
