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
    private static final BoardingInput boardingInput=new BoardingInput();
    private static void useEdge(Minecraft mc,int action){
        if((action!=GLFW.GLFW_PRESS&&action!=GLFW.GLFW_RELEASE)||mc.level==null||mc.player==null
                ||mc.screen!=null||!mc.isWindowActive()||mc.getCameraEntity()!=mc.player)return;
        var b=com.codex.blacklight.client.vehicle.BoardingPose.action(mc.player);
        if(b==null||!b.actor(mc.player.getUUID())||!b.awaitingTakeover())return;
        boardingInput.useEdge(b,mc.player.getVehicle().getUUID(),mc.level.getGameTime(),action==GLFW.GLFW_PRESS);
    }
    @SubscribeEvent public static void boardingMouse(InputEvent.MouseButton.Pre event){
        var mc=Minecraft.getInstance();
        if(riding()&&SkillBindings.mouse(mc.options.keyUse,event.getButton()))useEdge(mc,event.getAction());
    }
    @SubscribeEvent public static void boardingKey(InputEvent.Key event){
        var mc=Minecraft.getInstance();
        var use=mc.options.keyUse;
        if(riding()&&use.matches(event.getKey(),event.getScanCode())&&use.getKeyModifier().isActive(use.getKeyConflictContext()))
            useEdge(mc,event.getAction());
    }
    private static void gripInput(Minecraft mc,com.codex.blacklight.military.vehicle.VehicleBoarding b,boolean use){
        var host=mc.player.getVehicle();
        if(b==null||host==null){boardingInput.reset();return;}
        var input=boardingInput.sample(b,host.getUUID(),mc.level.getGameTime(),
                mc.screen!=null||!mc.isWindowActive()||mc.getCameraEntity()!=mc.player||mc.options.keyShift.isDown(),use,
                mc.options.keyJump.isDown(),mc.player.getYRot(),mc.player.getXRot(),
                mc.getCameraEntity()==mc.player&&mc.options.getCameraType().isFirstPerson()
                        &&!com.codex.blacklight.client.camera.CameraCompatibility.externalOwnsView());
        if(input.leap())PacketDistributor.sendToServer(new VehicleBoardingPayload(host.getUUID(),b.began(),
                VehicleBoardingPayload.Command.LEAP));
        if(input.pullId()>0)PacketDistributor.sendToServer(VehicleBoardingPayload.pull(host.getUUID(),b.began(),input.pullId()));
        else if(input.takeover())PacketDistributor.sendToServer(VehicleBoardingPayload.takeover(host.getUUID(),b.began()));
        if(input.faceControls()){
            float yaw=-host.getYRot(),pitch=0;
            if(host instanceof MilitaryVehicle v&&!v.definition().weapons().isEmpty()){
                yaw-=v.turretYaw();pitch=v.gunPitch();
            }
            float facing=mc.player.getYRot()+Mth.wrapDegrees(yaw-mc.player.getYRot());
            mc.player.setYRot(facing);mc.player.setYHeadRot(facing);mc.player.setXRot(pitch);
        }
    }
    private static void stroke(){
        var mc=Minecraft.getInstance();
        if(gripDown||mc.screen!=null||mc.player==null)return;
        var b=com.codex.blacklight.client.vehicle.BoardingPose.action(mc.player);
        if(b==null||!b.actor(mc.player.getUUID())||b.awaitingTakeover()||b.pulls()>0)return;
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
        if(mc.player==null||!(mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult hit))return false;
        var ground=com.codex.blacklight.military.vehicle.VehicleDamageBridge.vehicle(hit.getEntity());
        var host=ground==null?hit.getEntity():ground;
        if(ground==null&&!(host instanceof BlackwatchHelicopter))return false;
        var stack=mc.player.getMainHandItem();
        // Let actual resupply reach the vehicle before prototype heavy attack claims use.
        if(!stack.isEmpty())return stack.getItem() instanceof com.codex.blacklight.military.vehicle.VehicleRegistry.SupplyItem;
        var state=com.codex.blacklight.registry.ModAttachments.peekData(
                mc.player,com.codex.blacklight.registry.ModAttachments.PLAYER_STATE,null);
        boolean prototype=state!=null&&state.isInfected()&&state.isPrototypeMode();
        boolean crew=host.getPassengers().stream().anyMatch(com.codex.blacklight.entity.MilitarySoldier.class::isInstance)
                &&(ground==null?!((BlackwatchHelicopter)host).pilot().owned():ground.playerOwner()==null);
        // Preserve the existing sneak inspection on the rear of a dispatch truck.
        boolean cargo=ground!=null&&mc.player.isShiftKeyDown()&&"truck".equals(ground.chassisId())
                &&com.codex.blacklight.military.vehicle.BoardingContact.local(ground,mc.player.position()).z
                        <-ground.definition().length()*.15;
        return BoardingInput.ordinaryUse(prototype,crew,cargo);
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
        boolean boarding=com.codex.blacklight.client.vehicle.BoardingPose.attacking(mc.player);
        // Personal combat deliberately clears the vanilla key flag. The physical binding
        // still tells us if a heavy attack was held through the initial grab.
        if(boarding||suppressUse)use=SkillBindings.down(mc.options.keyUse);
        if(!use)suppressUse=false;
        if(!boarding)boardingInput.reset();
        if(mc.player==null||!(mc.player.getVehicle() instanceof MilitaryVehicle current)||current.onGrip(mc.player.getUUID())){
            pressed=0;pressedLease=null;cannon.clear();VehicleSight.clear();
        }
        if(boarding){
            var b=com.codex.blacklight.client.vehicle.BoardingPose.action(mc.player);
            if(attack){
                if(b.awaitingTakeover()||b.pulls()>0)gripDown=true;
                else stroke();
            }
            gripInput(mc,b,use);
            // A held grab / struggle button must never fire a rocket on handoff.
            suppressAttack=attack;suppressUse=use;nextAmmo=false;HelicopterControls.clear();
            while(NEXT_SEAT.consumeClick()){}while(NEXT_AMMO.consumeClick()){}
            return;
        }
        if(mc.player!=null&&mc.player.getVehicle() instanceof BlackwatchHelicopter craft){
            if(mc.screen!=null){HelicopterControls.dropTriggers();return;}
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
            if(player.getVehicle() instanceof BlackwatchHelicopter craft&&Minecraft.getInstance().screen==null
                    &&!craft.pilot().hijack().active()){
                HelicopterControls.tap(craft.pilot().lease(player.getUUID()),event.isAttack()&&!suppressAttack,
                        event.isUseItem()&&!suppressUse);
            }
            event.setCanceled(true);event.setSwingHand(false);
        }
    }
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.HIGHEST) public static void hands(RenderHandEvent event){
        var player=Minecraft.getInstance().player;
        if(player!=null&&(player.getVehicle() instanceof MilitaryVehicle||player.getVehicle() instanceof BlackwatchHelicopter))event.setCanceled(true);
    }
}
