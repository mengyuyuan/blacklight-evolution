package com.codex.blacklight.military.aircraft;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** The hull provider owns physics and the actual container. Aircraft only remember their booking. */
public interface FlightDeck {
    record Frame(Vec3 touchdown,float yaw,BlockPos store,boolean laneOpen,boolean operational){
        public Frame(Vec3 touchdown,float yaw,BlockPos store){this(touchdown,yaw,store,true,true);}
    }
    Frame locate(ServerLevel level,UUID hull,BlockPos slot,UUID plane);
}
