package com.codex.blacklight.city;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.core.HolderLookup;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** Survey the actual harbor blocks a chunk at a time. Each group of four longitudinal
 * strips is a report on that stretch of the model. Stored values are last observations. */
@EventBusSubscriber(modid="blacklight")
public final class HarborCondition extends SavedData {
    private static final int STRIPS=16;
    private final byte[][] survey={new byte[STRIPS],new byte[STRIPS]};
    private final boolean[] wreck=new boolean[2];
    private boolean underway;
    public static void afloat(ServerLevel l,int condition){var d=get(l);d.underway=true;for(int i=0;i<16;i++)d.survey[0][i]=(byte)((condition>>(2*(i/4)))&3);d.wreck[0]=(condition&256)!=0;d.lastSeen[0]=l.getGameTime();d.setDirty();}
    public static boolean launched(ServerLevel l){return get(l).underway;}
    private final long[] lastSeen={-1,-1};
    long surveyedAt(int ship){return lastSeen[ship];}
    private int cursor;
    private final java.util.BitSet[] settled={new java.util.BitSet(),new java.util.BitSet()};
    private final int[] nextColumn=new int[2];
    static HarborCondition get(ServerLevel l){return l.getDataStorage().computeIfAbsent(new Factory<>(HarborCondition::new,HarborCondition::load),"blacklight_harbor_condition");}
    private static boolean harbor(ServerLevel l){return l.dimension()==CityTravel.CITY&&CitySystem.futian(l);}
    @SubscribeEvent public static void tick(LevelTickEvent.Post event){
        if(!(event.getLevel() instanceof ServerLevel l)||l.getGameTime()%5!=0||!harbor(l))return;
        var data=get(l);int strip=data.cursor++%32;
        data.observe(l,strip/STRIPS,strip%STRIPS);
        if(data.cursor==32)data.cursor=0;
        for(int ship=0;ship<2;ship++)if(data.wreck[ship]&&(ship!=0||!data.underway))data.settle(l,ship);
    }
    void observe(ServerLevel l,int ship,int strip){
        if(ship==0&&underway)return;
        boolean ford=ship==0;
        int length=ford?HarborLayout.LENGTH:155;
        int z0=(ford?HarborLayout.NORTH:HarborLayout.NORTH+105)+strip*length/STRIPS;
        int z1=(ford?HarborLayout.NORTH:HarborLayout.NORTH+105)+(strip+1)*length/STRIPS;
        int deck=ford?HarborLayout.DECK:68;
        // Check the deck and the structure beneath it. Unloaded strips keep their last report.
        int count=0,missing=0;
        for(int z=z0;z<z1;z++){
            int x0=ford?HarborLayout.WEST+HarborLayout.rail(z-HarborLayout.NORTH,1):530;
            int x1=ford?HarborLayout.WEST+HarborLayout.rail(z-HarborLayout.NORTH,2):549;
            for(int x=x0;x<=x1;x++)for(int y=deck;y>=deck-3;y-=3){
            var at=new BlockPos(x,y,z);
            if(!l.isPositionEntityTicking(at))return;
            var original=HarborLayout.block(x,y,z);
            if(original==null||original==Blocks.AIR||original==Blocks.WATER)continue;
            count++;if(l.getBlockState(at).getCollisionShape(l,at).isEmpty())missing++;
        }}
        if(count==0)return;
        if(lastSeen[ship]!=l.getGameTime()){lastSeen[ship]=l.getGameTime();setDirty();}
        byte state=(byte)(missing*3>=count?3:missing>0?2:1);
        if(survey[ship][strip]!=state){survey[ship][strip]=state;setDirty();}
        int failed=0;for(int i=0;i<4;i++)if(section(ship,i)==3)failed++;
        if(failed>=3&&!wreck[ship]){wreck[ship]=true;setDirty();}
    }
    private int section(int ship,int part){
        int state=1,failed=0;boolean known=true;
        for(int i=part*4;i<part*4+4;i++){int n=survey[ship][i];known&=n!=0;if(n>=2)state=2;if(n==3)failed++;}
        return failed>=2?3:state==2?2:known?1:0;
    }
    int sectionState(int ship,int part){return section(Math.clamp(ship,0,1),Math.clamp(part,0,3));}
    /** Restore missing structural blocks in damaged strips of this section; returns true only when real hull blocks are repaired. */
    boolean repairSection(ServerLevel l,int ship,int part){
        if(ship<0||ship>1||part<0||part>3||wreck[ship]||(ship==0&&underway))return false;
        boolean ford=ship==0;
        int length=ford?HarborLayout.LENGTH:155;
        int deck=ford?HarborLayout.DECK:68;
        int repaired=0;
        boolean reobserved=false;
        for(int i=part*4;i<part*4+4&&repaired<16;i++){
            if(survey[ship][i]<2)continue;
            int z0=(ford?HarborLayout.NORTH:HarborLayout.NORTH+105)+i*length/STRIPS;
            int z1=(ford?HarborLayout.NORTH:HarborLayout.NORTH+105)+(i+1)*length/STRIPS;
            for(int z=z0;z<z1&&repaired<16;z++){
                int x0=ford?HarborLayout.WEST+HarborLayout.rail(z-HarborLayout.NORTH,1):530;
                int x1=ford?HarborLayout.WEST+HarborLayout.rail(z-HarborLayout.NORTH,2):549;
                for(int x=x0;x<=x1&&repaired<16;x++)for(int y=deck;y>=deck-3&&repaired<16;y-=3){
                    var at=new BlockPos(x,y,z);
                    if(!l.isPositionEntityTicking(at))continue;
                    var original=HarborLayout.block(x,y,z);
                    if(original==null||original==Blocks.AIR||original==Blocks.WATER)continue;
                    if(l.getBlockState(at).getCollisionShape(l,at).isEmpty()){
                        var state=HarborLayout.state(x,y,z);
                        if(l.setBlockAndUpdate(at,state!=null?state:original.defaultBlockState()))repaired++;
                    }
                }
            }
            observe(l,ship,i);
            reobserved=true;
        }
        if(repaired>0||reobserved)setDirty();
        return repaired>0;
    }
    int report(int ship){
        int packed=(wreck[ship]?256:0)|(underway&&ship==0?512:0);
        for(int i=0;i<4;i++)packed|=section(ship,i)<<(2*i);
        return packed;
    }
    /** The moored hull sits in shallow water. Settle original masonry in small batches.
     * A modified column or one carrying a container stays in place with its contents. */
    void settle(ServerLevel level,int ship){
        boolean ford=ship==0;int width=ford?HarborLayout.BEAM:20,length=ford?HarborLayout.LENGTH:155;
        int area=width*length,changed=0;
        if(settled[ship].nextClearBit(0)>=area)return;
        for(int tries=0;tries<128&&changed<10;tries++){
            int index=nextColumn[ship];nextColumn[ship]=(index+1)%area;
            if(settled[ship].get(index))continue;
            int row=index/width,x=(ford?HarborLayout.WEST:530)+index%width;
            int z=(ford?HarborLayout.NORTH:HarborLayout.NORTH+105)+row;
            if(!level.isPositionEntityTicking(new BlockPos(x,HarborLayout.SEA,z)))continue;
            settleColumn(level,ford,x,z,(ford?3:5)+row*(ford?3:5)/(length-1));
            settled[ship].set(index);changed++;setDirty();
        }
    }
    private static void settleColumn(ServerLevel level,boolean ford,int x,int z,int drop){
        int low=ford?53:58,high=ford?HarborLayout.DECK+40:91;
        var slices=new net.minecraft.world.level.block.state.BlockState[high-low+1];
        boolean exists=false;
        for(int y=low-drop;y<=high+1;y++){
            var p=new BlockPos(x,y,z);
            if(level.getBlockEntity(p)!=null)return;
            var state=level.getBlockState(p);
            if(state.isAir()||state.is(Blocks.WATER))continue;
            var model=HarborLayout.block(x,y,z);
            var legacy=HarborLayout.exterior(x,y,z);
            if((model==null||!state.is(model))&&(legacy==null||!state.is(legacy))||y>high||y<low)return;
            slices[y-low]=state;exists=true;
        }
        if(!exists)return;
        for(int y=low-drop;y<=high;y++){
            var p=new BlockPos(x,y,z);var to=y+drop<=high?slices[y+drop-low]:null;
            if(to==null){
                if(y<low||slices[y-low]==null)continue;
                to=(y<=HarborLayout.SEA?Blocks.WATER:Blocks.AIR).defaultBlockState();
            }
            if(!level.getBlockState(p).equals(to))level.setBlock(p,to,net.minecraft.world.level.block.Block.UPDATE_CLIENTS|net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE);
        }
    }
    static boolean unavailable(ServerLevel l,boolean escort){return harbor(l)&&get(l).wreck[escort?1:0];}
    /** Public cross-package query for aircraft carrier (escort=false) / DDG-79 destroyer (escort=true) loss. */
    public static boolean isShipLost(ServerLevel l,boolean escort){return l!=null&&unavailable(l,escort);}
    public static boolean deckClosed(ServerLevel l,BlockPos pad){
        if(pad==null||!harbor(l)||!pad.equals(HarborLayout.pad(true,0))&&!pad.equals(HarborLayout.pad(true,1)))return false;
        var data=get(l);return data.wreck[0]||data.section(0,(pad.getZ()-HarborLayout.NORTH)*4/HarborLayout.LENGTH)==3;
    }
    @Override public CompoundTag save(CompoundTag n,HolderLookup.Provider regs){
        n.putBoolean("underway",underway);
        n.putLongArray("lastSurvey",lastSeen);
        for(int i=0;i<2;i++){n.putByteArray("strips"+i,survey[i]);n.putBoolean("wreck"+i,wreck[i]);n.putLongArray("settled"+i,settled[i].toLongArray());n.putInt("next"+i,nextColumn[i]);}return n;
    }
    static HarborCondition load(CompoundTag n,HolderLookup.Provider regs){
        var data=new HarborCondition();
        data.underway=n.getBoolean("underway");
        var times=n.getLongArray("lastSurvey");if(times.length==2)System.arraycopy(times,0,data.lastSeen,0,2);
        for(int i=0;i<2;i++){var raw=n.getByteArray("strips"+i);if(raw.length==STRIPS)data.survey[i]=raw;data.wreck[i]=n.getBoolean("wreck"+i);data.settled[i]=java.util.BitSet.valueOf(n.getLongArray("settled"+i));data.nextColumn[i]=n.getInt("next"+i);}
        return data;
    }
}
