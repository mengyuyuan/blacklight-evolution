package com.codex.blacklight.forge;

import com.codex.blacklight.BlacklightNeoMod;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.serialization.DataResult;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.CapabilityManager;
import net.minecraftforge.common.capabilities.CapabilityToken;
import net.minecraftforge.common.capabilities.ICapabilitySerializable;
import net.minecraftforge.common.util.LazyOptional;
import org.jetbrains.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;

/** Persistent and transient values live together, but only explicitly serialized fields reach disk. */
public final class BlacklightAttachments implements ICapabilitySerializable<CompoundTag> {
    public static final Capability<BlacklightAttachments> CAPABILITY = CapabilityManager.get(new CapabilityToken<>() {});
    private Map<AttachmentType<?>, Object> values;
    private @Nullable LazyOptional<BlacklightAttachments> optional;
    private boolean valid = true;

    @SuppressWarnings("unchecked")
    public <T> T peek(AttachmentType<T> type, T fallback) {
        if (values == null) return fallback;
        Object value = values.get(type);
        return value == null ? fallback : (T) value;
    }

    @SuppressWarnings("unchecked")
    public <T> T get(AttachmentType<T> type) {
        if (values == null) values = new IdentityHashMap<>(4);
        Object existing = values.get(type);
        if (existing != null) return (T) existing;
        T created = type.createDefault();
        values.put(type, Objects.requireNonNull(created));
        return created;
    }

    public <T> T set(AttachmentType<T> type, T value) {
        Objects.requireNonNull(value);
        if (values == null) values = new IdentityHashMap<>(4);
        @SuppressWarnings("unchecked")
        T previous = (T) values.get(type);
        if (previous == null) previous = type.createDefault();
        values.put(type, value);
        return previous;
    }

    public boolean isEmpty() { return values == null || values.isEmpty(); }
    public boolean isValid() { return valid; }
    public boolean has(AttachmentType<?> type) { return values != null && values.containsKey(type); }
    public void remove(AttachmentType<?> type) { if (values != null) values.remove(type); }
    public void invalidate() {
        valid = false;
        if (optional != null) optional.invalidate();
    }

    @Override
    public <T> LazyOptional<T> getCapability(Capability<T> capability, @Nullable Direction side) {
        if (capability != CAPABILITY) return LazyOptional.empty();
        // Forge reviveCaps restores access to the dispatcher, but does not revive a provider's LazyOptional.
        // The entity dispatcher gates removed entities; a restored call must expose this same stored state.
        valid = true;
        if (optional == null || !optional.isPresent()) optional = LazyOptional.of(() -> this);
        return optional.cast();
    }

    @Override
    public CompoundTag serializeNBT() {
        CompoundTag output = new CompoundTag();
        if (values == null || values.isEmpty()) return output;
        for (var field : ModAttachments.types().entrySet()) {
            if (has(field.getValue()) && field.getValue().persistentCodec() != null)
                writeField(output, field.getKey(), field.getValue());
        }
        return output;
    }

    private <T> void writeField(CompoundTag output, String name, AttachmentType<T> type) {
        type.persistentCodec().encodeStart(NbtOps.INSTANCE, get(type))
                .resultOrPartial(error -> BlacklightNeoMod.LOGGER.error("Cannot save Blacklight field {}: {}", name, error))
                .ifPresent(tag -> output.put(name, tag.copy()));
    }

    @Override
    public void deserializeNBT(CompoundTag input) {
        if (values != null) values.clear();
        if (input == null || input.isEmpty()) return;
        for (var field : ModAttachments.types().entrySet()) {
            if (field.getValue().persistentCodec() != null && input.contains(field.getKey()))
                readField(input.get(field.getKey()), field.getKey(), field.getValue());
        }
    }

    private <T> void readField(Tag input, String name, AttachmentType<T> type) {
        DataResult<T> parsed = type.persistentCodec().parse(NbtOps.INSTANCE, input);
        parsed.resultOrPartial(error -> BlacklightNeoMod.LOGGER.warn("Cannot load Blacklight field {}: {}", name, error))
                .ifPresent(value -> set(type, value));
    }

    public void copyPersistentFrom(BlacklightAttachments source, boolean death) {
        if (source == null || source.isEmpty()) return;
        CompoundTag serialized = source.serializeNBT();
        if (serialized.isEmpty()) return;
        for (var field : ModAttachments.types().entrySet()) {
            AttachmentType<?> type = field.getValue();
            // Decode into a separate object, especially the mutable BlacklightState and disguise NBT.
            if (type.persistentCodec() != null && (!death || type.copiesOnDeath()) && serialized.contains(field.getKey()))
                readField(serialized.get(field.getKey()), field.getKey(), type);
        }
    }

    public void clearTransient() {
        if (values != null) values.keySet().removeIf(type -> type.persistentCodec() == null);
    }
}
