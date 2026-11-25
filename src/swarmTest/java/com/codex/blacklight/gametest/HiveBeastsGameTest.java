package com.codex.blacklight.gametest;

import com.codex.blacklight.power.GrowthUpgrade;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.swarm.SwarmController;
import com.codex.blacklight.swarm.SwarmHierarchy;
import com.codex.blacklight.swarm.SwarmRoster;
import com.codex.blacklight.state.EvolutionMilestones;
import com.mojang.authlib.GameProfile;
import java.util.List;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class HiveBeastsGameTest {
    private static ServerPlayer arena(GameTestHelper h) {
        for (int x = 1; x < 15; x++) for (int z = 1; z < 15; z++) {
            h.setBlock(x, 1, z, Blocks.STONE);
            for (int y = 2; y <= 8; y++) h.setBlock(x, y, z, Blocks.AIR);
        }
        var level = h.getLevel();
        var profile = new GameProfile(UUID.randomUUID(), "HiveBeastsQA");
        var owner = new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault());
        owner.connection = FakePlayerFactory.get(level, profile).connection;
        owner.setGameMode(GameType.SURVIVAL);
        owner.setPos(h.absoluteVec(new Vec3(6.5, 2, 6.5)));
        level.addNewPlayer(owner);
        var state = owner.getData(ModAttachments.PLAYER_STATE);
        state.infect(); state.setPrototypeMode(true); owner.setData(ModAttachments.PLAYER_STATE, state);
        owner.setData(ModAttachments.GROWTH, owner.getData(ModAttachments.GROWTH)
                .buy(GrowthUpgrade.ASSIMILATION).buy(GrowthUpgrade.ASSIMILATION_II));
        return owner;
    }

    private static void recruit(GameTestHelper h, ServerPlayer owner, Mob unit) {
        unit.setNoAi(false); unit.setPersistenceRequired();
        SwarmController.handle(owner, "recruit", 1, unit.getId(), unit.blockPosition(), List.of());
        h.assertTrue(SwarmController.bound(unit), "recruited " + unit);
    }

    private static void command(ServerPlayer p, String action, Mob unit, Mob target) {
        SwarmController.handle(p, action, 1, target.getId(), target.blockPosition(), List.of(unit.getId()));
    }

    private static void cleanup(GameTestHelper h, ServerPlayer p, Mob... mobs) {
        for (var mob : mobs) mob.discard();
        h.getLevel().removePlayerImmediately(p, Entity.RemovalReason.DISCARDED);
    }

    private static String status(Mob mob) {
        return " " + mob.getType() + " age=" + mob.tickCount + " pos=" + mob.position() + " removed=" + mob.isRemoved()
                + " onGround=" + mob.onGround() + " order=" + SwarmController.order(mob) + " target=" + mob.getTarget()
                + " goals=" + mob.goalSelector.getAvailableGoals().stream().filter(g -> g.isRunning())
                .map(g -> g.getGoal().getClass().getSimpleName()).toList();
    }

    @GameTest(template = "blackwatch_arena", batch = "hive_beast_spines", timeoutTicks = 240)
    public static void allyCrossingMakesSpinesFoldAndRenewWindup(GameTestHelper h) {
        var owner = arena(h);
        var beast = h.spawn(ModEntities.SPINE_BEAST.get(), 5, 2, 4);
        var victim = h.spawn(EntityType.COW, 5, 2, 13);
        victim.setNoAi(true);
        var ally = h.spawn(ModEntities.COMMON_INFECTED.get(), 3, 2, 8);
        ally.setNoAi(true);
        recruit(h, owner, beast);
        command(owner, "attack", beast, victim);
        float health = victim.getHealth();
        h.startSequence().thenWaitUntil(() -> h.assertTrue(beast.action() == 2, "second dorsal spine rises" + status(beast) + " owner=" + owner.position()))
                .thenExecute(() -> ally.setPos(beast.position().lerp(victim.position(), .45)))
                .thenWaitUntil(() -> h.assertTrue(beast.action() == 0, "support arm releases when an ally blocks the shot"))
                .thenIdle(28).thenExecute(() -> {
                    h.assertTrue(victim.getHealth() == health && ally.getHealth() == ally.getMaxHealth(), "blocked shot did not fire");
                    ally.setPos(h.absoluteVec(new Vec3(2.5, 2, 10.5)));
                }).thenWaitUntil(() -> h.assertTrue(beast.action() == 1, "fresh windup starts at first spine"))
                .thenWaitUntil(() -> h.assertTrue(victim.getHealth() < health, "unobstructed spine struck the designated animal"))
                .thenExecute(() -> cleanup(h, owner, beast, victim, ally)).thenSucceed();
    }

    @GameTest(template = "blackwatch_arena", batch = "hive_beast_rescue", timeoutTicks = 310)
    public static void woundedHunterRemainsDamageableAndReturnsToTheCommandedPost(GameTestHelper h) {
        var owner = arena(h);
        var carrier = h.spawn(ModEntities.RECLAIMER.get(), 4, 2, 7);
        var hunter = h.spawn(ModEntities.BLACKLIGHT_HUNTER.get(), 12, 2, 7);
        var foreign = h.spawn(ModEntities.BLACKLIGHT_HUNTER.get(), 5, 2, 11);
        recruit(h, owner, carrier); recruit(h, owner, hunter);
        command(owner, "hold", carrier, carrier); command(owner, "hold", hunter, hunter);
        hunter.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0);
        foreign.setNoAi(false); foreign.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0);
        foreign.targetSelector.removeAllGoals(goal -> true);
        hunter.setHealth(hunter.getMaxHealth() * .25F); foreign.setHealth(1);
        Vec3 post = carrier.position();
        float[] carriedHealth = {0};
        h.startSequence().thenWaitUntil(() -> h.assertTrue(hunter.getVehicle() == carrier, "guard picked up its own live casualty" + status(carrier) + status(hunter)))
                .thenExecute(() -> {
                    float before = hunter.getHealth();
                    hunter.hurt(hunter.damageSources().magic(), 2);
                    carriedHealth[0] = hunter.getHealth();
                    h.assertTrue(carriedHealth[0] < before && !foreign.isPassenger(), "real passenger took damage without taking the foreign hunter");
                }).thenWaitUntil(() -> h.assertTrue(!hunter.isPassenger() && carrier.distanceToSqr(post) < 4
                        && hunter.distanceToSqr(post) < 16, "unloaded the original hunter at the post"))
                .thenExecute(() -> {
                    h.assertTrue(hunter.getHealth() == carriedHealth[0], "delivery preserved actual remaining health");
                    cleanup(h, owner, carrier, hunter, foreign);
                }).thenSucceed();
    }

    @GameTest(template="blackwatch_arena",batch="signed_rescue",timeoutTicks=310)
    public static void namedPatientIsCarriedPastANearerWoundedAlly(GameTestHelper h){
        var owner=arena(h);var carrier=h.spawn(ModEntities.RECLAIMER.get(),4,2,7);
        var near=h.spawn(ModEntities.BLACKLIGHT_HUNTER.get(),5,2,10);var chosen=h.spawn(ModEntities.BLACKLIGHT_HUNTER.get(),12,2,7);
        recruit(h,owner,carrier);for(var hunter:List.of(near,chosen)){recruit(h,owner,hunter);command(owner,"hold",hunter,hunter);hunter.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0);hunter.setHealth(hunter.getMaxHealth()*.25f);}
        var back=owner.blockPosition();command(owner,"rescue",carrier,chosen);
        h.assertTrue(SwarmController.order(carrier).hasUUID("Patient")&&SwarmController.order(carrier).getUUID("Patient").equals(chosen.getUUID()),"accepted selected hunter");
        owner.setPos(h.absoluteVec(new Vec3(2.5,2,2.5)));
        h.startSequence().thenWaitUntil(()->h.assertTrue(chosen.getVehicle()==carrier&&!near.isPassenger(),"lift the named individual"+status(carrier)))
            .thenWaitUntil(()->h.assertTrue(!chosen.isPassenger()&&back.closerToCenterThan(chosen.position(),4)&&!SwarmController.order(carrier).hasUUID("Patient"),"return to signed location"+status(carrier)))
            .thenExecute(()->{System.out.println("RESCUE19 carrier="+carrier.getUUID()+" patient="+chosen.getUUID()+" signedAt="+back);cleanup(h,owner,carrier,near,chosen);}).thenSucceed();
    }

    @GameTest(template = "blackwatch_facility_arena", batch = "hive_beast_long_shot", timeoutTicks = 140)
    public static void elevatedSpineHitsAnExposedTargetAtTwentyFourBlocks(GameTestHelper h) {
        var owner = arena(h);
        for (int z = 3; z <= 29; z++) for (int x = 3; x <= 7; x++) {
            h.setBlock(x, 1, z, Blocks.STONE);
            for (int y = 2; y <= 10; y++) h.setBlock(x, y, z, Blocks.AIR);
        }
        h.setBlock(5, 5, 4, Blocks.STONE);
        var beast = h.spawn(ModEntities.SPINE_BEAST.get(), 5, 6, 4);
        var victim = h.spawn(EntityType.COW, 5, 2, 28); victim.setNoAi(true);
        recruit(h, owner, beast);
        command(owner, "attack", beast, victim);
        var post = beast.position();
        h.succeedWhen(() -> {
            h.assertTrue(victim.getLastHurtByMob() == beast && beast.distanceToSqr(post) < 1,
                    "elevated ballistic shot connected from the original platform" + status(beast));
            cleanup(h, owner, beast, victim);
        });
    }

    @GameTest(template = "blackwatch_arena", batch = "hive_beast_ambush", timeoutTicks = 260)
    public static void heldScoutWaitsForAttackOrderAndMissesADodgedFootstep(GameTestHelper h) {
        var owner = arena(h);
        for (int z = 5; z <= 9; z++) {
            for (int y = 2; y <= 6; y++) h.setBlock(4, y, z, Blocks.STONE);
            for (int x = 5; x <= 7; x++) h.setBlock(x, 6, z, Blocks.OAK_PLANKS);
        }
        var scout = h.spawn(ModEntities.LURKER.get(), 5, 2, 7);
        scout.setPos(h.absoluteVec(new Vec3(5.68, 2, 7.5)));
        recruit(h, owner, scout); command(owner, "hold", scout, scout);
        var prey = h.spawn(EntityType.COW, 9, 2, 7);
        prey.setNoAi(true);
        float health = prey.getHealth();
        h.startSequence().thenWaitUntil(() -> h.assertTrue(scout.action() == 2 && scout.getY() > prey.getY() + 2, "climbed the wall and hung under the tagged awning" + status(scout)))
                .thenExecute(() -> prey.gameEvent(GameEvent.STEP))
                .thenIdle(12).thenExecute(() -> {
                    h.assertTrue(scout.action() == 2 && prey.getHealth() == health, "hearing a target left the commanded scout in hiding");
                    var atlas=com.codex.blacklight.city.SwarmCampaignSystem.control(owner,new com.codex.blacklight.network.SwarmCampaignRequestPayload(com.codex.blacklight.network.SwarmCampaignRequestPayload.Action.PERSONAL_ATLAS,1,null));
                    h.assertTrue(atlas.city().theater().traces().stream().anyMatch(t->t.source()==com.codex.blacklight.network.TheaterView.Source.STEPS&&t.goal()==null&&t.home()==null&&Math.floorMod(t.at().getX(),8)==4&&Math.floorMod(t.at().getZ(),8)==4),"footstep gives an area, not a target or destination");
                    command(owner, "attack", scout, prey);
                }).thenWaitUntil(() -> h.assertTrue(scout.action() == 3, "commander authorized the recorded footstep"))
                .thenExecute(() -> prey.setPos(prey.position().add(0, 0, 4)))
                .thenWaitUntil(() -> h.assertTrue(scout.action() == 4, "real body left the ceiling"))
                .thenWaitUntil(() -> h.assertTrue(scout.action() == 5 && scout.onGround(),
                        "landed and rolled after missing: action=" + scout.action() + " health=" + scout.getHealth() + status(scout)))
                .thenExecute(() -> {
                    h.assertTrue(prey.getHealth() == health && scout.distanceToSqr(prey) > 4, "pounce did not home on a dodging target");
                    cleanup(h, owner, scout, prey);
                }).thenSucceed();
    }

    @GameTest(template = "blackwatch_arena", batch = "hive_beast_company_post", timeoutTicks = 300)
    public static void relayCompanySpineDefendsItsPostWithARealShotAndReleasesItsTwoPoints(GameTestHelper h) {
        var owner = arena(h);
        owner.setData(ModAttachments.EVOLUTION_MILESTONES, new EvolutionMilestones(EvolutionMilestones.PERCENT));
        var host = h.spawn(ModEntities.RELAY_HOST.get(), 5, 2, 5);
        var spine = h.spawn(ModEntities.SPINE_BEAST.get(), 8, 2, 7);
        spine.setNoAi(false);
        recruit(h, owner, host);
        command(owner, "hold", host, host);
        var enemy = h.spawn(EntityType.COW, 12, 2, 10);
        enemy.setNoAi(true);
        var roster = SwarmRoster.get(h.getLevel());
        float health = enemy.getHealth();
        h.startSequence().thenWaitUntil(() -> h.assertTrue(host.getUUID().equals(roster.owner(spine.getUUID()))
                        && "hold".equals(SwarmController.order(spine).getString("Order")), "relay enlisted a standing ranged guard" + status(host) + status(spine)))
                .thenExecute(() -> {
                    h.assertTrue(roster.usedPoints(host.getUUID()) == 2 && roster.count(owner.getUUID()) == 1,
                            "spine occupied two company points while the player directly controlled one host");
                    h.assertTrue(!SwarmController.permits(spine, enemy), "stationary unthreatening animal had no attack permission");
                    enemy.setTarget(owner);
                }).thenWaitUntil(() -> h.assertTrue(spine.getTarget() == enemy && spine.action() == 2,
                        "observed threat reached the company spine and raised its second quill"))
                .thenWaitUntil(() -> h.assertTrue(enemy.getLastHurtByMob() == spine && enemy.getHealth() < health,
                        "the actual company spine shot the enemy from the guard post"))
                .thenExecute(() -> {
                    command(owner, "release", host, host);
                    h.assertTrue(roster.usedPoints(host.getUUID()) == 0 && roster.usedPoints(owner.getUUID()) == 0
                            && !SwarmController.bound(spine) && spine.getTarget() == null, "disband canceled the shot and both ownership links");
                    cleanup(h, owner, host, spine, enemy);
                }).thenSucceed();
    }

    @GameTest(template = "blackwatch_arena", batch = "hive_beast_company_escort", timeoutTicks = 240)
    public static void evolvedHostPassesItsEscortTargetAndMovementOrdersToARangedMember(GameTestHelper h) {
        var owner = arena(h);
        owner.setData(ModAttachments.EVOLUTION_MILESTONES, new EvolutionMilestones(EvolutionMilestones.PERCENT));
        var host = ModEntities.INFECTED_HOST.get().create(h.getLevel());
        host.hostData().putString("Type", "minecraft:cow");
        host.hostData().putBoolean("Evolved", true);
        host.setPos(h.absoluteVec(new Vec3(5.5, 2, 5.5))); h.getLevel().addFreshEntity(host);
        var spine = h.spawn(ModEntities.SPINE_BEAST.get(), 6, 2, 8);
        spine.setNoAi(false);
        recruit(h, owner, host);
        SwarmHierarchy.update(host);
        var roster = SwarmRoster.get(h.getLevel());
        h.assertTrue(host.getUUID().equals(roster.owner(spine.getUUID())) && roster.usedPoints(host.getUUID()) == 2,
                "evolved host enlisted the two-point ranged escort");
        var enemy = h.spawn(EntityType.COW, 12, 2, 7);
        enemy.setNoAi(true); enemy.setTarget(owner);
        h.startSequence().thenWaitUntil(() -> h.assertTrue(spine.getTarget() == enemy && SwarmController.permits(spine, enemy),
                        "ranged member received its host's observed escort threat" + status(host) + status(spine)))
                .thenExecute(() -> {
                    enemy.setTarget(null); command(owner, "hold", host, host); SwarmHierarchy.sync(spine);
                    h.assertTrue("hold".equals(SwarmController.order(spine).getString("Order")) && spine.getTarget() == null
                            && spine.action() == 0, "hold canceled the ranged order and restored the company formation");
                    command(owner, "release", host, host);
                    h.assertTrue(!SwarmController.bound(spine) && roster.usedPoints(host.getUUID()) == 0, "escort points released");
                    cleanup(h, owner, host, spine, enemy);
                }).thenSucceed();
    }
}
