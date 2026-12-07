package com.codex.blacklight.mixin;

import com.codex.blacklight.forge.BlacklightAttachmentHolder;
import com.codex.blacklight.forge.BlacklightAttachments;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Entity.class)
public abstract class BlacklightEntityAttachmentMixin implements BlacklightAttachmentHolder {
    @Unique
    private @Nullable BlacklightAttachments blacklight$attachments;

    @Override
    public @Nullable BlacklightAttachments blacklight$attachments() {
        return blacklight$attachments;
    }

    @Override
    public void blacklight$setAttachments(@Nullable BlacklightAttachments storage) {
        blacklight$attachments = storage;
    }
}
