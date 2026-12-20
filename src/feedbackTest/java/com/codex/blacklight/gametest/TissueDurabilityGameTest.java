package com.codex.blacklight.gametest;

import com.codex.blacklight.combat.WeaponMove;
import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.infection.*;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.*;
import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.*;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class TissueDurabilityGameTest {
    private static BlacklightInfectedHost host(GameTestHelper h,TissueCore core,long age){
        var mob=ModEntities.INFECTED_HOST.get().create(h.getLevel());mob.inherit(EntityType.PIG.create(h.getLevel()));
        long seed=0;while(TissueCore.forSeed(seed)!=core)seed++;
        long identity=UUID.randomUUID().getMostSignificantBits();mob.setUUID(new UUID(identity,identity^seed));var pinned=new net.minecraft.nbt.CompoundTag();mob.saveWithoutId(pinned);pinned.getCompound("BlacklightHost").putString("NativeCore",core.key());mob.readAdditionalSaveData(pinned);
        mob.setNoAi(true);// Keep the growth volume clear of the test template's barrier ceiling.
        var center=h.absolutePos(new BlockPos(5,0,5));
        mob.setPos((center.getX()&~15)+8.5,170,(center.getZ()&~15)+8.5);
        h.getLevel().addFreshEntity(mob);mob.advanceTissue(age);mob.setHealth(mob.getMaxHealth());return mob;
    }
    @GameTest(template="wall_test",timeoutTicks=40,batch="tissue_durability")
    public static void matureAndOldOrgansSurviveRealPlayerCombosButStillDie(GameTestHelper h){
        var player=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.randomUUID(),"HostDurability"));
        var state=com.codex.blacklight.registry.ModAttachments.getData(player, ModAttachments.PLAYER_STATE);state.infect();state.setPrototypeMode(true);state.activate(PowerForm.CLAWS);
        for(var core:TissueCore.values()){
            if(!core.legacy())continue;
            int previous=0;
            for(long age:new long[]{12000,240000,816000}){
                var mob=host(h,core,age);
                try{
                    int hits=0;float initial=mob.getMaxHealth();
                    if(age==816000)h.assertTrue(mob.tissueBodyScale()>=5,"an unobstructed ancient host must grow");
                    // Compare normal body damage. The low strike/stagger case is separate.
                    player.setPos(mob.getX(),mob.getY()+mob.getBbHeight()*.90-player.getEyeHeight(),mob.getZ()-mob.getBbWidth()*.5-1);
                    while(mob.isAlive()&&hits<100){
                        WeaponMove move=new WeaponMove[]{WeaponMove.CLAW_AUTO1,WeaponMove.CLAW_AUTO2,WeaponMove.CLAW_AUTO3}[hits%3];
                        mob.invulnerableTime=0;mob.hurt(mob.damageSources().playerAttack(player),move.damageFor(PowerForm.CLAWS));hits++;
                    }
                    h.assertTrue(hits>=4&&hits>previous&&hits<40&&!mob.isAlive(),"age and primary organs must support a longer, finite fight; core="+core+", age="+age+", hits="+hits);
                    System.out.println("TISSUE_DURABILITY core="+core+" age="+age+" hp="+initial+" comboHits="+hits);
                    previous=hits;
                }finally{mob.discard();}
            }
        }
        var ordinary=EntityType.PIG.create(h.getLevel());h.assertTrue(ordinary.getMaxHealth()==10,"uninfected survival mobs retain vanilla health");ordinary.discard();
        h.succeed();
    }
    @GameTest(template="wall_test",timeoutTicks=40,batch="tissue_stagger")
    public static void lowStrikesCanStaggerButDoNotBlockAdministrativeRemoval(GameTestHelper h){
        var mob=host(h,TissueCore.MUSCLE,816000);
        var player=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.randomUUID(),"StaggerQA"));
        try{
            h.assertTrue(mob.tissueBodyScale()>=5,"large host has leg and core zones");
            player.setPos(mob.getX(),mob.getY()+mob.getBbHeight()*.10-player.getEyeHeight(),mob.getZ()-mob.getBbWidth()*.5-1);
            var strike=mob.damageSources().playerAttack(player);
            for(int i=0;i<10&&!mob.isColossusStaggered();i++){mob.invulnerableTime=0;mob.hurt(strike,10);}
            h.assertTrue(mob.isAlive()&&mob.isColossusStaggered(),"low strikes trigger the real stagger window");
            mob.invulnerableTime=0;
            mob.hurt(mob.damageSources().genericKill(),Float.MAX_VALUE);
            h.assertTrue(!mob.isAlive(),"administrative removal remains finite during stagger");
        }finally{mob.discard();}
        h.succeed();
    }
    @GameTest(template="wall_test",timeoutTicks=40,batch="tissue_durability")
    public static void strongerOldSavesPreserveInjuryAndAdministrativeKillsStillWork(GameTestHelper h){
        var mob=host(h,TissueCore.CARAPACE,816000);
        try{
            mob.setHealth(mob.getMaxHealth()*.35F);var tag=new CompoundTag();mob.saveWithoutId(tag);
            var restored=ModEntities.INFECTED_HOST.get().create(h.getLevel());
            try{
                restored.load(tag);restored.load(tag);
                h.assertTrue(Math.abs(restored.getHealth()/restored.getMaxHealth()-.35F)<.00001,"stronger tissue never resets saved injury");
                restored.hurt(restored.damageSources().genericKill(),Float.MAX_VALUE);
                h.assertTrue(!restored.isAlive(),"durability is ordinary health/armour, not unkillable interception");
            }finally{restored.discard();}
        }finally{mob.discard();}h.succeed();
    }
}
