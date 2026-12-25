package com.codex.blacklight.client;

import com.codex.blacklight.combat.CombatTargeting;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.military.aircraft.AirframeSight;
import com.codex.blacklight.network.TargetLockPayload;
import com.codex.blacklight.network.TargetLockAckPayload;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.combat.ReticleLock;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;
import com.codex.blacklight.combat.ExplicitTarget;
import com.codex.blacklight.combat.TargetSelection;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.TickEvent;
import com.codex.blacklight.forge.PacketDistributor;

/** Explicit Blacklight target selection shared by the camera and server combat. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class ClientTargetLock {
    private static net.minecraft.client.player.LocalPlayer previousPlayer;
    private static Entity lockedTarget;
    private static int lockedRegion=-1;
    private static final TargetLockRequestState REQUEST=new TargetLockRequestState();
    private static String notice="";
    private static int noticeUntil;
    public record AckTrace(int requestId,int acceptedId,boolean applied,long gameTick) { }
    private static final java.util.ArrayDeque<AckTrace> ACK_TRACE=new java.util.ArrayDeque<>();
    private record Focus(net.minecraft.client.player.LocalPlayer player,Entity target,int region,long tick,float partial,
            Vec3 eye,Vec3 targetPosition,Vec3 point) {}
    private static Focus cachedFocus;
    public static void clearClientState(){previousPlayer=null;cachedFocus=null;lockedTarget=null;lockedRegion=-1;notice="";noticeUntil=0;REQUEST.resetOwner();ACK_TRACE.clear();}
    private ClientTargetLock() {}
    public static boolean active(){return ExplicitTarget.enabled(Minecraft.getInstance().player);}
    public static boolean valid(Entity target){
        var p=Minecraft.getInstance().player;
        return target!=null && p!=null && !ClientMorphState.isAnyTrackedBody(target) && selection(target).selectable(p);
    }
    public static double range(){return com.codex.blacklight.util.MathCompat.clamp(Minecraft.getInstance().options.renderDistance().get()*16.0,32,256);}
    public static boolean visibleInRange(Entity target){
        var p=Minecraft.getInstance().player;
        if(target instanceof BlackwatchHelicopter && target==lockedTarget)
            return entityTarget()==target && !REQUEST.obscured();
        return valid(target)&&selection(target).visibleWithinRange(p,range());
    }
    public static TargetSelection selection(Entity target){return new TargetSelection(target,target==lockedTarget?lockedRegion:-1);}
    public static int region(){return hasValidLock()?lockedRegion:-1;}
    public static Vec3 focusPoint(Entity target){return focusPoint(target,0);}
    public static Vec3 focusPoint(Entity target,float partial){
        var p=Minecraft.getInstance().player;
        if(p==null)return target.getBoundingBox().getCenter();
        var selected=selection(target);
        if(target instanceof LivingEntity living&&!CombatTargeting.multipart(living))return selected.point(p);
        if(!selected.regional()||selected.region()<0)partial=0;
        long tick=p.level().getGameTime();var eye=p.getEyePosition();var position=target.position();
        var cached=cachedFocus;
        if(cached!=null&&cached.player==p&&cached.target==target&&cached.region==lockedRegion&&cached.tick==tick&&cached.partial==partial
                &&(target instanceof BlackwatchHelicopter||cached.eye.equals(eye)&&cached.targetPosition.equals(position)))return cached.point;
        // Never build contact meshes or march rays from a render consumer.
        // Before the first sync we use the same structural anchor as acquisition.
        var point=target instanceof BlackwatchHelicopter craft
                ?AirframeSight.sites(craft).get(0):selected.point(p,partial);
        cachedFocus=new Focus(p,target,lockedRegion,tick,partial,eye,position,point);
        return point;
    }
    /** Share a single distance with the animation, marker and throw preview. */
    static double displayDistanceSquared(Entity target){
        var p=Minecraft.getInstance().player;
        if(p==null)return Double.POSITIVE_INFINITY;
        return target instanceof BlackwatchHelicopter||target instanceof com.codex.blacklight.entity.MilitaryVehicle
                ?p.getEyePosition().distanceToSqr(focusPoint(target)):selection(target).distanceSquared(p);
    }
    public static Vec3 renderedFocus(Entity target,float partial){
        var selected=selection(target);
        if(selected.regional()&&selected.region()>=0)return focusPoint(target,partial);
        return focusPoint(target).add(target.getPosition(partial).subtract(target.position()));
    }
    public static net.minecraft.world.phys.AABB focusBounds(Entity target,float partial){
        if(!(target instanceof LivingEntity living)||!CombatTargeting.multipart(living))return target.getBoundingBox();
        var point=renderedFocus(target,partial);
        return new net.minecraft.world.phys.AABB(point,point).inflate(.4);
    }
    public static LivingEntity target(){return entityTarget() instanceof LivingEntity living?living:null;}
    /** Render and aiming consumers must not track a position through cover. */
    public static Entity entityTarget(){return REQUEST.obscured()?null:intent();}
    static Entity intent(){return hasValidLock()?lockedTarget:null;}
    /** Filter unrelated actors before invoking owner state or vehicle adapters
     * in the per-entity outline pass. Preserve multipart and mounted proxies. */
    static boolean outlineCandidate(Entity actor){
        if(lockedTarget==null||REQUEST.obscured())return false;
        if(actor==lockedTarget)return true;
        // A cabin occupant is represented by the aircraft, never by a second
        // glowing pilot. Unrelated particles, debris and projectiles cannot match.
        if(lockedTarget instanceof BlackwatchHelicopter)return false;
        if(lockedTarget instanceof com.codex.blacklight.entity.MilitaryVehicle vehicle)
            return com.codex.blacklight.military.vehicle.VehicleDamageBridge.vehicle(actor)==vehicle;
        if(lockedTarget instanceof LivingEntity)return CombatTargeting.resolveTarget(actor)==lockedTarget;
        return !(actor instanceof LivingEntity)||actor.isPassenger();
    }
    public static boolean hasValidLock(){
        // selectability and sight are evaluated in sync, not once for every
        // entity entering Minecraft's outline render pass.
        if(lockedTarget==null||lockedTarget.isRemoved()||!lockedTarget.isAlive()
                ||REQUEST.desiredId()!=lockedTarget.getId()||REQUEST.desiredRegion()!=lockedRegion)return false;
        var p=Minecraft.getInstance().player;
        return p!=null&&p==previousPlayer&&p.level()==lockedTarget.level()&&active();
    }
    public static void manualLook(){REQUEST.manualLook();}
    public static boolean followCamera(){return REQUEST.followCamera();}
    static boolean obscured(){return REQUEST.obscured();}
    public static boolean pending(){return REQUEST.pending();}
    public static int requestId(){return REQUEST.requestId();}
    public static int requestedId(){return REQUEST.desiredId();}
    public static int acknowledgedId(){return REQUEST.acknowledgedId();}
    public static java.util.List<AckTrace> acknowledgementTrace(){return java.util.List.copyOf(ACK_TRACE);}
    public static String notice(){
        var p=Minecraft.getInstance().player;
        return p!=null&&p.tickCount<noticeUntil&&!notice.isEmpty()
                ?net.minecraft.network.chat.Component.translatable(notice).getString():"";
    }
    private static void notice(String tag){
        notice="hud.blacklight.threat."+tag;
        var p=Minecraft.getInstance().player;
        noticeUntil=p==null?0:p.tickCount+25;
    }
    private static void request(int id){request(id,-1);}
    private static void request(int id,int region) {
        int sequence=REQUEST.request(id,region);
        var mc=Minecraft.getInstance();
        if(mc.getConnection()!=null)PacketDistributor.sendToServer(new TargetLockPayload(id,sequence,region));
    }
    public static void acceptAck(TargetLockAckPayload payload) {
        var mc=Minecraft.getInstance();
        // A reply belonging to the old LocalPlayer cannot affect a respawned owner.
        int requested=REQUEST.desiredId(), region=REQUEST.desiredRegion();
        boolean applied=mc.player!=null&&mc.player==previousPlayer&&REQUEST.acknowledge(payload.requestId(),payload.acceptedEntityId(),payload.acceptedRegion());
        ACK_TRACE.addLast(new AckTrace(payload.requestId(),payload.acceptedEntityId(),applied,mc.level==null?-1:mc.level.getGameTime()));
        while(ACK_TRACE.size()>32)ACK_TRACE.removeFirst();
        if(!applied)return;
        if(payload.acceptedEntityId()<0){
            lockedTarget=null;lockedRegion=-1;cachedFocus=null;
            if(requested>=0)notice("unavailable");
        } else {
            // Runtime IDs are recyclable. A replacement actor, including a new
            // vehicle parent, must never inherit a pending selection.
            var accepted=mc.level==null?null:ExplicitTarget.resolve(mc.level.getEntity(payload.acceptedEntityId()));
            if(lockedTarget==null||accepted==null||requested!=payload.acceptedEntityId()
                    ||region!=payload.acceptedRegion()||!lockedTarget.getUUID().equals(accepted.getUUID())){
                clear();return;
            }
            if(lockedTarget!=accepted||lockedRegion!=region)cachedFocus=null;
            lockedTarget=accepted;lockedRegion=region;
            var feedback=REQUEST.feedback();
            if(feedback!=TargetLockRequestState.Feedback.NONE && !REQUEST.obscured() && hasValidLock()
                    && valid(accepted) && CombatTargeting.lockVisible(mc.player,selection(accepted),range())){
                com.codex.blacklight.client.audio.ActionAudio.lock(feedback==TargetLockRequestState.Feedback.SWITCH);
            }
        }
        REQUEST.observeAttachment(ModAttachments.getData(mc.player,ModAttachments.TARGET_LOCK_ID),ModAttachments.getData(mc.player,ModAttachments.TARGET_LOCK_REGION));
    }
    public static void clear(){
        boolean requested=REQUEST.desiredId()>=0||lockedTarget!=null;
        lockedTarget=null;lockedRegion=-1;cachedFocus=null;
        notice="";
        if(requested)request(-1);
    }
    public static void toggle(){
        var options=Minecraft.getInstance().options;
        toggle(SkillBindings.down(options.keySprint)&&!SkillBindings.down(options.keyShift));
    }
    private static void toggle(boolean cycle){
        long start=System.nanoTime();
        var press=new ReticleLock.Press();
        try { toggle(cycle,press); }
        finally {
            com.codex.blacklight.client.diagnostics.FrameDiagnostics.lock(
                    start,press.candidatesNs,press.geometryNs,press.validationNs,press.candidates,press.rays);
        }
    }
    private static void toggle(boolean cycle,ReticleLock.Press press){
        boolean hadIntent=REQUEST.desiredId()>=0;
        sync();
        // If this press observed the death or removal, it must not silently
        // acquire a new bystander instead of releasing the previous subject.
        if(hadIntent&&REQUEST.desiredId()<0)return;
        var mc=Minecraft.getInstance();var player=mc.player;
        if(player==null||mc.level==null||!active())return;
        boolean switching=REQUEST.desiredId()>=0;
        TargetSelection current=switching&&lockedTarget!=null?selection(lockedTarget):null;
        if(switching&&(current==null||!cycle)){
            // A plain press releases immediately, including during network latency.
            clear();return;
        }
        TargetSelection chosen;
        if(current!=null&&current.regional()){
            chosen=current.nextVisible(player,range());
        }else{
            var camera=mc.gameRenderer.getMainCamera();
            var look=camera.getLookVector();var up=camera.getUpVector();
            double aspect=mc.getWindow().getWidth()/(double)Math.max(1,mc.getWindow().getHeight());
            chosen=ReticleLock.acquire(player,camera.getPosition(),
                    new Vec3(look.x(),look.y(),look.z()),new Vec3(up.x(),up.y(),up.z()),
                    TargetLockHud.halfHeight(mc),aspect,mc.getFrameTime(),range(),current,REQUEST.manualCamera(),press);
        }
        if(chosen!=null&&!chosen.equals(current)&&!ClientMorphState.isAnyTrackedBody(chosen.target())){
            select(chosen,press.aircraftFocus);
        } else notice(switching?"no_switch":"empty");
    }
    private static void select(TargetSelection selected,Vec3 anchor){
        lockedTarget=selected.target();lockedRegion=selected.region();cachedFocus=null;notice="";
        if(lockedTarget instanceof BlackwatchHelicopter craft){
            var player=Minecraft.getInstance().player;
            if(player!=null){
                if(anchor==null)sampleAircraft(player,craft,range());
                else cachedFocus=new Focus(player,craft,lockedRegion,player.level().getGameTime(),0,
                        player.getEyePosition(),craft.position(),anchor);
            }
        }
        request(lockedTarget.getId(),lockedRegion);
    }
    private static boolean sampleAircraft(net.minecraft.client.player.LocalPlayer player,BlackwatchHelicopter craft,double range){
        var point=AirframeSight.visible(player,craft,range);
        cachedFocus=point==null?null:new Focus(player,craft,lockedRegion,player.level().getGameTime(),0,
                player.getEyePosition(),craft.position(),point);
        return point!=null;
    }
    public static void sync(){
        var mc=Minecraft.getInstance();var p=mc.player;
        if(p==null){
            if(previousPlayer!=null)REQUEST.resetOwner();
            previousPlayer=null;cachedFocus=null;lockedTarget=null;lockedRegion=-1;notice="";return;
        }
        if(p!=previousPlayer){
            previousPlayer=p;REQUEST.resetOwner();cachedFocus=null;lockedTarget=null;lockedRegion=-1;notice="";
            // Respawn, reconnect and world handoff explicitly release any copied server attachment.
            request(-1);
        }
        if(lockedTarget!=null){
            if(mc.level==null||!active()||lockedTarget.level()!=p.level()){clear();return;}
            var tracked=ExplicitTarget.resolve(mc.level.getEntity(lockedTarget.getId()));
            if(tracked!=null){
                if(!tracked.getUUID().equals(lockedTarget.getUUID())||tracked.getId()!=lockedTarget.getId()){
                    clear();return;
                }
                lockedTarget=tracked;
            }
            var selected=selection(lockedTarget);
            double range=range();
            // An observer high above the world may stop tracking a loaded
            // actor. Keep the intent only while the server retains it. Rebind
            // only the original UUID when the actor is tracked again.
            boolean remoteDive=tracked==null&&lockedTarget instanceof LivingEntity living
                    &&living.getHealth()>0&&!selected.regional()
                    &&com.codex.blacklight.combat.BulletdiveSteering.retainAltitudeLock(
                            p.position(),p.onGround(),lockedTarget.position(),range);
            if(!remoteDive){
                if(tracked==null||!valid(lockedTarget)||!CombatTargeting.withinLockRange(p,selected,range)){
                    clear();return;
                }
                boolean aircraft=lockedTarget instanceof BlackwatchHelicopter;
                boolean visible=lockedTarget instanceof BlackwatchHelicopter craft
                        ?sampleAircraft(p,craft,range):CombatTargeting.lockVisible(p,selected,range);
                if(!REQUEST.retainSight(visible,aircraft,p.level().getGameTime())){clear();return;}
            }
        }
        if(REQUEST.observeAttachment(ModAttachments.getData(p,ModAttachments.TARGET_LOCK_ID),ModAttachments.getData(p,ModAttachments.TARGET_LOCK_REGION))){lockedTarget=null;lockedRegion=-1;cachedFocus=null;}
        if(REQUEST.desiredId()<0){lockedTarget=null;lockedRegion=-1;cachedFocus=null;}
    }
    @SubscribeEvent public static void tick(net.minecraftforge.event.TickEvent.ClientTickEvent event){if(event.phase != net.minecraftforge.event.TickEvent.Phase.END)return;sync();}
}
