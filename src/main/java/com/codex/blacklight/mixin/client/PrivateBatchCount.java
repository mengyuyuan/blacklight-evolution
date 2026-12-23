package com.codex.blacklight.mixin.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Only used on Blacklight's private, unsorted NEW_ENTITY batches. */
@Mixin(BufferBuilder.class)
public interface PrivateBatchCount {
    @Accessor("vertices") int blacklight$vertexCount();
    @Accessor("vertices") void blacklight$vertexCount(int count);
    @Accessor("elementsToFill") int blacklight$pendingElements();
}
