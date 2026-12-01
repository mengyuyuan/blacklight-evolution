package com.codex.blacklight.mixin;

import com.codex.blacklight.combat.ForgeEntityTickEvent;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.common.MinecraftForge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Skip the actual update when a captured entity is frozen; keep server traversal intact. */
@Mixin(ServerLevel.class)
public abstract class ServerEntityTickMixin {
    @WrapOperation(method="tickNonPassenger",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/Entity;tick()V"))
    private void blacklight$tick(Entity entity, Operation<Void> original){
        if(MinecraftForge.EVENT_BUS.post(new ForgeEntityTickEvent.Pre(entity)))return;
        original.call(entity);
        // tick() can remove the entity and invalidate its capabilities (e.g. deathTime == 20).
        if(!entity.isRemoved())MinecraftForge.EVENT_BUS.post(new ForgeEntityTickEvent.Post(entity));
    }
    @WrapOperation(method="tickPassenger",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/Entity;rideTick()V"))
    private void blacklight$rideTick(Entity entity, Operation<Void> original){
        if(MinecraftForge.EVENT_BUS.post(new ForgeEntityTickEvent.Pre(entity)))return;
        original.call(entity);
        if(!entity.isRemoved())MinecraftForge.EVENT_BUS.post(new ForgeEntityTickEvent.Post(entity));
    }
}
