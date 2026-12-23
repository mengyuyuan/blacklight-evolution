package com.codex.blacklight.mixin.client;

import com.codex.blacklight.client.audio.CueShuffle;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import java.util.List;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.client.sounds.Weighted;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WeighedSoundEvents.class)
public abstract class AudioEventMixin {
    @Shadow @Final private List<Weighted<Sound>> list;
    @Unique private CueShuffle blacklight$rotation;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void blacklight$init(ResourceLocation event, String subtitle, CallbackInfo ci) {
        if (CueShuffle.supports(event)) blacklight$rotation = new CueShuffle();
    }

    @ModifyExpressionValue(method = "getSound(Lnet/minecraft/util/RandomSource;)Lnet/minecraft/client/resources/sounds/Sound;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/RandomSource;nextInt(I)I"), require = 0)
    private int blacklight$variation(int selection, RandomSource random) {
        return blacklight$rotation == null ? selection : blacklight$rotation.select(list, selection, random);
    }
}
