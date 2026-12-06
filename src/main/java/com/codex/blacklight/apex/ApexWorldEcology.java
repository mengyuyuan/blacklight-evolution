package com.codex.blacklight.apex;

import com.codex.blacklight.compat.ParasiteSupremacy;
import com.codex.blacklight.config.InfectionEcologyConfig;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import com.codex.blacklight.infection.BuildingInfectionConfig;
import com.codex.blacklight.infection.BuildingInfectionSystem;
import com.codex.blacklight.power.PrototypeMetabolism;
import com.codex.blacklight.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * World-level Apex Ecology:
 * - Stage II+: Living Blacklight Territory heals allies and weakens/slows external invaders.
 * - Stage IV-V: Open-sky spore rain inflicts necrosis and flips weakened external parasites.
 * - Stage III+: Remote spore-sac building core seeding onto tall walls cleanly respecting limits.
 */
@EventBusSubscriber(modid = "blacklight")
public final class ApexWorldEcology {
    private ApexWorldEcology() {}

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        long now = server.overworld().getGameTime();
        if ((now % 40L) != 0L) return;

        ApexWorldData data = ApexWorldData.get(server);
        if (!data.active()) return;
        int stage = data.stage();
        int skyStage = data.effectiveSkyStage();

        java.util.Set<java.util.UUID> fedAllies = new java.util.HashSet<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.isSpectator() || !(player.level() instanceof ServerLevel level)) continue;
            if (!InfectionEcologyConfig.naturalDimension(level)) continue;
            if (stage >= 2) {
                tickTerritory(level, player);
            }
            if (skyStage >= 4 && (now % 80L) == 0L
                    && level.dimensionType().hasSkyLight()
                    && !level.dimensionType().hasCeiling()) {
                tickSporeRain(level, player, fedAllies);
            }
            if (stage >= 3 && (now % 600L) == 0L
                    && !level.dimensionType().hasCeiling()
                    && BuildingInfectionConfig.value(BuildingInfectionConfig.NATURAL_SEEDS)
                    && level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)
                    && com.codex.blacklight.infection.OutbreakData.infectionChanceMultiplier(level) > 0.0D
                    && com.codex.blacklight.infection.OutbreakData.infectionSpeedMultiplier(level) > 0.0D) {
                tryRemoteBuildingSeed(level, player);
            }
        }
    }

    public static boolean isBlacklightTerrain(BlockState state) {
        return state.is(ModBlocks.INFECTED_SOIL.get())
                || state.is(ModBlocks.INFECTED_STONE.get())
                || state.is(ModBlocks.HIVE_FLESH.get())
                || state.is(ModBlocks.HIVE_VEIN.get())
                || state.is(ModBlocks.HIVE_CARAPACE.get())
                || state.is(ModBlocks.TISSUE_FIBER.get())
                || state.is(ModBlocks.TISSUE_ATTACHMENT.get())
                || state.is(ModBlocks.BUILDING_CORE.get());
    }

    private static void tickTerritory(ServerLevel level, ServerPlayer player) {
        var entities = level.getEntitiesOfClass(LivingEntity.class, new AABB(player.blockPosition()).inflate(24.0D),
                LivingEntity::isAlive);
        int processed = 0;
        for (LivingEntity e : entities) {
            if (processed >= 12) break;
            if (!level.hasChunkAt(e.blockPosition())) continue;
            BlockState below = level.getBlockState(e.blockPosition().below());
            BlockState at = level.getBlockState(e.blockPosition());
            if (!isBlacklightTerrain(below) && !isBlacklightTerrain(at)) continue;

            processed++;
            boolean ally = ParasiteSupremacy.isBlacklightUnit(e)
                    || (e instanceof Player p && PrototypeMetabolism.active(p));
            if (ally) {
                e.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 60, 0, true, false, false));
                e.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 60, 0, true, false, false));
            } else if (!(e instanceof Player)
                    && !(e instanceof net.minecraft.world.entity.OwnableEntity own && own.getOwnerUUID() != null)
                    && (ParasiteSupremacy.isParasiteEntity(e) || e instanceof Enemy)) {
                e.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 60, 0, true, false, false));
                e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 0, true, false, false));
                if (e.getHealth() > 2.0F) {
                    e.hurt(level.damageSources().wither(), 1.5F);
                }
            }
        }
    }

    private static void tickSporeRain(ServerLevel level, ServerPlayer player, java.util.Set<java.util.UUID> fedAllies) {
        long levelNow = level.getGameTime();
        var mobs = level.getEntitiesOfClass(Mob.class, new AABB(player.blockPosition()).inflate(32.0D),
                m -> m.isAlive()
                        && !ParasiteSupremacy.isBlacklightUnit(m)
                        && !BlacklightInfectionSystem.isInfected(m));
        int count = 0;
        for (Mob mob : mobs) {
            if (count >= 6) break;
            if (!level.hasChunkAt(mob.blockPosition()) || !level.canSeeSky(mob.blockPosition())) continue;
            if (mob instanceof net.minecraft.world.entity.OwnableEntity own && own.getOwnerUUID() != null) continue;
            if (!ParasiteSupremacy.isParasiteEntity(mob) && !(mob instanceof Enemy)) {
                continue;
            }
            count++;
            long until = Math.max(mob.getPersistentData().getLong(ApexNecrosisHandler.UNTIL_TAG), levelNow + 60L);
            mob.getPersistentData().putLong(ApexNecrosisHandler.UNTIL_TAG, until);
            if (ParasiteSupremacy.isParasiteEntity(mob)
                    && mob.getMaxHealth() < 200.0F
                    && !mob.hasCustomName()
                    && mob.getHealth() <= mob.getMaxHealth() * 0.65F
                    && level.random.nextFloat() < (float) com.codex.blacklight.infection.OutbreakData.scaleChance(0.25D, com.codex.blacklight.infection.OutbreakData.infectionChanceMultiplier(level))) {
                BlacklightInfectionSystem.infect(mob, null);
            }
        }

        // Stage IV-V blood spore rain also feeds nearby wild Blacklight infected hosts/native mobs.
        var allies = level.getEntitiesOfClass(Mob.class, new AABB(player.blockPosition()).inflate(32.0D),
                m -> m.isAlive() && (m instanceof com.codex.blacklight.entity.BlacklightInfectedHost
                        || com.codex.blacklight.infection.NativeInfection.active(m)));
        int fed = 0;
        for (Mob ally : allies) {
            if (fed >= 6) break;
            if (!level.hasChunkAt(ally.blockPosition()) || !level.canSeeSky(ally.blockPosition())) continue;
            if (!fedAllies.add(ally.getUUID())) continue;
            if (ally instanceof com.codex.blacklight.entity.BlacklightInfectedHost host) {
                host.feedApexSpore(6);
            } else {
                com.codex.blacklight.infection.NativeTissue.feed(ally, 6);
            }
            fed++;
        }
    }

    private static void tryRemoteBuildingSeed(ServerLevel level, ServerPlayer player) {
        int dx = (level.random.nextBoolean() ? 1 : -1) * (18 + level.random.nextInt(22));
        int dz = (level.random.nextBoolean() ? 1 : -1) * (18 + level.random.nextInt(22));
        int x = player.blockPosition().getX() + dx;
        int z = player.blockPosition().getZ() + dz;
        BlockPos col = new BlockPos(x, 0, z);
        if (!level.hasChunkAt(col)) return;
        int topY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        int baseY = Math.max(level.getMinBuildHeight() + 2, topY - 4);
        BlockPos candidate = new BlockPos(x, baseY, z);
        BuildingInfectionSystem.trySeedRemoteApexCore(level, candidate);
    }
}
