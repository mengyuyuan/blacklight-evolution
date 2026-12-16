package com.codex.blacklight.mixin.spore;

import com.Harbinger.Spore.Sentities.BaseEntities.HohlMultipart;
import com.Harbinger.Spore.Sentities.Calamities.Hohlfresser;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Slice;

import java.util.ArrayList;

@Pseudo
@Mixin(targets = "com.Harbinger.Spore.Sentities.Calamities.Hohlfresser", remap = false)
abstract class HohlfresserSegmentMixin {
    private static final String PARTS =
            "Lcom/Harbinger/Spore/Sentities/Calamities/Hohlfresser;parts:[Lcom/Harbinger/Spore/Sentities/BaseEntities/HohlMultipart;";

    @Shadow
    private HohlMultipart[] parts;

    // Treat the array as unavailable for this update until Spore can resolve or create its children.
    @Redirect(
            method = {"m_8119_()V", "tick()V"},
            slice = @Slice(
                    from = @At(value = "INVOKE", target = "Lcom/Harbinger/Spore/Sentities/Calamities/Hohlfresser;shouldReplaceParts()Z"),
                    to = @At(value = "INVOKE", target = "Lcom/Harbinger/Spore/Sentities/Calamities/Hohlfresser;getAdaptation()Z")),
            at = @At(value = "FIELD", target = PARTS, opcode = Opcodes.GETFIELD),
            require = 1, allow = 1, remap = false)
    private HohlMultipart[] blacklight$adaptationParts(Hohlfresser owner) {
        return blacklight$completeParts();
    }

    @Redirect(
            method = {"m_8119_()V", "tick()V"},
            slice = @Slice(from = @At(value = "INVOKE",
                    target = "Lcom/Harbinger/Spore/Sentities/Calamities/Hohlfresser;handleDigIn()V")),
            at = @At(value = "FIELD", target = PARTS, opcode = Opcodes.GETFIELD, ordinal = 0),
            require = 1, allow = 1, remap = false)
    private HohlMultipart[] blacklight$healthParts(Hohlfresser owner) {
        return blacklight$completeParts();
    }

    // Spore's remove() loops over the raw parts array without a null check. Keep the
    // slots it can discard and never let a foreign child UUID reach a list we touch.
    @Redirect(
            method = {"m_142687_(Lnet/minecraft/world/entity/Entity$RemovalReason;)V",
                    "remove(Lnet/minecraft/world/entity/Entity$RemovalReason;)V"},
            at = @At(value = "FIELD", target = PARTS, opcode = Opcodes.GETFIELD),
            require = 2, allow = 2, remap = false)
    private HohlMultipart[] blacklight$removalParts(Hohlfresser owner) {
        if (parts == null) {
            return null;
        }
        var present = new ArrayList<HohlMultipart>(parts.length);
        for (HohlMultipart part : parts) {
            if (part != null) {
                present.add(part);
            }
        }
        return present.toArray(new HohlMultipart[0]);
    }

    @Unique
    private HohlMultipart[] blacklight$completeParts() {
        if (parts == null) {
            return null;
        }
        for (HohlMultipart part : parts) {
            if (part == null) {
                return null;
            }
        }
        return parts;
    }
}
