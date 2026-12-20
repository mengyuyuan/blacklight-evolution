package com.codex.blacklight.infection;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** One saved outbreak clock for the save, shared by every dimension. */
public final class OutbreakData extends SavedData {
    public static final int MIN_RATE_PERCENT = 0;
    public static final int DEFAULT_RATE_PERCENT = 100;
    public static final int MAX_RATE_PERCENT = 500;
    private boolean active;private long started;
    private int spawnRatePercent = DEFAULT_RATE_PERCENT;
    private int infectionChancePercent = DEFAULT_RATE_PERCENT;
    private int infectionSpeedPercent = DEFAULT_RATE_PERCENT;
    private final java.util.Set<String> seeded=new java.util.HashSet<>();
    public boolean seeded(String dimension){return seeded.contains(dimension);}
    // Older saves could record the attempt before any mob joined the level.
    private final java.util.Set<String> unconfirmed=new java.util.HashSet<>();
    public boolean unconfirmed(String dimension){return unconfirmed.contains(dimension);}
    public void markSeeded(String dimension){
        boolean added=seeded.add(dimension);
        if(unconfirmed.remove(dimension)||added)setDirty();
    }
    private static void loadDimensions(CompoundTag tag,String key,java.util.Set<String> target){
        var list=tag.getList(key,net.minecraft.nbt.Tag.TAG_STRING);
        for(int i=0;i<list.size();i++)target.add(list.getString(i));
    }
    private static void saveDimensions(CompoundTag tag,String key,java.util.Set<String> source){
        var list=new net.minecraft.nbt.ListTag();
        for(var dimension:source)list.add(net.minecraft.nbt.StringTag.valueOf(dimension));
        tag.put(key,list);
    }
    public static OutbreakData get(MinecraftServer server){return server.overworld().getDataStorage().computeIfAbsent(new Factory<>(OutbreakData::new,OutbreakData::load),"blacklight_outbreak");}
    public boolean active(){return active;}
    public long elapsed(long now){return active?Math.max(0,now-started):0;}
    public boolean start(long now){if(active)return false;active=true;started=Math.max(0,now);setDirty();return true;}
    public int spawnRatePercent(){return spawnRatePercent;}
    public int infectionChancePercent(){return infectionChancePercent;}
    public int infectionSpeedPercent(){return infectionSpeedPercent;}
    public double spawnRateMultiplier(){return spawnRatePercent/100.0D;}
    public double infectionChanceMultiplier(){return infectionChancePercent/100.0D;}
    public double infectionSpeedMultiplier(){return infectionSpeedPercent/100.0D;}
    public boolean setTuning(int spawn,int chance,int speed){
        int ns=clampRate(spawn),nc=clampRate(chance),nv=clampRate(speed);
        if(ns==spawnRatePercent&&nc==infectionChancePercent&&nv==infectionSpeedPercent)return false;
        spawnRatePercent=ns;infectionChancePercent=nc;infectionSpeedPercent=nv;setDirty();return true;
    }
    public static int clampRate(int percent){return Math.max(MIN_RATE_PERCENT,Math.min(MAX_RATE_PERCENT,percent));}
    public static double spawnRateMultiplier(net.minecraft.server.level.ServerLevel level){
        return level==null||level.getServer()==null?1.0D:get(level.getServer()).spawnRateMultiplier();
    }
    public static double infectionChanceMultiplier(net.minecraft.server.level.ServerLevel level){
        return level==null||level.getServer()==null?1.0D:get(level.getServer()).infectionChanceMultiplier();
    }
    public static double infectionSpeedMultiplier(net.minecraft.server.level.ServerLevel level){
        return level==null||level.getServer()==null?1.0D:get(level.getServer()).infectionSpeedMultiplier();
    }
    public static int scaleCap(int baseCap,double multiplier){
        if(multiplier<=0.0D||baseCap<=0)return 0;
        return Math.max(1,(int)Math.round(baseCap*multiplier));
    }
    public static int scaleInterval(int baseInterval,double multiplier){
        if(multiplier<=0.0D)return Integer.MAX_VALUE;
        return Math.max(20,(int)Math.round(Math.max(20,baseInterval)/multiplier));
    }
    public static double scaleChance(double baseChance,double multiplier){
        if(multiplier<=0.0D||baseChance<=0.0D)return 0.0D;
        return Math.min(1.0D,Math.max(0.0D,baseChance*multiplier));
    }
    public static int scalePercentChance(int basePercent,double multiplier){
        if(multiplier<=0.0D||basePercent<=0)return 0;
        return Math.min(100,Math.max(0,(int)Math.round(basePercent*multiplier)));
    }
    public static OutbreakData load(CompoundTag tag,HolderLookup.Provider registry){var d=new OutbreakData();d.active=tag.getBoolean("active");d.started=Math.max(0,tag.getLong("started"));
        d.spawnRatePercent=tag.contains("spawnRatePercent",net.minecraft.nbt.Tag.TAG_ANY_NUMERIC)?clampRate(tag.getInt("spawnRatePercent")):DEFAULT_RATE_PERCENT;
        d.infectionChancePercent=tag.contains("infectionChancePercent",net.minecraft.nbt.Tag.TAG_ANY_NUMERIC)?clampRate(tag.getInt("infectionChancePercent")):DEFAULT_RATE_PERCENT;
        d.infectionSpeedPercent=tag.contains("infectionSpeedPercent",net.minecraft.nbt.Tag.TAG_ANY_NUMERIC)?clampRate(tag.getInt("infectionSpeedPercent")):DEFAULT_RATE_PERCENT;
        loadDimensions(tag,"seeded",d.seeded);
        if(tag.contains("unconfirmedSeeds",net.minecraft.nbt.Tag.TAG_LIST)){
            loadDimensions(tag,"unconfirmedSeeds",d.unconfirmed);
            d.unconfirmed.retainAll(d.seeded);
        }else d.unconfirmed.addAll(d.seeded);
        return d;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registry){tag.putBoolean("active",active);tag.putLong("started",started);
        tag.putInt("spawnRatePercent",spawnRatePercent);tag.putInt("infectionChancePercent",infectionChancePercent);tag.putInt("infectionSpeedPercent",infectionSpeedPercent);
        saveDimensions(tag,"seeded",seeded);
        saveDimensions(tag,"unconfirmedSeeds",unconfirmed);
        return tag;
    }
}
