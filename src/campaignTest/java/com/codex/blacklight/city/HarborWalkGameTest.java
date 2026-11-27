package com.codex.blacklight.city;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.block.*;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class HarborWalkGameTest {
    @GameTest(template="blackwatch_arena",batch="interiors29")
    public static void storageAndBunksInShippedBuildingsAreReachable(GameTestHelper h){
        for(var id:List.of("large_military_base","large_blackwatch_base","military_camp","blackwatch_outpost","military_checkpoint","blackwatch_checkpoint",
                "vehicle_garage_military","vehicle_garage_blackwatch","frozen_research_station")){
            var structure=h.getLevel().getStructureManager().get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("blacklight",id)).orElseThrow();
            var n=structure.save(new net.minecraft.nbt.CompoundTag());
            var palette=n.getList("palette",10);var stations=new ArrayList<BlockPos>();
            var size=structure.getSize();int width=size.getX(),height=size.getY(),depth=size.getZ();
            // Boundary cells stand for outdoor access. Only climbable blocks allow vertical ascent.
            var terrain=new byte[width*height*depth];
            for(var item:n.getList("blocks",10)){
                var row=(net.minecraft.nbt.CompoundTag)item;var pos=row.getList("pos",3);
                int x=pos.getInt(0),y=pos.getInt(1),z=pos.getInt(2);String name=palette.getCompound(row.getInt("state")).getString("Name");
                byte kind=(byte)(name.endsWith(":ladder")?2:name.endsWith(":air")||name.endsWith("sign")||name.endsWith("carpet")||name.endsWith("torch")||name.endsWith("door")?0:1);
                terrain[(y*depth+z)*width+x]=kind;
                if(name.endsWith(":chest")||name.endsWith(":barrel")||name.endsWith("_bed"))stations.add(new BlockPos(x,y,z));
            }
            var visited=new HashSet<BlockPos>();var queue=new ArrayDeque<BlockPos>();
            int entryHeight=id.equals("frozen_research_station")?12:1;
            for(int x=0;x<width;x++){queue.add(new BlockPos(x,entryHeight,0));queue.add(new BlockPos(x,entryHeight,depth-1));}
            for(int z=0;z<depth;z++){queue.add(new BlockPos(0,entryHeight,z));queue.add(new BlockPos(width-1,entryHeight,z));}
            while(!queue.isEmpty()){
                var p=queue.removeFirst();int x=p.getX(),y=p.getY(),z=p.getZ();
                if(x<0||x>=width||y<1||y>=height-1||z<0||z>=depth)continue;
                int i=(y*depth+z)*width+x,dy=width*depth;
                if(terrain[i]==1||terrain[i+dy]==1||terrain[i-dy]==0&&terrain[i]!=2||!visited.add(p))continue;
                for(var side:Direction.Plane.HORIZONTAL){var next=p.relative(side);queue.add(next);if(terrain[i+dy]!=1)queue.add(next.above());queue.add(next.below());}
                if(terrain[i]==2||terrain[i-dy]==2){queue.add(p.above());queue.add(p.below());}
            }
            for(var station:stations)h.assertTrue(Direction.Plane.HORIZONTAL.stream().anyMatch(dir->
                    visited.contains(station.relative(dir))||visited.contains(station.relative(dir).below())||visited.contains(station.relative(dir).above())),id+" inaccessible station "+station);
            h.assertTrue(!visited.isEmpty(),id+" lacks outside access");
            System.out.println("FACILITY29 "+id+" reached="+stations.size());
        }
        h.succeed();
    }
    @GameTest(template="blackwatch_arena",batch="interiors29")
    public static void stairsAndLaddersConnectOutdoorEntriesToRooms(GameTestHelper h){
        var ford=HarborLayout.FORD;
        walk(h,ford.offset(43,1,118),ford.offset(43,-5,146),ford.offset(48,-5,152));
        walk(h,ford.offset(66,1,237),ford.offset(66,16,251));
        var escort=new BlockPos(540,68,HarborLayout.NORTH+105);
        walk(h,escort.offset(0,1,28),escort.offset(4,-5,44));
        walk(h,escort.offset(0,1,42),escort.offset(0,6,49));
        var tower=HarborLayout.AIRPORT.offset(49,0,44);
        walk(h,tower.offset(0,1,-1),tower.offset(0,16,6));
        System.out.println("INTERIOR29 carrier passage / cabin / bridge, escort cabin / bridge, airport tower: connected supported routes");
        h.succeed();
    }
    private static Block block(BlockPos p){return HarborLayout.block(p.getX(),p.getY(),p.getZ());}
    private static boolean clear(BlockPos p){var b=block(p);return b==Blocks.AIR||b==null||b==Blocks.LADDER;}
    private static boolean foot(BlockPos p){return clear(p)&&clear(p.above())&&(!clear(p.below())||block(p)==Blocks.LADDER||block(p.below())==Blocks.LADDER);}
    private static void walk(GameTestHelper h,BlockPos start,BlockPos... goals){
        var required=new HashSet<>(List.of(goals));var visited=new HashSet<BlockPos>();
        var queue=new ArrayDeque<BlockPos>();queue.add(start);
        while(!queue.isEmpty()&&!required.isEmpty()){
            var p=queue.removeFirst();if(!visited.add(p)||p.distSqr(start)>64*64||!foot(p))continue;
            required.remove(p);
            for(var dir:Direction.Plane.HORIZONTAL){var n=p.relative(dir);queue.add(n);
                if(clear(p.above(2)))queue.add(n.above());if(clear(n.above()))queue.add(n.below());}
            if(block(p)==Blocks.LADDER||block(p.below())==Blocks.LADDER){queue.add(p.above());queue.add(p.below());}
        }
        h.assertTrue(required.isEmpty(),"unreachable from "+start+": "+required);
    }
}
