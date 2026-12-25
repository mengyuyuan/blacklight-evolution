package com.codex.blacklight.movement;

import com.codex.blacklight.power.*;
import com.codex.blacklight.combat.CombatMotion;
import com.codex.blacklight.combat.WeaponVisual;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.TickEvent.PlayerTickEvent;
import java.util.Map;
import java.util.WeakHashMap;

/** Flight permissions and transitions stay on the server; vanilla collision remains enabled. */
public final class WingFlightSystem {
    private static final Map<ServerPlayer,Control> INPUTS=new WeakHashMap<>();
    private static final Map<Player,WingFlightCorridor.LoadBudget> LOAD_BUDGETS=new com.google.common.collect.MapMaker().weakKeys().makeMap();
    private static final class Control {
        long received,lastMotion;boolean jump,launch;Vec3 lastPosition;
        final WingFlightTuning.SonicGate sonic=new WingFlightTuning.SonicGate();
    }
    public static boolean equipped(Player p){return UtilityPowerSystem.active(p,PowerForm.SOVEREIGN_WINGS)&&!BiomassSystem.active(p)&&!ModAttachments.getData(p,ModAttachments.PLAYER_STATE).isDisguised()&&!com.codex.blacklight.disguise.DisguiseSystem.morphing(p);}
    public static boolean eligible(Player p){return equipped(p)&&!com.codex.blacklight.city.HydraTransport.active(p)&&!p.isPassenger()&&!p.isSpectator()&&!p.isInWater()&&!p.isInLava()&&!p.isFallFlying()&&!p.getAbilities().flying;}
    public static boolean flying(Player p){return eligible(p)&&com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.WING_FLIGHT).flying();}
    public static boolean consumeOwnsMovement(Player p){return ModAttachments.getData(p,ModAttachments.CONSUMING)&&com.codex.blacklight.combat.ConsumeVisual.blocksInput(ModAttachments.getData(p,ModAttachments.GRAB_STAGE));}
    public static boolean ownsTravel(Player p){
        if(!flying(p)||ModAttachments.getData(p,ModAttachments.CONSUMING))return false;
        var action=ModAttachments.getData(p,ModAttachments.WEAPON_VISUAL);
        return action.spec()==null||(!p.onGround()&&(holdsAltitude(action)||guidedStrike(action)));
    }
    // Contact movement comes from the attack, not from the last flight key.
    // Both sides suppress vanilla gravity while a powered air strike owns velocity.
    static boolean guidedStrike(WeaponVisual action){
        return action.targetId()>=0 && !action.traveling() && action.spec()!=null && action.spec().airCombo();
    }
    // An empty swing has no pursuit motor. Keep wing braking instead of falling under
    // vanilla gravity. Targeted attacks, launches and plunges retain their own motion.
    static boolean holdsAltitude(WeaponVisual action){
        var move=action.spec();
        return move!=null&&action.targetId()<0&&!action.traveling()
                &&(move.airCombo()||CombatMotion.stationaryWhip(move));
    }
    public static int tier(Player p){return MovementUpgrade.wingTier(com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getMovementUpgradeMask());}
    public static void acceptedMotion(ServerPlayer p){var c=INPUTS.get(p);if(c!=null)c.lastMotion=p.level().getGameTime();}
    public static void input(ServerPlayer p,boolean jump,int forward,int sideways,boolean sprint,boolean down){
        var c=INPUTS.computeIfAbsent(p,k->new Control());
        c.launch|=jump&&!c.jump;c.jump=jump;c.received=p.level().getGameTime();
        com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.MOVEMENT_STATE).acceptInput(jump,false,forward,sideways,sprint,down);
    }
    public static Vec3 nextVelocity(Player p){
        var move=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.MOVEMENT_STATE);var keys=move.wallInput();var v=p.getDeltaMovement();
        if(p instanceof ServerPlayer server){var control=INPUTS.get(server);if(control!=null&&p.level().getGameTime()-control.lastMotion>3)v=Vec3.ZERO;}
        var state=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.WING_FLIGHT);
        // Keep the feet planted while the capture coils, then release into flight.
        if(state.phase()==WingFlightState.TAKEOFF&&p.level().getGameTime()-state.started()<WingFlightState.WINDUP_TICKS&&p.onGround())return new Vec3(0,-.01,0);
        int tier=tier(p);
        double scale=ModAttachments.getData(p,ModAttachments.SKILL_SETTINGS).wingSpeedPercent()/100D;
        var strike=ModAttachments.getData(p,ModAttachments.WEAPON_VISUAL);
        if(guidedStrike(strike)){
            var target=p.level().getEntity(strike.targetId());
            if(target==null || !target.isAlive())return Vec3.ZERO;
            if(strike.attackPose()>=0 || p.level().getGameTime()-strike.started()>=strike.spec().end){
                if(!(target instanceof Player))return com.codex.blacklight.combat.AirComboControl.coast(
                        v,target.position().subtract(p.position()),strike.spec()==com.codex.blacklight.combat.WeaponMove.AIR_AUTO4);
                if(strike.attackPose()>=0)return Vec3.ZERO;
            }
            if(target instanceof net.minecraft.world.entity.LivingEntity living
                    && !com.codex.blacklight.combat.CombatTargeting.multipart(living))
                return com.codex.blacklight.combat.AirComboControl.predict(v,target.position().subtract(p.position()));
            return com.codex.blacklight.combat.AirComboControl.limit(v,.49);
        }
        // Input is locked during the swing. Never replay the last boost or dive key.
        var next=holdsAltitude(strike)
                ?WingFlightPhysics.step(v.x,v.y,v.z,0,0,false,false,false,0,0,false,tier,scale)
                :WingFlightPhysics.step(v.x,v.y,v.z,keys.forward(),keys.sideways(),move.jumpHeld(),keys.detach(),keys.sprint(),
                        move.cameraYaw(p.getYRot()),p.getXRot(),state.phase()==WingFlightState.TAKEOFF,tier,scale);
        var result=new Vec3(next.x(),next.y(),next.z());double speed=result.length();
        if(speed<1e-6)return result;
        var direction=result.scale(1/speed);var box=p.getBoundingBox().inflate(.25);
        double permitted=WingFlightCorridor.adaptiveLimit(speed,tier,p.level().getGameTime(),
                LOAD_BUDGETS.computeIfAbsent(p,k->new WingFlightCorridor.LoadBudget()),distance->{
            var probe=box.move(direction.scale(distance));
            if(!p.level().getWorldBorder().isWithinBounds(probe))return false;
            int minX=net.minecraft.util.Mth.floor(probe.minX)>>4,maxX=net.minecraft.util.Mth.floor(probe.maxX)>>4;
            int minZ=net.minecraft.util.Mth.floor(probe.minZ)>>4,maxZ=net.minecraft.util.Mth.floor(probe.maxZ)>>4;
            for(int x=minX;x<=maxX;x++)for(int z=minZ;z<=maxZ;z++){
                // getChunk(..., false) can still wait for an in-flight server future.
                // Probe the ready cache only; flight must never block chunk generation.
                var chunk=p.level() instanceof net.minecraft.server.level.ServerLevel server
                        ?server.getChunkSource().getChunkNow(x,z)
                        :p.level().getChunkSource().getChunk(x,z,net.minecraft.world.level.chunk.ChunkStatus.FULL,false);
                if(chunk==null)return false;
            }
            return true;
        });
        return result.scale(permitted/speed);
    }
    private static void phase(ServerPlayer p,int value){
        var old=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.WING_FLIGHT);
        if(old.phase()==value)return;
        boolean flying=value>=WingFlightState.TAKEOFF&&value<=WingFlightState.BOOST;
        int order=com.codex.blacklight.animation.WingFoldOrder.onTransition(old.foldVariant(),old.flying(),flying,()->p.getRandom().nextInt(2));
        com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.WING_FLIGHT,new WingFlightState(value,p.level().getGameTime(),order,old.transformedAt(),old.deployed()));
    }
    public static void transform(ServerPlayer p,boolean deployed){
        var old=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.WING_FLIGHT);long now=p.level().getGameTime();
        com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.WING_FLIGHT,new WingFlightState(old.phase(),old.started(),old.foldVariant(),now,deployed));
    }
    public static void stop(ServerPlayer p){
        phase(p,WingFlightState.GROUNDED);INPUTS.remove(p);LOAD_BUDGETS.remove(p);
    }
    @SubscribeEvent public static void tick(PlayerTickEvent e){
        if(e.phase!=net.minecraftforge.event.TickEvent.Phase.END||!ModAttachments.available(e.player))return;
        if(!(e.player instanceof ServerPlayer p))return;
        if(!eligible(p)){stop(p);return;}
        long now=p.level().getGameTime();var s=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.WING_FLIGHT);
        var c=INPUTS.get(p);var move=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.MOVEMENT_STATE);
        if(com.codex.blacklight.combat.WeaponCombatSystem.busy(p)||consumeOwnsMovement(p)){
            if(ownsTravel(p)&&holdsAltitude(ModAttachments.getData(p,ModAttachments.WEAPON_VISUAL)))p.setDeltaMovement(nextVelocity(p));
            if(c!=null){c.launch=false;c.lastPosition=p.position();}return;
        }
        if(c!=null){
            double distance=c.lastPosition==null?0:p.position().distanceTo(c.lastPosition);c.lastPosition=p.position();
            // Actual displacement, never a sprint key or a teleport, causes the shared sound.
            boolean moving=s.flying()&&tier(p)==3&&distance<=WingFlightTuning.tier(3).boostSpeed()*1.5;
            if(c.sonic.update(now,distance,moving))p.serverLevel().playSound(null,p.getX(),p.getY(),p.getZ(),
                    com.codex.blacklight.registry.ModWeaponSounds.event("move.wing_sonic"),net.minecraft.sounds.SoundSource.PLAYERS,1.36F,1F);
        }
        if(c==null||now-c.received>12)move.acceptInput(false,false,0,0,false,false);
        if(!s.flying()){
            if(s.phase()==WingFlightState.LAND&&now-s.started()<WingFlightState.LAND_TICKS)return;
            if(c!=null&&c.launch){
                if(c!=null)c.launch=false;
                move.cancelCharge();move.wallTraversal().reset();move.endDash();
                com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.JUMP_CHARGE,0);
                com.codex.blacklight.registry.ModAttachments.setData(p,ModAttachments.GLIDE_UNTIL,-1L);
                phase(p,WingFlightState.TAKEOFF);p.setDeltaMovement(p.onGround()?new Vec3(0,-.01,0):p.getDeltaMovement());p.hurtMarked=true;
            }else phase(p,WingFlightState.GROUNDED);
            return;
        }
        if(c!=null)c.launch=false;
        p.resetFallDistance();
        var keys=move.wallInput();
        int next=airbornePhase(s,now,p.onGround(),keys.forward()!=0||keys.sideways()!=0,
                move.jumpHeld()||keys.detach(),keys.sprint());
        phase(p,next);
        if(next==WingFlightState.LAND)return;
        // Used by vanilla speed validation; normal movement packets retain collision checks.
        if(ownsTravel(p))p.setDeltaMovement(nextVelocity(p));
    }
    static int airbornePhase(WingFlightState state,long now,boolean grounded,boolean horizontal,boolean vertical,boolean sprint){
        // Only the launch sequence needs ground contact while the feet push off.
        // Switching cruise, boost and hover restarts the phase clock, not launch protection.
        if(state.phase()==WingFlightState.TAKEOFF&&now-state.started()<WingFlightState.TAKEOFF_TICKS)
            return WingFlightState.TAKEOFF;
        if(grounded)return WingFlightState.LAND;
        if(horizontal&&sprint)return WingFlightState.BOOST;
        return horizontal||vertical?WingFlightState.CRUISE:WingFlightState.HOVER;
    }
    private WingFlightSystem(){}
}
