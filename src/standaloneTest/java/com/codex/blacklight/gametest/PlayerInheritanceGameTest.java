package com.codex.blacklight.gametest;

import com.codex.blacklight.combat.ConsumeSystem;
import com.codex.blacklight.combat.WeaponMove;
import com.codex.blacklight.infection.EvolutionTraits;
import com.codex.blacklight.infection.EvolutionGain;
import com.codex.blacklight.infection.EvolutionLedger;
import com.codex.blacklight.power.*;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class PlayerInheritanceGameTest {
    private static ServerPlayer create(GameTestHelper h){
        var profile=new GameProfile(UUID.randomUUID(),"InheritQA");
        var p=new ServerPlayer(h.getLevel().getServer(),h.getLevel(),profile){
            @Override public void teleportTo(double x,double y,double z){setPos(x,y,z);}
        };
        p.connection=FakePlayerFactory.get(h.getLevel(),profile).connection;
        return p;
    }
    private static ServerPlayer player(GameTestHelper h){
        var p=create(h);
        p.setPos(h.absolutePos(new BlockPos(5,28,5)).getCenter().add(0,-.5,0));
        for(int x=-3;x<=3;x++)for(int z=-3;z<=4;z++)
            h.getLevel().setBlock(p.blockPosition().offset(x,-1,z),Blocks.STONE.defaultBlockState(),2);
        h.getLevel().addNewPlayer(p);
        p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        p.setOnGround(true);p.setYRot(0);p.setXRot(0);
        var state=ModAttachments.getData(p,ModAttachments.PLAYER_STATE);
        state.infect();state.setPrototypeMode(true);state.unlock(PowerForm.MUSCLE_MASS);state.activate(PowerForm.MUSCLE_MASS);
        GrowthSystem.updateHealth(p);
        return p;
    }
    private static void cleanup(ServerPlayer p){
        if(ModAttachments.available(p))ConsumeSystem.cancel(p);
        BiomassSystem.logout(new net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent(p));
        p.serverLevel().removePlayerImmediately(p,Entity.RemovalReason.DISCARDED);
    }
    private static void same(GameTestHelper h,double actual,double expected,String name){
        h.assertTrue(Math.abs(actual-expected)<.0002,name+" expected "+expected+" got "+actual);
    }
    private static float actualHit(GameTestHelper h,ServerPlayer p){
        var body=EntityType.COW.create(h.getLevel());
        body.setNoAi(true);body.setPos(p.position().add(0,0,1.5));
        body.getAttribute(Attributes.MAX_HEALTH).setBaseValue(500);
        body.setHealth(body.getMaxHealth());h.getLevel().addFreshEntity(body);
        try{
            float amount=WeaponMove.BLADE_CUT.contactDamage(p,PowerForm.BLADE,0);
            float before=body.getHealth();
            h.assertTrue(body.hurt(p.damageSources().playerAttack(p),CombatScale.weaponContact(body,amount)),"real authored contact");
            return before-body.getHealth();
        }finally{body.discard();}
    }
    @GameTest(template="wall_test",batch="player_inheritance_ledger",timeoutTicks=80)
    public static void oneSnapshotOneActualDamageGainAndOneSavedLedger(GameTestHelper h){
        var p=player(h);
        var donor=EntityType.ZOMBIE.create(h.getLevel());donor.setNoAi(true);donor.setPos(p.position().add(0,0,2));
        donor.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40);
        donor.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(20);
        donor.getAttribute(Attributes.ARMOR).setBaseValue(10);
        donor.getAttribute(Attributes.ARMOR_TOUGHNESS).setBaseValue(5);
        h.getLevel().addFreshEntity(donor);
        var other=EntityType.COW.create(h.getLevel());
        try{
            double hp=p.getMaxHealth(),attack=p.getAttributeValue(Attributes.ATTACK_DAMAGE);
            double armor=p.getAttributeValue(Attributes.ARMOR),toughness=p.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
            double dealt=actualHit(h,p);
            var expected=EvolutionLedger.quote(donor);
            h.assertTrue(expected.health()>0&&expected.attack()>0&&expected.armor()>0&&expected.toughness()>0,"eligible base attributes");
            donor.setItemSlot(EquipmentSlot.MAINHAND,new ItemStack(Items.DIAMOND_SWORD));
            donor.getAttribute(Attributes.ATTACK_DAMAGE).addTransientModifier(new AttributeModifier(
                    UUID.randomUUID(),"qa_meal_boost",60,AttributeModifier.Operation.ADDITION));
            var quote=AssimilationSystem.quote(p,donor);
            h.assertTrue(quote.gain().equals(expected),"equipment and transient buff excluded");
            h.assertTrue(!AssimilationSystem.settle(p,donor,quote,true),"unconsumed living body never pays");
            other.discard();
            h.assertTrue(!AssimilationSystem.settle(p,other,quote,true),"cannot redeem the quote against a different body");
            donor.getAttribute(Attributes.MAX_HEALTH).setBaseValue(120);
            donor.discard();
            h.assertTrue(AssimilationSystem.settle(p,donor,quote,true),"confirmed consumption");
            h.assertTrue(!AssimilationSystem.settle(p,donor,quote,false)&&!AssimilationSystem.settleKill(p,donor,5,5),"duplicate claims refused");
            for(int i=0;i<5;i++)GrowthSystem.updateHealth(p);
            h.assertTrue(PlayerInheritance.gain(p).equals(expected)&&ModAttachments.getData(p,ModAttachments.GROWTH).absorbed()==1,"single permanent award");
            same(h,p.getMaxHealth(),hp+expected.totalHealth()*CombatScale.units(p),"scaled health");
            same(h,p.getAttributeValue(Attributes.ATTACK_DAMAGE),attack+expected.totalAttack(),"vanilla attack");
            same(h,p.getAttributeValue(Attributes.ARMOR),armor+expected.totalArmor(),"armor");
            same(h,p.getAttributeValue(Attributes.ARMOR_TOUGHNESS),toughness+expected.toughness(),"toughness");
            same(h,actualHit(h,p)-dealt,expected.totalAttack()*CombatScale.UNITS,"authored damage gained once");
            var tag=new CompoundTag();p.saveWithoutId(tag);
            var loaded=create(h);loaded.load(tag);GrowthSystem.updateHealth(loaded);
            var clone=create(h);clone.restoreFrom(p,false);GrowthSystem.updateHealth(clone);
            for(var copy:new ServerPlayer[]{loaded,clone}){
                h.assertTrue(PlayerInheritance.gain(copy).equals(expected),"save and death clone keep the same ledger");
                same(h,copy.getMaxHealth(),p.getMaxHealth(),"restored max health");
                same(h,copy.getAttributeValue(Attributes.ATTACK_DAMAGE),attack+expected.totalAttack(),"restored attack");
            }
        }finally{donor.discard();other.discard();cleanup(p);}
        h.succeed();
    }

    @GameTest(template="wall_test",batch="player_inheritance_traits",timeoutTicks=80)
    public static void inheritedTraitsProjectIntoThePlayerWithoutAnotherMeal(GameTestHelper h){
        var p=player(h);
        var cow=EntityType.COW.create(h.getLevel());
        try{
            // Start with a saved all-traits build. The transaction tests supply real donors.
            var traits=new EvolutionTraits(1,2,3,4,5,6,7,8,9,10,11,12);
            var build=new EvolutionGain(0,0,0,0,0,traits);
            double hp=p.getMaxHealth(),cadence=p.getAttributeValue(Attributes.ATTACK_SPEED);
            double initial=AssimilationSystem.quote(p,cow).healing();
            ModAttachments.setData(p,ModAttachments.GROWTH,ModAttachments.getData(p,ModAttachments.GROWTH).consume(build));
            GrowthSystem.updateHealth(p);
            same(h,p.getMaxHealth(),hp+traits.healthBonus()*CombatScale.units(p),"constitution");
            same(h,PlayerInheritance.attackBonus(p),traits.attackBonus(),"strength");
            same(h,p.getAttributeValue(Attributes.ARMOR),traits.armorBonus(),"defense");
            same(h,InfiniteEvolutionSystem.mobility(p),1+traits.speedBonus(),"agility");
            same(h,p.getAttributeValue(Attributes.ATTACK_SPEED),cadence*(1+traits.reflexBonus()),"reflex");
            same(h,p.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE),traits.resistanceBonus(),"tenacity");
            same(h,PlayerInheritance.perception(p),traits.perceptionBonus(),"vision");
            same(h,AssimilationSystem.quote(p,cow).healing(),initial*(1+traits.potentialBonus()),"future assimilation");
            same(h,InfiniteEvolutionSystem.damage(cow,com.codex.blacklight.combat.DevastatorDamage.source(p),10),
                    10*(1+traits.burstBonus()),"skill burst");
            p.setHealth(p.getMaxHealth()*.5F);float before=p.getHealth();p.tickCount=80;
            GrowthSystem.tick(new net.minecraftforge.event.TickEvent.PlayerTickEvent(net.minecraftforge.event.TickEvent.Phase.END,p));
            same(h,p.getHealth()-before,traits.regenBonus()*CombatScale.units(p),"one second of regeneration");
            // A second tiny claim must also change the physical modifier before the UI can round it.
            var tiny=new EvolutionGain(0,.00045,0,0,0,EvolutionTraits.EMPTY);
            double attack=p.getAttributeValue(Attributes.ATTACK_DAMAGE);
            ModAttachments.setData(p,ModAttachments.GROWTH,ModAttachments.getData(p,ModAttachments.GROWTH).consume(tiny));
            GrowthSystem.updateHealth(p);
            same(h,p.getAttributeValue(Attributes.ATTACK_DAMAGE),attack+tiny.attack(),"small attack increments");
        }finally{cow.discard();cleanup(p);}
        h.succeed();
    }
    @GameTest(template="wall_test",batch="player_inheritance_human",timeoutTicks=180)
    public static void humanCaptureRetainsTheOriginalDonorSnapshot(GameTestHelper h){meal(h,false);}
    @GameTest(template="wall_test",batch="player_inheritance_slime",timeoutTicks=180)
    public static void slimeContactRetainsTheOriginalDonorSnapshot(GameTestHelper h){meal(h,true);}
    private static void meal(GameTestHelper h,boolean slime){
        var p=player(h);var level=h.getLevel();
        var donor=EntityType.COW.create(level);donor.setNoAi(true);
        donor.setPos(p.position().add(0,0,slime?0:1.2));donor.setHealth(1);level.addFreshEntity(donor);
        var type=TicketType.create("blacklight_inheritance_qa",Integer::compareTo);
        var chunk=donor.chunkPosition();int id=donor.getId();
        level.getChunkSource().addRegionTicket(type,chunk,3,id);level.getChunk(chunk.x,chunk.z);
        var closed=new java.util.concurrent.atomic.AtomicBoolean();
        Runnable close=()->{if(!closed.getAndSet(true)){donor.discard();cleanup(p);level.getChunkSource().removeRegionTicket(type,chunk,3,id);}};
        h.runAfterDelay(170,close);
        h.startSequence().thenWaitUntil(()->{
            for(int i=0;i<128&&level.getChunkSource().pollTask();i++){}
            h.assertTrue(level.isPositionEntityTicking(donor.blockPosition())&&level.getEntity(id)==donor
                    &&level.getEntitiesOfClass(Mob.class,donor.getBoundingBox()).contains(donor),"donor present in ticking spatial index");
        }).thenExecute(()->{
            try{
                var expected=EvolutionLedger.quote(donor);
                h.assertTrue(expected.health()>0,"living donor provides permanent health");
                var form=ModAttachments.getData(p,ModAttachments.PLAYER_STATE);int ep=form.getEvolutionPoints();
                if(slime){
                    long now=level.getGameTime();
                    ModAttachments.setData(p,ModAttachments.BIOMASS_FORM,new BiomassState(BiomassState.CRAWLING,now-14,true,"","muscle_mass",-1));
                    p.refreshDimensions();BiomassSystem.tick(new net.minecraftforge.event.TickEvent.PlayerTickEvent(net.minecraftforge.event.TickEvent.Phase.END,p));
                    var contact=BiomassSystem.state(p);
                    h.assertTrue(contact.phase()==BiomassState.ABSORBING&&contact.victim()==id,"slime acquired real body");
                    donor.getAttribute(Attributes.MAX_HEALTH).setBaseValue(18);
                    ModAttachments.setData(p,ModAttachments.BIOMASS_FORM,contact.absorb(id,now-BiomassState.ABSORB_TICKS));
                    BiomassSystem.tick(new net.minecraftforge.event.TickEvent.PlayerTickEvent(net.minecraftforge.event.TickEvent.Phase.END,p));BiomassSystem.tick(new net.minecraftforge.event.TickEvent.PlayerTickEvent(net.minecraftforge.event.TickEvent.Phase.END,p));
                    h.assertTrue(BiomassSystem.state(p).consumed()&&p.getHealth()==p.getMaxHealth(),"slime executed and reformed at new maximum");
                }else{
                    var aim=donor.getBoundingBox().getCenter().subtract(p.getEyePosition());
                    p.setXRot((float)-Math.toDegrees(Math.atan2(aim.y,aim.horizontalDistance())));
                    ConsumeSystem.request(p);
                    h.assertTrue(ModAttachments.getData(p,ModAttachments.CONSUMING),"human acquired real body");
                    donor.getAttribute(Attributes.MAX_HEALTH).setBaseValue(18);
                    for(int i=0;i<80;i++){p.tickCount++;ConsumeSystem.tick(new net.minecraftforge.event.TickEvent.PlayerTickEvent(net.minecraftforge.event.TickEvent.Phase.END,p));}
                    ConsumeSystem.consume(p);
                    for(int i=0;i<220;i++){p.tickCount++;ConsumeSystem.tick(new net.minecraftforge.event.TickEvent.PlayerTickEvent(net.minecraftforge.event.TickEvent.Phase.END,p));}
                    ConsumeSystem.consume(p);ConsumeSystem.tick(new net.minecraftforge.event.TickEvent.PlayerTickEvent(net.minecraftforge.event.TickEvent.Phase.END,p));
                }
                h.assertTrue(!donor.isAlive()&&form.getEvolutionPoints()>ep,"completed meal still pays progression");
                h.assertTrue(PlayerInheritance.gain(p).equals(expected)&&ModAttachments.getData(p,ModAttachments.GROWTH).absorbed()==1,
                        "one grant at original capture values, expected "+expected+" got "+PlayerInheritance.gain(p));
            }finally{close.run();}
            h.succeed();
        });
    }
}
