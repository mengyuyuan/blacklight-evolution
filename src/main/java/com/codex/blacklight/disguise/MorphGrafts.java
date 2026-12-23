package com.codex.blacklight.disguise;

import com.codex.blacklight.infection.*;
import net.minecraft.nbt.CompoundTag;

import java.nio.ByteBuffer;
import java.util.EnumMap;
import java.util.EnumSet;

import static com.codex.blacklight.infection.TissueCore.*;

/** Only integrated tissue travels with a morph. Never copy the victim's meals, timers,
 * pending rewards, operation IDs, entities or donor NBT to a player. */
final class MorphGrafts {
    static final String KEY="BlacklightGrafts";
    // Stable wire table. Append only, independent of future enum reordering.
    private static final TissueCore[] IDS={
            MUSCLE, CARAPACE, JAW, GRASP, CREST, TENDON,
            HYDRAULIC, HYDROSTAT, BLADE, CHELA, HORN, PHARYNX,
            SADDLE, CLUB, TONGUE, CNIDOCYTE, GIZZARD, FERMENT,
            ABSORPTIVE, PANCREAS, CROP, FAT, EXTRAORAL, GILL_RAKER,
            GILL_LAMELLA, LUNG, AIRFLOW, BOOK_LUNG, TRACHEA, HEART,
            BRANCHIAL_HEART, SPLEEN, VASCULAR, OSTEODERM, NACRE, PATAGIAL_WING,
            CAUDAL_PROPULSOR, SETAL_PAD, MUCUS_SHEATH, ROLLING_SHIELD, AUTOTOMY_RING, CHROMATOPHORE,
            QUILL_FIELD, COMPOUND_EYE, INFRARED_PIT, ECHOLOCATION, OLFACTORY_TURBINATE, ELECTRORECEPTOR,
            LATERAL_LINE, VESTIBULAR_ORGAN, HEPATIC_LOBE, NEPHRIC_FILTER, SALT_GLAND, MALPIGHIAN_TUBULE,
            ELECTRIC_ORGAN, COUNTERCURRENT_RETE, ADRENAL_COMPLEX, VENOM_GLAND, CORROSIVE_GLAND, BIPARTITE_REACTOR,
            SILK_GLAND, SPINNERET, ADHESIVE_PAPILLA, ALARM_GLAND, INK_SAC, BLASTEMA_NICHE,
            HEMATOPOIETIC_MARROW, THYMIC_ORGAN, LYMPH_NODE_CHAIN, ECDYSIAL_COMPLEX, BROOD_POUCH, BUDDING_DISC
    };
    private static final int FULL=14, DENSE=7;
    private MorphGrafts(){}

    static void capture(CompoundTag appearance,TissueInheritance genes){
        if(genes==null || genes.organs().isEmpty())return;
        int count=0;
        for(var core:IDS)if(usable(genes.organ(core)))count++;
        if(count==0)return;
        // Leave room for the host in the existing 1 KiB appearance budget. Very large
        // sets retain one byte of each visual seed and the same gameplay fields.
        int width=count<=35?FULL:DENSE;
        ByteBuffer buf=ByteBuffer.allocate(1+width*count);
        buf.put((byte)width);
        for(int i=0;i<IDS.length;i++){
            var o=genes.organ(IDS[i]);
            if(!usable(o))continue;
            buf.put((byte)i).put((byte)(o.quality().ordinal() | ((o.donorPlan()+1)<<3) | (o.weapons()<<5)));
            buf.putFloat((float)Math.max(Float.MIN_NORMAL,Math.min(Float.MAX_VALUE,o.integrated())));
            if(width==FULL)buf.putLong(o.variant());else buf.put((byte)o.variant());
        }
        appearance.putByteArray(KEY,buf.array());
    }

    static boolean usable(TissueInheritance.Organ o){
        return o!=null && o.mature() && o.integrated()>0 && Double.isFinite(o.integrated());
    }

    private static void read(CompoundTag tag,EnumSet<TissueCore> keys,EnumMap<TissueCore,TissueInheritance.Organ> out){
        if(!tag.contains(KEY,7))return;
        byte[] data=tag.getByteArray(KEY);
        if(data.length<2)return;
        int width=data[0];
        if((width!=FULL && width!=DENSE) || (data.length-1)%width!=0 || data.length>1+255*width)return;
        var buf=ByteBuffer.wrap(data);buf.get();
        while(buf.hasRemaining()){
            int code=buf.get()&255, bits=buf.get()&255;
            float points=buf.getFloat();
            long variant=width==FULL?buf.getLong():buf.get()&255;
            if(code>=IDS.length || !Float.isFinite(points) || points<=0 || (bits&7)>6)continue;
            var core=IDS[code];
            if(keys!=null)keys.add(core);
            if(out!=null)out.putIfAbsent(core,new TissueInheritance.Organ(points,0,0,0,bits>>>5,variant,
                    ((bits>>>3)&3)-1,OrganQuality.fromIndex(bits&7)));
        }
    }
    static TissueInheritance decode(CompoundTag tag){
        if(!tag.contains(KEY,7))return TissueInheritance.EMPTY;
        var map=new EnumMap<TissueCore,TissueInheritance.Organ>(TissueCore.class);
        read(tag,null,map);
        return map.isEmpty()?TissueInheritance.EMPTY:new TissueInheritance(map,0,0,false,null,0);
    }
    static void restore(CompoundTag tag,CompoundTag target,String field){
        var genes=decode(tag);
        if(!genes.organs().isEmpty())target.put(field,TissueInheritanceCodec.write(genes));
    }
    static TissueCore nativeCore(CompoundTag tag){
        return tag.contains("BlacklightHost",10)?byId(tag.getCompound("BlacklightHost").getString("NativeCore"))
                :byId(tag.getString("BlacklightNativeCore"));
    }
    static EnumSet<TissueCore> grafts(CompoundTag tag){
        var set=EnumSet.noneOf(TissueCore.class);
        read(tag,set,null);
        set.remove(nativeCore(tag));
        return set;
    }
    static void identify(CompoundTag from,CompoundTag to){
        if(!from.contains(KEY,7))return;
        var set=grafts(from);
        if(set.isEmpty())return;
        var ids=new byte[set.size()];
        int n=0;
        for(int i=0;i<IDS.length;i++)if(set.contains(IDS[i]))ids[n++]=(byte)i;
        to.putByteArray(KEY,ids);
    }
    static int code(TissueCore core){
        for(int i=0;i<IDS.length;i++)if(core==IDS[i])return i+1;
        return 0;
    }
    static TissueCore choice(int code){return code>0 && code<=IDS.length?IDS[code-1]:null;}
    static boolean eligible(CompoundTag tag){
        if(tag==null)return false;
        var host=tag.getCompound("BlacklightHost");
        return !host.getBoolean("Colossal")
                && (!host.getBoolean("Evolved") || tag.contains(KEY,7) && !decode(tag).organs().isEmpty());
    }
    static boolean has(DisguiseIdentity id,TissueCore core){
        if(id==null || !id.profile().stats().nativeInfected() || !eligible(id.appearance()))return false;
        var tag=id.appearance();
        return nativeCore(tag)==core || tag.contains(KEY,7) && grafts(tag).contains(core);
    }
}
