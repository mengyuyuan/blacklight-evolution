package com.codex.blacklight.city;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Special ranks are a subset of the horde totals. Old saves have only common ranks. */
final class HordeBrood {
    enum Kind { STALKER, SPITTER, SPINE, BRUTE, LURKER, ARBITER }
    final int[] ready=new int[Kind.values().length], march=ready.clone(), hurt=ready.clone(), lost=ready.clone();
    final Map<UUID,Kind> field=new LinkedHashMap<>();
    int cycle, issued;

    void born(int count){
        // Every sixteen paid births include one specialist. Over 256 births the last is a commander.
        int limit=cycle+count;
        for(int slot=1;slot<=16;slot++){
            Kind k=slot==16?Kind.ARBITER:slot==8?Kind.LURKER:slot%4==0?Kind.BRUTE:slot%2==0?Kind.SPITTER:slot%4==1?Kind.STALKER:Kind.SPINE;
            ready[k.ordinal()]+=Math.floorDiv(limit-16*slot,256)-Math.floorDiv(cycle-16*slot,256);
        }
        cycle=limit%256;
    }
    static void move(int[] from,int[] to,int total,int count){
        if(total<=0||count<=0)return;
        // Partition one cumulative interval, including the implicit common remainder.
        long cumulative=0,prior=0;
        int round=total/2;
        for(int i=0;i<from.length;i++){
            cumulative+=(long)from[i]*count;long cut=(cumulative+round)/total;
            int n=(int)(cut-prior);prior=cut;from[i]-=n;if(to!=null)to[i]+=n;
        }
    }
    Kind next(int marching){
        int special=Arrays.stream(march).sum();
        if(special==0)return null;
        int interval=Math.max(1,(int)Math.round((double)marching/special));
        if(marching>special&&issued%interval!=interval-1)return null;
        // Lead a new contact with an actual commander when the formation has one available.
        if(march[Kind.ARBITER.ordinal()]>0&&!field.containsValue(Kind.ARBITER))return Kind.ARBITER;
        for(int n=0;n<march.length;n++){
            var k=Kind.values()[Math.floorMod(issued/interval+n,march.length)];
            if(march[k.ordinal()]>0)return k;
        }
        return null;
    }
    void deployed(UUID id,Kind k){issued=(issued+1)&0x3fffffff;if(k!=null){march[k.ordinal()]--;field.put(id,k);}}
    void returned(UUID id,int[] to){var k=field.remove(id);if(k!=null&&to!=null)to[k.ordinal()]++;}
    int count(Kind k){int i=k.ordinal();return ready[i]+march[i]+hurt[i]+(int)field.values().stream().filter(value->value==k).count();}
    int lost(Kind k){return lost[k.ordinal()];}
    int suppression(){return march[Kind.SPITTER.ordinal()]+march[Kind.SPINE.ordinal()]+2*march[Kind.LURKER.ordinal()];}
    int assault(){return 2*march[Kind.BRUTE.ordinal()]+march[Kind.STALKER.ordinal()]+3*march[Kind.ARBITER.ordinal()];}
    boolean coordinated(){return march[Kind.ARBITER.ordinal()]>0;}
    void save(CompoundTag parent){
        var tag=new CompoundTag();
        tag.putInt("cycle",cycle);tag.putInt("issued",issued);tag.putIntArray("lost",lost);
        for(var k:Kind.values()){
            int i=k.ordinal();
            if(ready[i]+march[i]+hurt[i]>0)tag.putIntArray(k.name(),new int[]{ready[i],march[i],hurt[i]});
        }
        var actors=new CompoundTag();field.forEach((id,k)->actors.putString(id.toString(),k.name()));
        if(!field.isEmpty())tag.put("field",actors);parent.put("brood",tag);
    }
    void load(CompoundTag parent,StrategicHorde army){
        var tag=parent.getCompound("brood");cycle=Math.floorMod(tag.getInt("cycle"),256);issued=tag.getInt("issued")&0x3fffffff;
        int[] oldLost=tag.getIntArray("lost");if(oldLost.length==lost.length)System.arraycopy(oldLost,0,lost,0,lost.length);
        int r=army.ready,m=army.marching,h=army.wounded;
        for(var k:Kind.values()){
            var a=tag.getIntArray(k.name());if(a.length!=3)continue;int i=k.ordinal();
            r-=ready[i]=Math.clamp(a[0],0,r);m-=march[i]=Math.clamp(a[1],0,m);h-=hurt[i]=Math.clamp(a[2],0,h);
        }
        var actors=tag.getCompound("field");
        for(var id:army.field)if(actors.contains(id.toString()))for(var k:Kind.values())
            if(k.name().equals(actors.getString(id.toString()))){field.put(id,k);break;}
    }
}
