package com.codex.blacklight.swarm;

import com.codex.blacklight.entity.BlacklightCommonInfected;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.state.EvolutionMilestones;
import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class SwarmCreatureCommandGameTest {
    @GameTest(template = "blackwatch_arena", batch = "swarm_aggregate")
    public static void sixBodiesKeepTheirRosterSlotsAndShedActualInjuredMembers(GameTestHelper h) {
        var owner = commander(h);
        var roster = SwarmRoster.get(h.getLevel());
        var units = new ArrayList<BlacklightCommonInfected>();
        try {
            for (int i = 0; i < 6; i++) {
                var unit = h.spawn(ModEntities.COMMON_INFECTED.get(), 2 + i, 2, 5);
                unit.setNoAi(false);
                units.add(unit);
                recruit(owner, unit);
            }
            var ids = units.stream().map(Entity::getId).toList();
            SwarmController.handle(owner, "aggregate", 1, -1, null, ids.subList(0, 5));
            h.assertTrue(units.stream().allMatch(u -> u.aggregateSlot() < 0), "five cannot form a six-body lock");
            SwarmController.handle(owner, "aggregate", 1, -1, null, ids);
            h.assertTrue(units.stream().map(BlacklightCommonInfected::aggregateSlot).distinct().count() == 6
                    && units.stream().allMatch(u -> u.aggregateSlot() >= 0) && roster.usedPoints(owner.getUUID()) == 6,
                    "six original bodies enter six distinct slots for six real points");
            var wounded = units.getFirst();
            float health = wounded.getHealth();
            wounded.hurt(wounded.damageSources().generic(), 2);
            wounded.tick();
            h.assertTrue(wounded.getHealth() < health && wounded.aggregateSlot() < 0 && SwarmController.bound(wounded)
                    && units.stream().filter(u -> u.aggregateSlot() >= 0).count() == 5, "damage belongs to the member that falls out");
            units.get(1).remove(Entity.RemovalReason.KILLED);
            h.assertTrue(roster.usedPoints(owner.getUUID()) == 5, "only the dead member's cost is released");
            SwarmController.handle(owner, "separate", 1, -1, null, List.of(units.get(2).getId()));
            h.assertTrue(units.stream().allMatch(u -> u.aggregateSlot() < 0) && roster.usedPoints(owner.getUUID()) == 5,
                    "separating any linked member opens the whole row without replacing survivors");
            h.succeed();
        } finally {
            units.forEach(Entity::discard);
            h.getLevel().removePlayerImmediately(owner, Entity.RemovalReason.DISCARDED);
        }
    }

    @GameTest(template = "blackwatch_arena", batch = "swarm_aggregate_march", timeoutTicks = 190)
    public static void oneMemberReceivesMovementForAClosedSixBodyRow(GameTestHelper h) {
        var owner = commander(h);
        var units = new ArrayList<BlacklightCommonInfected>();
        for (int i = 0; i < 6; i++) {
            var unit = h.spawn(ModEntities.COMMON_INFECTED.get(), 2 + i, 2, 4);
            unit.setNoAi(false);
            units.add(unit);
            recruit(owner, unit);
        }
        var selected = units.stream().map(Entity::getId).toList();
        SwarmController.handle(owner, "hold", 1, -1, null, selected);
        SwarmController.handle(owner, "aggregate", 1, -1, null, selected);
        var corner = h.absolutePos(new BlockPos(4, 2, 7));
        var start = units.stream().mapToDouble(Entity::getZ).average().orElseThrow();
        SwarmController.handle(owner, "move", 1, -1, corner, List.of(units.getLast().getId()));
        h.assertTrue(units.stream().allMatch(u -> SwarmController.order(u).getLong("Pos") == corner.asLong()),
                "selecting an outside body directs the entire lock");
        h.runAtTickTime(110, () -> {
            h.assertTrue(units.stream().allMatch(u -> u.aggregateClosure(0) == 1)
                    && units.stream().mapToDouble(Entity::getZ).average().orElseThrow() > start + .7,
                    "all six close and physically advance along the first leg");
            var turn = h.absolutePos(new BlockPos(7, 2, 7));
            SwarmController.handle(owner, "move", 1, -1, turn, List.of(units.get(3).getId()));
        });
        h.runAtTickTime(175, () -> {
            try {
                h.assertTrue(units.stream().allMatch(u -> u.aggregateSlot() >= 0)
                        && Math.abs(units.getLast().getZ() - units.getFirst().getZ()) > 1,
                        "the intact row pivots its outside bodies through the turn");
                h.succeed();
            } finally {
                units.forEach(Entity::discard);
                h.getLevel().removePlayerImmediately(owner, Entity.RemovalReason.DISCARDED);
            }
        });
    }

    @GameTest(template = "blackwatch_arena", batch = "swarm_relay")
    public static void interruptedSignalLeavesLaterListenersAtTheirAssignedPosts(GameTestHelper h) {
        var owner = commander(h);
        var relay = h.spawn(ModEntities.RELAY_HOST.get(), 4, 2, 5);
        relay.setNoAi(false);
        var first = h.spawn(ModEntities.COMMON_INFECTED.get(), 5, 2, 5);
        var second = h.spawn(ModEntities.COMMON_INFECTED.get(), 7, 2, 5);
        first.setNoAi(false);
        second.setNoAi(false);
        var enemy = h.spawn(ModEntities.MILITARY_SOLDIER.get(), 6, 2, 7);
        try {
            recruit(owner, relay);
            SwarmController.handle(owner, "hold", 1, -1, null, List.of(relay.getId()));
            for (int i = 0; i < 13; i++) relay.signal.tick();
            h.assertTrue(SwarmHierarchy.subordinates(h.getLevel(), relay.getUUID()) == 2
                    && SwarmRoster.get(h.getLevel()).usedPoints(owner.getUUID()) == 3, "the relay leads its own two listeners");
            h.assertTrue(relay.action() == 2 && first.getTarget() == enemy && second.getTarget() == null,
                    "only the nearer listener has received the observed contact");
            relay.hurt(relay.damageSources().generic(), 2);
            for (int i = 0; i < 15; i++) relay.signal.tick();
            h.assertTrue(relay.action() == 3 && second.getTarget() == null && "hold".equals(SwarmController.order(second).getString("Order")),
                    "injury closes the plates and cancels remaining deliveries");
            SwarmController.handle(owner, "release", 1, -1, null, List.of(relay.getId()));
            h.assertTrue(!SwarmController.bound(first) && !SwarmController.bound(second), "release frees the actual listeners");
            h.succeed();
        } finally {
            List.of(relay, first, second, enemy).forEach(Entity::discard);
            h.getLevel().removePlayerImmediately(owner, Entity.RemovalReason.DISCARDED);
        }
    }

    private static ServerPlayer commander(GameTestHelper h) {
        return commander(h,null);
    }

    @GameTest(template="blackwatch_arena",batch="relay_distant_receipt")
    public static void distantCommanderGetsOneObservedContactAfterLineOfSightOpens(GameTestHelper h){
        var messages=new ArrayList<net.minecraft.network.chat.Component>();
        var owner=commander(h,messages);
        var relay=h.spawn(ModEntities.RELAY_HOST.get(),4,2,4);
        var listener=h.spawn(ModEntities.COMMON_INFECTED.get(),5,2,4);
        var enemy=h.spawn(ModEntities.MILITARY_SOLDIER.get(),5,2,7);
        try{
            relay.setNoAi(false);listener.setNoAi(false);recruit(owner,relay);
            SwarmController.handle(owner,"hold",1,-1,null,List.of(relay.getId()));
            owner.moveTo(owner.position().add(80,0,0));
            for(int x=1;x<=8;x++)for(int y=2;y<=5;y++)h.setBlock(x,y,6,Blocks.STONE);
            for(int i=0;i<13;i++)relay.signal.tick();
            h.assertTrue(messages.isEmpty()&&listener.getTarget()==null,"hidden target has no contact receipt");
            for(int x=1;x<=8;x++)for(int y=2;y<=5;y++)h.setBlock(x,y,6,Blocks.AIR);
            for(int burst=0;burst<2;burst++){
                relay.signal.cancel();
                for(int i=0;i<13;i++)relay.signal.tick();
            }
            h.assertTrue(listener.getTarget()==enemy&&messages.size()==1,"one report to owner at 80 blocks across repeated deliveries");
            var map=com.codex.blacklight.city.SwarmCampaignSystem.control(owner,new com.codex.blacklight.network.SwarmCampaignRequestPayload(com.codex.blacklight.network.SwarmCampaignRequestPayload.Action.PERSONAL_ATLAS,1,null));
            h.assertTrue(map.city().theater().traces().stream().anyMatch(t->t.source()==com.codex.blacklight.network.TheaterView.Source.RELAY&&t.at().equals(enemy.blockPosition())&&t.goal()==null),"relay gives a sighting, never the enemy's destination");
            var text=(net.minecraft.network.chat.contents.TranslatableContents)messages.getFirst().getContents();
            Object[] fields=text.getArgs();
            h.assertTrue(java.util.Objects.equals(fields[3],enemy.getBlockX())&&java.util.Objects.equals(fields[4],enemy.getBlockY())
                    &&java.util.Objects.equals(fields[5],enemy.getBlockZ()),"report records the sighted body's coordinates");
            System.out.println("RELAY16 remote=80 hidden=0 observed=1 duplicate=0");h.succeed();
        }finally{List.of(relay,listener,enemy).forEach(Entity::discard);h.getLevel().removePlayerImmediately(owner,Entity.RemovalReason.DISCARDED);}
    }

    private static ServerPlayer commander(GameTestHelper h,List<net.minecraft.network.chat.Component> messages) {
        for (var pos : BlockPos.betweenClosed(new BlockPos(1, 1, 1), new BlockPos(8, 5, 8)))
            h.setBlock(pos, pos.getY() == 1 ? Blocks.STONE : Blocks.AIR);
        var level = h.getLevel();
        var profile=new GameProfile(UUID.randomUUID(),"RelayCommander");
        var fake=FakePlayerFactory.get(level,profile);
        ServerPlayer player=fake;
        if(messages!=null){
            player=new ServerPlayer(level.getServer(),level,profile,net.minecraft.server.level.ClientInformation.createDefault()){
                @Override public void sendSystemMessage(net.minecraft.network.chat.Component message){
                    if(message.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents c
                            &&c.getKey().equals("message.blacklight.swarm.relay_report"))messages.add(message);
                    super.sendSystemMessage(message);
                }
            };
            player.connection=fake.connection;
        }
        player.setGameMode(GameType.SURVIVAL);
        player.moveTo(h.absolutePos(new BlockPos(3, 2, 3)).getBottomCenter());
        level.addNewPlayer(player);
        var state = player.getData(ModAttachments.PLAYER_STATE);
        state.infect();
        state.setPrototypeMode(true);
        player.setData(ModAttachments.PLAYER_STATE, state);
        player.setData(ModAttachments.EVOLUTION_MILESTONES, new EvolutionMilestones(EvolutionMilestones.PERCENT));
        return player;
    }

    private static void recruit(ServerPlayer owner, Mob mob) {
        SwarmController.handle(owner, "recruit", 1, mob.getId(), null, List.of());
    }
}
