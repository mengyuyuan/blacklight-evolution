package com.codex.blacklight.city;

import com.codex.blacklight.world.GreeneHiveCave;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Actual street/building positions stay fixed; infection varies with the world seed. */
public final class FutianLayout {
    public record Port(BlockPos pos,Direction facing){}
    public record Site(String name,int minX,int minZ,int maxX,int maxZ,List<Port> ports){
        public int cellX(){return (minX+maxX)/2/FutianMap.CELL;}
        public int cellZ(){return (minZ+maxZ)/2/FutianMap.CELL;}
    }
    private static final class Sites {static final List<Site> ALL=load();}
    public static boolean sanctuary(int x,int z){return x>=320&&x<=1000&&z<=1000;}
    public static Site hive(long seed,int index){
        return Sites.ALL.get(index*4+(int)Math.floorMod(CityLayout.hash(seed,113+index,743),4));
    }
    public static CityLayout.Zone zone(long seed,int x,int z){
        if(!FutianMap.inside(x,z)||sanctuary(x,z))return CityLayout.Zone.NORMAL;
        int distance=99;
        for(int i=0;i<2;i++){var h=hive(seed,i);distance=Math.min(distance,Math.abs(x/FutianMap.CELL-h.cellX())+Math.abs(z/FutianMap.CELL-h.cellZ()));}
        if(distance<=1)return CityLayout.Zone.INFECTED;
        if(distance==2)return Math.floorMod(CityLayout.hash(seed,x/FutianMap.CELL,z/FutianMap.CELL),3)==0?CityLayout.Zone.CONFLICT:CityLayout.Zone.EDGE;
        return CityLayout.Zone.NORMAL;
    }
    public static BlockState state(long seed,int x,int y,int z){return overlay(seed,x,y,z,FutianMap.state(x,y,z));}
    /** Authoritative block state for blacklight:city including waterfront Harbor, Airport, Stadium & Fortress hubs. */
    public static BlockState cityState(long seed,int x,int y,int z){
        if(HarborLayout.bounds(x,z)&&y>=47){var m=HarborLayout.state(x,y,z);if(m!=null)return m;}
        if(!HarborLayout.bounds(x,z)&&DualUseAirportLayout.bounds(x,z)&&y>=DualUseAirportLayout.GROUND){var m=DualUseAirportLayout.state(x,y,z);if(m!=null)return m;}
        if(!HarborLayout.bounds(x,z)&&!DualUseAirportLayout.bounds(x,z)&&CivicStadiumLayout.bounds(x,z)&&y>=CivicStadiumLayout.GROUND){var m=CivicStadiumLayout.state(x,y,z);if(m!=null)return m;}
        if(!HarborLayout.bounds(x,z)&&!DualUseAirportLayout.bounds(x,z)&&!CivicStadiumLayout.bounds(x,z)&&FortressBastionLayout.bounds(x,z)&&y>=FortressBastionLayout.GROUND){var m=FortressBastionLayout.state(x,y,z);if(m!=null)return m;}
        BlockState out=FutianCivicCentre.state(x,y,z,FutianMap.state(x,y,z));
        out=finishOverlay(seed,x,y,z,out);
        if(y==CivicStadiumLayout.GROUND){
            out=CivicStadiumLayout.southApronGround(x,y,z,out);
            out=FortressBastionLayout.killZoneGround(x,y,z,out);
        }
        var den=y>=0&&y<=63?GreeneHiveCave.at(seed,x,z):null;
        return den==null?out:den.replace(y,out);
    }
    public static BlockState overlay(long seed,int x,int y,int z,BlockState base){
        base=FutianCivicCentre.state(x,y,z,base);
        base=finishOverlay(seed,x,y,z,base);
        var den=y>=0 && y<=63 ? GreeneHiveCave.at(seed,x,z) : null;
        return den==null?base:den.replace(y,base);
    }
    private static BlockState finishOverlay(long seed,int x,int y,int z,BlockState base){
        base=FutianPublicSpace.state(x,y,z,base);
        if(y<63||y>72||!FutianMap.inside(x,z)||sanctuary(x,z))return base;
        for(int i=0;i<2;i++){
            var h=hive(seed,i);
            if(x<h.minX||x>h.maxX||z<h.minZ||z>h.maxZ)continue;
            if(y==65)for(var port:h.ports)if(port.pos.getX()==x&&port.pos.getZ()==z)
                return CityBlocks.HATCH.get().defaultBlockState().setValue(CityHatchBlock.FACING,port.facing);
        }
        if(zone(seed,x,z)!=CityLayout.Zone.INFECTED)return base;
        double tissue=CityLayout.tissue(seed,x,z);
        if(y==63){
            if(tissue>.48&&(base.is(Blocks.GRASS_BLOCK)||base.is(Blocks.DIRT)||base.is(Blocks.MOSS_BLOCK)))return CityBlocks.FLESH.get().defaultBlockState();
        }else if(y<64+tissue*9&&base.isSolid()&&!base.hasBlockEntity()&&base.getFluidState().isEmpty()){
            long hash=CityLayout.hash(seed,x,z);
            return (Math.floorMod(hash,17)==0?CityBlocks.SAC:Math.floorMod(hash,9)==0?CityBlocks.VEIN:CityBlocks.FLESH).get().defaultBlockState();
        }
        return base;
    }
    /** Pure headless-verifiable hub guard: blacklight:world (cityHubs=false) never overwrites MotherPlazaStructure Lot #3. */
    public static boolean columnUsesStadium(boolean cityHubs, int x, int z) {
        return cityHubs && !HarborLayout.bounds(x, z) && !DualUseAirportLayout.bounds(x, z) && CivicStadiumLayout.bounds(x, z);
    }

    /** Resolve the tile and costly roof geometry once for a vertical column, not once per block. */
    static final class Column {
        private final long seed;
        private final int x,z;
        private final FutianMap.Tile tile;
        private final FutianCivicCentre.Geometry geometry;
        final int top;private final boolean harbor,airport,stadium,fortress,cityHubs,allowFortress;
        private final GreeneHiveCave.Column den;
        private final boolean overlayCandidate;
        private final BlockState hivePort65;
        private final boolean infectedZone;
        private final double columnTissue;
        private final long columnHash;
        Column(long seed,int x,int z,FutianMap.Tile tile){
            this(seed,x,z,tile,false);
        }
        Column(long seed,int x,int z,FutianMap.Tile tile,boolean cityHubs){
            this(seed,x,z,tile,cityHubs,true);
        }
        Column(long seed,int x,int z,FutianMap.Tile tile,boolean cityHubs,boolean allowFortress){
            den=GreeneHiveCave.at(seed,x,z);
            this.seed=seed;this.x=x;this.z=z;this.tile=tile;
            geometry=FutianCivicCentre.geometry(x,z);
            this.cityHubs=cityHubs;this.allowFortress=allowFortress;
            harbor=cityHubs&&HarborLayout.bounds(x,z);
            airport=cityHubs&&!harbor&&DualUseAirportLayout.bounds(x,z);
            stadium=columnUsesStadium(cityHubs,x,z);
            fortress=cityHubs&&allowFortress&&!harbor&&!airport&&!stadium&&FortressBastionLayout.bounds(x,z);
            int baseTop=Math.max(72,Math.max(tile==null?63:tile.top(x&15,z&15),
                Math.max(geometry.inside()?geometry.cover()+2:63,FutianPublicSpace.top(x,z))));
            top=harbor?HarborLayout.DECK+40
                    :airport?Math.max(baseTop,DualUseAirportLayout.top(x,z))
                    :stadium?Math.max(baseTop,CivicStadiumLayout.top(x,z))
                    :fortress?Math.max(baseTop,FortressBastionLayout.top(x,z))
                    :baseTop;
            overlayCandidate=FutianMap.inside(x,z)&&!sanctuary(x,z);
            BlockState port=null;
            if(overlayCandidate){
                for(int i=0;i<2&&port==null;i++){
                    var h=hive(seed,i);
                    if(x<h.minX||x>h.maxX||z<h.minZ||z>h.maxZ)continue;
                    for(var p:h.ports)if(p.pos.getX()==x&&p.pos.getZ()==z){port=CityBlocks.HATCH.get().defaultBlockState().setValue(CityHatchBlock.FACING,p.facing);break;}
                }
            }
            hivePort65=port;
            infectedZone=overlayCandidate&&zone(seed,x,z)==CityLayout.Zone.INFECTED;
            columnTissue=infectedZone?CityLayout.tissue(seed,x,z):0.0;
            columnHash=infectedZone?CityLayout.hash(seed,x,z):0L;
        }
        private BlockState finishOverlayCached(int y,BlockState base){
            base=FutianPublicSpace.state(x,y,z,base);
            if(y<63||y>72||!overlayCandidate)return base;
            if(y==65&&hivePort65!=null)return hivePort65;
            if(!infectedZone)return base;
            if(y==63){
                if(columnTissue>.48&&(base.is(Blocks.GRASS_BLOCK)||base.is(Blocks.DIRT)||base.is(Blocks.MOSS_BLOCK)))return CityBlocks.FLESH.get().defaultBlockState();
            }else if(y<64+columnTissue*9&&base.isSolid()&&!base.hasBlockEntity()&&base.getFluidState().isEmpty()){
                return (Math.floorMod(columnHash,17)==0?CityBlocks.SAC:Math.floorMod(columnHash,9)==0?CityBlocks.VEIN:CityBlocks.FLESH).get().defaultBlockState();
            }
            return base;
        }
        BlockState state(int y){return state(y,false);}
        BlockState state(int y,boolean civilian){
            if(y<0||y>=FutianMap.HEIGHT)return Blocks.VOID_AIR.defaultBlockState();
            if(y>top)return Blocks.AIR.defaultBlockState();
            if(harbor&&y>=47){var material=HarborLayout.state(x,y,z);if(material!=null)return material;}
            if(airport&&y>=DualUseAirportLayout.GROUND){var material=DualUseAirportLayout.state(x,y,z);if(material!=null)return material;}
            if(stadium&&y>=CivicStadiumLayout.GROUND){var material=CivicStadiumLayout.state(x,y,z);if(material!=null)return material;}
            if(fortress&&y>=FortressBastionLayout.GROUND){var material=FortressBastionLayout.state(x,y,z);if(material!=null)return material;}
            var base=y<63||tile==null?FutianMap.state(x,y,z):tile.state(x&15,y,z&15);
            if(y>=63){
                var civic=FutianCivicCentre.state(x,y,z,base,geometry);
                base=civilian?FutianPublicSpace.state(x,y,z,civic):finishOverlayCached(y,civic);
                if(y==63&&cityHubs){
                    base=CivicStadiumLayout.southApronGround(x,y,z,base);
                    if(allowFortress&&!civilian){
                        base=FortressBastionLayout.killZoneGround(x,y,z,base);
                    }
                }
            }
            return civilian||den==null?base:den.replace(y,base);
        }
    }
    static Column column(long seed,int x,int z){
        return new Column(seed,x,z,FutianMap.inside(x,z)?FutianMap.tile(x>>4,z>>4):null,false);
    }
    static Column cityColumn(long seed,int x,int z){
        return cityColumn(seed,x,z,true);
    }
    static Column cityColumn(long seed,int x,int z,boolean allowFortress){
        return new Column(seed,x,z,FutianMap.inside(x,z)?FutianMap.tile(x>>4,z>>4):null,true,allowFortress);
    }
    private static List<Site> load(){
        try(var stream=FutianLayout.class.getResourceAsStream("/data/blacklight/city/futian/hives.json")){
            if(stream==null)throw new IllegalStateException("Missing Futian hive sites");
            var result=new ArrayList<Site>();
            for(var e:JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonArray()){
                var j=e.getAsJsonObject();var bounds=j.getAsJsonArray("bounds");var ports=new ArrayList<Port>();
                for(var p:j.getAsJsonArray("ports")){var a=p.getAsJsonObject();ports.add(new Port(new BlockPos(a.get("x").getAsInt(),a.get("y").getAsInt(),a.get("z").getAsInt()),Direction.byName(a.get("facing").getAsString())));}
                if(ports.size()!=7||ports.stream().anyMatch(p->p.facing==null))throw new IllegalStateException("Invalid Futian hive");
                result.add(new Site(j.get("name").getAsString(),bounds.get(0).getAsInt(),bounds.get(1).getAsInt(),bounds.get(2).getAsInt(),bounds.get(3).getAsInt(),List.copyOf(ports)));
            }
            if(result.size()!=8)throw new IllegalStateException("Expected four west and four east hive sites");
            return List.copyOf(result);
        }catch(java.io.IOException ex){throw new IllegalStateException(ex);}
    }
    private FutianLayout(){}
}
