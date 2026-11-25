package com.codex.blacklight.city;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

/** Select only the existing authored vessel and its campaign stores. Never assemble the seabed. */
public final class FordDeparture {
    public static BlockPos primary(){return HarborLayout.pad(true,0);}
    public static BlockPos second(){return HarborLayout.pad(true,1);}
    public static List<BlockPos> blocks(ServerLevel l){
        if(l.dimension()!=CityTravel.CITY||!CitySystem.futian(l)||HarborCondition.launched(l)||HarborCondition.unavailable(l,false))return List.of();
        var cargo=java.util.Set.of(primary().east(),second().east(),HarborLayout.post(true),HarborLayout.post(true).north(4));
        var selected=new ArrayList<BlockPos>();
        for(int z=0;z<HarborLayout.LENGTH;z++)for(int x=HarborLayout.rail(z,1);x<=HarborLayout.rail(z,2);x++){
            int wx=HarborLayout.WEST+x,wz=HarborLayout.NORTH+z;
            if(!l.hasChunkAt(new BlockPos(wx,83,wz)))return List.of();
            for(int y=53;y<=123;y++){
                var at=new BlockPos(wx,y,wz);var authored=HarborLayout.block(wx,y,wz);var actual=l.getBlockState(at);
                if(actual.isAir()||actual.is(Blocks.WATER))continue;
                if(actual.is(Blocks.BARREL)&&cargo.contains(at)){selected.add(at);continue;}
                 var legacy=HarborLayout.exterior(wx,y,wz);
                 if(authored!=null&&authored!=Blocks.GRAVEL&&actual.is(authored)
                         ||legacy!=null&&legacy!=Blocks.GRAVEL&&actual.is(legacy))selected.add(at);
                else if(y>=HarborLayout.DECK&&y<=HarborLayout.DECK+2&&actual.is(Blocks.LODESTONE))selected.add(at);
                else if(y==HarborLayout.DECK&&actual.is(Blocks.BARREL)&&l.getBlockState(at.west()).is(Blocks.LODESTONE))selected.add(at);
                else return List.of();
            }
        }
        return selected;
    }
    private FordDeparture(){}
}
