package com.codex.blacklight.network;

import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class SwarmPayloadTest {
    @Test void surveyBoundsReflectCoverageSourcesAndAgeAndRoundTripWithARealZero(){
        var day=new CensusAtlas.Daily(4000,List.of(1,4,0,1,0,0,1,1));
        var partial=new CensusAtlas.Cell(-1,1,100,32,256,8,0,3,1,0,2,3,0,1,false,1,-1,2,1,4,day,new CensusAtlas.Contact(100,32));
        var corroborated=new CensusAtlas.Cell(-1,1,100,32,256,8,0,3,1,0,2,3,0,7,false,1,100,2,1,4,day,new CensusAtlas.Contact(100,32));
        var complete=new CensusAtlas.Cell(-1,1,100,256,256,8,0,3,1,0,2,3,0,7,false,1,100,2,1,4,day,new CensusAtlas.Contact(100,256));
        assertTrue(corroborated.estimate(false,100).high()<partial.estimate(false,100).high());
        assertTrue(corroborated.estimate(true,500).high()>corroborated.estimate(true,100).high());
        assertEquals(new CensusAtlas.Range(0,0),complete.estimate(true,100));
        var survey=new CensusAtlas(100,false,false,List.of(partial),List.of(new CensusAtlas.Squad(new BlockPos(-5,70,300),BlockPos.ZERO,3,1,2,"COLONY","AMMUNITION",false)));
        var buf=new FriendlyByteBuf(Unpooled.buffer());try{survey.write(buf);var decoded=CensusAtlas.read(buf);
            assertEquals(survey,decoded);assertNull(decoded.at(0,0));assertFalse(buf.isReadable());}finally{buf.release();}
    }
    @Test void explicitSelectionAndNegativeCoordinatesSurviveRoundTrip() {
        var order = new SwarmCommandPayload("stance_advance", 2, -1, new BlockPos(-21, -48, 130), List.of(7, 820));
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            SwarmCommandPayload.STREAM_CODEC.encode(buf, order);
            assertEquals(order, SwarmCommandPayload.STREAM_CODEC.decode(buf));
            assertFalse(buf.isReadable());
        } finally { buf.release(); }
    }

    @Test void rosterPreservesUnlockAndGroupAssignments() {
        var state = new SwarmStatePayload(true, 2, 24, List.of(
                new SwarmStatePayload.Member(1904, 1, "hold"), new SwarmStatePayload.Member(22, 4, "move")));
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            SwarmStatePayload.STREAM_CODEC.encode(buf, state);
            assertEquals(state, SwarmStatePayload.STREAM_CODEC.decode(buf));
            assertFalse(buf.isReadable());
        } finally { buf.release(); }
    }

    @Test void snapshotPreservesDestinationsCombatTargetsAndRemoteOwnership() {
        var state = new SwarmStatePayload(true, 2, 72, 13, 21, List.of(
                new SwarmStatePayload.Member(1, 1, "hold", BlockPos.ZERO, -1),
                new SwarmStatePayload.Member(2, 1, "move", new BlockPos(-200, -45, 800), -1,
                        "defend", true, new BlockPos(10, -40, 49), 48),
                new SwarmStatePayload.Member(3, 2, "attack", null, 1904),
                new SwarmStatePayload.Member(4, 3, "campaign", null, 225),
                new SwarmStatePayload.Member(5, 4, "follow")));
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            SwarmStatePayload.STREAM_CODEC.encode(buf, state);
            assertEquals(state, SwarmStatePayload.STREAM_CODEC.decode(buf));
            assertFalse(buf.isReadable());
        } finally { buf.release(); }
    }
}
