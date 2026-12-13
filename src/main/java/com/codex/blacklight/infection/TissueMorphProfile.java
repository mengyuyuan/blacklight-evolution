package com.codex.blacklight.infection;

import static com.codex.blacklight.infection.TissueCore.*;

/** The dimensions describe only the extra living tissue. They never change
 * hit boxes, native feet, stride integration or the host's attack range. */
public record TissueMorphProfile(Frame frame,TissueCore organ,TissueCore active,float strength,long original,long specialized,float pulse) {
    public enum Build { SPRINTER, YOKE, TUSK, SADDLE, SHELL, LEAPER, BURROW, COIL, WEB, FUSE, CARRION, RIB,
        MANTIS, COWL, HUNCH, WISP, GEL, HINGE, SNOW, BIRD, MOTH, STING, RAY, SHOAL, CETACEAN, LENS,
        BELL, SQUID, FORGE, ECHO, DRAKE, TRIAD, GENERIC }
    /** Width, elevation, swept length, beat speed and pigment for each host.
     * The shared frame is immutable, including on the secondary shadow pass. */
    public enum Frame {
        ALLAY(Build.MOTH,.79F,1.08F,.81F,1.42F,0x66cacd),
        BAT(Build.MOTH,1.19F,.78F,1.18F,1.64F,0xc16c71),
        BEE(Build.STING,.94F,.83F,1.15F,1.93F,0xe4a140),
        PARROT(Build.BIRD,.82F,1.27F,.95F,1.25F,0xc64453),
        PHANTOM(Build.RAY,1.32F,.47F,1.19F,.78F,0x798dcf),
        VEX(Build.MOTH,.86F,1.33F,.84F,1.72F,0xb99ece),
        COD(Build.SHOAL,.83F,.88F,1.01F,1.2F,0xc39268),
        DOLPHIN(Build.CETACEAN,.96F,.86F,1.29F,.91F,0x7396b0),
        ELDER_GUARDIAN(Build.LENS,1.22F,1.11F,.92F,.7F,0xe4b6a2),
        GUARDIAN(Build.LENS,1.06F,.95F,.87F,.92F,0x53ada5),
        PUFFERFISH(Build.LENS,.92F,1.2F,.75F,1.36F,0xe49742),
        SALMON(Build.SHOAL,.91F,.69F,1.34F,1.06F,0xe57262),
        TADPOLE(Build.SHOAL,.62F,.7F,1.41F,1.73F,0xa58352),
        TROPICAL_FISH(Build.SHOAL,.87F,1.39F,.88F,1.49F,0xf5a348),
        GHAST(Build.BELL,1.15F,.94F,.91F,.63F,0xdbada2),
        GLOW_SQUID(Build.SQUID,.96F,1.23F,.9F,1.09F,0x75fff3),
        SQUID(Build.SQUID,1.18F,.84F,1.14F,.89F,0x8583bf),

        CHICKEN(Build.BIRD,.86F,1.12F,.94F,1.62F,0xdb5947),
        COW(Build.YOKE,1.03F,.89F,.96F,.92F,0xcc967f),
        MOOSHROOM(Build.YOKE,.87F,1.25F,.96F,.79F,0xc93639),
        GOAT(Build.YOKE,.76F,1.39F,1.2F,1.03F,0xe6cbb2),
        PIG(Build.TUSK,.9F,.7F,1.04F,1.19F,0xdd947e),
        HOGLIN(Build.TUSK,1.21F,.98F,1.22F,.88F,0xc07d62),
        ZOGLIN(Build.TUSK,1.02F,1.32F,1.11F,.76F,0xaba277),
        WOLF(Build.SPRINTER,1.11F,1.07F,.87F,.94F,0x9f8e8a),
        FOX(Build.SPRINTER,.76F,.87F,1.4F,1.25F,0xd97943),
        CAT(Build.SPRINTER,.85F,1.2F,.95F,1.36F,0xbba599),
        OCELOT(Build.SPRINTER,.96F,.72F,1.12F,1.12F,0xcd9d52),
        RABBIT(Build.LEAPER,.72F,1.33F,.91F,1.68F,0xbc8a76),
        ZOMBIE(Build.CARRION,1.06F,.83F,1.08F,.94F,0x849862),
        ZOMBIE_VILLAGER(Build.COWL,.87F,1.15F,.98F,.81F,0x89774a),
        DROWNED(Build.CARRION,.96F,1.23F,.8F,.74F,0x4db4b0),
        HUSK(Build.CARRION,.78F,.98F,1.25F,1.1F,0xd2a06b),

        ARMADILLO(Build.SHELL,.91F,1.2F,.88F,.92F,0xae7054),
        TURTLE(Build.SHELL,1.3F,.46F,1.22F,.64F,0x6c9567),
        AXOLOTL(Build.LEAPER,1.25F,.61F,1.18F,1.14F,0xeb999b),
        FROG(Build.LEAPER,1.08F,.78F,.89F,1.31F,0xd68447),
        BLAZE(Build.WISP,.94F,1.34F,.8F,1.18F,0xf49038),
        BREEZE(Build.WISP,1.26F,.83F,1.02F,1.64F,0x91bfdc),
        BOGGED(Build.RIB,1.19F,.78F,.96F,.84F,0x819355),
        SKELETON(Build.RIB,.86F,1.19F,.92F,1.09F,0xd0beaa),
        STRAY(Build.RIB,1.01F,.84F,1.25F,.8F,0x8daaca),
        WITHER_SKELETON(Build.RIB,.89F,1.34F,1.22F,.93F,0x856f86),
        CAMEL(Build.SADDLE,.87F,1.36F,1.2F,.84F,0xcf956a),
        HORSE(Build.SADDLE,.83F,1.26F,1.16F,1.05F,0xa8644f),
        MULE(Build.SADDLE,.93F,.71F,1.31F,.91F,0x986856),
        DONKEY(Build.SADDLE,1.08F,.86F,.73F,1.21F,0x877977),
        SKELETON_HORSE(Build.SADDLE,.73F,1.34F,1.38F,.93F,0xd6c4a7),
        ZOMBIE_HORSE(Build.SADDLE,1.1F,.87F,1.17F,.76F,0x84a272),
        LLAMA(Build.SADDLE,.91F,1.02F,.83F,1.24F,0xdbb58b),
        TRADER_LLAMA(Build.SADDLE,1.1F,1.19F,.77F,1.09F,0x5d97ac),
        CAVE_SPIDER(Build.WEB,.79F,.66F,1.28F,1.6F,0x45958e),
        SPIDER(Build.WEB,1.18F,.94F,.89F,1.26F,0xc24a45),
        CREEPER(Build.FUSE,1.02F,1.19F,.78F,1.12F,0x92b55e),
        STRIDER(Build.FUSE,1.24F,.66F,1.22F,.9F,0xda6343),
        ENDERMAN(Build.MANTIS,.81F,1.3F,1.21F,.75F,0xa468bd),
        ENDERMITE(Build.COIL,.92F,1.19F,.82F,1.73F,0x9a62aa),
        SILVERFISH(Build.COIL,1.12F,.72F,1.31F,1.51F,0x90909a),
        EVOKER(Build.COWL,.88F,1.31F,1.06F,.89F,0xe1c895),
        ILLUSIONER(Build.COWL,1.17F,1.2F,.71F,1.24F,0x657ca5),
        VILLAGER(Build.COWL,.71F,.9F,.82F,.98F,0xc79c79),
        WANDERING_TRADER(Build.COWL,1.03F,1.12F,1.28F,.91F,0x4966ac),
        WITCH(Build.COWL,.77F,1.39F,1.17F,1.31F,0x995695),
        PILLAGER(Build.HUNCH,.82F,.86F,1.21F,1.08F,0x92544a),
        VINDICATOR(Build.HUNCH,1.12F,1.08F,.81F,.84F,0x57756e),
        GIANT(Build.HUNCH,1.26F,.73F,1.2F,.61F,0x83975b),
        PIGLIN(Build.HUNCH,.96F,1.13F,.9F,1.04F,0xd49c71),
        PIGLIN_BRUTE(Build.HUNCH,1.26F,1.07F,1.19F,.73F,0xeeb955),
        ZOMBIFIED_PIGLIN(Build.HUNCH,.81F,1.29F,1.11F,.97F,0xa4aa74),
        MAGMA_CUBE(Build.GEL,1.19F,.93F,1.03F,1.32F,0xe34720),
        SLIME(Build.GEL,.92F,1.18F,.84F,1.03F,0x76b768),
        PANDA(Build.BURROW,.86F,1.13F,.83F,.85F,0xe0d5c7),
        POLAR_BEAR(Build.BURROW,1.14F,.93F,1.24F,.65F,0xcddcea),
        RAVAGER(Build.YOKE,1.39F,.73F,1.23F,.78F,0xa39188),
        SHEEP(Build.YOKE,1.13F,1.16F,.79F,1.13F,0xdcc2ad),
        SHULKER(Build.HINGE,.91F,1.08F,1.27F,.87F,0xaa70a6),
        SNIFFER(Build.BURROW,1.32F,.68F,1.36F,.74F,0x769550),
        SNOW_GOLEM(Build.SNOW,1.1F,.94F,1.07F,1.18F,0xd39c53),
        IRON_GOLEM(Build.FORGE,1.17F,1.09F,.9F,.76F,0xb5ac9c),
        WARDEN(Build.ECHO,1.26F,.94F,.94F,.91F,0x75fff3),
        ENDER_DRAGON(Build.DRAKE,1.29F,.91F,1.32F,.77F,0xaa76cc),
        WITHER(Build.TRIAD,.9F,1.19F,1.12F,.64F,0xba88c6),
        OTHER(Build.GENERIC,1F,1F,1F,1F,0x95787a);
        final Build build;
        final float span,rise,sweep,tempo;
        final int edge;
        Frame(Build build,float span,float rise,float sweep,float tempo,int edge){
            this.build=build;this.span=span;this.rise=rise;this.sweep=sweep;this.tempo=tempo;this.edge=edge;
        }
        private static final java.util.Map<String,Frame> KNOWN=new java.util.HashMap<>();
        static {
            for(Frame frame:values())if(frame!=OTHER)
                KNOWN.put("minecraft:"+frame.name().toLowerCase(java.util.Locale.ROOT),frame);
        }
        public static Frame of(String id){return KNOWN.getOrDefault(id,OTHER);}
    }
    private static final TissueCore[] ORGANS=TissueCore.values();
    public static TissueMorphProfile sample(String species,TissueCore nativeCore,TissueInheritance genes,
                                             TissueAdaptationState state,TissueCore action){
        return sample(species,nativeCore,genes,state,action,0);
    }
    public static TissueMorphProfile sample(String species,TissueCore nativeCore,TissueInheritance genes,
                                             TissueAdaptationState state,TissueCore action,int pulseLeft){
        Frame body=Frame.of(species);
        long original=0,specialized=0;
        if(nativeCore!=null){
            if(nativeCore.specialized())specialized|=bit(nativeCore);
            else original|=bit(nativeCore);
        }
        // Stable tie breaking by enum order. Pending meals and immature organs
        // are not an instruction to grow a functional new extremity.
        TissueCore inherited=nativeCore;
        double weight=0;
        if(genes!=null&&!genes.organs().isEmpty()){
            for(TissueCore core:ORGANS){
                var detail=genes.organ(core);
                if(detail==null||!detail.mature()||detail.integrated()<=0)continue;
                if(core.specialized())specialized|=bit(core);else original|=bit(core);
                if(detail.integrated()>weight){
                    inherited=core;weight=detail.integrated();
                }
            }
        }
        boolean aquatic=switch(body.build){
            case MOTH,STING,RAY,SHOAL,CETACEAN,LENS,BELL,SQUID,DRAKE,TRIAD -> true;
            case BIRD -> body==Frame.PARROT;
            default -> false;
        };
        TissueCore expressed=inherited;
        if(state.active()){
            TissueCore diet=state.specialty(!aquatic);
            if(diet!=null)expressed=diet;
            else if(state.armored())expressed=OSTEODERM;
            else expressed=switch(state.habitat()){
                case WATER -> GILL_LAMELLA;
                case CAVE -> TONGUE;
                case FROST -> NACRE;
                case NETHER -> EXTRAORAL;
                default -> inherited;
            };
        }
        float strength=expressed==null?0:expressed!=inherited?1:weight<=0?.73F:.55F+.45F*(float)(weight/(weight+28));
        if(expressed!=null&&!expressed.specialized())original|=bit(expressed);
        return new TissueMorphProfile(body,expressed,action,strength,original,specialized,
                Math.max(0,Math.min(20,pulseLeft))*.05F);
    }
    private static long bit(TissueCore core){
        return 1L<<(core.ordinal()-(core.specialized()?PATAGIAL_WING.ordinal():0));
    }
    public boolean has(TissueCore core){
        return ((core.specialized()?specialized:original)&bit(core))!=0;
    }
    public boolean fluid(){
        return switch(frame.build){
            case MOTH,STING,RAY,SHOAL,CETACEAN,LENS,BELL,SQUID -> true;
            case BIRD -> frame==Frame.PARROT;
            default -> false;
        };
    }
    float peak(){
        return switch(frame.build){
            case WEB,COIL,SPRINTER,LEAPER,STING,MANTIS -> .22F;
            case YOKE,TUSK,SHELL,HINGE,FORGE,ECHO,BELL -> .405F;
            case GEL,SNOW,SQUID,SHOAL,DRAKE,TRIAD -> .35F;
            default -> .30F;
        };
    }
}
