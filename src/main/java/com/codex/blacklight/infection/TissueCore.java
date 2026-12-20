package com.codex.blacklight.infection;

/** Stable native bias. Additional earned organs coexist in TissueInheritance. */
public enum TissueCore {
    MUSCLE("organ_muscle"), CARAPACE("organ_carapace"), JAW("organ_jaw"), GRASP("organ_grasp"), CREST("organ_crest"),
    TENDON("elastic_tendon"), HYDRAULIC("hydraulic_extensor"), HYDROSTAT("muscular_hydrostat"),
    BLADE("cutting_blade"), CHELA("chela"), HORN("ramming_horn"), PHARYNX("pharyngeal_jaw"),
    SADDLE("saddle_spring"), CLUB("dactyl_club"), TONGUE("ballistic_tongue"), CNIDOCYTE("cnidocyte_battery"),
    GIZZARD("gizzard"), FERMENT("fermentation_chamber"), ABSORPTIVE("absorptive_gut"), PANCREAS("digestive_pancreas"), CROP("crop"), FAT("fat_body"),
    EXTRAORAL("extraoral_gland"), GILL_RAKER("gill_raker"),
    GILL_LAMELLA("gill_lamella"), LUNG("bronchial_lung"), AIRFLOW("avian_airflow"), BOOK_LUNG("book_lung"), TRACHEA("tracheal_network"),
    HEART("main_heart"), BRANCHIAL_HEART("branchial_heart"), SPLEEN("splenic_reservoir"), VASCULAR("vascular_stolon"),
    OSTEODERM("osteoderm"), NACRE("nacre_shield"),
    PATAGIAL_WING("patagial_wing"), CAUDAL_PROPULSOR("caudal_propulsor"), SETAL_PAD("setal_pad"),
    MUCUS_SHEATH("mucus_sheath"), ROLLING_SHIELD("rolling_shield"), AUTOTOMY_RING("autotomy_ring"),
    CHROMATOPHORE("chromatophore"), QUILL_FIELD("quill_field"), COMPOUND_EYE("compound_eye"),
    INFRARED_PIT("infrared_pit"), ECHOLOCATION("echolocation"), OLFACTORY_TURBINATE("olfactory_turbinate"),
    ELECTRORECEPTOR("electroreceptor"), LATERAL_LINE("lateral_line"), VESTIBULAR_ORGAN("vestibular_organ"),
    HEPATIC_LOBE("hepatic_lobe"), NEPHRIC_FILTER("nephric_filter"), SALT_GLAND("salt_gland"),
    MALPIGHIAN_TUBULE("malpighian_tubule"), ELECTRIC_ORGAN("electric_organ"), COUNTERCURRENT_RETE("countercurrent_rete"),
    ADRENAL_COMPLEX("adrenal_complex"), VENOM_GLAND("venom_gland"), CORROSIVE_GLAND("corrosive_gland"),
    BIPARTITE_REACTOR("bipartite_reactor"), SILK_GLAND("silk_gland"), SPINNERET("spinneret"),
    ADHESIVE_PAPILLA("adhesive_papilla"), ALARM_GLAND("alarm_gland"), INK_SAC("ink_sac"),
    BLASTEMA_NICHE("blastema_niche"), HEMATOPOIETIC_MARROW("hematopoietic_marrow"), THYMIC_ORGAN("thymic_organ"),
    LYMPH_NODE_CHAIN("lymph_node_chain"), ECDYSIAL_COMPLEX("ecdysial_complex"), BROOD_POUCH("brood_pouch"),
    BUDDING_DISC("budding_disc");
    public final String id;
    private final String key;
    TissueCore(String id){this.id=id;key="blacklight:"+id;}
    private static final TissueCore[] BASES={MUSCLE,CARAPACE,JAW,GRASP,CREST};
    /** Frozen aggregate.2 mapping. Never use the expanded enum length here. */
    public static TissueCore forSeed(long seed){return BASES[(int)(TissueGrowth.sample(TissueGrowth.mix(seed),846)*5)];}
    /** New IDs append to the original 35. Serialized IDs and five-way visual seed buckets never move. */
    public boolean specialized(){return ordinal()>=PATAGIAL_WING.ordinal();}
    public int socketRole(){return switch(this){
        case COMPOUND_EYE,INFRARED_PIT,ECHOLOCATION,OLFACTORY_TURBINATE,ELECTRORECEPTOR,VESTIBULAR_ORGAN,
                SALT_GLAND,VENOM_GLAND,CORROSIVE_GLAND,BIPARTITE_REACTOR,ADHESIVE_PAPILLA->1;
        case SETAL_PAD->4;
        default->0;
    };}
    public boolean legacy(){return ordinal()<5;}
    public boolean digestive(){return switch(this){case GIZZARD,FERMENT,ABSORPTIVE,PANCREAS,CROP,FAT,GILL_RAKER->true;default->false;};}
    public boolean vital(){return switch(this){case GILL_LAMELLA,LUNG,AIRFLOW,BOOK_LUNG,TRACHEA,HEART,BRANCHIAL_HEART,SPLEEN->true;default->false;};}
    public boolean colonial(){return this==VASCULAR;}
    public boolean defensive(){return this==OSTEODERM||this==NACRE;}
    public String key(){return key;}
    public TissueCore structuralBias(){return switch(this){
        case TENDON,HYDRAULIC->MUSCLE;case HYDROSTAT,CHELA,BLADE->GRASP;
        case HORN,OSTEODERM,NACRE->CARAPACE;case PHARYNX,TONGUE,CROP,EXTRAORAL,GILL_RAKER,GILL_LAMELLA->JAW;
        case SADDLE,CLUB,GIZZARD,FERMENT,ABSORPTIVE,PANCREAS,FAT,LUNG,AIRFLOW,BOOK_LUNG,TRACHEA,HEART,BRANCHIAL_HEART,SPLEEN,VASCULAR->MUSCLE;case CNIDOCYTE->GRASP;
        case MUCUS_SHEATH,ROLLING_SHIELD,AUTOTOMY_RING,CHROMATOPHORE,QUILL_FIELD,ECDYSIAL_COMPLEX->CARAPACE;
        case COMPOUND_EYE,INFRARED_PIT,ECHOLOCATION,OLFACTORY_TURBINATE,ELECTRORECEPTOR,LATERAL_LINE,VESTIBULAR_ORGAN,ALARM_GLAND->CREST;
        case VENOM_GLAND,CORROSIVE_GLAND,BIPARTITE_REACTOR,ADHESIVE_PAPILLA,SALT_GLAND->JAW;
        case SETAL_PAD,SILK_GLAND,SPINNERET->GRASP;
        default->specialized()?MUSCLE:this;
    };}
    private static final int[][] VISUAL_SEEDS=visualSeeds();
    /** Four shapes per primary organ: a finite cache that cannot silently
     * give a jaw host the armour/crest kit of an unrelated truncated seed. */
    public static int visualSeed(long seed){return VISUAL_SEEDS[forSeed(seed).ordinal()][(int)(TissueGrowth.mix(seed)&3)];}
    public static int visualSeed(TissueCore core,long donorVariant){return VISUAL_SEEDS[core.structuralBias().ordinal()][(int)(TissueGrowth.mix(donorVariant)&3)];}
    private static int[][] visualSeeds(){
        int[][] seeds=new int[5][4];int[] count=new int[5];int remaining=20;
        for(int seed=0;remaining>0;seed++){
            int core=forSeed(seed).ordinal();if(count[core]<4){seeds[core][count[core]++]=seed;remaining--;}
        }
        return seeds;
    }
    private static final java.util.Map<String,TissueCore> IDS=index();
    private static java.util.Map<String,TissueCore> index(){
        var ids=new java.util.HashMap<String,TissueCore>();
        for(var c:values()){ids.put(c.id,c);ids.put(c.key(),c);}
        return java.util.Map.copyOf(ids);
    }
    public static TissueCore byId(String id){return id==null||id.isEmpty()?null:IDS.get(id);}
    // Specialist donors are selected only at creation. A saved NativeCore always takes precedence.
    private static final TissueCore[] COMMON={MUCUS_SHEATH,AUTOTOMY_RING,CHROMATOPHORE,QUILL_FIELD,
        COMPOUND_EYE,INFRARED_PIT,ECHOLOCATION,OLFACTORY_TURBINATE,VESTIBULAR_ORGAN,HEPATIC_LOBE,
        NEPHRIC_FILTER,ELECTRIC_ORGAN,COUNTERCURRENT_RETE,ADRENAL_COMPLEX,VENOM_GLAND,CORROSIVE_GLAND,
        BIPARTITE_REACTOR,ADHESIVE_PAPILLA,ALARM_GLAND,BLASTEMA_NICHE,HEMATOPOIETIC_MARROW,
        THYMIC_ORGAN,LYMPH_NODE_CHAIN,ECDYSIAL_COMPLEX,BROOD_POUCH,BUDDING_DISC};
    private static final TissueCore[] MARINE={CAUDAL_PROPULSOR,ELECTRORECEPTOR,LATERAL_LINE,SALT_GLAND,INK_SAC};
    private static final TissueCore[] TERRESTRIAL={PATAGIAL_WING,SETAL_PAD,ROLLING_SHIELD,MALPIGHIAN_TUBULE,SILK_GLAND,SPINNERET};
    public static TissueCore forNewHost(long seed,int plan,boolean water){
        if(TissueGrowth.sample(TissueGrowth.mix(seed),2513)<.4F){
            TissueCore[] pool=TissueGrowth.sample(TissueGrowth.mix(seed),2514)<.72F?COMMON:water?MARINE:TERRESTRIAL;
            return pool[(int)(TissueGrowth.sample(TissueGrowth.mix(seed),2515)*pool.length)];
        }
        TissueCore[] choices=water?new TissueCore[]{MUSCLE,CARAPACE,JAW,GRASP,CREST,HYDROSTAT,PHARYNX,TONGUE,CNIDOCYTE,GIZZARD,ABSORPTIVE,PANCREAS,CROP,FAT,EXTRAORAL,GILL_RAKER,GILL_LAMELLA,LUNG,HEART,BRANCHIAL_HEART,SPLEEN,OSTEODERM,NACRE}
                :plan==2?new TissueCore[]{MUSCLE,CARAPACE,JAW,GRASP,CREST,HYDRAULIC,CHELA,BLADE,SADDLE,CNIDOCYTE,GIZZARD,ABSORPTIVE,PANCREAS,CROP,FAT,EXTRAORAL,BOOK_LUNG,TRACHEA,HEART,SPLEEN,VASCULAR,OSTEODERM,NACRE}
                :new TissueCore[]{MUSCLE,CARAPACE,JAW,GRASP,CREST,TENDON,HYDROSTAT,BLADE,CHELA,HORN,PHARYNX,SADDLE,CLUB,TONGUE,CNIDOCYTE,GIZZARD,FERMENT,ABSORPTIVE,PANCREAS,CROP,FAT,EXTRAORAL,GILL_LAMELLA,LUNG,AIRFLOW,BOOK_LUNG,TRACHEA,HEART,SPLEEN,VASCULAR,OSTEODERM,NACRE};
        return choices[(int)(TissueGrowth.sample(TissueGrowth.mix(seed),1846)*choices.length)];
    }
    public static int quality(long age){return age>=816000?3:age>=240000?2:age>=72000?1:0;}
    /** Resource yield grows slowly, independently of arbitrary health edits or body size. */
    public static float yieldMultiplier(long age){return (float)(1+Math.min(2,.35*Math.log1p(Math.max(0,age)/12000D)));}
    public static int cost(int nextRank){return switch(nextRank){case 1->200;case 2->400;case 3->700;default->0;};}
}
