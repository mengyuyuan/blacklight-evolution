package com.codex.blacklight.forge;

import org.jetbrains.annotations.Nullable;

/** Direct entity field bridge avoiding Forge CapabilityDispatcher scans on hot paths. */
public interface BlacklightAttachmentHolder {
    @Nullable BlacklightAttachments blacklight$attachments();
    void blacklight$setAttachments(@Nullable BlacklightAttachments storage);
}
