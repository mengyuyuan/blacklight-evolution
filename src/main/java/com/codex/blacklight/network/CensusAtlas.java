package com.codex.blacklight.network;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

public record CensusAtlas(long clock, boolean futian,boolean legacy,List<Cell> cells,List<Squad> squads,Lens lens) {
    public enum Lens { PERSONAL, PROTOTYPE, ARMY, WATCH }
    public static final CensusAtlas EMPTY=new CensusAtlas(0,false,false,List.of(),List.of(),Lens.PERSONAL);
    public CensusAtlas(long clock,boolean futian,boolean legacy,List<Cell> cells,List<Squad> squads){
        this(clock,futian,legacy,cells,squads,Lens.PERSONAL);
    }
    public record Squad(BlockPos target,BlockPos home,int members,int reserve,int lost,String objective,String status,boolean watch){}
    public record Range(int low,int high){}
    public record Contact(long time,int covered){
        public static final Contact UNKNOWN=new Contact(-1,0);
    }
    /** Counts follow the resident's eight activity states. Older surveys have no activity breakdown. */
    public record Daily(int dayTick,List<Integer> activities){
        public static final Daily UNKNOWN=new Daily(-1,List.of());
        public Daily{activities=List.copyOf(activities);}
        void write(FriendlyByteBuf b){
            b.writeVarInt(dayTick);
            b.writeCollection(activities,(out,count)->out.writeVarInt(count));
        }
        static Daily read(FriendlyByteBuf b){
            int tick=b.readVarInt();
            return new Daily(tick,b.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,8),in->in.readVarInt()));
        }
    }
    public record Cell(int x,int z,long time,int covered,int total,int residents,int infected,int soldiers,int posts,
                       int hives,int shelters,int guards,int zone,int sources,boolean occupied,int wards,long reconAt,int hungry,int displaced,int rations,Daily daily,Contact contact){
        public Range estimate(boolean red,long now){
            int observed=red?infected:residents;
            if(observed<0||red&&contact.time<0)return new Range(-1,-1);
            int area=red?contact.covered:covered,missing=Math.max(0,total-area);
            int knownRisk=zone<0?1:zone;
            double prior=red?.035+.065*knownRisk+.10*Math.min(hives,3)+.08*(occupied?1:0):.04+.04*(2-knownRisk)+.035*Math.min(posts,4);
            double density=(observed+12*prior)/(area+12.);
            int age=(int)Math.clamp((now-(red?contact.time:time))/100,0,24);
            double evidence=1+Math.min(posts,2)*.18+.30*(Integer.bitCount(sources)-1);
            double margin=missing*(.10+density)/Math.sqrt(1+area/9.)/evidence;
            double drift=age*(1+observed*.12);
            return new Range(Math.max(0,(int)Math.floor(observed+Math.max(0,missing*density-margin)-drift)),
                    (int)Math.ceil(observed+missing*density+margin+drift));
        }
    }
    public CensusAtlas{cells=List.copyOf(cells);squads=List.copyOf(squads);}
    public Cell at(int x,int z){for(var cell:cells)if(cell.x==x&&cell.z==z)return cell;return null;}
    public void write(FriendlyByteBuf b){
        b.writeVarLong(clock);b.writeBoolean(futian);b.writeBoolean(legacy);b.writeEnum(lens);
        b.writeCollection(cells,(o,c)->{o.writeInt(c.x);o.writeInt(c.z);o.writeVarLong(c.time);
            for(int n:new int[]{c.covered,c.total,c.residents,c.infected,c.soldiers,c.posts,c.hives,c.shelters,c.guards,c.zone,c.sources})o.writeVarInt(n);
            o.writeBoolean(c.occupied);o.writeByte(c.wards);o.writeVarLong(c.reconAt);o.writeVarInt(c.hungry);o.writeVarInt(c.displaced);o.writeVarInt(c.rations);c.daily.write(o);
            o.writeVarLong(c.contact.time);o.writeVarInt(c.contact.covered);});
        b.writeCollection(squads,(o,s)->{o.writeBlockPos(s.target);o.writeBlockPos(s.home);o.writeVarInt(s.members);o.writeVarInt(s.reserve);o.writeVarInt(s.lost);
            o.writeUtf(s.objective,24);o.writeUtf(s.status,40);o.writeBoolean(s.watch);});
    }
    public static CensusAtlas read(FriendlyByteBuf b){
        long now=b.readVarLong();boolean futian=b.readBoolean(),legacy=b.readBoolean();Lens lens=b.readEnum(Lens.class);
        return new CensusAtlas(now,futian,legacy,b.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,64),
                o->new Cell(o.readInt(),o.readInt(),o.readVarLong(),o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readVarInt(),
                        o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readBoolean(),o.readUnsignedByte(),o.readVarLong(),o.readVarInt(),o.readVarInt(),o.readVarInt(),Daily.read(o),new Contact(o.readVarLong(),o.readVarInt()))),
                b.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,8),o->new Squad(o.readBlockPos(),o.readBlockPos(),o.readVarInt(),o.readVarInt(),o.readVarInt(),o.readUtf(24),o.readUtf(40),o.readBoolean())),lens);
    }
}
