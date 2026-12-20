package com.codex.blacklight.client.renderer;

/** Reduce only secondary geometry. Always keep the main cue and the moving silhouette. */
public enum CombatDetail {
    NEAR(.08,40,10), MEDIUM(.20,17,6), DISTANT(.40,9,3);
    final double sampleStep;
    final int samples,coil;
    CombatDetail(double step,int samples,int coil){this.sampleStep=step;this.samples=samples;this.coil=coil;}
    public static CombatDetail at(double distanceSquared){
        return distanceSquared<24*24?NEAR:distanceSquared<48*48?MEDIUM:DISTANT;
    }
    public boolean simpleSleeve(){return this==DISTANT;}
}
