package com.codex.blacklight.infection;

/** A host's source selects spacing and prey preferences. The actual movement
 * medium always comes from the living host, including existing saves. */
enum TissueEcotype {
    // regroup distance, lateral offset, vertical offset, pace, priority
    HERD    (5,   2.5,  0,    1,    Priority.PACK),
    RUNNER  (7,   3.8,  0,    1.15, Priority.PACK),
    STALKER (6,   3.2,  0,    1.1,  Priority.INJURED),
    SWARM   (3.5, 1.6,  0,    1.06, Priority.PACK),
    BRUTE   (6,   2,    0,     .96, Priority.LARGE),
    AMBUSH  (5,   1.9,  0,     .94, Priority.HOME),
    VOLLEY  (7,   3.5,  0,     .98, Priority.INJURED),
    PATROL  (5,   2.8,  0,    1.05, Priority.HOME),
    SHOAL   (3.5, 1.9,  -.6,  1.04, Priority.PACK),
    DIVER   (6,   3.1, -1.35, 1.16, Priority.INJURED),
    REEF    (6,   2.6,  -.8,   .94, Priority.HOME),
    DRIFTER (5,   2.8,  1,     .88, Priority.PACK),
    FLOCK   (4,   2.1,  1.35, 1.05, Priority.PACK),
    SWOOP   (7,   3.5,  3,    1.16, Priority.INJURED),
    HOVER   (7,   3.6,  2.5,   .93, Priority.HOME),
    BASTION (6,   2.2,  0,     .98, Priority.HOME),
    LISTENER(6,   2.6,  0,    1.06, Priority.MOVING),
    REAPER  (8,   4,    3,    1.12, Priority.INJURED),
    SKY_LORD(9,   5,    4.5,  1.1,  Priority.LARGE),
    FALLBACK(5,   2.5,  0,    1,    Priority.NONE);

    private enum Priority { NONE, PACK, INJURED, HOME, LARGE, MOVING }
    final double regroup, lateral, vertical, pace;
    private final Priority priority;

    TissueEcotype(double regroup,double lateral,double vertical,double pace,Priority priority){
        this.regroup=regroup;this.lateral=lateral;this.vertical=vertical;this.pace=pace;this.priority=priority;
    }
    double preference(int hunters,double health,boolean local,double width,boolean moving){
        return switch(priority){
            case PACK -> hunters==1?3:0;
            case INJURED -> 7*(1-Math.min(1,health));
            case HOME -> local?6:0;
            case LARGE -> Math.min(6,Math.max(0,width-.5)*5);
            case MOVING -> moving?7:0;
            case NONE -> 0;
        };
    }
    static TissueEcotype of(String species){
        if(species==null||!species.startsWith("minecraft:"))return FALLBACK;
        return switch(species.substring(10)){
            case "cow","pig","sheep","mooshroom","goat","llama","trader_llama","panda","sniffer" -> HERD;
            case "camel","donkey","horse","mule","skeleton_horse","zombie_horse","strider" -> RUNNER;
            case "fox","cat","ocelot","wolf","enderman","spider","cave_spider" -> STALKER;
            case "chicken","endermite","silverfish","slime","magma_cube","rabbit","frog" -> SWARM;
            case "giant","hoglin","zoglin","ravager","polar_bear","piglin_brute","vindicator" -> BRUTE;
            case "armadillo","turtle","creeper","shulker","drowned","breeze" -> AMBUSH;
            case "skeleton","stray","bogged","illusioner","evoker","witch","pillager","snow_golem" -> VOLLEY;
            case "villager","wandering_trader","piglin","zombified_piglin","zombie","zombie_villager",
                    "husk","wither_skeleton" -> PATROL;
            case "cod","salmon","tropical_fish","tadpole" -> SHOAL;
            case "dolphin","axolotl" -> DIVER;
            case "guardian","elder_guardian","pufferfish" -> REEF;
            case "squid","glow_squid" -> DRIFTER;
            case "allay","parrot","bat","bee" -> FLOCK;
            case "vex","phantom" -> SWOOP;
            case "ghast","blaze" -> HOVER;
            case "iron_golem" -> BASTION;
            case "warden" -> LISTENER;
            case "wither" -> REAPER;
            case "ender_dragon" -> SKY_LORD;
            default -> FALLBACK;
        };
    }
}
