package com.codex.blacklight.gametest;

import com.codex.blacklight.combat.BulletdiveBreakEffects;
import com.codex.blacklight.combat.BulletdiveTerrain;
import com.codex.blacklight.config.GameplayBalanceConfig;
import com.codex.blacklight.power.CombatSkill;
import com.codex.blacklight.power.MovementUpgrade;
import com.codex.blacklight.power.SkillSettings;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.authlib.GameProfile;
import java.util.HashSet;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class BulletdiveCraterGameTest {
    private static ServerPlayer diver(GameTestHelper h,Vec3 at) {
        var p=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.randomUUID(),"crater-check"));
        p.setPos(at);
        var state=ModAttachments.getData(p,ModAttachments.PLAYER_STATE);
        state.infect();
        state.setPrototypeMode(true);
        state.addEvolutionPoints(10000);
        state.buyMovementUpgrade(MovementUpgrade.GLIDE_1);
        h.assertTrue(state.buyCombatSkill(CombatSkill.BULLETDIVE_DROP),"could not unlock bulletdive");
        return p;
    }

    @GameTest(template="wall_test",timeoutTicks=60,batch="crater_limited")
    public static void limitedStoneKeepsLateOreAndContainer(GameTestHelper h){ checkCrater(h,64); }

    @GameTest(template="wall_test",timeoutTicks=60,batch="crater_no_debris")
    public static void noDebrisKeepsValuablesAndForeignItems(GameTestHelper h){ checkCrater(h,0); }

    @GameTest(template="wall_test",timeoutTicks=60,batch="crater_all_debris")
    public static void unlimitedDebrisKeepsAllOrdinaryDrops(GameTestHelper h){ checkCrater(h,-1); }

    private static void checkCrater(GameTestHelper h,int limit) {
        var level=h.getLevel();
        var center=h.absolutePos(new BlockPos(3,4,3));
        var impact=center.getCenter().add(0,.5,0);
        var p=diver(h,impact);
        var allowed=new HashSet<BlockPos>();
        for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++){
            level.setBlock(center.offset(x,-4,z),Blocks.BEDROCK.defaultBlockState(),3);
            for(int y=-3;y<=0;y++){
                var pos=center.offset(x,y,z);
                level.setBlock(pos,Blocks.STONE.defaultBlockState(),3);
                allowed.add(pos);
            }
        }
        // The very first break is denied, a second column is blocked by bedrock.
        allowed.remove(center);
        level.setBlock(center.east(),Blocks.BEDROCK.defaultBlockState(),3);
        var chest=center.offset(2,-3,2);
        level.setBlock(chest,Blocks.CHEST.defaultBlockState(),3);
        ((ChestBlockEntity)level.getBlockEntity(chest)).setItem(0,new ItemStack(Items.DIAMOND,6));
        level.setBlock(center.offset(-2,-3,-2),Blocks.GOLD_BLOCK.defaultBlockState(),3);
        level.setBlock(center.offset(-2,-3,2),Blocks.DIAMOND_ORE.defaultBlockState(),3);
        var outside=new ItemEntity(level,impact.x,impact.y+1,impact.z,new ItemStack(Items.EMERALD,7));
        outside.setNoGravity(true);
        outside.setDeltaMovement(Vec3.ZERO);
        outside.setPickUpDelay(32767);
        level.addFreshEntity(outside);
        Consumer<BlockEvent.BreakEvent> protection=e->{
            if(e.getPlayer()==p&&!allowed.contains(e.getPos()))e.setCanceled(true);
        };
        var setting=GameplayBalanceConfig.BULLETDIVE_DEBRIS_LIMIT;
        int saved=setting.get();
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH,false,BlockEvent.BreakEvent.class,protection);
        try {
            setting.set(limit);
            BulletdiveTerrain.begin(p,1,impact,80);
        } catch(RuntimeException | Error failure) {
            MinecraftForge.EVENT_BUS.unregister(protection);
            throw failure;
        } finally {
            // The quota belongs to the impact. Never leave a changed global config behind.
            setting.set(saved);
        }
        h.runAtTickTime(30,()->{
            var result=BulletdiveTerrain.snapshot(p,1);
            BulletdiveTerrain.cancel(p,1);
            MinecraftForge.EVENT_BUS.unregister(protection);
            h.assertTrue(result!=null && result.complete() && result.destroyed()==92,"two columns must stay untouched: "+result);
            h.assertTrue(level.getBlockState(center).is(Blocks.STONE)&&level.getBlockState(center.below(3)).is(Blocks.STONE),
                    "Forge-denied column was damaged");
            h.assertTrue(level.getBlockState(center.east()).is(Blocks.BEDROCK)&&level.getBlockState(center.east().below(3)).is(Blocks.STONE),
                    "unbreakable column was damaged");
            var bounds=new AABB(center).inflate(6);
            int cobble=count(h,bounds,Items.COBBLESTONE);
            h.assertTrue(cobble==(limit<0?89:limit),"wrong ordinary drop count, actual="+cobble);
            h.assertTrue(count(h,bounds,Items.CHEST)==1 && count(h,bounds,Items.DIAMOND)==7,
                    "chest, six stored diamonds and one mined diamond must all survive");
            h.assertTrue(count(h,bounds,Items.GOLD_BLOCK)==1,"non-debris loot missing");
            h.assertTrue(outside.isAlive() && outside.getItem().getCount()==7,"unrelated item changed");
            h.succeed();
        });
    }

    private static int count(GameTestHelper h,AABB bounds,Item type) {
        return h.getLevel().getEntitiesOfClass(ItemEntity.class,bounds,
                item->item.isAlive() && item.getItem().is(type)).stream().mapToInt(item->item.getItem().getCount()).sum();
    }

    @GameTest(template="wall_test",timeoutTicks=50,batch="crater_sky")
    public static void highRoofSkipsOnlyOpenSky(GameTestHelper h) {
        var level=h.getLevel();
        // Keep the entire test bowl in the sky above the fixture. The highest
        // block in each column must still pass the ordinary event and depth checks.
        var origin=h.absolutePos(new BlockPos(3,4,3)).atY(level.getMaxBuildHeight()-2);
        var impact=origin.getCenter().add(0,.5,0);
        var p=diver(h,impact);
        var surface=origin.below(8);
        var denied=surface.east();
        var tooDeep=origin.west().below(15);
        var fixture=java.util.List.of(surface,surface.below(),denied,denied.below(),tooDeep);
        for(var pos:fixture)level.setBlock(pos,Blocks.STONE.defaultBlockState(),3);
        var seen=new HashSet<BlockPos>();
        Consumer<BlockEvent.BreakEvent> guard=e->{
            if(e.getPlayer()!=p)return;
            seen.add(e.getPos().immutable());
            if(e.getPos().equals(denied))e.setCanceled(true);
        };
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH,false,BlockEvent.BreakEvent.class,guard);
        BulletdiveTerrain.begin(p,3,impact,320);
        h.runAtTickTime(20,()->{
            var result=BulletdiveTerrain.snapshot(p,3);
            BulletdiveTerrain.cancel(p,3);
            MinecraftForge.EVENT_BUS.unregister(guard);
            try {
                h.assertTrue(result!=null && result.complete() && result.destroyed()==2 && result.maximumDepth()==10,
                        "skip must resume at the first solid block, with the true layer index: "+result);
                h.assertTrue(seen.equals(java.util.Set.of(surface,surface.below(),denied)),"wrong break checks: "+seen);
                h.assertTrue(level.isEmptyBlock(surface)&&level.isEmptyBlock(surface.below()),"open column was missed");
                for(var pos:java.util.List.of(denied,denied.below(),tooDeep))
                    h.assertTrue(level.getBlockState(pos).is(Blocks.STONE),"protected or deep stone changed");
            } finally {
                for(var pos:fixture)level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);
            }
            h.succeed();
        });
    }

    @GameTest(template="wall_test",timeoutTicks=45,batch="crater_toggle")
    public static void breakingToggleInterruptsTheCurrentEvent(GameTestHelper h) {
        var center=h.absolutePos(new BlockPos(3,4,3));
        var impact=center.getCenter().add(0,.5,0);
        var p=diver(h,impact);
        h.setBlock(3,4,3,Blocks.STONE);
        Consumer<BlockEvent.BreakEvent> disable=e->{
            if(e.getPlayer()!=p)return;
            ModAttachments.setData(p,ModAttachments.SKILL_SETTINGS,new SkillSettings(false));
            BulletdiveTerrain.settingsChanged(p);
            ModAttachments.setData(p,ModAttachments.SKILL_SETTINGS,SkillSettings.DEFAULT);
        };
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH,false,BlockEvent.BreakEvent.class,disable);
        BulletdiveTerrain.begin(p,2,impact,320);
        h.runAtTickTime(18,()->{
            var result=BulletdiveTerrain.snapshot(p,2);
            BulletdiveTerrain.cancel(p,2);
            MinecraftForge.EVENT_BUS.unregister(disable);
            h.assertTrue(result.complete() && result.destroyed()==0 && result.reason().equals("block_breaking_disabled"),
                    "same-tick OFF/ON must cancel before the first block changes");
            h.assertBlockPresent(Blocks.STONE,new BlockPos(3,4,3));
            h.succeed();
        });
    }

    @GameTest(template="wall_test",timeoutTicks=20,batch="crater_rule")
    public static void enabledDropsStillObeyTileDropRule(GameTestHelper h){
        var level=h.getLevel();
        var pos=h.absolutePos(new BlockPos(3,4,3));
        var p=diver(h,pos.getCenter());
        var rule=level.getGameRules().getRule(GameRules.RULE_DOBLOCKDROPS);
        boolean saved=rule.get();
        var effects=new BulletdiveBreakEffects();
        try {
            rule.set(false,level.getServer());
            h.setBlock(3,4,3,Blocks.STONE);
            var bounds=new AABB(pos).inflate(2);
            int before=count(h,bounds,Items.COBBLESTONE);
            h.assertTrue(effects.destroy(level,pos,p),"block should still break");
            h.assertTrue(count(h,bounds,Items.COBBLESTONE)==before,"doTileDrops=false was bypassed");
        } finally {
            effects.clear();
            rule.set(saved,level.getServer());
        }
        h.succeed();
    }
}
