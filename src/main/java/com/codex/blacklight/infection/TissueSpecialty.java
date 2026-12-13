package com.codex.blacklight.infection;

import static com.codex.blacklight.infection.TissueCore.*;

/** A mature lineage can express a basic technique without being fed an identical donor.
 * This does not write a phantom organ into the ledger or qualify a meal for inheritance. */
public final class TissueSpecialty {
    private TissueSpecialty(){}
    public static TissueCore primary(String id){
        if(id==null||!id.startsWith("minecraft:"))return null;
        return switch(id.substring(10)){
            case "cat","chicken","fox","ocelot","rabbit","spider","wolf"->TENDON;
            case "armadillo","endermite","pig","silverfish","slime","strider"->HYDRAULIC;
            case "allay","axolotl","dolphin","glow_squid","squid","drowned"->HYDROSTAT;
            case "bat","cod","enderman","phantom","salmon","skeleton","skeleton_horse","stray","tropical_fish","vex","vindicator","wither_skeleton"->BLADE;
            case "camel","donkey","husk","llama","parrot","trader_llama","turtle","zombie","zombie_villager"->CHELA;
            case "cow","goat","hoglin","horse","mooshroom","mule","ravager","sheep","zoglin","zombie_horse"->HORN;
            case "breeze","pillager","polar_bear","snow_golem","villager","wandering_trader"->SADDLE;
            case "giant","panda","piglin_brute","sniffer","shulker"->CLUB;
            case "evoker","frog","ghast","illusioner","tadpole"->TONGUE;
            case "bee","bogged","cave_spider","elder_guardian","guardian","pufferfish","witch"->CNIDOCYTE;
            case "blaze","creeper","magma_cube","piglin","zombified_piglin"->EXTRAORAL;
            default->null;
        };
    }
    public static double expression(String species,TissueAdaptationState state,TissueCore core,boolean ground,long now){
        double acquired=state.expression(core,ground);
        if(acquired>0||core==null||state.stage()<2||state.progress(now,0)<1)return acquired;
        TissueCore innate=primary(species);
        if(innate==null)innate=TissueNativePattern.of(species).preferred();
        if(innate!=core||!ground&&(core==TENDON||core==HORN||core==HYDRAULIC))return 0;
        return state.stage()==2?.46:.68;
    }
}
