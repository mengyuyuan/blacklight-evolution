package com.codex.blacklight.world;

import com.codex.blacklight.registry.ModEntities;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Consumer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class LairConstructionGameTest {
    @GameTest(template="wall_test",batch="lair_journal")
    public static void interruptedLairResumesWithoutOverwritingPlayerEdits(GameTestHelper h) {
        var level=h.getLevel();
        var origin=h.absolutePos(new BlockPos(1,2,1));
        var alreadySaved=origin.east();
        var stillPending=origin.east(2);
        var changed=origin.south();
        var container=origin.south(2);
        var edits=new LinkedHashMap<Long,LairConstruction.Edit>();
        for(var pos:List.of(alreadySaved,stillPending,changed,container)){
            level.setBlock(pos,Blocks.STONE.defaultBlockState(),2);
            edits.put(pos.asLong(),new LairConstruction.Edit(Blocks.STONE.defaultBlockState(),Blocks.TUFF.defaultBlockState()));
        }
        var job=LairConstruction.plan(origin,edits,List.of());
        var beforeCrash=new LairSystem.Data();
        beforeCrash.jobs.add(job);
        beforeCrash.seen.add(123L);
        // The job cursor was ahead of the last persisted chunk at shutdown.
        job.cursor=job.positions.length;
        level.setBlock(alreadySaved,Blocks.TUFF.defaultBlockState(),2);
        level.setBlock(changed,Blocks.GOLD_BLOCK.defaultBlockState(),2);
        level.setBlock(container,Blocks.CHEST.defaultBlockState(),2);
        var chest=(ChestBlockEntity)level.getBlockEntity(container);
        chest.setItem(0,new ItemStack(Items.DIAMOND,3));

        var tag=beforeCrash.save(new CompoundTag(),level.registryAccess());
        var resumed=LairSystem.Data.load(tag,level.registryAccess());
        h.assertTrue(resumed.lairs.isEmpty()&&resumed.jobs.size()==1,"unfinished entrance is journaled, not marked complete");
        h.assertTrue(resumed.seen.isEmpty()&&resumed.pending.isEmpty()&&resumed.pending!=beforeCrash.pending,"runtime candidate queues belong to each world");
        var recovered=resumed.jobs.get(0);
        LairSystem.placeBlocks(level,recovered,Long.MAX_VALUE);
        h.assertTrue(level.getBlockState(stillPending).is(Blocks.TUFF)&&level.getBlockState(alreadySaved).is(Blocks.TUFF),"both sides of the crash checkpoint converge");
        h.assertTrue(level.getBlockState(changed).is(Blocks.GOLD_BLOCK),"changed ordinary block survives replay");
        h.assertTrue(level.getBlockEntity(container)==chest&&chest.getItem(0).is(Items.DIAMOND)&&chest.getItem(0).getCount()==3,"the chest and its actual contents survive replay");
        h.succeed();
    }

    @GameTest(template="wall_test",batch="lair_commit")
    public static void restoredConstructionCompletesInTheNormalWorldTick(GameTestHelper h) {
        var level=h.getLevel();
        var origin=h.absolutePos(new BlockPos(3,2,3));
        var pos=origin.east();
        var data=LairSystem.Data.get(level);
        boolean savingDisabled=level.noSave;
        try{
            level.noSave=true;
            h.assertTrue(LairSystem.tryPlace(level,origin.getX(),origin.getZ(),true)==LairSystem.Result.WAIT,"save-off prevents a forced disk checkpoint");
        }finally{level.noSave=savingDisabled;}
        level.setBlock(pos,Blocks.STONE.defaultBlockState(),2);
        var edits=new LinkedHashMap<Long,LairConstruction.Edit>();
        edits.put(pos.asLong(),new LairConstruction.Edit(Blocks.STONE.defaultBlockState(),Blocks.TUFF.defaultBlockState()));
        var job=LairConstruction.plan(origin,edits,List.of());
        data.jobs.add(LairConstruction.load(job.save()));
        data.setDirty();
        h.succeedWhen(()->{
            h.assertTrue(data.lairs.contains(origin.asLong()),"the normal level tick registered completion");
            h.assertTrue(level.getBlockState(pos).is(Blocks.TUFF),"work is applied before the entrance is marked complete");
            h.assertTrue(data.jobs.stream().noneMatch(item->item.entrance.equals(origin)),"the completed journal is released");
            data.lairs.remove(origin.asLong());
            data.setDirty();
        });
    }

    @GameTest(template="wall_test",batch="lair_journal")
    public static void recoveredHiveSpawnsOnce(GameTestHelper h) {
        var level=h.getLevel();
        var origin=h.absolutePos(new BlockPos(2,2,2));
        var seed=ModEntities.BLACKLIGHT_HIVE.get().create(level);
        seed.moveTo(origin.getX()+.5,origin.getY(),origin.getZ()+.5,45,0);
        seed.setGrowth(.45F);
        seed.getPersistentData().putBoolean("BlacklightLair",true);
        var job=LairConstruction.plan(origin,new LinkedHashMap<>(),List.of(seed.saveWithoutId(new CompoundTag())));
        var snapshot=job.save();
        h.succeedWhen(()->{
            boolean[] vetoed={false};
            Consumer<EntityJoinLevelEvent> veto=event->{
                if(event.getEntity().getUUID().equals(seed.getUUID())){vetoed[0]=true;event.setCanceled(true);}
            };
            NeoForge.EVENT_BUS.addListener(veto);
            try{
                h.assertTrue(!LairSystem.spawnHives(level,job) && vetoed[0],"rejected join keeps the job incomplete");
            }finally{NeoForge.EVENT_BUS.unregister(veto);}
            h.assertTrue(level.getEntity(seed.getUUID())==null,"vetoed hive was not registered");
            h.assertTrue(LairSystem.spawnHives(level,job),"allowed retry adds the planned hive");
            var original=level.getEntity(seed.getUUID());
            h.assertTrue(original!=null,"planned hive registered with saved identity");
            h.assertTrue(LairSystem.spawnHives(level,LairConstruction.load(snapshot))&&level.getEntity(seed.getUUID())==original,"replaying a committed hive keeps the same entity");
            original.discard();
        });
    }

    @GameTest(template="wall_test",batch="lair_slice")
    public static void incrementalJournalKeepsSealingOrderAndPositions(GameTestHelper h) {
        var a=h.absolutePos(new BlockPos(1,2,1));
        var stone=Blocks.STONE.defaultBlockState();
        var air=Blocks.AIR.defaultBlockState();
        var edits=new LinkedHashMap<Long,LairConstruction.Edit>();
        edits.put(a.asLong(),new LairConstruction.Edit(stone,air));
        edits.put(a.east().asLong(),new LairConstruction.Edit(stone,stone));
        edits.put(a.west().asLong(),new LairConstruction.Edit(air,stone));
        var encoder=new LairConstruction.Encoder(a,edits,List.of());
        h.assertTrue(!encoder.advance(1),"the first slice must yield");
        int calls=1;
        while(!encoder.advance(1))h.assertTrue(++calls<18,"encoder did not advance");
        var ready=encoder.finish();
        h.assertTrue(ready.positions.length==2 && ready.positions[0]==a.west().asLong()
                && ready.positions[1]==a.asLong(),"seal before digging and omit unchanged blocks");
        var decoded=LairConstruction.load(ready.save());
        h.assertTrue(java.util.Arrays.equals(decoded.requiredChunks,ready.requiredChunks),"same chunk order after restart");
        h.succeed();
    }

    @GameTest(template="wall_test",batch="lair_slice")
    public static void interruptedSurveyStoresOnlyResumableInputs(GameTestHelper h) {
        var at=h.absolutePos(new BlockPos(1,2,1));
        var root=new CompoundTag();
        var valid=new CompoundTag();
        valid.putLong("Entrance",at.asLong());
        valid.putInt("Floor",at.getY()-33);
        valid.putInt("Facing",2);
        var malformed=valid.copy();
        malformed.remove("Floor");
        var surveys=new net.minecraft.nbt.ListTag();
        surveys.add(valid);
        surveys.add(valid.copy());
        surveys.add(malformed);
        root.put("Surveys",surveys);
        var recovered=LairSystem.Data.load(root,h.getLevel().registryAccess());
        var saved=recovered.save(new CompoundTag(),h.getLevel().registryAccess());
        var after=saved.getList("Surveys",net.minecraft.nbt.Tag.TAG_COMPOUND);
        h.assertTrue(after.size()==2 && after.contains(valid) && after.contains(malformed),
                "resume once and preserve invalid records for recovery");
        h.assertTrue(recovered.jobs.isEmpty() && recovered.lairs.isEmpty(),"no half-built lair committed");
        h.succeed();
    }
}
