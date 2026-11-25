package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.city.CityEcology;
import com.codex.blacklight.city.CityEcologyData;
import com.codex.blacklight.city.DistrictThreat;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.infection.OutbreakData;
import com.codex.blacklight.military.MilitaryFaction;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

/** Provide a crewed patrol and a clear street; its orders come from the player's municipal screen. */
public final class DeskPatrolFixture {
    public static MilitaryVehicle prepare(ServerLevel level,BlockPos post){
        var start=post.west(70).south(46);
        for(var p:BlockPos.betweenClosed(start.offset(-7,-1,-7),start.offset(44,-1,7)))
            level.setBlock(p,Blocks.STONE.defaultBlockState(),2);
        OutbreakData.get(level.getServer()).start(level.getGameTime());
        CityEcologyData.get(level).observe(CityEcology.key(level,start),level.getGameTime(),24000,2,24000,new DistrictThreat.Signal(20,3,2,4,0,0));
        return RedZoneVehicleSpawns.spawn(level,"truck",MilitaryFaction.MILITARY,start,90).orElseThrow(()->new IllegalStateException("desk patrol could not enter the street"));
    }
}
