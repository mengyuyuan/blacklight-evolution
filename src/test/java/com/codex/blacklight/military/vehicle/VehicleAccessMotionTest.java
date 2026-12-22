package com.codex.blacklight.military.vehicle;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static com.codex.blacklight.military.vehicle.VehicleAccessMotion.Port.*;
import static org.junit.jupiter.api.Assertions.*;

class VehicleAccessMotionTest {
    @Test void boardingIsNotRetriggeredByOccupancySyncOrSeatSwaps(){
        var m=new VehicleAccessMotion();
        var seats=new CompoundTag();
        var person=new UUID(7,8);
        seats.putUUID("driver",person);
        m.snapshot(seats,20);
        assertEquals(0,m.openness(LEFT,27,0));
        seats.remove("driver");
        seats.putUUID("officer",person);
        m.snapshot(seats,40);
        assertEquals(0,m.openness(RIGHT,47,0));
        seats.putUUID("passenger_2",new UUID(4,5));
        m.snapshot(seats,50);
        assertEquals(0,m.openness(REAR,50,0));
        assertEquals(.5,m.openness(REAR,53,.5f),.0001);
        assertEquals(1,m.openness(REAR,58,0));
        seats.putUUID("commander",new UUID(2,6));
        m.snapshot(seats,60);
        assertEquals(1,m.openness(HATCH,67,0));
        float before=m.openness(REAR,65,0);
        seats.remove("passenger_2");
        m.snapshot(seats,65);
        assertEquals(before,m.openness(REAR,65,0));
        assertTrue(m.openness(REAR,65,.5f)>before);
        for(int tick=66;tick<100;tick++)m.snapshot(seats,tick);
        assertEquals(0,m.openness(REAR,100,0));
        assertEquals(0,m.openness(HATCH,100,0));
    }
}
