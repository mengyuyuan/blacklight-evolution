package com.codex.blacklight.network;

import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.nbt.CompoundTag;

/** One assignment, including the last issued order when signal is unavailable. */
public record WingRoll(UUID assignment,BlockPos goal,UUID captain,UUID previous,String order,boolean cut,boolean ended,
                      int ranks,int lost,List<Integer> types,List<Integer> fallen){
    public WingRoll{types=List.copyOf(types);fallen=List.copyOf(fallen);}
    public void write(FriendlyByteBuf b){b.writeUUID(assignment);b.writeNullable(goal,(o,p)->o.writeBlockPos(p));
        b.writeNullable(captain,(o,id)->o.writeUUID(id));b.writeNullable(previous,(o,id)->o.writeUUID(id));b.writeUtf(order,24);
        b.writeBoolean(cut);b.writeBoolean(ended);b.writeVarInt(ranks);b.writeVarInt(lost);
        for(int n:types)b.writeVarInt(n);for(int n:fallen)b.writeVarInt(n);}
    public static WingRoll read(FriendlyByteBuf b){return new WingRoll(b.readUUID(),b.readNullable(o->o.readBlockPos()),
        b.readNullable(o->o.readUUID()),b.readNullable(o->o.readUUID()),b.readUtf(24),b.readBoolean(),b.readBoolean(),
        b.readVarInt(),b.readVarInt(),six(b),six(b));}
    private static List<Integer> six(FriendlyByteBuf b){return java.util.stream.IntStream.range(0,6).map(i->b.readVarInt()).boxed().toList();}
    public CompoundTag save(){var n=new CompoundTag();n.putUUID("id",assignment);if(goal!=null)n.putLong("goal",goal.asLong());
        if(captain!=null)n.putUUID("chief",captain);if(previous!=null)n.putUUID("prior",previous);n.putString("order",order);n.putBoolean("cut",cut);
        n.putInt("ranks",ranks);n.putInt("lost",lost);n.putIntArray("types",types);n.putIntArray("fallen",fallen);return n;}
    public static WingRoll load(CompoundTag n){return new WingRoll(n.getUUID("id"),n.contains("goal")?BlockPos.of(n.getLong("goal")):null,
        n.hasUUID("chief")?n.getUUID("chief"):null,n.hasUUID("prior")?n.getUUID("prior"):null,n.getString("order"),n.getBoolean("cut"),true,
        n.getInt("ranks"),n.getInt("lost"),java.util.Arrays.stream(n.getIntArray("types")).boxed().toList(),java.util.Arrays.stream(n.getIntArray("fallen")).boxed().toList());}
}
