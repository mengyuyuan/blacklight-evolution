package com.codex.blacklight.apex;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.Mth;

/**
 * Per-player persistent Apex Gene progression, intro decision flag,
 * plunder stacks, and bounded species-adaptation memory.
 */
public final class ApexEvolutionState {
    public static final int MAX_STAGE = ApexWorldData.MAX_STAGE;
    public static final int MAX_PLUNDER_STACKS = 100;
    public static final int MAX_GENE_MASS = 1_000_000;
    public static final int MAX_ADAPTATION_RANK = 10;
    public static final int MAX_ADAPTATION_ENTRIES = 32;

    public static final Codec<ApexEvolutionState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.BOOL.optionalFieldOf("intro_resolved", false).forGetter(ApexEvolutionState::introResolved),
            Codec.INT.optionalFieldOf("stage", 0).forGetter(ApexEvolutionState::stage),
            Codec.INT.optionalFieldOf("plunder_stacks", 0).forGetter(ApexEvolutionState::plunderStacks),
            Codec.INT.optionalFieldOf("absorbed_gene_mass", 0).forGetter(ApexEvolutionState::absorbedGeneMass),
            Codec.INT.optionalFieldOf("external_elite_kills", 0).forGetter(ApexEvolutionState::externalEliteKills),
            Codec.INT.optionalFieldOf("external_boss_kills", 0).forGetter(ApexEvolutionState::externalBossKills),
            Codec.unboundedMap(Codec.STRING, Codec.INT)
                    .optionalFieldOf("species_adaptation", Map.of())
                    .forGetter(ApexEvolutionState::speciesAdaptationView),
            Codec.LONG.optionalFieldOf("domain_cooldown_until", 0L).forGetter(ApexEvolutionState::domainCooldownUntil),
            Codec.LONG.optionalFieldOf("retaliation_cooldown_until", 0L).forGetter(ApexEvolutionState::retaliationCooldownUntil),
            Codec.LONG.optionalFieldOf("world_epoch", 0L).forGetter(ApexEvolutionState::worldEpoch)
    ).apply(instance, ApexEvolutionState::new));

    public static final StreamCodec<ByteBuf, ApexEvolutionState> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public ApexEvolutionState decode(ByteBuf buf) {
            boolean intro = buf.readBoolean();
            int st = readVarInt(buf);
            int plunder = readVarInt(buf);
            int mass = readVarInt(buf);
            int eliteKills = readVarInt(buf);
            int bossKills = readVarInt(buf);
            int mapSize = Mth.clamp(readVarInt(buf), 0, MAX_ADAPTATION_ENTRIES);
            LinkedHashMap<String, Integer> map = new LinkedHashMap<>(mapSize);
            for (int i = 0; i < mapSize; i++) {
                String k = readUtf(buf, 96);
                int v = Mth.clamp(readVarInt(buf), 0, MAX_ADAPTATION_RANK);
                if (!k.isEmpty()) map.put(k, v);
            }
            long domainCd = buf.readLong();
            long retCd = buf.readLong();
            long epoch = buf.readLong();
            return new ApexEvolutionState(intro, st, plunder, mass, eliteKills, bossKills, map, domainCd, retCd, epoch);
        }

        @Override
        public void encode(ByteBuf buf, ApexEvolutionState state) {
            buf.writeBoolean(state.introResolved);
            writeVarInt(buf, state.stage);
            writeVarInt(buf, state.plunderStacks);
            writeVarInt(buf, state.absorbedGeneMass);
            writeVarInt(buf, state.externalEliteKills);
            writeVarInt(buf, state.externalBossKills);
            Map<String, Integer> view = state.speciesAdaptation;
            writeVarInt(buf, Math.min(view.size(), MAX_ADAPTATION_ENTRIES));
            int count = 0;
            for (var entry : view.entrySet()) {
                if (count++ >= MAX_ADAPTATION_ENTRIES) break;
                writeUtf(buf, entry.getKey(), 96);
                writeVarInt(buf, Mth.clamp(entry.getValue(), 0, MAX_ADAPTATION_RANK));
            }
            buf.writeLong(state.domainCooldownUntil);
            buf.writeLong(state.retaliationCooldownUntil);
            buf.writeLong(state.worldEpoch);
        }
    };

    private boolean introResolved;
    private int stage;
    private int plunderStacks;
    private int absorbedGeneMass;
    private int externalEliteKills;
    private int externalBossKills;
    private final LinkedHashMap<String, Integer> speciesAdaptation;
    private long domainCooldownUntil;
    private long retaliationCooldownUntil;
    private long worldEpoch;

    public ApexEvolutionState() {
        this(false, 0, 0, 0, 0, 0, Map.of(), 0L, 0L, 0L);
    }

    public ApexEvolutionState(
            boolean introResolved,
            int stage,
            int plunderStacks,
            int absorbedGeneMass,
            int externalEliteKills,
            int externalBossKills,
            Map<String, Integer> speciesAdaptation,
            long domainCooldownUntil,
            long retaliationCooldownUntil) {
        this(introResolved, stage, plunderStacks, absorbedGeneMass,
                externalEliteKills, externalBossKills, speciesAdaptation,
                domainCooldownUntil, retaliationCooldownUntil, 0L);
    }

    public ApexEvolutionState(
            boolean introResolved,
            int stage,
            int plunderStacks,
            int absorbedGeneMass,
            int externalEliteKills,
            int externalBossKills,
            Map<String, Integer> speciesAdaptation,
            long domainCooldownUntil,
            long retaliationCooldownUntil,
            long worldEpoch) {
        this.introResolved = introResolved;
        this.stage = Mth.clamp(stage, 0, MAX_STAGE);
        this.plunderStacks = Mth.clamp(plunderStacks, 0, MAX_PLUNDER_STACKS);
        this.absorbedGeneMass = Mth.clamp(absorbedGeneMass, 0, MAX_GENE_MASS);
        this.externalEliteKills = Math.max(0, externalEliteKills);
        this.externalBossKills = Math.max(0, externalBossKills);
        this.speciesAdaptation = new LinkedHashMap<>();
        if (speciesAdaptation != null) {
            for (var e : speciesAdaptation.entrySet()) {
                if (e.getKey() == null || e.getKey().isEmpty()) continue;
                int rank = Mth.clamp(e.getValue() == null ? 0 : e.getValue(), 0, MAX_ADAPTATION_RANK);
                if (rank <= 0) continue;
                putBoundedLru(this.speciesAdaptation, e.getKey(), rank);
            }
        }
        this.domainCooldownUntil = Math.max(0L, domainCooldownUntil);
        this.retaliationCooldownUntil = Math.max(0L, retaliationCooldownUntil);
        this.worldEpoch = Math.max(0L, worldEpoch);
    }

    private static void putBoundedLru(LinkedHashMap<String, Integer> map, String key, int value) {
        map.remove(key);
        map.put(key, Mth.clamp(value, 0, MAX_ADAPTATION_RANK));
        while (map.size() > MAX_ADAPTATION_ENTRIES) {
            var oldest = map.keySet().iterator().next();
            map.remove(oldest);
        }
    }

    public boolean introResolved() { return introResolved; }
    public int stage() { return stage; }
    public int plunderStacks() { return plunderStacks; }
    public int absorbedGeneMass() { return absorbedGeneMass; }
    public int externalEliteKills() { return externalEliteKills; }
    public int externalBossKills() { return externalBossKills; }
    public long domainCooldownUntil() { return domainCooldownUntil; }
    public long retaliationCooldownUntil() { return retaliationCooldownUntil; }
    public long worldEpoch() { return worldEpoch; }

    public Map<String, Integer> speciesAdaptationView() {
        return Collections.unmodifiableMap(speciesAdaptation);
    }

    public int adaptationRank(String key) {
        if (key == null || key.isEmpty()) return 0;
        return speciesAdaptation.getOrDefault(key, 0);
    }

    public int adaptationEntryCount() {
        return speciesAdaptation.size();
    }

    public void setIntroResolved(boolean resolved) {
        this.introResolved = resolved;
    }

    public void setStage(int stage) {
        this.stage = Mth.clamp(stage, 0, MAX_STAGE);
    }

    public void addPlunder(int stacks, int geneMass, boolean elite, boolean boss) {
        this.plunderStacks = Mth.clamp(this.plunderStacks + Math.max(0, stacks), 0, MAX_PLUNDER_STACKS);
        this.absorbedGeneMass = Mth.clamp(this.absorbedGeneMass + Math.max(0, geneMass), 0, MAX_GENE_MASS);
        if (elite) this.externalEliteKills = Math.max(0, this.externalEliteKills + 1);
        if (boss) this.externalBossKills = Math.max(0, this.externalBossKills + 1);
    }

    public int recordAdaptation(String key, int delta) {
        if (key == null || key.isEmpty() || delta <= 0) return adaptationRank(key);
        int next = Mth.clamp(adaptationRank(key) + delta, 0, MAX_ADAPTATION_RANK);
        putBoundedLru(speciesAdaptation, key, next);
        return next;
    }

    public void setDomainCooldownUntil(long tick) {
        this.domainCooldownUntil = Math.max(0L, tick);
    }

    public void setRetaliationCooldownUntil(long tick) {
        this.retaliationCooldownUntil = Math.max(0L, tick);
    }

    public void setWorldEpoch(long worldEpoch) {
        this.worldEpoch = Math.max(0L, worldEpoch);
    }

    public void reset() {
        introResolved = false;
        stage = 0;
        plunderStacks = 0;
        absorbedGeneMass = 0;
        externalEliteKills = 0;
        externalBossKills = 0;
        speciesAdaptation.clear();
        domainCooldownUntil = 0L;
        retaliationCooldownUntil = 0L;
        worldEpoch = 0L;
    }

    public ApexEvolutionState copy() {
        return new ApexEvolutionState(
                introResolved, stage, plunderStacks, absorbedGeneMass,
                externalEliteKills, externalBossKills, speciesAdaptation,
                domainCooldownUntil, retaliationCooldownUntil, worldEpoch);
    }

    private static int readVarInt(ByteBuf buf) {
        int val = 0, shift = 0;
        byte b;
        do {
            b = buf.readByte();
            val |= (b & 0x7F) << shift;
            shift += 7;
            if (shift > 35) throw new IllegalStateException("VarInt too big");
        } while ((b & 0x80) != 0);
        return val;
    }

    private static void writeVarInt(ByteBuf buf, int val) {
        int v = val;
        while ((v & ~0x7F) != 0) {
            buf.writeByte((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        buf.writeByte(v);
    }

    private static String readUtf(ByteBuf buf, int maxLen) {
        int byteLen = Mth.clamp(readVarInt(buf), 0, maxLen * 3);
        byte[] bytes = new byte[byteLen];
        buf.readBytes(bytes);
        String s = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
        return s.length() > maxLen ? s.substring(0, maxLen) : s;
    }

    private static void writeUtf(ByteBuf buf, String s, int maxLen) {
        String trimmed = s == null ? "" : (s.length() > maxLen ? s.substring(0, maxLen) : s);
        byte[] bytes = trimmed.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        int maxBytes = maxLen * 3;
        if (bytes.length > maxBytes) {
            int end = trimmed.length();
            while (end > 0 && bytes.length > maxBytes) {
                end--;
                bytes = trimmed.substring(0, end).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            }
        }
        writeVarInt(buf, bytes.length);
        buf.writeBytes(bytes);
    }
}
