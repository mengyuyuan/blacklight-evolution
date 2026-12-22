package com.codex.blacklight.network;

import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/** A single grip input. The server owns the target, current frame and one-use windows. */
public record VehicleBoardingPayload(UUID vehicle,long started,Command command) implements CustomPacketPayload {
    public enum Command { STROKE, HOLD, RELEASE, LEAP }
    public VehicleBoardingPayload(UUID vehicle,long started){this(vehicle,started,Command.STROKE);}
    public static final Type<VehicleBoardingPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("blacklight","vehicle_boarding"));
    public static final StreamCodec<FriendlyByteBuf,VehicleBoardingPayload> STREAM_CODEC=StreamCodec.of(
            (out,value)->{out.writeUUID(value.vehicle);out.writeLong(value.started);out.writeEnum(value.command);},
            in->new VehicleBoardingPayload(in.readUUID(),in.readLong(),in.readEnum(Command.class)));
    public boolean handle(ServerPlayer sender){
        if(sender==null||sender.isRemoved()||!sender.isAlive()||sender.isSpectator())return false;
        var host=sender.getVehicle();
        if(host==null||host.isRemoved()||!host.hasPassenger(sender)||host.level()!=sender.level()||!host.getUUID().equals(vehicle))return false;
        if(host instanceof com.codex.blacklight.entity.MilitaryVehicle ground)
            return command==Command.STROKE&&com.codex.blacklight.military.vehicle.VehicleHijackSystem.press(sender,ground,started);
        if(!(host instanceof com.codex.blacklight.entity.BlackwatchHelicopter craft))return false;
        var session=craft.pilot().hijack();
        return switch(command){
            case STROKE -> session.press(sender,started);
            case HOLD,RELEASE -> session.hold(sender,started,command==Command.HOLD);
            case LEAP -> session.leap(sender,started);
        };
    }
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
