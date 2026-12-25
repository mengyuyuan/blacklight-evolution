package com.codex.blacklight.client;

import com.codex.blacklight.client.animation.RagdollDrive;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/** Only secondary detail is elastic. Don't change hit timing, gravity, collision substeps or grips. */
public final class SceneDetail {
    private SceneDetail() {}

    public static float spray(int population, double d2, boolean charged, float intensity) {
        if (intensity<=0 || !Double.isFinite(d2)) return 0;
        float factor = population<20 ? 1F : population<44 ? .72F : population<76 ? .45F : .28F;
        if (d2>40*40) factor *= .10F; // keep the leading contact, drop secondary ribbons
        else if (d2>16*16) factor *= .50F;
        else if (d2<5*5 || charged) factor = Math.max(factor,.64F);
        return factor * intensity;
    }

    /** Look up the cached active target only on a distant contact, never scan nearby entities. */
    public static double contactDistance(int victim, double d2) {
        if (d2<=16*16 || victim<0 || !Double.isFinite(d2) || ClientTargetLock.requestedId()!=victim) return d2;
        var focus=ClientTargetLock.entityTarget();
        return focus!=null && focus.getId()==victim ? 0 : d2;
    }

    public static int iterations(int original, int bodies, double d2, boolean paired) {
        if (paired || d2<6*6 || bodies<5) return original;
        if (bodies>=12 && d2>16*16) return 3;
        return Math.max(4,original-(bodies>=9 || d2>15*15 ? 2 : 1));
    }

    public static int passes(LivingEntity entity, int bodies, boolean paired, int full) {
        if (paired || entity instanceof Player || bodies<5) return full;
        var camera=Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        return iterations(full,bodies,entity.position().distanceToSqr(camera),false);
    }

    public static LivingEntity expendable(Map<LivingEntity,?> bodies) {
        var camera=Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        LivingEntity selected=null;
        double worst=Double.NEGATIVE_INFINITY;
        for (var e:bodies.keySet()) {
            double cost=e.position().distanceToSqr(camera);
            if(e instanceof Player)cost-=1e8;
            if(RagdollDrive.captured(e))cost-=1e10;
            if(selected==null || cost>worst){selected=e;worst=cost;}
        }
        return selected;
    }
}
