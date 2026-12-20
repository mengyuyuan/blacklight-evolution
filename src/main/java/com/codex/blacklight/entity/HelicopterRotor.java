package com.codex.blacklight.entity;

/** Authoritative shaft speed. Network quantisation must never feed the simulation. */
final class HelicopterRotor {
    private float speed;

    float speed(){return speed;}

    void restore(float saved,boolean airborneLegacy){
        speed=Float.isFinite(saved)?Math.min(1F,Math.max(0F,saved)):(airborneLegacy?1F:0F);
    }

    void tick(boolean powered){
        // Avoid an extra start tick from rounding 80 accumulated float increments.
        if(powered){
            speed+=.0125F;
            if(speed>=1F-1e-6F)speed=1F;
        }else speed=Math.max(0F,speed-.018F);
    }

    boolean shouldSync(float lastSent){
        return speed!=lastSent&&(speed==0F||speed==1F||Math.abs(speed-lastSent)>=.03F);
    }
}
