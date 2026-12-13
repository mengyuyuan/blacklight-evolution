package com.codex.blacklight.gametest;

import com.codex.blacklight.entity.*;
import com.codex.blacklight.infection.InfectedAirTargets;
import com.codex.blacklight.registry.EncounterEntities;
import com.codex.blacklight.registry.ModEntities;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Real selectors, real seats and ordinary server ticks. Only the test positions are held fixed. */
@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class InfectedAirTargetGameTest {
    @GameTest(template = "wall_test", batch = "air28_cocoon", timeoutTicks = 90)
    public static void unhatchedCocoonKeepsItsOwnLifeCycle(GameTestHelper h) {
        new Scene(h) {
            com.codex.blacklight.entity.BlacklightCocoon cocoon;
            @Override void setup() {
                cocoon = join(ModEntities.BLACKLIGHT_COCOON.get().create(level), base);
            }
            @Override boolean observe() {
                check(cocoon.isAlive() && !cocoon.isRemoved(), "a native cocoon was replaced by a host");
                return cocoon.ageTicks() >= 12;
            }
        }.run();
    }

    @GameTest(template = "wall_test", batch = "air28_melee", timeoutTicks = 310)
    public static void groundHuntersRejectAircraftAndDropAQuarryThatBoards(GameTestHelper h) {
        new Scene(h) {
            final Set<Mob> acquired = new HashSet<>();
            MilitarySoldier ground;
            int boarded = -1;

            @Override void setup() {
                drone(3, 4.5, 5);
                helicopter(-3, 4, 5);
                mount(soldier(aircraft.position(), false));
                actor(ModEntities.COMMON_INFECTED.get().create(level), -6);
                actor(ModEntities.BLACKLIGHT_HUNTER.get().create(level), -4);
                actor(ModEntities.BLACKLIGHT_STALKER.get().create(level), -2);
                actor(ModEntities.BLACKLIGHT_BRUTE.get().create(level), 0);
                actor(ModEntities.BLACKLIGHT_REAVER.get().create(level), 2);
                actor(EncounterEntities.CREATURES.get(EncounterKind.JUGGERNAUT).get().create(level), 4);
                actor(convert(EntityType.ZOMBIE), 6);
            }

            @Override boolean observe() {
                check(aircraft.combat().operator() == crew && drone.isAlive(), "aircraft and drone stay operational");
                for (var mob : actors.keySet()) {
                    var target = mob.getTarget();
                    if (boarded < 0) {
                        check(target != drone && target != crew, mob.getType() + " selected an airborne unit");
                        if (time == 20) check(!InfectedAirTargets.permits(mob, drone)
                                && !InfectedAirTargets.permits(mob, crew), mob.getType() + " can pursue a flying unit");
                        if (ground != null && target == ground) acquired.add(mob);
                    } else if (time - boarded >= 20) {
                        check(target != crew && target != drone, mob.getType() + " kept pursuing after boarding");
                    }
                }
                if (time == 40) ground = soldier(base.add(0, 0, 10), true);
                if (boarded < 0 && acquired.size() == actors.size()) {
                    crew.discard();
                    ground.setNoAi(false);
                    mount(ground);
                    boarded = time;
                }
                if (time >= 220 && boarded < 0)
                    check(false, "no natural ground lock for " + actors.keySet().stream()
                            .filter(a -> !acquired.contains(a)).map(a -> a.getType() + " age=" + a.tickCount
                                    + " visible=" + a.hasLineOfSight(ground) + " target=" + a.getTarget()).toList());
                return boarded >= 0 && time - boarded >= 45;
            }
        }.run();
    }

    @GameTest(template = "wall_test", batch = "air28_spit", timeoutTicks = 310)
    public static void spitterChoosesVisibleEnemyCrewAndHitsOnlyTheHull(GameTestHelper h) {
        new Scene(h) {
            BlacklightMutant spitter;
            float hull, occupant;
            boolean tracked, fired;

            @Override void setup() {
                spitter = actor(ModEntities.BLACKLIGHT_SPITTER.get().create(level), 0);
                helicopter(0, 4.5, 9);
                hull = aircraft.health();
            }

            @Override boolean observe() {
                if (time <= 25)
                    check(aircraft.combat().operator() == null && aircraft.getPassengers().isEmpty(), "empty craft");
                else check(crew.getVehicle() == aircraft && crew == aircraft.combat().operator()
                        && crew.getHealth() == occupant, "the crew must remain seated and unharmed");
                if (time <= 95) {
                    check(spitter.getTarget() == null && !spitter.committedAttack() && aircraft.health() == hull,
                            "empty, friendly or obscured craft must not draw attacks");
                    if (time == 25) {
                        var pilot = soldier(aircraft.position(), false);
                        var board = level.getScoreboard();
                        team = board.addPlayerTeam("air" + UUID.randomUUID().toString().substring(0, 9));
                        board.addPlayerToTeam(spitter.getScoreboardName(), team);
                        board.addPlayerToTeam(pilot.getScoreboardName(), team);
                        mount(pilot);
                        occupant = pilot.getHealth();
                        check(spitter.isAlliedTo(crew), "actual same-team operator");
                    }
                    if (time == 60) {
                        wall(true);
                        level.getScoreboard().removePlayerTeam(team);
                        team = null;
                        check(!spitter.isAlliedTo(crew) && !spitter.hasLineOfSight(crew), "stone occludes hostile crew");
                    }
                    if (time == 95) {
                        wall(false);
                        check(spitter.hasLineOfSight(crew), "same target now visible");
                    }
                    return false;
                }
                tracked |= spitter.getTarget() == crew;
                fired |= !level.getEntitiesOfClass(BlacklightSpit.class, spitter.getBoundingBox().inflate(15),
                        projectile -> projectile.getOwner() == spitter).isEmpty();
                check(time < 258, "spitter tracked=" + tracked + " real spit=" + fired + " current="
                        + spitter.getTarget() + " action=" + spitter.attackMove() + " hp=" + aircraft.health()
                        + " sight=" + spitter.hasLineOfSight(crew) + " distance=" + spitter.distanceTo(crew));
                if (aircraft.health() >= hull) return false;
                check(tracked && fired && aircraft.health() > 0, "real targeted projectile preceded hull damage");
                return true;
            }
        }.run();
    }

    @GameTest(template = "wall_test", batch = "air28_native", timeoutTicks = 235)
    public static void nativeSonicHostAcquiresAndDamagesAnAirborneDrone(GameTestHelper h) {
        new Scene(h) {
            BlacklightInfectedHost host;
            float hp;
            boolean acquired, sonic;

            @Override void setup() {
                drone(0, 5, 10);
                hp = drone.getHealth();
                host = actor(convert(EntityType.WARDEN), 0);
            }

            @Override boolean observe() {
                acquired |= host.getTarget() == drone;
                sonic |= "SONIC".equals(host.nativeAction()) && host.nativeActionTarget() == drone.getId();
                check(time < 195, "host acquired=" + acquired + " sonic=" + sonic + " target=" + host.getTarget()
                        + " action=" + host.nativeAction() + " hp=" + drone.getHealth() + " sight=" + host.hasLineOfSight(drone));
                if (drone.getHealth() >= hp) return false;
                var source = drone.getLastDamageSource();
                check(acquired && sonic && source != null && source.getEntity() == host,
                        "drone must lose health to this host after an actual sonic windup");
                return true;
            }
        }.run();
    }

    private abstract static class Scene {
        final GameTestHelper h;
        final ServerLevel level;
        final Vec3 base;
        final Difficulty difficulty;
        final Map<BlockPos, BlockState> before = new LinkedHashMap<>();
        final List<Entity> entities = new ArrayList<>();
        final Map<Mob, Vec3> actors = new LinkedHashMap<>();
        BlackwatchHelicopter aircraft;
        MilitarySoldier crew;
        MilitaryUav drone;
        Vec3 droneAt;
        PlayerTeam team;
        int time, waiting;
        boolean closed;

        Scene(GameTestHelper h) {
            this.h = h;
            level = h.getLevel();
            difficulty = level.getDifficulty();
            // One ticking chunk, well above the template and unrelated targets.
            var at = h.absolutePos(new BlockPos(5, 76, 5));
            base = new Vec3((at.getX() & ~15) + 7.5, at.getY(), (at.getZ() & ~15) + 3.5);
        }

        abstract void setup();
        abstract boolean observe();

        void check(boolean condition, String reason) {
            if (!condition) h.assertTrue(false, "air target test at " + time + "t " + reason);
        }

        void place(int x, int y, int z, BlockState block) {
            var pos = BlockPos.containing(base).offset(x, y, z);
            before.putIfAbsent(pos, level.getBlockState(pos));
            level.setBlock(pos, block, 2);
        }

        void wall(boolean up) {
            for (int x = -7; x <= 7; x++) for (int y = 0; y <= 11; y++)
                place(x, y, 3, (up ? Blocks.STONE : Blocks.AIR).defaultBlockState());
        }

        <T extends Entity> T join(T entity, Vec3 position) {
            entity.setPos(position);
            if (entity instanceof Mob mob) mob.setPersistenceRequired();
            check(level.addFreshEntity(entity), "could not join " + entity.getType());
            entities.add(entity);
            return entity;
        }

        <T extends Mob> T actor(T actor, int x) {
            Vec3 at = base.add(x, 0, 0);
            actors.put(actor, at);
            return join(actor, at);
        }

        BlacklightInfectedHost convert(EntityType<? extends Mob> species) {
            var original = species.create(level);
            var host = ModEntities.INFECTED_HOST.get().create(level);
            host.inherit(original);
            original.discard();
            return host;
        }

        MilitarySoldier soldier(Vec3 position, boolean stationary) {
            var soldier = ModEntities.BLACKWATCH_SOLDIER.get().create(level);
            soldier.setAutomaticUnitJoin(false);
            soldier.setNoAi(stationary);
            return join(soldier, position);
        }

        void mount(MilitarySoldier pilot) {
            check(pilot.startRiding(aircraft, true) && aircraft.combat().operator() == pilot, "actual aircraft operator");
            crew = pilot;
        }

        void helicopter(double x, double y, double z) {
            aircraft = join(ModEntities.BLACKWATCH_HELICOPTER.get().create(level), base.add(x, y, z));
        }

        void drone(double x, double y, double z) {
            droneAt = base.add(x, y, z);
            drone = EncounterEntities.UAV.get().create(level);
            drone.setNoAi(true);
            join(drone, droneAt);
        }

        void step() {
            if (closed) return;
            try {
                if (time == 0) {
                    if (!level.isPositionEntityTicking(BlockPos.containing(base))) {
                        check(++waiting < 30, "fixture chunk not ticking");
                        return;
                    }
                    for (int x = -7; x <= 7; x++) for (int z = -2; z <= 12; z++)
                        place(x, -1, z, Blocks.SMOOTH_STONE.defaultBlockState());
                    setup();
                    time++;
                    return;
                }
                time++;
                for (var entry : actors.entrySet()) {
                    var mob = entry.getKey();
                    check(mob.isAlive() && !mob.isNoAi() && (time < 10 || mob.tickCount > 0), "inactive actor " + mob);
                    mob.setPos(entry.getValue());
                    mob.setDeltaMovement(Vec3.ZERO);
                }
                if (drone != null && drone.isAlive()) {
                    drone.setPos(droneAt);
                    drone.setDeltaMovement(Vec3.ZERO);
                }
                if (observe()) {
                    close();
                    h.succeed();
                }
            } catch (RuntimeException | Error error) {
                close();
                throw error;
            }
        }

        void run() {
            if (difficulty == Difficulty.PEACEFUL) level.getServer().setDifficulty(Difficulty.NORMAL, true);
            h.onEachTick(this::step);
        }

        void close() {
            if (closed) return;
            closed = true;
            if (team != null) level.getScoreboard().removePlayerTeam(team);
            for (var mob : actors.keySet())
                level.getEntitiesOfClass(BlacklightSpit.class, mob.getBoundingBox().inflate(36),
                        spit -> spit.getOwner() == mob).forEach(Entity::discard);
            entities.forEach(Entity::discard);
            before.forEach((pos, state) -> level.setBlock(pos, state, 2));
            if (difficulty == Difficulty.PEACEFUL) level.getServer().setDifficulty(difficulty, true);
        }
    }
}
