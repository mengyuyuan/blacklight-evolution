package com.codex.blacklight.mixin.client;

import com.codex.blacklight.client.audio.CombatSamples;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.client.sounds.Weighted;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.List;

@Mixin(WeighedSoundEvents.class)
public abstract class CombatSamplesMixin {
    @Shadow @Final private List<Weighted<Sound>> list;
    @Unique private CombatSamples blacklight$bank;

    @Inject(method="<init>", at=@At("RETURN"))
    private void blacklight$initBank(ResourceLocation id, String subtitle, CallbackInfo ci) {
        if (CombatSamples.handles(id)) blacklight$bank = new CombatSamples();
    }

    @ModifyReturnValue(method="getSound(Lnet/minecraft/util/RandomSource;)Lnet/minecraft/client/resources/sounds/Sound;",
            at=@At("RETURN"))
    private Sound blacklight$varyContact(Sound original, RandomSource random) {
        return blacklight$bank == null ? original : blacklight$bank.choose(original, list, random);
    }
}
