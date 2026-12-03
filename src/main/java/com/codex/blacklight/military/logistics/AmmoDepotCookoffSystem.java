package com.codex.blacklight.military.logistics;

import com.codex.blacklight.city.CityConfig;
import com.codex.blacklight.city.MilitaryConstructionSystem;
import com.codex.blacklight.entity.BlacklightHive;
import com.codex.blacklight.entity.CivilianVehicle;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.military.CasualtyRescueSystem;
import com.codex.blacklight.military.logistics.LogisticsConvoyRules.CookoffYield;
import com.codex.blacklight.military.logistics.LogisticsConvoyRules.SupplyPosture;
import com.codex.blacklight.military.logistics.TheaterOrdnanceLedger.LogisticsNode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.joml.Vector3f;

/**
 * R14 M3 Multi-Stage Ammo Depot & Convoy Cook-Off + Frontline Ammo Contraction Coordinator:
 * 1) Warning stage (40t / 2s): white/gold cook-off plumes, stray sparks, popping rounds & alarm so players/troops react.
 * 2) Main sympathetic detonation + 1..6 staggered secondary blasts scaled honestly to remaining depot cookoffEnergy.
 * 3) Spectacle-first, zero-crater block damage (when CityConfig.ammoCookoffBlockDamage() is true): shatters depot crates,
 *    barrels, sandbags, barricades & nearby glass windows and scorches road surfaces with blackstone/basalt/cobbled_deepslate
 *    + brief embers WITHOUT digging impassable road craters or collapsing skyscraper load-bearing skeletons.
 * 4) Frontline contraction: depots with 0 ammo & no inbound convoy trigger frontline conservation / withdrawal to rear hubs.
 */
@EventBusSubscriber(modid = "blacklight")
public final class AmmoDepotCookoffSystem {
    private static final int WARNING_TICKS = 52;
    private static final int MAX_ACTIVE_COOKOFFS = 8;
    private static final int MAX_BLAST_SOUNDS_PER_TICK = 2;

    private static final DustParticleOptions COOKOFF_GOLD_PLUME =
            new DustParticleOptions(new Vector3f(1.0F, 0.78F, 0.22F), 1.9F);
    private static final DustParticleOptions COOKOFF_WHITE_HOT =
            new DustParticleOptions(new Vector3f(0.98F, 0.96F, 0.88F), 1.6F);

    private static final class ActiveCookoff {
        final String nodeId;
        final BlockPos center;
        final CookoffYield yield;
        int age;
        int secondariesDone;
        boolean mainDetonated;
        long nextSecondaryTick;

        ActiveCookoff(String nodeId, BlockPos center, CookoffYield yield) {
            this.nodeId = nodeId == null ? "" : nodeId;
            this.center = center.immutable();
            this.yield = yield;
        }
    }

    private static final Map<ServerLevel, List<ActiveCookoff>> ACTIVE = new WeakHashMap<>();

    private AmmoDepotCookoffSystem() {}

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        ACTIVE.clear();
    }

    /** Triggers a multi-stage sympathetic cook-off on a stocked TheaterOrdnanceLedger node (or returns false if dry/active). */
    public static boolean triggerNodeCookoff(ServerLevel level, String nodeId) {
        if (level == null || nodeId == null || nodeId.isBlank()) return false;
        var ledger = TheaterOrdnanceLedger.getIfPresent(level);
        if (ledger == null) return false;
        LogisticsNode node = ledger.node(nodeId);
        if (node == null || node.destroyed) return false;
        float energy = node.totalCookoffEnergy();
        CookoffYield yield = LogisticsConvoyRules.computeCookoffYield(energy);
        if (!yield.detonates()) {
            // Dry depot has no explosive stock to cook off; do not silently destroy on command refusal
            return false;
        }
        var list = ACTIVE.computeIfAbsent(level, k -> new ArrayList<>());
        for (ActiveCookoff existing : list) {
            if (nodeId.equals(existing.nodeId)) return false;
        }
        if (list.size() >= MAX_ACTIVE_COOKOFFS) return false;

        // Immediately zero the node's ordnance in the ledger so cooked-off shells can never be fired or double-detonated!
        ledger.markNodeDestroyed(nodeId, level.getGameTime());
        list.add(new ActiveCookoff(nodeId, node.pos, yield));

        if (level.hasChunkAt(node.pos)) {
            level.playSound(null, node.pos, SoundEvents.RAID_HORN.value(), SoundSource.BLOCKS, 2.2F, 1.35F);
            double ix = node.pos.getX() + 0.5, iy = node.pos.getY() + 1.8, iz = node.pos.getZ() + 0.5;
            sendLongRangeParticles(level, COOKOFF_GOLD_PLUME, ix, iy + 0.6, iz, 28, 1.8, 1.8, 1.8, 0.06);
            sendLongRangeParticles(level, ParticleTypes.FLAME, ix, iy + 0.8, iz, 28, 1.6, 1.6, 1.6, 0.10);
            sendLongRangeParticles(level, ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, ix, iy + 2.8, iz, 18, 1.4, 2.0, 1.4, 0.05);
        }
        for (ServerPlayer sp : level.players()) {
            if (sp.blockPosition().distSqr(node.pos) <= 180.0 * 180.0) {
                sp.displayClientMessage(Component.translatable("message.blacklight.logistics.depot_cookoff",
                        TheaterOrdnanceLedger.nodeDisplayName(nodeId)), true);
            }
        }
        return true;
    }

    /** Triggers a bounded multi-stage cook-off when a loaded ordnance convoy truck is destroyed in combat. */
    public static boolean triggerVehicleCargoCookoff(ServerLevel level, BlockPos pos, float cargoEnergy) {
        if (level == null || pos == null || !level.hasChunkAt(pos)) return false;
        CookoffYield yield = LogisticsConvoyRules.computeCookoffYield(Math.min(cargoEnergy, 180.0F));
        if (!yield.detonates()) return false;
        var list = ACTIVE.computeIfAbsent(level, k -> new ArrayList<>());
        if (list.size() >= MAX_ACTIVE_COOKOFFS) return false;
        list.add(new ActiveCookoff("", pos, yield));
        level.playSound(null, pos, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.BLOCKS, 1.8F, 0.72F);
        return true;
    }

    public static int activeCookoffCount(ServerLevel level) {
        var list = ACTIVE.get(level);
        return list == null ? 0 : list.size();
    }

    /** Explosions within 7.5m of an operational depot damage magazine integrity and can ignite sympathetic cook-offs. */
    @SubscribeEvent
    public static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        float radius = event.getExplosion().radius();
        if (!Float.isFinite(radius) || radius < 1.5F) return;
        var ledger = TheaterOrdnanceLedger.getIfPresent(level);
        if (ledger == null || !ledger.hasNodes()) return;
        // Ignore friendly military / civilian-car blasts so stray accidents never silently wear down allied magazines!
        var directSrc = event.getExplosion().getDirectSourceEntity();
        var indirectSrc = event.getExplosion().getIndirectSourceEntity();
        if (directSrc instanceof CivilianVehicle) return;
        if (indirectSrc instanceof MilitarySoldier ms && !BlacklightInfectionSystem.isInfected(ms)) return;
        if (directSrc instanceof MilitaryVehicle mv && mv.playerOwner() == null) return;
        Vec3 center = event.getExplosion().center();
        if (!Double.isFinite(center.x) || !Double.isFinite(center.y) || !Double.isFinite(center.z)) return;
        int dmg = Mth.clamp(Math.round(radius * 14.0F), 10, 65);
        for (LogisticsNode n : List.copyOf(ledger.allNodes().values())) {
            if (n.destroyed || !n.operational) continue;
            if (n.pos.distToCenterSqr(center.x, center.y, center.z) <= 7.5 * 7.5) {
                n.depotIntegrity = Math.max(0, n.depotIntegrity - dmg);
                ledger.setDirty();
                if (n.depotIntegrity <= 20 && n.totalCookoffEnergy() >= 8.0F) {
                    if (!triggerNodeCookoff(level, n.id) && n.depotIntegrity == 0) {
                        ledger.markNodeDestroyed(n.id, level.getGameTime());
                    }
                    break;
                } else if (n.depotIntegrity == 0) {
                    ledger.markNodeDestroyed(n.id, level.getGameTime());
                    break;
                }
            }
        }
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        tickActiveCookoffs(level);
        if (level.getGameTime() % 60L == 23L && !level.players().isEmpty()) {
            tickFrontlinePosture(level);
        }
    }

    private static void tickActiveCookoffs(ServerLevel level) {
        var list = ACTIVE.get(level);
        if (list == null || list.isEmpty()) return;
        long now = level.getGameTime();
        // Iterate snapshot so chain-reaction cook-offs or truck cargo cook-offs triggered during executeBlast NEVER throw CME!
        List<ActiveCookoff> snapshot = List.copyOf(list);
        List<ActiveCookoff> finished = new ArrayList<>();
        int[] tickBlastSounds = new int[]{0};
        for (ActiveCookoff c : snapshot) {
            c.age++;
            boolean loaded = level.hasChunkAt(c.center) && level.isPositionEntityTicking(c.center);
            if (!c.mainDetonated) {
                if (loaded && c.age % 4 == 0) {
                    double cx = c.center.getX() + 0.5, cy = c.center.getY() + 1.6, cz = c.center.getZ() + 0.5;
                    sendLongRangeParticles(level, COOKOFF_WHITE_HOT, cx, cy + 0.4, cz, 14, 1.5, 1.4, 1.5, 0.07);
                    sendLongRangeParticles(level, ParticleTypes.FLAME, cx, cy + 0.8, cz, 14, 1.4, 1.6, 1.4, 0.09);
                    sendLongRangeParticles(level, ParticleTypes.LAVA, cx, cy + 0.6, cz, 8, 1.2, 1.0, 1.2, 0.10);
                    sendLongRangeParticles(level, ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, cx, cy + 2.8, cz, 10, 1.3, 1.8, 1.3, 0.05);
                    if (c.age % 12 == 0 && tickBlastSounds[0] < MAX_BLAST_SOUNDS_PER_TICK) {
                        tickBlastSounds[0]++;
                        level.playSound(null, c.center, SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.BLOCKS, 1.4F, 0.75F + level.random.nextFloat() * 0.5F);
                    }
                }
                if (c.age >= WARNING_TICKS) {
                    c.mainDetonated = true;
                    c.nextSecondaryTick = now + 8L;
                    if (loaded) {
                        boolean playAudio = tickBlastSounds[0] < MAX_BLAST_SOUNDS_PER_TICK;
                        if (playAudio) tickBlastSounds[0]++;
                        executeBlast(level, c.center, c.yield.blastRadius(), c.yield.primaryDamage(), true, c.yield.scorchRadius(), playAudio);
                    }
                }
            } else {
                if (c.secondariesDone >= c.yield.secondaryBlasts()) {
                    finished.add(c);
                    continue;
                }
                if (now >= c.nextSecondaryTick) {
                    c.secondariesDone++;
                    c.nextSecondaryTick = now + 8L + level.random.nextInt(6);
                    if (loaded) {
                        double ang = level.random.nextDouble() * Math.PI * 2.0;
                        double dist = 1.5 + level.random.nextDouble() * Math.min(5.0, c.yield.blastRadius() * 0.45);
                        BlockPos secPos = BlockPos.containing(
                                c.center.getX() + 0.5 + Math.cos(ang) * dist,
                                c.center.getY() + 0.5,
                                c.center.getZ() + 0.5 + Math.sin(ang) * dist);
                        if (level.hasChunkAt(secPos)) {
                            boolean playAudio = tickBlastSounds[0] < MAX_BLAST_SOUNDS_PER_TICK;
                            if (playAudio) tickBlastSounds[0]++;
                            executeBlast(level, secPos, Math.max(4.0, c.yield.blastRadius() * 0.55),
                                    c.yield.primaryDamage() * 0.45F, false, Math.max(2, c.yield.scorchRadius() / 2), playAudio);
                        }
                    }
                }
            }
        }
        if (!finished.isEmpty()) {
            list.removeAll(finished);
        }
        if (list.isEmpty()) ACTIVE.remove(level);
    }

    private static void sendLongRangeParticles(ServerLevel level, net.minecraft.core.particles.ParticleOptions particle,
                                               double x, double y, double z, int count, double dx, double dy, double dz, double speed) {
        for (ServerPlayer sp : level.players()) {
            if (sp.distanceToSqr(x, y, z) <= 160.0 * 160.0) {
                level.sendParticles(sp, particle, true, x, y, z, count, dx, dy, dz, speed);
            }
        }
    }

    private static void executeBlast(ServerLevel level, BlockPos center, double radius, float maxDamage,
                                     boolean primary, int scorchRadius, boolean playAudio) {
        double cx = center.getX() + 0.5, cy = center.getY() + 1.0, cz = center.getZ() + 0.5;
        Vec3 blastOrigin = new Vec3(cx, cy + 0.4, cz);
        // Direct shockwave particles & acoustic impact (long-range forced up to 160m so air/tank/overlook viewers see every cook-off!)
        sendLongRangeParticles(level, ParticleTypes.EXPLOSION_EMITTER, cx, cy + 0.5, cz, primary ? 2 : 1, 1.6, 1.0, 1.6, 0.0);
        sendLongRangeParticles(level, ParticleTypes.FLAME, cx, cy + 0.8, cz, primary ? 36 : 14, radius * 0.25, 1.2, radius * 0.25, 0.16);
        sendLongRangeParticles(level, ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, cx, cy + 2.2, cz, primary ? 20 : 8, radius * 0.22, 1.6, radius * 0.22, 0.05);
        sendLongRangeParticles(level, COOKOFF_GOLD_PLUME, cx, cy + 1.2, cz, primary ? 18 : 8, radius * 0.28, 1.0, radius * 0.28, 0.06);
        if (playAudio) {
            level.playSound(null, center, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, primary ? 3.2F : 2.0F, primary ? 0.62F : 0.85F);
        }

        // Radial entity blast damage with solid-wall LOS occlusion & physical shockwave knockback
        AABB box = new AABB(cx - radius, cy - 4.0, cz - radius, cx + radius, cy + 6.0, cz + radius);
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, box, LivingEntity::isAlive)) {
            if (target instanceof Player p && (p.isCreative() || p.isSpectator())) continue;
            double d = Math.sqrt(target.distanceToSqr(cx, cy, cz));
            if (d > radius) continue;
            float falloff = (float) Mth.clamp(1.0 - (d / radius) * 0.72, 0.22, 1.0);
            // Concrete/wall cover reduces blast damage by 70% so survival players taking hard cover aren't unfairly wall-banged!
            boolean occluded = d > 2.5 && level.clip(new ClipContext(
                    blastOrigin, target.getEyePosition(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, target))
                    .getType() != HitResult.Type.MISS;
            float dmg = maxDamage * falloff * (occluded ? 0.30F : 1.0F);
            if (target instanceof BlacklightHive) {
                dmg = Math.min(60.0F, dmg * 0.6F);
            }
            target.hurt(level.damageSources().explosion(null, null), dmg);
            if (!occluded) {
                target.igniteForSeconds(primary ? 5 : 3);
                Vec3 push = target.position().subtract(blastOrigin);
                double len = Math.max(0.5, push.horizontalDistance());
                double mag = (primary ? 0.85 : 0.45) * falloff;
                target.push((push.x / len) * mag, 0.28 * falloff, (push.z / len) * mag);
                target.hurtMarked = true;
            }
        }
        for (MilitaryVehicle v : level.getEntitiesOfClass(MilitaryVehicle.class, box, vh -> !vh.isRemoved() && vh.health() > 0)) {
            double d = Math.sqrt(v.distanceToSqr(cx, cy, cz));
            if (d > radius) continue;
            float falloff = (float) Mth.clamp(1.0 - (d / radius) * 0.65, 0.30, 1.0);
            v.hurt(level.damageSources().explosion(null, null), maxDamage * 0.7F * falloff);
        }
        for (CivilianVehicle cv : level.getEntitiesOfClass(CivilianVehicle.class, box, c -> !c.isRemoved() && !c.isWrecked())) {
            double d = Math.sqrt(cv.distanceToSqr(cx, cy, cz));
            if (d > radius) continue;
            float falloff = (float) Mth.clamp(1.0 - (d / radius) * 0.65, 0.30, 1.0);
            cv.hurt(level.damageSources().explosion(null, null), maxDamage * 1.4F * falloff);
        }
        for (com.codex.blacklight.entity.NavalSupplyBarge barge : level.getEntitiesOfClass(
                com.codex.blacklight.entity.NavalSupplyBarge.class, box.inflate(3.0),
                b -> !b.isRemoved() && !b.isSinking())) {
            double d = Math.max(0.0, Math.sqrt(barge.distanceToSqr(cx, cy, cz)) - 2.6);
            if (d > radius) continue;
            float falloff = (float) Mth.clamp(1.0 - (d / radius) * 0.65, 0.30, 1.0);
            barge.hurt(level.damageSources().explosion(null, null), maxDamage * 0.9F * falloff);
        }

        // Sympathetic chain reaction to any adjacent operational depot within blast radius (safe under snapshot iteration!)
        var ledger = TheaterOrdnanceLedger.getIfPresent(level);
        if (ledger != null && ledger.hasNodes()) {
            double cascadeR2 = Math.min(8.5, radius) * Math.min(8.5, radius);
            for (LogisticsNode other : List.copyOf(ledger.allNodes().values())) {
                if (other.destroyed || !other.operational) continue;
                if (other.pos.distSqr(center) <= cascadeR2) {
                    other.depotIntegrity = Math.max(0, other.depotIntegrity - (primary ? 55 : 25));
                    ledger.setDirty();
                    if (other.depotIntegrity <= 20 && other.totalCookoffEnergy() >= 8.0F) {
                        if (!triggerNodeCookoff(level, other.id) && other.depotIntegrity == 0) {
                            ledger.markNodeDestroyed(other.id, level.getGameTime());
                        }
                    } else if (other.depotIntegrity == 0) {
                        ledger.markNodeDestroyed(other.id, level.getGameTime());
                    }
                }
            }
        }

        // Smart spectacle block damage: radially shatter crates/barricades/glass + symmetrically scorch road surface WITHOUT cratering!
        if (CityConfig.ammoCookoffBlockDamage() && scorchRadius > 0) {
            applyControlledScorchAndShatter(level, center, scorchRadius, primary);
        }
    }

    private static void applyControlledScorchAndShatter(ServerLevel level, BlockPos center, int radius, boolean primary) {
        int r = Mth.clamp(radius, 2, 12);
        List<int[]> offsets = new ArrayList<>((2 * r + 1) * (2 * r + 1));
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 <= r * r) offsets.add(new int[]{dx, dz, d2});
            }
        }
        offsets.sort(Comparator.comparingInt(a -> a[2]));

        // Pass 1: Radially shatter fragile depot barrels, crates, sandbags, barricades & glass windows first!
        int maxShatter = primary ? 64 : 20;
        int shatters = 0;
        for (int[] off : offsets) {
            if (shatters >= maxShatter) break;
            double distRatio = Math.sqrt(off[2]) / Math.max(1.0, r);
            for (int dy = 0; dy <= 4 && shatters < maxShatter; dy++) {
                BlockPos p = center.offset(off[0], dy, off[1]);
                if (!level.hasChunkAt(p) || !level.getWorldBorder().isWithinBounds(p)) continue;
                BlockState st = level.getBlockState(p);
                if (st.isAir()) continue;
                Block b = st.getBlock();
                if (b == Blocks.BEDROCK || b == Blocks.LODESTONE || b == Blocks.WATER) continue;
                if (isFragileDepotOrWindow(st, b) && (distRatio < 0.72 || level.random.nextFloat() < 0.55F)) {
                    level.removeBlock(p, false);
                    shatters++;
                }
            }
        }

        // Pass 2: Radially & symmetrically scorch horizontal pavement without ever digging craters or hitting building walls!
        int maxScorch = primary ? 96 : 28;
        int scorches = 0;
        for (int[] off : offsets) {
            if (scorches >= maxScorch) break;
            double distRatio = Math.sqrt(off[2]) / Math.max(1.0, r);
            if (distRatio >= 0.88) continue;
            for (int dy = -1; dy <= 0 && scorches < maxScorch; dy++) {
                BlockPos p = center.offset(off[0], dy, off[1]);
                if (!level.hasChunkAt(p) || !level.getWorldBorder().isWithinBounds(p)) continue;
                BlockState st = level.getBlockState(p);
                if (st.isAir()) continue;
                Block b = st.getBlock();
                if (b == Blocks.BEDROCK || b == Blocks.LODESTONE || b == Blocks.WATER) continue;
                if (isScorchablePavement(st, b) && level.isEmptyBlock(p.above())
                        && level.random.nextFloat() < (1.0F - (float) distRatio * 0.65F)) {
                    BlockState charred = level.random.nextInt(3) == 0
                            ? Blocks.BLACKSTONE.defaultBlockState()
                            : level.random.nextBoolean()
                                    ? Blocks.COBBLED_DEEPSLATE.defaultBlockState()
                                    : Blocks.BASALT.defaultBlockState();
                    level.setBlockAndUpdate(p, charred);
                    if (primary && distRatio < 0.45 && level.random.nextFloat() < 0.22F && level.isEmptyBlock(p.above())) {
                        level.setBlockAndUpdate(p.above(), Blocks.FIRE.defaultBlockState());
                    }
                    scorches++;
                }
            }
        }
    }

    private static boolean isFragileDepotOrWindow(BlockState st, Block b) {
        if (b == Blocks.BARREL || b == Blocks.GLASS || b == Blocks.GLASS_PANE
                || b == Blocks.LANTERN || b == Blocks.TORCH || b == Blocks.WALL_TORCH
                || st.is(BlockTags.WOODEN_FENCES) || st.is(BlockTags.WALL_SIGNS)) {
            return true;
        }
        String key = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(b).getPath();
        return key.contains("crate") || key.contains("sandbag") || key.contains("barricade")
                || key.contains("glass") || key.contains("wire");
    }

    private static boolean isScorchablePavement(BlockState st, Block b) {
        return b == Blocks.GRAY_CONCRETE || b == Blocks.LIGHT_GRAY_CONCRETE || b == Blocks.WHITE_CONCRETE
                || b == Blocks.BLACK_CONCRETE || b == Blocks.STONE || b == Blocks.SMOOTH_STONE
                || b == Blocks.POLISHED_ANDESITE || b == Blocks.ANDESITE || b == Blocks.GRASS_BLOCK || b == Blocks.DIRT;
    }

    /**
     * Evaluates real ammo depletion at loaded frontline depots/outposts:
     * - CONSERVE_AMMO (<25%): requests urgent convoy resupply & slows heavy spending.
     * - DEPLETED_FALLBACK (0 ammo & no inbound convoy): low-ammo infantry & armor contract toward nearest stocked rear hub!
     */
    private static void tickFrontlinePosture(ServerLevel level) {
        var ledger = TheaterOrdnanceLedger.getIfPresent(level);
        if (ledger == null || !ledger.hasNodes()) return;
        var network = TheaterLogisticsNetwork.getIfPresent(level);
        boolean canDispatch = level.getDifficulty() != Difficulty.PEACEFUL
                && level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING);

        long now = level.getGameTime();
        for (LogisticsNode node : ledger.allNodes().values()) {
            if (node.destroyed || !node.operational) continue;
            if (!level.isPositionEntityTicking(node.pos)) continue;
            // Slowly repair minor depot integrity damage (+2/min) when operational & clear of infected attackers
            if (node.depotIntegrity < 100 && now % 1200L < 60L) {
                boolean underAttack = !level.getEntitiesOfClass(LivingEntity.class,
                        new AABB(node.pos).inflate(18.0, 8.0, 18.0),
                        e -> !(e instanceof Player) && e.isAlive() && BlacklightInfectionSystem.isInfected(e)).isEmpty();
                if (!underAttack) {
                    node.depotIntegrity = Math.min(100, node.depotIntegrity + 2);
                    ledger.setDirty();
                }
            }
            boolean majorAnchor = TheaterOrdnanceLedger.NODE_STADIUM_HQ.equals(node.id)
                    || TheaterOrdnanceLedger.NODE_FORTRESS_BASTION.equals(node.id)
                    || TheaterOrdnanceLedger.NODE_AIRPORT_MAIN.equals(node.id);
            int localAmmo = node.primaryStockWeight();
            int nominalStock = node.primaryNominalWeight();
            // On forward army depots, running out of INFANTRY_AMMO immediately counts as conserving even if heavy shells remain
            if (!majorAnchor && node.kind == TheaterOrdnanceLedger.NodeKind.ARMY_DEPOT && node.get(OrdnanceType.INFANTRY_AMMO) == 0) {
                localAmmo = Math.min(localAmmo, Math.max(0, nominalStock / 6));
            }
            boolean inbound = network != null && network.hasInboundShipment(node.id);
            SupplyPosture posture = LogisticsConvoyRules.evaluatePosture(localAmmo, nominalStock, inbound);
            // Major hubs also request urgent resupply on CONSERVE_AMMO / DEPLETED_FALLBACK (they just never abandon anchor HQ!)
            if ((posture == SupplyPosture.CONSERVE_AMMO || posture == SupplyPosture.DEPLETED_FALLBACK)
                    && canDispatch && network != null && !inbound) {
                network.requestUrgentResupply(level, node.id);
            }
            if (majorAnchor) continue;
            // Forward ground depots/helipads sustain tactical contraction while dry until supplies actually arrive!
            boolean genuinelyDry = localAmmo <= 0 || (node.kind == TheaterOrdnanceLedger.NodeKind.ARMY_DEPOT
                    && node.get(OrdnanceType.INFANTRY_AMMO) == 0 && node.get(OrdnanceType.ARTILLERY_HE) == 0);
            if ((posture == SupplyPosture.DEPLETED_FALLBACK || genuinelyDry)
                    && (node.kind == TheaterOrdnanceLedger.NodeKind.ARMY_DEPOT
                            || node.kind == TheaterOrdnanceLedger.NodeKind.FORWARD_HELIPAD)) {
                BlockPos fallbackHub = findNearestStockedRearHub(ledger, node.pos);
                if (fallbackHub == null) continue;
                AABB frontBox = new AABB(node.pos).inflate(26.0, 10.0, 26.0);
                for (MilitarySoldier s : level.getEntitiesOfClass(MilitarySoldier.class, frontBox,
                        e -> e.isAlive() && !e.isTrafficCrew() && !e.isPassenger() && !e.isNoAi()
                                && e.tacticsAvailable() && !e.hasActiveRtsOrder()
                                && !CasualtyRescueSystem.isDowned(e)
                                && !e.getPersistentData().hasUUID(MilitaryConstructionSystem.ENGINEER_TAG)
                                && !BlacklightInfectionSystem.isInfected(e) && e.reserveAmmo() < 20)) {
                    s.marchForDistrict(fallbackHub, 6, 240);
                }
            }
        }
    }

    private static BlockPos findNearestStockedRearHub(TheaterOrdnanceLedger ledger, BlockPos from) {
        BlockPos best = null;
        double bestSq = Double.MAX_VALUE;
        for (String id : List.of(
                TheaterOrdnanceLedger.NODE_STADIUM_HQ,
                TheaterOrdnanceLedger.NODE_FORTRESS_BASTION,
                TheaterOrdnanceLedger.NODE_AIRPORT_MAIN)) {
            LogisticsNode hub = ledger.node(id);
            if (hub == null || !hub.operational || hub.destroyed || hub.totalOrdnance() < 80) continue;
            double d2 = hub.pos.distSqr(from);
            if (d2 < bestSq) {
                bestSq = d2;
                best = hub.pos;
            }
        }
        return best;
    }
}
