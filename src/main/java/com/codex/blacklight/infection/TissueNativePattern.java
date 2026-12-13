package com.codex.blacklight.infection;

import static com.codex.blacklight.infection.TissueCore.*;

/** Exact registry matches only. No foreign classes, assets, or class loading hooks.
 * An affinity selects the first rotation slot, never grants an organ or a free cast. */
public enum TissueNativePattern {
    NONE(null),
    KNIGHT(BLADE), GRIEFER(CHELA), RAVAGER(HORN), VINDICATOR(BLADE),
    BEAR(CLUB), GORILLA(SADDLE), HIPPOGRYPH(HYDROSTAT),
    DECAYING(EXTRAORAL), HOUND(CHELA), FLY(CNIDOCYTE),
    CREEPER(TONGUE), MUTANT(CLUB);

    private final TissueCore preferred;
    TissueNativePattern(TissueCore preferred){this.preferred=preferred;}
    public TissueCore preferred(){return preferred;}

    public static TissueNativePattern of(String id){
        if(id==null)return NONE;
        return switch(id){
            case "spore:knight"->KNIGHT;
            case "spore:griefer"->GRIEFER;
            case "sculkhorde:sculk_ravager"->RAVAGER;
            case "sculkhorde:sculk_vindicator"->VINDICATOR;
            case "alexsmobs:grizzly_bear"->BEAR;
            case "alexsmobs:gorilla"->GORILLA;
            case "iceandfire:hippogryph"->HIPPOGRYPH;
            case "born_in_chaos_v1:decaying_zombie"->DECAYING;
            case "born_in_chaos_v1:dread_hound"->HOUND;
            case "born_in_chaos_v1:corpse_fly"->FLY;
            case "mutantmonsters:mutant_creeper"->CREEPER;
            case "mutantmonsters:mutant_zombie"->MUTANT;
            default->NONE;
        };
    }
}
