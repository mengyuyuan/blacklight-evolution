package com.codex.blacklight.city;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** The campaign owns the original bodies from departure until a successful return. */
final class SwarmSortie {
    enum Result { ACTIVE, REPELLED_ARMY, OUTNUMBERED, MISSION_ENDED, RECALLED, FIELD }
    final UUID operation, owner;
    final int group;
    final BlockPos target;
    final Map<UUID, CompoundTag> bodies = new LinkedHashMap<>();
    Result result = Result.ACTIVE;
    int remaining;
    boolean host;
    private int pressure;
    long lastStep = Long.MIN_VALUE;

    SwarmSortie(UUID operation, UUID owner, int group, BlockPos target, int remaining) {
        this.operation = operation;
        this.owner = owner;
        this.group = group;
        this.target = target.immutable();
        this.remaining = remaining;
    }

    boolean advance(long now, int soldiers) {
        if (result != Result.ACTIVE || now <= lastStep || bodies.isEmpty() || soldiers < 1) return false;
        lastStep = now;
        remaining = Math.max(0, remaining - 20);
        if (remaining < 100) {
            fightRound(soldiers);
            if (remaining == 0) result = pressure >= 0 ? Result.REPELLED_ARMY : Result.OUTNUMBERED;
        }
        return true;
    }

    private void fightRound(int soldiers) {
        double strength = 0;
        for (var body : bodies.values()) {
            float health = body.getFloat("Health");
            // Old expeditions may only have the vanilla health snapshot.
            if (!body.contains("SwarmDepartureMaxHealth", Tag.TAG_ANY_NUMERIC)) {
                body.putFloat("SwarmDepartureMaxHealth", Math.max(1F, health));
            }
            float maxHealth = Math.max(1F, body.getFloat("SwarmDepartureMaxHealth"));
            strength += .6 + .5 * Math.clamp(health / maxHealth, 0F, 1F);
        }
        pressure += (int)Math.round(1000 * (strength - soldiers));
        double wear = Math.clamp(.012 * soldiers / strength, .004, .05);
        for (var body : bodies.values()) {
            float health = body.getFloat("Health");
            if (health > 1F) body.putFloat("Health", Math.max(1F,
                    health - (float)(wear * body.getFloat("SwarmDepartureMaxHealth"))));
        }
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putUUID("operation", operation);
        tag.putUUID("owner", owner);
        tag.putInt("group", group);
        tag.putBoolean("host", host);
        tag.putLong("target", target.asLong());
        tag.putInt("remaining", remaining);
        tag.putInt("pressure", pressure);
        tag.putLong("lastStep", lastStep);
        tag.putString("result", result.name());
        var list = new ListTag();
        for (var body : bodies.values()) list.add(body.copy());
        tag.put("bodies", list);
        return tag;
    }

    static SwarmSortie load(CompoundTag tag) {
        int group = tag.getInt("group");
        if (!tag.hasUUID("operation") || !tag.hasUUID("owner") || group < 1 || group > 4
                || !tag.contains("target", Tag.TAG_LONG)) return null;
        var sortie = new SwarmSortie(tag.getUUID("operation"), tag.getUUID("owner"), group,
                BlockPos.of(tag.getLong("target")), Math.clamp(tag.getInt("remaining"), 0, 1200));
        try {
            sortie.result = Result.valueOf(tag.getString("result"));
        } catch (IllegalArgumentException unknown) {
            sortie.result = Result.MISSION_ENDED;
        }
        sortie.pressure = tag.getInt("pressure");
        sortie.host = tag.getBoolean("host");
        if (tag.contains("lastStep", Tag.TAG_LONG)) sortie.lastStep = tag.getLong("lastStep");
        for (var entry : tag.getList("bodies", Tag.TAG_COMPOUND)) {
            var body = (CompoundTag) entry;
            if (body.hasUUID("UUID") && !body.getString("id").isEmpty())
                sortie.bodies.putIfAbsent(body.getUUID("UUID"), body.copy());
        }
        return sortie.bodies.isEmpty() ? null : sortie;
    }
}
