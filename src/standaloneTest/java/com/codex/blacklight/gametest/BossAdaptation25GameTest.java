package com.codex.blacklight.gametest;

import com.codex.blacklight.infection.*;
import com.codex.blacklight.registry.ModEntities;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("blacklight")
@PrefixGameTestTemplate(false)
public final class BossAdaptation25GameTest {
    @GameTest(template="wall_test",timeoutTicks=90,batch="r25_compact")
    public static void compactFormsGrowOnlyOnTheirExistingSkeleton(GameTestHelper h){
        var level=h.getLevel();
        for(var type:List.of(EntityType.IRON_GOLEM,EntityType.WARDEN,EntityType.WITHER,EntityType.ENDER_DRAGON)){
            var mob=ModEntities.INFECTED_HOST.get().create(level);
            mob.inherit(type.create(level),false);
            var at=h.absolutePos(net.minecraft.core.BlockPos.ZERO);
            mob.setPos(at.getX(),175,at.getZ());mob.setNoGravity(true);mob.setNoAi(true);
            float size=mob.bodyScale();
            String id=mob.speciesId();
            var before=new CompoundTag();mob.saveWithoutId(before);
            var memory=new CompoundTag();memory.putInt("Shots",4);
            before.put(TissueRemodeling.MEMORY,memory);
            before.putLong("BlacklightTissueAge",59990);
            mob.readAdditionalSaveData(before);
            h.assertTrue(!mob.adaptation().active(),id+" learned before the first loaded interval");
            for(int i=0;i<20;i++)mob.tick();
            var state=mob.adaptation();
            h.assertTrue(state.active()&&state.armored()&&state.branch()==2&&state.stage()==3&&mob.defenseProfile().active(),
                    id+" missing settled carapace "+state+" age "+mob.tissueAge());
            var saved=new CompoundTag();mob.saveWithoutId(saved);
            var restored=ModEntities.INFECTED_HOST.get().create(level);
            restored.load(saved);
            h.assertTrue(restored.adaptation().equals(state)&&restored.hasMultipartBody()&&!restored.giantBoss()
                    &&restored.evolutionTicks()==0&&restored.bodyScale()==size&&restored.tissueBodyScale()==1
                    &&InfectionBranch.index(restored)==2&&restored.nativeCombat().profile()==mob.nativeCombat().profile()
                    &&restored.tissueInheritance().meals()==0,id+" lost profile or changed size after reload");
            System.out.println("R25_COMPACT "+id+" saved="+state.branch()+" scale="+size);
            restored.discard();mob.discard();
        }
        h.succeed();
    }
}
