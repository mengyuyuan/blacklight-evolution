package com.codex.blacklight.city;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

/** A fictional civilian scenario: finite district balances, not inferred from visible NPC density.
 * Columns are unrepresented at home, local original, road/reservation, received, removed. */
final class CityHouseholds {
    static final int LOCAL=1,ROAD=2,CAMP=3,REMOVED=4;
    private final Map<Long,int[]> districts=new LinkedHashMap<>();
    private final Map<Long,Pantry> food=new HashMap<>();
    private long register=UUID.randomUUID().getMostSignificantBits(),lastMeal=-1;
    private static final class Pantry {long stock,used,shortage,grain,baked;int fedThrough;}
    boolean enabled(){return !districts.isEmpty();}
    boolean start(int total){if(enabled()||total<1||total>100_000_000)return false;
        long area=(long)FutianMap.WIDTH*FutianMap.DEPTH,used=0;int previous=0;
        for(int z=0;z<FutianMap.DEPTH;z+=256)for(int x=0;x<FutianMap.WIDTH;x+=256){used+=(long)Math.min(256,FutianMap.WIDTH-x)*Math.min(256,FutianMap.DEPTH-z);int next=(int)(total*used/area);long cell=DistrictTerritory.cell(new BlockPos(x,64,z));districts.put(cell,new int[]{next-previous,0,0,0,0});var p=new Pantry();p.stock=3L*(next-previous);food.put(cell,p);previous=next;}return true;}
    int[] counts(long cell){var n=districts.get(cell);return n==null?null:n.clone();}
    List<com.codex.blacklight.network.TheaterView.Population> view(MilitaryCampaignData d,CommandAccess.Office office){if(office==null)return List.of();var out=new ArrayList<com.codex.blacklight.network.TheaterView.Population>();districts.forEach((cell,n)->{int x=net.minecraft.world.level.ChunkPos.getX(cell),z=net.minecraft.world.level.ChunkPos.getZ(cell);var p=food.get(cell);if(office.sector(d,new BlockPos(x*256,64,z*256)))out.add(new com.codex.blacklight.network.TheaterView.Population(x,z,n[0],n[1],n[2],n[3],n[4],p.stock,p.used,p.shortage));});return out;}
    private int issued(int[] n){return n[1]+n[2]+n[3]+n[4];}
    record Citizen(int serial,UUID id,CityResident.Job job,CityResident.Activity activity,boolean hungry){}
    Citizen next(long cell,long hour){var n=districts.get(cell);return n==null?null:citizen(cell,issued(n),hour);}
    Citizen citizen(long cell,int serial,long hour){var n=districts.get(cell);if(n==null||serial<issued(n)||serial-issued(n)>=n[0])return null;
        var id=UUID.nameUUIDFromBytes(java.nio.ByteBuffer.allocate(20).putLong(register).putLong(cell).putInt(serial).array());
        var job=CityResident.Job.values()[Math.floorMod(id.hashCode(),CityResident.Job.values().length)];
        long local=Math.floorMod(hour+(serial%3)*8000L,24000L);var activity=local<9500?CityResident.Activity.WORK:local<12500?CityResident.Activity.MEET:CityResident.Activity.HOME;
        return new Citizen(serial,id,job,activity,lastMeal>=0&&serial>=food.get(cell).fedThrough);}
    boolean provision(long cell,int amount){var p=food.get(cell);if(p==null||amount<=0)return false;p.stock+=amount;return true;}
    boolean receiveGrain(long cell,long amount){var p=food.get(cell);if(p==null||amount<1||amount>Long.MAX_VALUE-p.grain)return false;p.grain+=amount;return true;}
    Set<Long> sectors(){return Set.copyOf(districts.keySet());}
    long homes(long cell){var n=districts.get(cell);return n==null?0:n[0];}
    int exportable(long cell,int limit){
        var district=districts.get(cell);if(district==null)return 0;
        return (int)Math.clamp(food.get(cell).stock-2L*district[0],0L,limit);
    }
    int loadSurplus(long cell,int limit){int n=exportable(cell,limit);if(n>0)food.get(cell).stock-=n;return n;}
    int nextMealShortfall(long cell,int limit){
        var district=districts.get(cell);
        return district==null?0:(int)Math.clamp(district[0]-food.get(cell).stock,0L,limit);
    }
    // Each game-time meal boundary is settled once. O(districts) even after a large clock jump.
    boolean advance(long now){if(!enabled())return false;long meal=now/2400;if(lastMeal<0){lastMeal=meal;districts.forEach((k,n)->food.get(k).fedThrough=issued(n)+n[0]);return true;}if(meal<=lastMeal)return false;
         long periods=meal-lastMeal;districts.forEach((k,n)->{var p=food.get(k);long needed=periods*n[0];
             long baked=Math.min(p.grain/3,needed);p.grain-=3*baked;p.baked+=baked;p.stock+=baked;
             long paid=Math.min(p.stock,needed);p.stock-=paid;p.used+=paid;p.shortage+=needed-paid;
            p.fedThrough=issued(n)+(int)Math.max(0,paid-(needed-n[0]));});lastMeal=meal;return true;}
    boolean move(long cell,int from,int to){var n=districts.get(cell);if(n==null||n[from]<=0)return false;n[from]--;n[to]++;return true;}
    CompoundTag save(){var out=new CompoundTag();if(!enabled())return out;out.putLong("register",register);out.putLong("lastMeal",lastMeal);var stores=new CompoundTag();districts.forEach((k,v)->{out.putIntArray(k.toString(),v);var p=food.get(k);stores.putLongArray(k.toString(),new long[]{p.stock,p.used,p.shortage,p.fedThrough,p.grain,p.baked});});out.put("stores",stores);return out;}
    void load(CompoundTag tag){if(tag.contains("register"))register=tag.getLong("register");lastMeal=tag.contains("lastMeal")?tag.getLong("lastMeal"):-1;var stores=tag.getCompound("stores");for(var k:tag.getAllKeys()){if(!tag.contains(k,11))continue;var v=tag.getIntArray(k);if(v.length==5&&Arrays.stream(v).allMatch(n->n>=0)){long cell;try{cell=Long.parseLong(k);}catch(NumberFormatException ignored){continue;}districts.put(cell,v);var p=new Pantry();var row=stores.getLongArray(k);if(row.length>=4){p.stock=row[0];p.used=row[1];p.shortage=row[2];p.fedThrough=(int)row[3];}if(row.length>=6){p.grain=row[4];p.baked=row[5];}food.put(cell,p);}}}
}
