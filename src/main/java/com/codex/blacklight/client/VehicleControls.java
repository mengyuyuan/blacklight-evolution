package com.codex.blacklight.client;

import com.codex.blacklight.network.VehicleBoardingPayload;

import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.entity.BlackwatchHelicopter;
import com.codex.blacklight.client.vehicle.HelicopterControls;
import com.codex.blacklight.military.vehicle.VehicleControlAuthority;
import com.codex.blacklight.military.vehicle.VehicleDefinition;
import com.codex.blacklight.network.VehicleControlPayload;
import com.codex.blacklight.network.VehicleSeatPayload;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.UUID;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import com.codex.blacklight.forge.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** 10 Hz heartbeat with immediate aim and trigger changes; vanilla vehicle position packets are disabled by the mechanical entity. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class VehicleControls {
    private static final String CATEGORY="key.categories.blacklight_vehicles";
    private static final KeyMapping NEXT_SEAT=new KeyMapping("key.blacklight.vehicle_next_seat",InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_M,CATEGORY);
    private static final KeyMapping NEXT_AMMO=new KeyMapping("key.blacklight.vehicle_next_ammo",InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_N,CATEGORY);
    private static UUID vehicleId,leaseId,playerId;
    private static long sequence;
    private static boolean nextAmmo;
    private static final com.codex.blacklight.military.vehicle.VehicleAim.Trigger cannon=
            new com.codex.blacklight.military.vehicle.VehicleAim.Trigger();
    private static int pressed,lastButtons;
    private static float lastYaw,lastPitch;
    private static UUID pressedLease;
    private static boolean gripDown,suppressAttack,suppressUse;
    public static boolean primaryDown(){return !suppressAttack&&Minecraft.getInstance().options.keyAttack.isDown();}
    public static boolean secondaryDown(){return !suppressUse&&Minecraft.getInstance().options.keyUse.isDown();}
    private static boolean jumpDown,useQueued;
    private static long gripStart=Long.MIN_VALUE;
    private static int gripHost=-1;
    /** Only a new jump after the latch counts. Holding Jump to reach the aircraft must never throw you off. */
    private static void gripInput(Minecraft mc,com.codex.blacklight.military.vehicle.VehicleBoarding b,boolean use){
        boolean jump=mc.options.keyJump.isDown();
        var host=mc.player.getVehicle();
        if(b==null||!b.air()||host==null){gripStart=Long.MIN_VALUE;useQueued=false;jumpDown=jump;return;}
        boolean fresh=gripStart!=b.began()||gripHost!=host.getId();
        if(fresh){gripStart=b.began();gripHost=host.getId();useQueued=false;jumpDown=jump;}
        int tick=b.tick(mc.level.getGameTime());
        if(mc.screen==null&&jump&&!jumpDown&&b.canLeap(tick)){
            PacketDistributor.sendToServer(new VehicleBoardingPayload(host.getUUID(),gripStart,VehicleBoardingPayload.Command.LEAP));
        }
        jumpDown=jump;
        boolean holding=mc.screen==null&&use&&b.holdAvailable(mc.level.getGameTime());
        if(holding!=useQueued){
            useQueued=holding;
            PacketDistributor.sendToServer(new VehicleBoardingPayload(host.getUUID(),gripStart,
                    holding?VehicleBoardingPayload.Command.HOLD:VehicleBoardingPayload.Command.RELEASE));
        }
    }
    private static void stroke(){
        var mc=Minecraft.getInstance();
        if(gripDown||mc.screen!=null||mc.player==null)return;
        var b=com.codex.blacklight.client.vehicle.BoardingPose.action(mc.player);
        if(b==null||!b.actor(mc.player.getUUID()))return;
        gripDown=true;
        PacketDistributor.sendToServer(new com.codex.blacklight.network.VehicleBoardingPayload(mc.player.getVehicle().getUUID(),b.began()));
    }
    private VehicleControls(){}
    public static boolean riding(){var p=Minecraft.getInstance().player;return p!=null&&(p.getVehicle() instanceof MilitaryVehicle||p.getVehicle() instanceof BlackwatchHelicopter);}
    public static net.minecraft.network.chat.Component ammunitionKey(){return NEXT_AMMO.getTranslatedKeyMessage();}
    public static boolean ammunitionUnbound(){return NEXT_AMMO.isUnbound();}
    public static net.minecraft.network.chat.Component seatKey(){return NEXT_SEAT.getTranslatedKeyMessage();}
    public static boolean seatUnbound(){return NEXT_SEAT.isUnbound();}
    static boolean interacting(){
        var mc=Minecraft.getInstance();
        return mc.player!=null&&mc.player.getMainHandItem().isEmpty()
                &&mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult hit
                &&(com.codex.blacklight.military.vehicle.VehicleDamageBridge.vehicle(hit.getEntity())!=null||hit.getEntity() instanceof BlackwatchHelicopter);
    }
    public static boolean ownsInput(){return riding()||interacting()&&SkillBindings.down(Minecraft.getInstance().options.keyUse);}
    @EventBusSubscriber(modid="blacklight",value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        // Forge names generated invokers by package, simple class, method and event.
        // DisguiseControls.Registration already uses keys(RegisterKeyMappingsEvent).
        @SubscribeEvent public static void registerVehicleKeys(RegisterKeyMappingsEvent event){event.register(NEXT_SEAT);event.register(NEXT_AMMO);}
    }
    @SubscribeEvent public static void tick(net.minecraftforge.event.TickEvent.ClientTickEvent event){if(event.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;update();}
    public static void update(){
        var mc=Minecraft.getInstance();
        if(!mc.isPaused())com.codex.blacklight.client.vehicle.VehicleCamera.focusTick(mc);
        boolean attack=mc.options.keyAttack.isDown(),use=mc.options.keyUse.isDown();
        if(!attack){gripDown=false;suppressAttack=false;}
        if(!use)suppressUse=false;
        if(!com.codex.blacklight.client.vehicle.BoardingPose.attacking(mc.player)){gripStart=Long.MIN_VALUE;useQueued=false;}
        if(mc.player==null||!(mc.player.getVehicle() instanceof MilitaryVehicle current)||current.onGrip(mc.player.getUUID())){
            pressed=0;pressedLease=null;cannon.clear();VehicleSight.clear();
        }
        if(com.codex.blacklight.client.vehicle.BoardingPose.attacking(mc.player)){
            if(attack)stroke();
            var b=com.codex.blacklight.client.vehicle.BoardingPose.action(mc.player);
            gripInput(mc,b,use);
            if(mc.screen==null&&b!=null&&!b.departing()&&b.tick(mc.level.getGameTime())>=b.entryStart()&&mc.options.getCameraType().isFirstPerson()
                    &&!com.codex.blacklight.client.camera.CameraCompatibility.externalOwnsView()){
                // Return from the exterior composition facing the windshield, not the closed side panel.
                float yaw=net.minecraft.util.Mth.rotLerp(.49f,mc.player.getYRot(),-mc.player.getVehicle().getYRot());
                mc.player.setYRot(yaw);mc.player.setYHeadRot(yaw);
                mc.player.setXRot(mc.player.getXRot()*.51f);
            }
            // A held grab / struggle button must never fire a rocket on handoff.
            suppressAttack=attack;suppressUse=use;nextAmmo=false;HelicopterControls.clear();
            while(NEXT_SEAT.consumeClick()){}while(NEXT_AMMO.consumeClick()){}
            return;
        }
        if(mc.player!=null&&mc.player.getVehicle() instanceof BlackwatchHelicopter craft){
            if(mc.screen!=null)return;
            while(NEXT_SEAT.consumeClick())PacketDistributor.sendToServer(new VehicleSeatPayload(craft.getUUID()));
            while(NEXT_AMMO.consumeClick())HelicopterControls.requestWeaponSwitch();
            HelicopterControls.update(craft);return;
        }
        HelicopterControls.clear();
        if(mc.player==null || mc.level==null || !(mc.player.getVehicle() instanceof MilitaryVehicle vehicle)) {
            vehicleId=null;leaseId=null;playerId=null;sequence=0;nextAmmo=false;
            while(NEXT_SEAT.consumeClick()){}while(NEXT_AMMO.consumeClick()){}return;
        }
        if(mc.screen!=null){pressed=0;nextAmmo=false;cannon.clear();VehicleSight.clear();return;}
        while(NEXT_SEAT.consumeClick())PacketDistributor.sendToServer(new VehicleSeatPayload(vehicle.getUUID()));
        while(NEXT_AMMO.consumeClick())nextAmmo=true;
        UUID lease=vehicle.controlLease(mc.player.getUUID());
        if(lease==null){cannon.clear();VehicleSight.clear();return;}
        if(!vehicle.getUUID().equals(vehicleId) || !lease.equals(leaseId) || !mc.player.getUUID().equals(playerId)) {
            cannon.clear();vehicleId=vehicle.getUUID();leaseId=lease;playerId=mc.player.getUUID();sequence=0;
        }
        int tap=lease.equals(pressedLease)?pressed:0;pressed=0;pressedLease=null;
        String seatId=vehicle.seatOf(mc.player.getUUID());
        var occupied=vehicle.getPassengers().stream().map(p->vehicle.seatOf(p.getUUID())).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        var seat=new SeatInput(vehicle.definition(),seatId,occupied);
        boolean driver=seat.driver();
        double forward=driver?(mc.options.keyUp.isDown()?1:0)-(mc.options.keyDown.isDown()?1:0):0;
        double steering=driver?(mc.options.keyLeft.isDown()?1:0)-(mc.options.keyRight.isDown()?1:0):0;
        int actions=seat.fireActions(primaryDown()||(tap&VehicleControlAuthority.PRIMARY_FIRE)!=0,
                secondaryDown()||(tap&VehicleControlAuthority.SECONDARY_FIRE)!=0)
                |(driver&&mc.options.keyJump.isDown()?VehicleControlAuthority.BRAKE:0)
                |(nextAmmo&&seat.weaponOperator()?VehicleControlAuthority.NEXT_AMMUNITION:0);
        float yaw=mc.player.getYRot(),pitch=mc.player.getXRot();
        if(seat.weaponOperator()&&mc.options.getCameraType().isMirrored()){
            // F5 front view is for inspecting the vehicle. It looks back at
            // the hull, not at a target on the far side of the tank.
            yaw=sequence==0?-vehicle.getYRot()-vehicle.turretYaw():lastYaw;
            pitch=sequence==0?vehicle.gunPitch():lastPitch;
            cannon.clear();VehicleSight.clear();
        }else if(seat.weaponOperator()&&!vehicle.selectedPrimaryWeapon().isEmpty()){
            boolean auxiliary=(actions&VehicleControlAuthority.SECONDARY_FIRE)!=0&&(actions&VehicleControlAuthority.PRIMARY_FIRE)==0;
            var aim=VehicleSight.sample(mc,vehicle,auxiliary);
            yaw=aim.request().yaw();pitch=aim.request().pitch();
            if(vehicle.chassisId().equals("tank")&&!auxiliary&&!nextAmmo){
                String weapon=vehicle.selectedPrimaryWeapon();
                var gun=vehicle.definition().weapons().get(weapon);
                long now=mc.level.getGameTime();
                boolean loaded=gun!=null&&vehicle.cooldownUntil(weapon)<=now&&vehicle.ammunition(gun.ammunitionId())>0;
                int fire=VehicleControlAuthority.PRIMARY_FIRE;
                boolean down=(actions&fire)!=0;
                if(!down&&aim.obstruction())cannon.clear();
                boolean send=cannon.fire(now,down,loaded,aim.request(),-vehicle.getYRot()-vehicle.turretYaw(),vehicle.gunPitch());
                actions=send?actions|fire:actions&~fire;
            }else cannon.clear();
        }else {cannon.clear();VehicleSight.clear();}
        // Sample at the simulation rate during a pan or a trigger edge, and
        // keep the original 10 Hz heartbeat when the controls are steady.
        boolean changed=actions!=lastButtons||Math.abs(Mth.wrapDegrees(yaw-lastYaw))>.03f||Math.abs(pitch-lastPitch)>.03f;
        if(sequence!=0&&!changed&&(mc.player.tickCount&1)!=0)return;
        PacketDistributor.sendToServer(new VehicleControlPayload(vehicleId,lease,sequence++,forward,steering,
                Mth.wrapDegrees(yaw),Mth.clamp(pitch,-90,90),actions));
        lastButtons=actions;lastYaw=yaw;lastPitch=pitch;nextAmmo=false;
    }
    /** The vehicle itself, its hull proxy, and everyone riding it are never aim targets. */
    static boolean ownVehicle(MilitaryVehicle vehicle,net.minecraft.world.entity.Entity e){
        return e==vehicle||com.codex.blacklight.military.vehicle.VehicleDamageBridge.vehicle(e)==vehicle||e.getRootVehicle()==vehicle;
    }
    record SeatInput(VehicleDefinition definition,String id,java.util.Set<String> occupied){
        boolean driver(){return definition.seats().stream().anyMatch(s->s.id().equals(id)&&s.job()==VehicleDefinition.Job.DRIVER);}
        boolean weaponOperator(){
            return !definition.weapons().isEmpty()&&(definition.seats().stream().anyMatch(s->s.id().equals(id)&&s.job()==VehicleDefinition.Job.GUNNER)
                    ||driver()&&definition.seats().stream().noneMatch(s->s.job()==VehicleDefinition.Job.GUNNER&&occupied.contains(s.id())));
        }
        int fireActions(boolean primary,boolean secondary){
            if(!weaponOperator())return 0;
            return (primary?VehicleControlAuthority.PRIMARY_FIRE:0)|(secondary?VehicleControlAuthority.SECONDARY_FIRE:0);
        }
    }
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.HIGHEST) public static void interaction(InputEvent.InteractionKeyMappingTriggered event){
        var player=Minecraft.getInstance().player;
        if(player!=null&&(player.getVehicle() instanceof MilitaryVehicle||player.getVehicle() instanceof BlackwatchHelicopter)){
            if(event.isAttack())stroke();
            // A down+up within one simulation tick still counts once. A click
            // on a hatch, a suspended screen or an old seat must not carry over.
            if(player.getVehicle() instanceof MilitaryVehicle v && Minecraft.getInstance().screen==null
                    && !v.onGrip(player.getUUID())&&com.codex.blacklight.client.vehicle.VehicleCamera.armed(v,player)){
                var lease=v.controlLease(player.getUUID());
                if(!java.util.Objects.equals(lease,pressedLease))pressed=0;
                pressedLease=lease;
                if(event.isAttack()&&!suppressAttack)pressed|=VehicleControlAuthority.PRIMARY_FIRE;
                if(event.isUseItem()&&!suppressUse)pressed|=VehicleControlAuthority.SECONDARY_FIRE;
            }
            event.setCanceled(true);event.setSwingHand(false);
        }
    }
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.HIGHEST) public static void hands(RenderHandEvent event){
        var player=Minecraft.getInstance().player;
        if(player!=null&&(player.getVehicle() instanceof MilitaryVehicle||player.getVehicle() instanceof BlackwatchHelicopter))event.setCanceled(true);
    }
}
