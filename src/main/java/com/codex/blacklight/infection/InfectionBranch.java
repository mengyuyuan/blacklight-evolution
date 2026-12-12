package com.codex.blacklight.infection;

import com.codex.blacklight.entity.BlacklightInfectedHost;

/** Native-size mutations use the same immutable selector for simulation,
 * rendering and remote clients. No new NBT or encounter tier is involved. */
public final class InfectionBranch {
    private InfectionBranch(){}
    public static int index(BlacklightInfectedHost host){
        String id=host.speciesId();
        if(!supported(id)||host.giantBoss()||host.evolutionTicks()!=0||host.devourerIdentity()
                ||host.isEvolved()||host.isMetamorphosing())return -1;
        return TissueVariation.select(id,host.getUUID());
    }
    public static boolean supported(String id){
        return switch(id){
            case "minecraft:warden","minecraft:iron_golem","minecraft:wither","minecraft:ender_dragon","minecraft:snow_golem" -> true;
            default -> false;
        };
    }
    /** Smooth opening, hold and recovery relative to the server's release tick. */
    public static float loading(float elapsed,int contact){
        if(contact<1||elapsed<0)return 0;
        return TissueLineage.ramp(elapsed/Math.max(1F,contact*.83F))*
                (1-TissueLineage.ramp((elapsed-contact+2)*.31F));
    }
    public static float strike(float elapsed,int contact,int duration){
        if(contact<1||elapsed<0||elapsed>=duration)return 0;
        float t=elapsed-contact;
        return TissueLineage.ramp((t+3)/3)*(1-TissueLineage.ramp(t/Math.max(1,Math.min(10,duration-contact))));
    }
}
