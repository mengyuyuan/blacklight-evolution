package com.codex.blacklight.client;

import com.codex.blacklight.config.PassiveHudConfig;
import com.codex.blacklight.power.BiomassSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;

/** Optional distance limit for the shader's second draw of ordinary mobs.
 * Never changes the main camera frustum, vanilla ground shadows or other
 * passes. Zero leaves the shader pack in charge, including on config reload. */
public final class ShaderMobShadows {
    private static int range;

    private ShaderMobShadows() {}

    static void beginFrame() {
        range=PassiveHudConfig.SPEC.isLoaded()?PassiveHudConfig.SHADER_MOB_SHADOW_DISTANCE.get():0;
    }

    static int configure(int blocks) {
        var player=Minecraft.getInstance().player;
        if(player==null||!PassiveHudConfig.SPEC.isLoaded())return 0;
        var setting=PassiveHudConfig.SHADER_MOB_SHADOW_DISTANCE;
        if(blocks>=0 && blocks<=256 && blocks!=setting.get()) {
            setting.set(blocks);
            PassiveHudConfig.SPEC.save();
        }
        int value=setting.get();
        player.displayClientMessage(value==0?Component.translatable("command.blacklight.shadow_pack"):
                Component.translatable("command.blacklight.shadow_distance",value),false);
        return 1;
    }

    public static boolean skip(Entity entity,double x,double y,double z) {
        if(range<=0 || !(entity instanceof Mob mob) || !ShaderPackCompat.shadowPass())return false;
        if(!outside(mob.getBoundingBox(),x,y,z,range))return false;
        return !mob.isVehicle() && !mob.isPassenger() && !mob.isLeashed() && !mob.hasCustomName()
                && !BiomassSystem.isBoss(mob);
    }

    static boolean outside(AABB bounds,double x,double y,double z,int radius) {
        // Use the nearest point, so a long body stays visible when an end
        // crosses the boundary. Large silhouettes cast unusually long shadows.
        if(radius<=0 || bounds.getXsize()>=3 || bounds.getYsize()>=4 || bounds.getZsize()>=3)return false;
        double dx=Math.max(Math.max(bounds.minX-x,x-bounds.maxX),0);
        double dy=Math.max(Math.max(bounds.minY-y,y-bounds.maxY),0);
        double dz=Math.max(Math.max(bounds.minZ-z,z-bounds.maxZ),0);
        double d=dx*dx+dy*dy+dz*dz;
        return Double.isFinite(d) && d>(double)radius*radius;
    }
}
