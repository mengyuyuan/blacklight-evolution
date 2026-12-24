package com.codex.blacklight.network;

import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/** A single grip input. The server owns the target, current frame and one-use windows. */
public record VehicleBoardingPayload(UUID vehicle,long started,Command command,int pullId) implements CustomPacketPayload {
    // Preserve the original wire ordinals. MOUNT is the grab binding, TAKEOVER is a fresh use press on a rail.
    public enum Command { STROKE, HOLD, RELEASE, LEAP, MOUNT, TAKEOVER, PULL, LEAVE_CABIN }
    public VehicleBoardingPayload(UUID vehicle,long started,Command command){this(vehicle,started,command,0);}
    public static VehicleBoardingPayload pull(UUID vehicle,long began,int id){
        return new VehicleBoardingPayload(vehicle,began,Command.PULL,id);
    }
    public static VehicleBoardingPayload leaveCabin(UUID vehicle){return new VehicleBoardingPayload(vehicle,0,Command.LEAVE_CABIN);}
    public static VehicleBoardingPayload mount(UUID vehicle){return new VehicleBoardingPayload(vehicle,0,Command.MOUNT);}
    public static VehicleBoardingPayload takeover(UUID vehicle,long began){return new VehicleBoardingPayload(vehicle,began,Command.TAKEOVER);}
    public VehicleBoardingPayload(UUID vehicle,long started){this(vehicle,started,Command.STROKE);}
    public static final Type<VehicleBoardingPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight","vehicle_boarding"));
    public static final StreamCodec<FriendlyByteBuf,VehicleBoardingPayload> STREAM_CODEC=StreamCodec.of(
            (out,value)->{
                out.writeUUID(value.vehicle);out.writeLong(value.started);out.writeEnum(value.command);
                if(value.command==Command.PULL)out.writeVarInt(value.pullId);
            },
            in->{
                UUID host=in.readUUID();
                long epoch=in.readLong();
                var command=in.readEnum(Command.class);
                return new VehicleBoardingPayload(host,epoch,command,command==Command.PULL?in.readVarInt():0);
            });
    public boolean handle(ServerPlayer sender){
        if(sender==null||sender.isRemoved()||!sender.isAlive()||sender.isSpectator())return false;
        if(command==null||vehicle==null)return false;
        if(command==Command.MOUNT)return started==0&&!sender.isPassenger()
                &&com.codex.blacklight.military.vehicle.BoardingAccess.mount(sender,sender.serverLevel().getEntity(vehicle));
        var host=sender.getVehicle();
        if(host==null||host.isRemoved()||!host.hasPassenger(sender)||host.level()!=sender.level()||!host.getUUID().equals(vehicle))return false;
        if(host instanceof com.codex.blacklight.entity.MilitaryVehicle ground)
            return switch(command){
                case STROKE -> com.codex.blacklight.military.vehicle.VehicleHijackSystem.press(sender,ground,started);
                case TAKEOVER -> com.codex.blacklight.military.vehicle.VehicleHijackSystem.takeover(sender,ground,started);
                case PULL -> com.codex.blacklight.military.vehicle.VehicleHijackSystem.pull(sender,ground,started,pullId);
                case LEAP -> com.codex.blacklight.military.vehicle.VehicleHijackSystem.detach(sender,ground,started);
                default -> false;
            };
        if(!(host instanceof com.codex.blacklight.entity.BlackwatchHelicopter craft))return false;
        var session=craft.pilot().hijack();
        return switch(command){
            case MOUNT,PULL -> false;
            case LEAVE_CABIN -> {
                // All real seats can exit, even troop seats without flight authority.
                // This cannot release another passenger or cancel a hijack on the exterior.
                if(started!=0||session.actor(sender.getUUID())||craft.pilot().slot(sender.getUUID())<0)yield false;
                sender.stopRiding();
                yield sender.getVehicle()!=craft;
            }
            case TAKEOVER -> session.takeover(sender,started);
            case STROKE -> session.press(sender,started);
            case HOLD,RELEASE -> session.hold(sender,started,command==Command.HOLD);
            case LEAP -> session.leap(sender,started);
        };
    }
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
