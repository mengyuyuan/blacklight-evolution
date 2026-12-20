package com.codex.blacklight.client.renderer;

import com.codex.blacklight.power.HellerWeaponRules;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import static com.codex.blacklight.combat.BioBombBeat.smooth;

/** Local to the host's center. The seams grow along the rib cage instead of orbiting the model. */
final class BioBombSurface {
    private BioBombSurface() {}

    private static Vec3 skin(double angle, double h, double rx, double rz) {
        return new Vec3(Math.sin(angle) * rx, h, Math.cos(angle) * rz);
    }

    static void host(BioBombSkin mesh, LivingEntity living, long packed, double now, float partial, boolean close) {
        int stage = HellerWeaponRules.bioBombHostStage(packed);
        int fuse = Math.max(1,HellerWeaponRules.bioBombHostFuse(packed));
        double age = Math.max(0, now-HellerWeaponRules.bioBombHostStart(packed));
        if (stage == 0 || age > fuse + 4) return;
        boolean opening = stage == HellerWeaponRules.BIO_BOMB_STAGE_CONVULSE;
        boolean thrown = fuse == HellerWeaponRules.BIO_BOMB_FUSE_TICKS;
        double pulse = WeaponEffectMotion.heartbeat(age, fuse, opening);
        double stress = opening ? 1 : smooth(age/fuse);
        double split = opening ? smooth((age-1)/7) : 0;
        double flare = opening ? smooth((age-6.5)/3.5) : 0;
        double growth = growth(packed, now);
        double yaw = -Math.toRadians(Mth.rotLerp(partial,living.yBodyRotO,living.yBodyRot));
        double h = living.getBbHeight(), w = living.getBbWidth();
        boolean upright = h > w*1.65;
        double rx = Math.max(.14,w*(upright?.435:.57));
        double rz = Math.max(.12,w*(upright?.29:.65));
        double height = Math.min(h*.25,.75);
        double pulseScale = 1 + (.04+.055*stress)*pulse + split*.15;
        double width = Math.min(.09,Math.max(.032,rx*.165))*pulseScale*growth;
        double heat = .25+.22*stress+.34*pulse+.35*flare;
        double seed = (living.getId()%13)*.41;
        for (int i=0; i<(close?12:6); i++) {
            int sign = (i&1)==0 ? 1 : -1;
            boolean back = (i&2)!=0;
            double base = back ? Math.PI : 0;
            double lane = i/4;
            double sweep = sign * (1.43+.31*lane);
            int steps = close ? 10 : 5;
            Vec3[] path = new Vec3[steps+1];
            for (int j=0; j<=steps; j++) {
                double t = growth*j/steps;
                double a = base + t*sweep + sign*.10*Math.sin(t*8+lane);
                double up = (.07 + t*(.75-lane*.82) + .09*Math.sin(7*t+lane*1.3)*t)*height;
                double taut = (1+.045*Math.sin(i*3.1+t*12+pulse))*pulseScale;
                path[j] = skin(a,up,rx*taut,rz*taut).yRot((float)yaw);
            }
            mesh.muscle(path,width*(1-.19*lane),.003,seed+i,heat,(age*.083+lane*.24)%1,close);
            if (close && i%3==0) {
                Vec3 elbow=path[5];
                mesh.barb(elbow,elbow.lerp(path[8],.38).add(0,.06,0),path[8].add(0,.13*growth,0),
                        width*.48,seed+i,heat);
            }
        }
        for (int side=0;side<2;side++) {
            Vec3 center = skin(Math.PI*side,height*.09,rx,rz*pulseScale).yRot((float)yaw);
            double radius=width*(1.74+stress*.56+split*.86);
            mesh.node(center, radius*.86, radius*1.31, age*.55, heat);
            for(int i=0;i<5;i++) {
                double a=i*2.4+side;
                Vec3 ridge = new Vec3(Math.sin(a)*radius*.9, Math.cos(a)*radius*1.19,0).yRot((float)yaw);
                Vec3 mid = center.add(ridge).add(center.scale(.12));
                mesh.barb(center.add(ridge.scale(.77)).add(0,-radius,0),mid,
                        center.add(ridge.scale(.7)).add(0,radius*1.5,0),radius*.59,a,heat);
            }
        }
        if (opening || thrown) {
            int count = opening ? (close?14:8) : 5;
            Vec3 drift = living.getDeltaMovement().normalize().scale(-.5);
            for (int i=0;i<count;i++) {
                double a = i*2.39996+seed;
                double open = opening ? smooth((age-(i%4)*.78)/5) : .55;
                if (open<.01) continue;
                Vec3 d = new Vec3(Math.sin(a),.19+.71*Math.sin(i*1.86),Math.cos(a)).normalize();
                double len = (.31 + (i%5)*.12 + .46*flare)*open;
                Vec3 root = d.scale(rx*.64);
                Vec3 end = root.add(d.scale(len)).add(0,len*.19,0);
                if (thrown) end = end.add(drift);
                Vec3 bend = root.lerp(end,.58).add(Math.cos(a)*len*.24,-.15*len,-Math.sin(a)*len*.24);
                mesh.barb(root,bend,end,width*open*1.68,a,heat);
            }
        }
    }

    static double growth(long packed, double now) {
        if (HellerWeaponRules.bioBombHostStage(packed) == HellerWeaponRules.BIO_BOMB_STAGE_CONVULSE
                || HellerWeaponRules.bioBombHostFuse(packed) == HellerWeaponRules.BIO_BOMB_FUSE_TICKS) return 1;
        return .34 + .66 * smooth((now - HellerWeaponRules.bioBombImplantedAt(packed)) / 11);
    }
}
