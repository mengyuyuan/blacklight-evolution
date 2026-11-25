package com.codex.blacklight.city;

import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.network.CityFrontView;
import com.codex.blacklight.swarm.SwarmController;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Last Bus, chapter one. Trip results belong to the route; participation belongs to each individual witness. */
public final class ConvoyChapter {
    enum Step { FIRST, REQUEST, TRACE, CHECKPOINT, RETURN, COMPLETE }
    enum Role { WITNESS, ESCORT, INTERCEPT }
    final UUID line;
    UUID truck;
    int firstTrip, baseDelivered, walking, samples, progress;
    boolean stoppedTruck, spoken;
    Step step=Step.FIRST;
    Role role=Role.WITNESS;
    BlockPos goal;
    private BlockPos lastDepot;
    private Vec3 priorTruck,priorPlayer;
    private long observedAt=Long.MIN_VALUE;

    ConvoyChapter(DistrictCampaign c){
        line=c.id;truck=c.truck;firstTrip=c.trip+(c.target==null||c.cargo==0?1:0);baseDelivered=c.deliveredTotal;goal=lastDepot=c.depot;
    }
    static ConvoyChapter discover(ServerPlayer p,MilitaryCampaignData data,DistrictCampaign c){
        return data.chapters.computeIfAbsent(p.getUUID(),id->{
            var chapter=new ConvoyChapter(c);
            var legacy=p.getPersistentData().getCompound("BlacklightFirstConvoy");
            if(legacy.getBoolean("complete")&&legacy.getString("dimension").equals(p.level().dimension().location().toString())){
                chapter.step=Step.CHECKPOINT; chapter.goal=c.posts.isEmpty()?c.depot:c.posts.getFirst().box;
            }
            data.setDirty();return chapter;
        });
    }
    static void tick(ServerLevel level,MilitaryCampaignData data){
        for(var p:level.players()){
            var q=data.chapters.get(p.getUUID());
            if(q==null||q.step==Step.COMPLETE||p.isSpectator()||!p.isAlive())continue;
            var c=data.line(q.line);
            if(c==null&&q.step==Step.FIRST)continue;
            if(c!=null)q.lastDepot=c.depot;
            if(q.step==Step.REQUEST && level.hasChunkAt(q.goal) && DistrictOperations.box(level,q.goal)==null){
                var previous=q.goal;
                q.goal=c==null?q.lastDepot:c.posts.stream().filter(post->!data.occupied(post.box)
                        && DistrictOperations.box(level,post.box)!=null).map(post->post.box).findFirst().orElse(c.depot);
                if(level.hasChunkAt(q.goal)&&DistrictOperations.box(level,q.goal)==null)q.step=Step.CHECKPOINT;
                if(!q.goal.equals(previous)||q.step!=Step.REQUEST){q.spoken=false;data.setDirty();}
            }
            if(!q.spoken){q.spoken=true;q.message(p);data.setDirty();}
            if(q.step==Step.FIRST){
                q.observe(p,c,level);
            }else if(q.step==Step.TRACE||q.step==Step.CHECKPOINT||q.step==Step.RETURN){
                if(q.step==Step.RETURN&&c!=null)q.goal=c.depot;
                if(!q.goal.closerToCenterThan(p.position(),6)){if(q.progress!=0){q.progress=0;data.setDirty();}continue;}
                q.progress+=20;
                if(q.progress>=60){
                    q.step=q.step==Step.RETURN?Step.COMPLETE:Step.RETURN;
                    q.goal=q.lastDepot;q.progress=0;q.message(p);
                }
                data.setDirty();
            }
        }
    }
    private void observe(ServerPlayer p,DistrictCampaign c,ServerLevel l){
        if(!(l.getEntity(c.truck) instanceof MilitaryVehicle vehicle) || c.target==null || c.cargo<=0||c.trip!=firstTrip
                || !truck.equals(c.truck)||p.distanceToSqr(vehicle)>18*18||p.isPassenger()||!p.hasLineOfSight(vehicle)){
            priorTruck=priorPlayer=null;return;
        }
        goal=c.goal()==null?c.position:c.goal();
        if(priorTruck!=null && l.getGameTime()-observedAt==20){
            var path=vehicle.position().subtract(priorTruck);var walk=p.position().subtract(priorPlayer);
            double distance=Math.min(path.horizontalDistance(),walk.horizontalDistance());
            if(distance>=.4 && distance<16 && path.dot(walk)>0){
                samples++;walking+=Math.round((float)distance*10);MilitaryCampaignData.get(l).setDirty();
            }
        }
        priorTruck=vehicle.position();priorPlayer=p.position();observedAt=l.getGameTime();
    }
    public static void destroyedBy(MilitaryVehicle vehicle,Entity actor){
        if(!(vehicle.level() instanceof ServerLevel l)||actor==null)return;
        UUID id=actor instanceof ServerPlayer p?p.getUUID():actor instanceof Mob m&&SwarmController.bound(m)
                && SwarmController.order(m).hasUUID("Owner")?SwarmController.order(m).getUUID("Owner"):null;
        var d=MilitaryCampaignData.get(l);var q=d.chapters.get(id);if(q==null||q.step!=Step.FIRST)return;
        var c=d.line(q.line);
        if(c!=null&&q.truck.equals(vehicle.getUUID())&&c.truck.equals(q.truck)&&c.trip==q.firstTrip && c.cargo>0){
            q.stoppedTruck=true;d.setDirty();
        }
    }
    static void departed(MilitaryCampaignData d,DistrictCampaign c){
        for(var q:d.chapters.values())if(q.step==Step.FIRST&&q.line.equals(c.id)
                && (q.firstTrip!=c.trip||!q.truck.equals(c.truck))){
            q.truck=c.truck;q.firstTrip=c.trip;q.baseDelivered=c.deliveredTotal;q.walking=q.samples=0;q.stoppedTruck=false;
            q.priorTruck=q.priorPlayer=null;
        }
    }
    static void outcome(ServerLevel l,MilitaryCampaignData d,DistrictCampaign c,BlockPos at,boolean lost){
        for(var pair:d.chapters.entrySet()){
            var q=pair.getValue();if(q.step!=Step.FIRST||!q.line.equals(c.id)||!q.truck.equals(c.truck))continue;
            if(!lost&&(c.trip<q.firstTrip||c.deliveredTotal<=q.baseDelivered))continue;
            q.role=lost&&q.stoppedTruck?Role.INTERCEPT:!lost&&q.walking>=40&&q.samples>=2?Role.ESCORT:Role.WITNESS;
            q.step=switch(q.role){case ESCORT->Step.REQUEST;case INTERCEPT->Step.TRACE;case WITNESS->Step.CHECKPOINT;};
            var alternate=c.posts.stream().filter(p->!p.box.equals(at)&&!d.occupied(p.box)&&p.living(p.guards)>0)
                    .max(java.util.Comparator.comparingInt(DistrictCampaign.Post::need)).orElse(null);
            q.goal=q.step==Step.TRACE&&alternate!=null?alternate.box:DistrictOperations.box(l,at)!=null?at:c.depot;
            if(q.step==Step.TRACE&&alternate!=null){c.requestedPost=alternate.id;d.report(CityFrontView.Event.REROUTED,at,alternate.box,0,l.getGameTime());}
            q.priorPlayer=q.priorTruck=null;q.progress=0;q.spoken=false;d.setDirty();
        }
    }
    static boolean donate(ServerPlayer p,BlockPos at){
        var d=MilitaryCampaignData.get(p.serverLevel());var q=d.chapters.get(p.getUUID());
        if(q==null||q.step!=Step.REQUEST||!at.equals(q.goal)||!at.closerToCenterThan(p.position(),7)
                || !p.getMainHandItem().is(Items.BREAD)||!p.getMainHandItem().getComponentsPatch().isEmpty()||p.isSpectator())return false;
        var box=DistrictOperations.box(p.serverLevel(),at);
        int amount=DistrictOperations.transfer(box,Math.min(2-q.progress,p.getMainHandItem().getCount()),true);
        if(amount<=0)return false;
        p.getMainHandItem().shrink(amount);p.getInventory().setChanged();q.progress+=amount;
        if(q.progress>=2){q.step=Step.RETURN;var c=d.line(q.line);q.goal=c==null?q.lastDepot:c.depot;q.progress=0;q.message(p);}
        d.setDirty();return true;
    }
    static void retired(ServerLevel l,MilitaryCampaignData d,DistrictCampaign c){
        for(var pair:d.chapters.entrySet()){
            var q=pair.getValue();if(q.step==Step.COMPLETE||!q.line.equals(c.id))continue;
            q.lastDepot=c.depot;
            if(q.step==Step.FIRST)q.step=Step.CHECKPOINT;
            if(q.step==Step.REQUEST && DistrictOperations.box(l,q.goal)==null)q.goal=c.depot;
            if(q.step==Step.CHECKPOINT||q.step==Step.RETURN)q.goal=c.depot;
            q.spoken=false;d.setDirty();
        }
    }
    private String label(){return (step==Step.COMPLETE?"ending_"+role.name():step.name()).toLowerCase(java.util.Locale.ROOT);}
    private void message(ServerPlayer p){p.sendSystemMessage(Component.translatable("screen.blacklight.swarm.reserve.chapter_"+label(),goal.getX(),goal.getZ()));}
    CityFrontView.Briefing view(){return new CityFrontView.Briefing(label(),goal,step==Step.FIRST?walking/10:progress,step==Step.REQUEST?2:step==Step.FIRST?4:0);}
    CompoundTag save(){
        var t=new CompoundTag();t.putUUID("line",line);t.putUUID("truck",truck);t.putString("step",step.name());t.putString("role",role.name());t.putLong("goal",goal.asLong());
        t.putInt("trip",firstTrip);t.putInt("base",baseDelivered);t.putInt("walk",walking);t.putInt("samples",samples);t.putInt("progress",progress);
        t.putLong("lastDepot",lastDepot.asLong());t.putBoolean("stopped",stoppedTruck);t.putBoolean("spoken",spoken);return t;
    }
    private ConvoyChapter(UUID line){this.line=line;}
    static ConvoyChapter load(CompoundTag t){
        var q=new ConvoyChapter(t.getUUID("line"));q.truck=t.getUUID("truck");q.goal=BlockPos.of(t.getLong("goal"));q.step=Step.valueOf(t.getString("step"));
        q.lastDepot=t.contains("lastDepot")?BlockPos.of(t.getLong("lastDepot")):q.goal;
        q.role=Role.valueOf(t.getString("role"));q.firstTrip=t.getInt("trip");q.baseDelivered=t.getInt("base");q.walking=t.getInt("walk");
        q.samples=t.getInt("samples");q.progress=t.getInt("progress");q.stoppedTruck=t.getBoolean("stopped");q.spoken=t.getBoolean("spoken");return q;
    }
}
