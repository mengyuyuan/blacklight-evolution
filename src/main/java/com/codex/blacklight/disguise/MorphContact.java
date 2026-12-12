package com.codex.blacklight.disguise;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Select against occupied space, including the lower contact area of a tall disguise. */
final class MorphContact {
    private MorphContact() {}

    static Vec3 closest(AABB bounds, Vec3 point) {
        return new Vec3(Math.max(bounds.minX, Math.min(point.x, bounds.maxX)),
                Math.max(bounds.minY, Math.min(point.y, bounds.maxY)),
                Math.max(bounds.minZ, Math.min(point.z, bounds.maxZ)));
    }

    static double score(Vec3 eye, Vec3 look, double feet, AABB bounds, double range, boolean melee) {
        Vec3 to = closest(bounds, eye).subtract(eye);
        double distance = to.length();
        if (distance > range) return Double.POSITIVE_INFINITY;
        if (distance < .001) return 0;
        var direct = bounds.clip(eye, eye.add(look.scale(range)));
        if (direct.isPresent()) return eye.distanceTo(direct.get());
        double facing = to.dot(look) / distance;
        if (melee && facing < .70 && Math.abs(look.y) < .75 && bounds.maxY >= feet-.15 && bounds.minY <= eye.y) {
            // A small target at our feet can be below the view ray even when it is directly ahead.
            double horizontal = to.horizontalDistance();
            if (horizontal < .001) return range + distance;
            double flat = (to.x*look.x+to.z*look.z)/(horizontal*look.horizontalDistance());
            if (horizontal <= 2.75 && flat >= .76) facing = flat;
        }
        return facing >= .70 ? range + distance * (1.2-facing) : Double.POSITIVE_INFINITY;
    }

    static boolean clear(ServerLevel level, ServerPlayer player, Vec3 eye, Vec3 at) {
        return eye.distanceToSqr(at) < 1e-7 || level.clip(new ClipContext(eye, at, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, player)).getType()==HitResult.Type.MISS;
    }

    static LivingEntity find(ServerLevel level, ServerPlayer player, Vec3 eye, Vec3 look, double range, boolean melee) {
        LivingEntity best=null;
        double bestScore=Double.POSITIVE_INFINITY;
        var region=player.getBoundingBox().expandTowards(look.scale(range)).inflate(2);
        for (var victim : level.getEntitiesOfClass(LivingEntity.class, region,
                e -> MorphSkillExecutor.isValidSkillTarget(player,e))) {
            AABB bounds=victim.getBoundingBox();
            double score=score(eye,look,player.getY(),bounds,range,melee);
            if (!(score<bestScore)) continue;
            Vec3 at=bounds.clip(eye,eye.add(look.scale(range))).orElseGet(()->closest(bounds,eye));
            if (!clear(level,player,eye,at)) continue;
            best=victim;
            bestScore=score;
        }
        return best;
    }
}
