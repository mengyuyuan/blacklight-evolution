package com.codex.blacklight.client;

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
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** 10 Hz intent stream; vanilla vehicle position packets are disabled by the mechanical entity. */
@EventBusSubscriber(modid="blacklight",value=Dist.CLIENT)
public final class VehicleControls {
    private static final String CATEGORY="key.categories.blacklight_vehicles";
    private static final KeyMapping NEXT_SEAT=new KeyMapping("key.blacklight.vehicle_next_seat",InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_M,CATEGORY);
    private static final KeyMapping NEXT_AMMO=new KeyMapping("key.blacklight.vehicle_next_ammo",InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_N,CATEGORY);
    private static final KeyMapping VEHICLE_HORN=new KeyMapping("key.blacklight.vehicle_horn",InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_H,CATEGORY);
    private static UUID vehicleId,leaseId,playerId;
    private static long sequence;
    private static boolean nextAmmo;
    private static float lastCivFwd,lastCivStr;
    private static boolean lastCivBrake,lastCivHorn,prevCivHornDown;
    private static int lastCivId=-1;
    private VehicleControls(){}
    public static boolean riding(){var p=Minecraft.getInstance().player;return p!=null&&(p.getVehicle() instanceof MilitaryVehicle||p.getVehicle() instanceof BlackwatchHelicopter||p.getVehicle() instanceof com.codex.blacklight.entity.CivilianVehicle);}
    public static net.minecraft.network.chat.Component ammunitionKey(){return NEXT_AMMO.getTranslatedKeyMessage();}
    public static boolean ammunitionUnbound(){return NEXT_AMMO.isUnbound();}
    public static net.minecraft.network.chat.Component seatKey(){return NEXT_SEAT.getTranslatedKeyMessage();}
    public static boolean seatUnbound(){return NEXT_SEAT.isUnbound();}
    public static net.minecraft.network.chat.Component hornKey(){return VEHICLE_HORN.getTranslatedKeyMessage();}
    static boolean interacting(){
        var mc=Minecraft.getInstance();
        return mc.player!=null&&mc.player.getMainHandItem().isEmpty()
                &&mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult hit
                &&(com.codex.blacklight.military.vehicle.VehicleDamageBridge.vehicle(hit.getEntity())!=null||hit.getEntity() instanceof BlackwatchHelicopter||hit.getEntity() instanceof com.codex.blacklight.entity.CivilianVehicle);
    }
    public static boolean ownsInput(){return riding()||interacting()&&SkillBindings.down(Minecraft.getInstance().options.keyUse);}
    @SubscribeEvent public static void keys(RegisterKeyMappingsEvent event){event.register(NEXT_SEAT);event.register(NEXT_AMMO);event.register(VEHICLE_HORN);}
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){update();}
    public static void update(){
        if (TacticalCameraController.ownsLiveInput()) {
            while (NEXT_SEAT.consumeClick()) {}
            while (NEXT_AMMO.consumeClick()) {}
            while (VEHICLE_HORN.consumeClick()) {}
            lastCivId=-1;lastCivFwd=0F;lastCivStr=0F;lastCivBrake=false;lastCivHorn=false;prevCivHornDown=false;
            HelicopterControls.clear();
            return;
        }
        var mc=Minecraft.getInstance();
        if(mc.player!=null&&mc.player.getVehicle() instanceof BlackwatchHelicopter craft){
            while(VEHICLE_HORN.consumeClick()){}
            lastCivId=-1;prevCivHornDown=false;
            if(mc.screen!=null)return;
            while(NEXT_SEAT.consumeClick())PacketDistributor.sendToServer(new VehicleSeatPayload(craft.getUUID()));
            while(NEXT_AMMO.consumeClick())HelicopterControls.requestWeaponSwitch();
            HelicopterControls.update(craft);return;
        }
        HelicopterControls.clear();
        if(mc.player!=null&&mc.player.getVehicle() instanceof com.codex.blacklight.entity.CivilianVehicle car){
            while(NEXT_SEAT.consumeClick()){}
            while(NEXT_AMMO.consumeClick()){}
            if(mc.screen!=null){
                while(VEHICLE_HORN.consumeClick()){}
                prevCivHornDown=false;
                if(lastCivId==car.getId()&&(lastCivFwd!=0F||lastCivStr!=0F||lastCivBrake||lastCivHorn)){
                    PacketDistributor.sendToServer(new com.codex.blacklight.network.CivilianDrivePayload(car.getId(),0F,0F,false,false));
                    lastCivFwd=0F;lastCivStr=0F;lastCivBrake=false;lastCivHorn=false;
                }
                return;
            }
            float fwd=(mc.options.keyUp.isDown()?1F:0F)-(mc.options.keyDown.isDown()?1F:0F);
            float str=(mc.options.keyLeft.isDown()?1F:0F)-(mc.options.keyRight.isDown()?1F:0F);
            boolean handbrake=mc.options.keyJump.isDown();
            boolean hornClicked=false;
            while(VEHICLE_HORN.consumeClick())hornClicked=true;
            boolean hornDown=VEHICLE_HORN.isDown()||mc.options.keyAttack.isDown();
            // Emergency vehicles toggle siren once per press edge (zero hold-oscillation); civilian cars allow hold-honk
            boolean horn=car.variant().emergency?(hornClicked||(hornDown&&!prevCivHornDown)):(hornClicked||hornDown);
            prevCivHornDown=hornDown;
            boolean changed=car.getId()!=lastCivId||fwd!=lastCivFwd||str!=lastCivStr||handbrake!=lastCivBrake||horn!=lastCivHorn;
            if(!changed&&(mc.player.tickCount&1)!=0)return;
            lastCivId=car.getId();lastCivFwd=fwd;lastCivStr=str;lastCivBrake=handbrake;lastCivHorn=horn;
            PacketDistributor.sendToServer(new com.codex.blacklight.network.CivilianDrivePayload(car.getId(),fwd,str,handbrake,horn));
            return;
        }
        while(VEHICLE_HORN.consumeClick()){}
        lastCivId=-1;prevCivHornDown=false;
        if(mc.player==null || mc.level==null || !(mc.player.getVehicle() instanceof MilitaryVehicle vehicle)) {
            vehicleId=null;leaseId=null;playerId=null;sequence=0;nextAmmo=false;
            while(NEXT_SEAT.consumeClick()){}while(NEXT_AMMO.consumeClick()){}return;
        }
        if(mc.screen!=null)return;
        while(NEXT_SEAT.consumeClick())PacketDistributor.sendToServer(new VehicleSeatPayload(vehicle.getUUID()));
        while(NEXT_AMMO.consumeClick())nextAmmo=true;
        UUID lease=vehicle.controlLease(mc.player.getUUID());
        if(lease==null)return;
        if(!vehicle.getUUID().equals(vehicleId) || !lease.equals(leaseId) || !mc.player.getUUID().equals(playerId)) {
            vehicleId=vehicle.getUUID();leaseId=lease;playerId=mc.player.getUUID();sequence=0;
        }
        if((mc.player.tickCount&1)!=0)return;
        String seatId=vehicle.seatOf(mc.player.getUUID());
        var occupied=vehicle.getPassengers().stream().map(p->vehicle.seatOf(p.getUUID())).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        var seat=new SeatInput(vehicle.definition(),seatId,occupied);
        boolean driver=seat.driver();
        double forward=driver?(mc.options.keyUp.isDown()?1:0)-(mc.options.keyDown.isDown()?1:0):0;
        double steering=driver?(mc.options.keyLeft.isDown()?1:0)-(mc.options.keyRight.isDown()?1:0):0;
        int actions=seat.fireActions(mc.options.keyAttack.isDown(),mc.options.keyUse.isDown())
                |(driver&&mc.options.keyJump.isDown()?VehicleControlAuthority.BRAKE:0)
                |(nextAmmo&&seat.weaponOperator()?VehicleControlAuthority.NEXT_AMMUNITION:0);
        // The gun must converge on what the crosshair covers. The chase camera orbits above the hull,
        // so the player's raw yaw/pitch is parallel to the view ray but offset from the barrel.
        var target=ClientTargetLock.entityTarget();
        Vec3 aimPoint=target!=null&&ClientTargetLock.visibleInRange(target)?ClientTargetLock.focusPoint(target):crosshairPoint(mc,vehicle);
        Vec3 gun=gunOrigin(vehicle,mc.player.getEyePosition());
        float aimYaw=com.codex.blacklight.military.vehicle.VehicleAim.yaw(gun,aimPoint),aimPitch=com.codex.blacklight.military.vehicle.VehicleAim.pitch(gun,aimPoint);
        PacketDistributor.sendToServer(new VehicleControlPayload(vehicleId,lease,sequence++,forward,steering,
                Mth.wrapDegrees(aimYaw),Mth.clamp(aimPitch,-90,90),actions));
        nextAmmo=false;
    }
    private static Vec3 gunOrigin(MilitaryVehicle vehicle,Vec3 fallback){
        var definition=vehicle.definition();
        if(!definition.anchors().containsKey("breech_primary"))return fallback;
        var p=definition.mountWorld("breech_primary",new VehicleDefinition.Vec3(vehicle.getX(),vehicle.getY(),vehicle.getZ()),vehicle.getYRot(),vehicle.turretYaw(),vehicle.gunPitch());
        float ds=com.codex.blacklight.military.vehicle.VehicleDisplayScale.militaryChassis(vehicle.chassisId());
        return vehicle.position().add((p.x()-vehicle.getX())*ds,(p.y()-vehicle.getY())*ds,(p.z()-vehicle.getZ())*ds);
    }
    private static Vec3 crosshairPoint(Minecraft mc,MilitaryVehicle vehicle){
        var camera=mc.gameRenderer.getMainCamera();Vec3 from=camera.getPosition();
        var look=camera.getLookVector();Vec3 end=from.add(new Vec3(look.x(),look.y(),look.z()).scale(160));
        var block=mc.level.clip(new net.minecraft.world.level.ClipContext(from,end,net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,mc.player));
        if(block.getType()!=net.minecraft.world.phys.HitResult.Type.MISS)end=block.getLocation();
        var entity=net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(mc.player,from,end,new net.minecraft.world.phys.AABB(from,end).inflate(1),
                e->!ownVehicle(vehicle,e)&&e.isPickable()&&!e.isSpectator(),from.distanceToSqr(end));
        Vec3 point=entity!=null?entity.getLocation():end;
        // Never converge on our own hull: the chase camera sits inside the hull's broad-phase box.
        if(vehicle.getBoundingBox().inflate(.5).contains(point))point=from.add(new Vec3(look.x(),look.y(),look.z()).scale(160));
        return point;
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
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.HIGHEST) public static void interaction(InputEvent.InteractionKeyMappingTriggered event){
        var player=Minecraft.getInstance().player;
        if(player!=null&&(player.getVehicle() instanceof MilitaryVehicle||player.getVehicle() instanceof BlackwatchHelicopter||player.getVehicle() instanceof com.codex.blacklight.entity.CivilianVehicle)){event.setCanceled(true);event.setSwingHand(false);}
    }
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.HIGHEST) public static void hands(RenderHandEvent event){
        var player=Minecraft.getInstance().player;
        if(player!=null&&(player.getVehicle() instanceof MilitaryVehicle||player.getVehicle() instanceof BlackwatchHelicopter||player.getVehicle() instanceof com.codex.blacklight.entity.CivilianVehicle))event.setCanceled(true);
    }
}
