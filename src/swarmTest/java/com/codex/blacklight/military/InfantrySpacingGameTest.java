package com.codex.blacklight.military;

import com.codex.blacklight.entity.*;
import com.codex.blacklight.registry.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
@net.neoforged.fml.common.EventBusSubscriber(modid="blacklight")
public final class InfantrySpacingGameTest {
    private record Contact(java.util.UUID actor,long at){}
    private static final java.util.Map<java.util.UUID,Contact> HITS=new java.util.HashMap<>();
    @net.neoforged.bus.api.SubscribeEvent public static void contact(net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Post e){
        if(e.getNewDamage()>0&&e.getSource().is(net.minecraft.world.damagesource.DamageTypes.MOB_ATTACK)
                &&e.getSource().getEntity() instanceof MilitarySoldier s&&e.getEntity() instanceof BlacklightCommonInfected)
            HITS.put(e.getEntity().getUUID(),new Contact(s.getUUID(),s.level().getGameTime()));
    }
    private record Pair(MilitarySoldier soldier,BlacklightCommonInfected infected,BlockPos home){}
    private static Pair setup(GameTestHelper h,boolean watch,boolean empty){
        var l=h.getLevel();var at=h.absolutePos(new BlockPos(8,23,8));
        for(int x=-9;x<=9;x++)for(int z=-9;z<=9;z++){
            var p=at.offset(x,0,z);l.setBlock(p.below(),Blocks.STONE.defaultBlockState(),2);
            for(int y=0;y<4;y++)l.setBlock(p.above(y),Blocks.AIR.defaultBlockState(),2);
        }
        var s=(watch?ModEntities.BLACKWATCH_SOLDIER:ModEntities.MILITARY_SOLDIER).get().create(l);
        s.setAutomaticUnitJoin(false);s.setPersistenceRequired();s.setPos(at.getBottomCenter());
        h.assertTrue(s.initializeLoadout(new MilitaryLoadoutProfile(MilitaryLoadoutProfile.Duty.RIFLE,new MilitaryLoadoutProfile.Gun("military_rifle",empty?0:30,0),null),"spacing-fixture"),"actual finite rifle issued");
        l.addFreshEntity(s);
        var m=ModEntities.COMMON_INFECTED.get().create(l);m.setPersistenceRequired();m.setNoAi(true);m.setPos(at.south(2).getBottomCenter());
        m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);m.setHealth(200);m.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        l.addFreshEntity(m);s.setTarget(m);return new Pair(s,m,at);
    }
    private static void wall(GameTestHelper h,Pair p,int x,int z,boolean solid){
        for(int y=0;y<4;y++)h.getLevel().setBlockAndUpdate(p.home.offset(x,y,z),(solid?Blocks.STONE:Blocks.AIR).defaultBlockState());
    }
    private static void finish(GameTestHelper h,Pair p,String receipt){
        System.out.println("SPACING "+receipt+" gap="+Math.round(p.soldier.distanceTo(p.infected)*100)/100.+" ammo="+p.soldier.magazineAmmo());
        HITS.remove(p.infected.getUUID());p.soldier.discard();p.infected.discard();h.succeed();
    }
    @GameTest(template="blackwatch_arena",batch="spacing_open",timeoutTicks=180)
    public static void openGroundCreatesDistanceBeforeUsingMelee(GameTestHelper h){
        var p=setup(h,false,false);
        h.onEachTick(()->{h.assertTrue(p.soldier.meleeStarted()<0,"swung before trying the open street");
            if(p.soldier.distanceTo(p.infected)>=6.0&&p.soldier.position().distanceToSqr(p.home.getBottomCenter())>12)
                finish(h,p,"open: actual separation");});
    }
    @GameTest(template="blackwatch_arena",batch="spacing_side",timeoutTicks=220)
    public static void anEmptyRifleAndAWallStillLeaveASideExit(GameTestHelper h){
        var p=setup(h,true,true);
        for(int x=-8;x<=8;x++)wall(h,p,x,-1,true);
        for(int z=0;z<=3;z++)wall(h,p,-1,z,true);
        h.onEachTick(()->{h.assertTrue(p.soldier.meleeStarted()<0&&p.soldier.magazineAmmo()==0,
                    "before clearing the side exit: tick="+h.getTick()+" ammo="+p.soldier.magazineAmmo()+" melee="+p.soldier.meleeStarted());
            if(p.soldier.getX()-p.home.getX()>4&&p.soldier.distanceTo(p.infected)>5)finish(h,p,"side exit: empty rifle");});
    }
    @GameTest(template="blackwatch_arena",batch="spacing_corner",timeoutTicks=240)
    public static void corneredSoldierHitsOnceThenUsesAnOpenedExit(GameTestHelper h){
        var p=setup(h,false,true);
        for(int z=-1;z<=3;z++){wall(h,p,-1,z,true);wall(h,p,1,z,true);}
        for(int x=-1;x<=1;x++){wall(h,p,x,-1,true);wall(h,p,x,3,true);}
        long[] first={-1},hitAt={-1};boolean[] opened={false};
        h.onEachTick(()->{
            if(first[0]<0&&p.soldier.meleeStarted()>=0)first[0]=p.soldier.meleeStarted();
            var hit=HITS.get(p.infected.getUUID());
            if(!opened[0]&&hit!=null&&hit.actor.equals(p.soldier.getUUID())){
                h.assertTrue(first[0]>=0&&MilitaryFireControl.meleeContact(hit.at-first[0])&&p.soldier.magazineAmmo()==0,"contact outside the authored hit window");
                opened[0]=true;hitAt[0]=hit.at;wall(h,p,0,-1,false);}
            if(opened[0]&&p.soldier.getZ()<p.home.getZ()-3&&p.soldier.distanceTo(p.infected)>=6){
                h.assertTrue(hit.at==hitAt[0]&&p.soldier.magazineAmmo()==0,"no second hit or free ammunition");finish(h,p,"corner: contact then escape");}
        });
    }
    @GameTest(template="blackwatch_arena",batch="spacing_pressure",timeoutTicks=220)
    public static void woundedInfantryMakesRoomWithoutRetreatingIntoASecondVisibleMob(GameTestHelper h){
        var p=setup(h,true,true);var l=h.getLevel();p.infected.setPos(p.home.south(7).getBottomCenter());p.soldier.setHealth(p.soldier.getMaxHealth()*.3F);
        var second=ModEntities.COMMON_INFECTED.get().create(l);second.setNoAi(true);second.setPersistenceRequired();second.setPos(p.home.north(3).getBottomCenter());l.addFreshEntity(second);
        h.onEachTick(()->{
            h.assertTrue(p.soldier.meleeStarted()<0&&p.soldier.distanceToSqr(second)>2.0,"withdrew directly into a visible infected");
            boolean moved=Math.abs(p.soldier.getX()-(p.home.getX()+.5))>3;
            if(moved&&p.soldier.distanceTo(second)>4&&p.soldier.distanceTo(p.infected)>7){second.discard();finish(h,p,"two threats: wounded side route");}
        });
    }
    @GameTest(template="blackwatch_arena",batch="spacing_hold",timeoutTicks=160)
    public static void aSoldierCanStayAndActuallyStopAWeakApproachingInfected(GameTestHelper h){
        var p=setup(h,true,false);p.infected.setPos(p.home.south(5).getBottomCenter());p.infected.setHealth(.75F);
        boolean[] held={false};
        h.onEachTick(()->{
            held[0]|=p.soldier.temper().decision().equals("hold_shot");
            if(p.infected.isAlive())p.infected.move(net.minecraft.world.entity.MoverType.SELF,new net.minecraft.world.phys.Vec3(0,0,-.035));
            h.assertTrue(p.soldier.meleeStarted()<0&&p.soldier.position().distanceToSqr(p.home.getBottomCenter())<1,"lost the chosen firing position");
            if(!p.infected.isAlive()){
                h.assertTrue(held[0]&&p.soldier.magazineAmmo()<30&&p.soldier.distanceTo(p.infected)>2.5,"an actual paid shot before contact");
                finish(h,p,"held: advance stopped before contact");}
        });
    }
    @GameTest(template="blackwatch_arena",batch="temper_record",timeoutTicks=50)
    public static void onePersonnelFileSurvivesPromotionAndEntityReload(GameTestHelper h){
        var p=setup(h,true,false);var s=p.soldier;var old=s.temper();s.hurt(s.damageSources().mobAttack(p.infected),1);
        int pressure=old.pressure();h.assertTrue(pressure>0,"accepted damage increased pressure");
        s.setRank(MilitaryRank.MAJOR);
        var tag=s.saveWithoutId(new net.minecraft.nbt.CompoundTag());var restored=ModEntities.BLACKWATCH_SOLDIER.get().create(h.getLevel());restored.load(tag);
        h.assertTrue(restored.getUUID().equals(s.getUUID())&&restored.rank()==MilitaryRank.MAJOR&&restored.temper().training==old.training
                &&restored.temper().composure==old.composure&&restored.temper().pressure()==pressure,"promotion and reload preserved same person");
        tag.remove("MilitaryTemper");restored.load(tag);var derived=SoldierTemper.issue(restored.getUUID(),restored.faction());
        h.assertTrue(restored.temper().training==derived.training&&restored.temper().composure==derived.composure,"old member receives stable traits from original ID");
        finish(h,p,"personnel: promotion and old/new saves");
    }
    @GameTest(template="blackwatch_arena",batch="temper_recovery",timeoutTicks=180)
    public static void composureChangesTheResponseToHitsAndPressureSubsidesAfterContact(GameTestHelper h){
        var p=setup(h,false,true);var s=p.soldier;var elite=ModEntities.BLACKWATCH_SOLDIER.get().create(h.getLevel());
        var regular=SoldierTemper.issue(s.getUUID(),MilitaryFaction.MILITARY);var veteran=SoldierTemper.issue(elite.getUUID(),MilitaryFaction.BLACKWATCH);
        // Fix only the comparison inputs; the same hit and recovery rules process both observed subjects.
        var base=regular.save();base.putInt("composure",30);regular=SoldierTemper.load(base);
        var trained=veteran.save();trained.putInt("composure",85);veteran=SoldierTemper.load(trained);
        var low=regular;var high=veteran;
        for(int i=0;i<3;i++){low.hurt();high.hurt();}
        h.assertTrue(low.shaken()&&!high.shaken()&&low.pressure()>high.pressure(),"same three hits produce different stress responses");
        p.infected.discard();s.setTarget(null);
        h.onEachTick(()->{low.observe(s,h.getLevel());high.observe(s,h.getLevel());
            if(low.pressure()==0&&high.pressure()==0){h.assertTrue(!low.shaken()&&!high.shaken(),"calm returns");s.discard();
                System.out.println("SPACING pressure: identical hits, distinct response, recovered");h.succeed();}});
    }
}
