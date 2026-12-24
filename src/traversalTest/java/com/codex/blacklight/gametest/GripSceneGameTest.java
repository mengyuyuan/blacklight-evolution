package com.codex.blacklight.gametest;
import com.codex.blacklight.registry.ModEntities;
import com.codex.blacklight.registry.EncounterEntities;
import com.codex.blacklight.entity.EncounterKind;
import com.codex.blacklight.world.GreeneHiveCave;

import com.codex.blacklight.combat.*;
import com.codex.blacklight.item.GreeneTissueItem;
import com.codex.blacklight.registry.ModItems;
import com.codex.blacklight.mode.PrototypeSurvivalLock;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import com.codex.blacklight.network.ClawActionPayload.Action;
import com.codex.blacklight.power.PowerForm;
import com.codex.blacklight.registry.ModAttachments;
import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.*;
import java.util.UUID;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class GripSceneGameTest {
    private static ServerPlayer player(GameTestHelper h) {
        for(int x=1;x<10;x++)for(int z=1;z<10;z++)h.setBlock(x,1,z,Blocks.STONE);
        var p=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.randomUUID(),"grip321"));
        p.setPos(h.absoluteVec(new Vec3(3,2,3)));p.setYRot(0);p.setXRot(0);p.setOnGround(true);p.tickCount=100;
        var s=com.codex.blacklight.registry.ModAttachments.getData(p, ModAttachments.PLAYER_STATE);s.infect();s.setPrototypeMode(true);s.activate(PowerForm.NONE);
        com.codex.blacklight.registry.ModAttachments.setData(p, ModAttachments.PLAYER_STATE,s);p.setHealth(10);return p;
    }
    private static void tick(ServerPlayer p,int count) {for(int i=0;i<count;i++){p.tickCount++;ConsumeSystem.tick(new net.minecraftforge.event.TickEvent.PlayerTickEvent(net.minecraftforge.event.TickEvent.Phase.END,p));}}
    private static ConsumeVisual scene(net.minecraft.world.entity.Mob m){
        return ModAttachments.peekData(m,ModAttachments.CONSUME_VISUAL,ConsumeVisual.EMPTY);
    }
    private static void verify(GameTestHelper h,EntityType<? extends net.minecraft.world.entity.Mob> type,int approach,int fixture){
        var p=player(h);
        AbsorbStyle.DYNAMIC.select(p);
        var mob=type.create(h.getLevel());
        float yaw=approach==ConsumeGrip.REAR?0:approach==ConsumeGrip.FRONT?180:approach==ConsumeGrip.LEFT?-90:90;
        // Center the player in one block so the side wall has a clearance of twenty centimetres.
        p.setPos(h.absoluteVec(new Vec3(4.5,2,3.5)));
        if(fixture==1){
            for(int z=3;z<=6;z++)for(int y=2;y<5;y++)h.setBlock(5,y,z,Blocks.STONE);
            for(int z=3;z<=6;z++)h.setBlock(4,4,z,Blocks.STONE);
        }
        if(fixture==2)h.setBlock(4,2,5,Blocks.STONE_SLAB);
        if(fixture==3)for(int z=3;z<=6;z++)h.setBlock(4,2,z,Blocks.WATER);
        mob.moveTo(p.getX(),p.getY()+(fixture==2?.5:0),p.getZ()+1.81,yaw,0);
        mob.setNoGravity(true);mob.setNoAi(true);mob.setYHeadRot(yaw);mob.yBodyRot=yaw;
        if(type!=EntityType.COW || fixture!=0)mob.setHealth(.5F);
        h.assertTrue(h.getLevel().addFreshEntity(mob),"target spawned");
        try{
            ConsumeSystem.request(p);
            h.assertTrue(scene(mob).stage()==ConsumeVisual.CAPTURE,"capture did not start "+type+" "+fixture);
            ConsumeSystem.consume(p);ConsumeSystem.consume(p);
            // Queued confirmation starts a new clock on real contact, not
            // at the end of the unassisted pickup clip. Keep the full payoff.
            int captured = 0;
            while (scene(mob).stage() == ConsumeVisual.CAPTURE && captured < ConsumeVisual.captureDuration(PowerForm.NONE)) {
                tick(p,1);
                captured++;
                h.assertTrue(mob.isAlive() && p.getHealth() == 10, "reward during capture at " + captured);
            }
            h.assertTrue(captured >= 10 && (fixture != 0 || captured == 10),
                    "grip must wait for contact without adding idle recovery: " + captured);
            var v=scene(mob);int g=v.grip();
            h.assertTrue(v.stage()==ConsumeVisual.CONSUME && g!=0,"missing grip "+type+" "+fixture+" "+v);
            h.assertTrue(ConsumeGrip.heavy(g)==(type==EntityType.COW),"heavy body classification");
            h.assertTrue(ConsumeGrip.upright(g)==(type==EntityType.ZOMBIE),"standing classification");
            if(type==EntityType.CHICKEN)h.assertTrue(ConsumeGrip.kind(g)==ConsumeGrip.SMALL,"small classification");
            if(type==EntityType.ZOMBIE)h.assertTrue(ConsumeGrip.kind(g)==approach,"approach snapshot "+g+" expected "+approach);
            if(fixture==1)h.assertTrue(ConsumeGrip.close(g)&&ConsumeGrip.quick(g),"confined scene must remain compact");
            if(fixture==4||fixture==5||fixture==7||fixture==8){
                tick(p,10);
                if(fixture==4)mob.discard();
                else if(fixture==7){
                    mob.setPos(p.position().add(0,0,2));
                    for(int y=2;y<=4;y++)h.setBlock(4,y,4,Blocks.STONE);
                }
                else if(fixture==8)p.setHealth(0);
                else p.setPos(p.position().add(0,0,-6));
                tick(p,110);
                h.assertTrue(!ConsumeSystem.active(p)&&!scene(mob).active()&&ModAttachments.getData(p, ModAttachments.GROWTH).absorbed()==0
                    &&ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getEvolutionPoints()==0&&p.getHealth()==(fixture==8?0:10),"interruption paid or leaked a hold");
                if(fixture==5)h.assertTrue(mob.isAlive()&&p.getZ()<mob.getZ()-4,"teleport must break the hold without a snap back");
                return;
            }
            int end=ConsumeSequence.completionTick(PowerForm.NONE,false,v.variant());
            int settle=1;while(ConsumeGrip.clock(g,settle)<end)settle++;
            boolean tail=false;
            if(fixture==6)ConsumeSystem.travelIntent(p,true);
            for(int i=1;i<settle;i++){
                tick(p,1);
                if(fixture==6 && scene(mob).stage()==ConsumeVisual.MOBILE_CONSUME){
                    tail=true;
                    h.assertTrue(!ConsumeSystem.active(p),"mobile tail still owns player movement");
                }
                h.assertTrue(mob.isAlive()&&(ConsumeSystem.active(p)||tail)&&scene(mob).grip()==g,"unexpected early release at "+i+" "+type+" "+fixture);
                h.assertTrue(!mob.level().getBlockCollisions(mob,mob.getBoundingBox().deflate(.01)).iterator().hasNext(),"crossed collision at "+i);
                if(i==8)ConsumeSystem.consume(p);
            }
            h.assertTrue(p.getHealth()==10 && ModAttachments.getData(p, ModAttachments.GROWTH).absorbed()==0,"settled before end");
            tick(p,1);
            h.assertTrue(mob.isRemoved() && !ConsumeSystem.active(p),"not settled on the expected tick "+settle);
            if(fixture==6)h.assertTrue(tail,"moving did not release actor into return");
            long ep=ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getEvolutionPoints();
            float hp=p.getHealth();
            ConsumeSystem.consume(p);tick(p,25);
            h.assertTrue(ModAttachments.getData(p, ModAttachments.GROWTH).absorbed()==1 && p.getHealth()==hp && ep>0
                    &&ModAttachments.getData(p, ModAttachments.PLAYER_STATE).getEvolutionPoints()==ep,"repeated or missing reward");
            System.out.println("SCENE321 type="+type+" fixture="+fixture+" grip="+g+" settle="+settle+" ep="+ep);
        }finally{
            ConsumeSystem.cancel(p);mob.discard();
        }
    }
    @GameTest(template="wall_test",batch="grip321",timeoutTicks=45)
    public static void frontBrace(GameTestHelper h){verify(h,EntityType.ZOMBIE,ConsumeGrip.FRONT,0);h.succeed();}
    @GameTest(template="wall_test",batch="grip321",timeoutTicks=45)
    public static void rearBrace(GameTestHelper h){verify(h,EntityType.ZOMBIE,ConsumeGrip.REAR,0);h.succeed();}
    @GameTest(template="wall_test",batch="grip321",timeoutTicks=45)
    public static void leftBrace(GameTestHelper h){verify(h,EntityType.ZOMBIE,ConsumeGrip.LEFT,0);h.succeed();}
    @GameTest(template="wall_test",batch="grip321",timeoutTicks=45)
    public static void rightBrace(GameTestHelper h){verify(h,EntityType.ZOMBIE,ConsumeGrip.RIGHT,0);h.succeed();}
    @GameTest(template="wall_test",batch="grip321",timeoutTicks=45)
    public static void heavySettle(GameTestHelper h){verify(h,EntityType.COW,ConsumeGrip.LEFT,0);h.succeed();}
    @GameTest(template="wall_test",batch="grip321",timeoutTicks=45)
    public static void foldWings(GameTestHelper h){verify(h,EntityType.CHICKEN,ConsumeGrip.FRONT,0);h.succeed();}
    @GameTest(template="wall_test",batch="grip321",timeoutTicks=45)
    public static void cornerAndRoof(GameTestHelper h){verify(h,EntityType.CHICKEN,ConsumeGrip.FRONT,1);h.succeed();}
    @GameTest(template="wall_test",batch="grip321",timeoutTicks=45)
    public static void stairContact(GameTestHelper h){verify(h,EntityType.COW,ConsumeGrip.FRONT,2);h.succeed();}
    @GameTest(template="wall_test",batch="grip321",timeoutTicks=45)
    public static void waterContact(GameTestHelper h){verify(h,EntityType.COW,ConsumeGrip.FRONT,3);h.succeed();}
    @GameTest(template="wall_test",batch="grip321",timeoutTicks=45)
    public static void removedReceiver(GameTestHelper h){verify(h,EntityType.COW,ConsumeGrip.REAR,4);h.succeed();}
    @GameTest(template="wall_test",batch="grip321",timeoutTicks=45)
    public static void teleportBreaksContact(GameTestHelper h){verify(h,EntityType.CHICKEN,ConsumeGrip.FRONT,5);h.succeed();}
    @GameTest(template="wall_test",batch="grip321",timeoutTicks=45)
    public static void movingReturn(GameTestHelper h){verify(h,EntityType.CHICKEN,ConsumeGrip.FRONT,6);h.succeed();}
    @GameTest(template="wall_test",batch="grip321",timeoutTicks=45)
    public static void newWallBreaksContact(GameTestHelper h){verify(h,EntityType.COW,ConsumeGrip.FRONT,7);h.succeed();}
    @GameTest(template="wall_test",batch="grip321",timeoutTicks=45)
    public static void ownerDeath(GameTestHelper h){verify(h,EntityType.CHICKEN,ConsumeGrip.FRONT,8);h.succeed();}
    @GameTest(template="wall_test",batch="grip321",timeoutTicks=45)
    public static void classicHumanoidCycle(GameTestHelper h){
        var p=player(h);
        h.assertTrue(AbsorbStyle.read(p)==AbsorbStyle.CLASSIC,"legacy saves must default to classic");
        var seen=new java.util.HashSet<Integer>();
        for(int i=0;i<4;i++){
            p.setPos(h.absoluteVec(new Vec3(4.5,2,3.5)));p.setYRot(0);p.setOnGround(true);
            var m=EntityType.ZOMBIE.create(h.getLevel());
            m.moveTo(p.getX(),p.getY(),p.getZ()+1.81,180,0);
            m.setNoGravity(true);m.setNoAi(true);m.setHealth(.5F);
            h.assertTrue(h.getLevel().addFreshEntity(m),"spawn");
            try{
                ConsumeSystem.request(p);ConsumeSystem.consume(p);
                tick(p,ConsumeVisual.captureDuration(PowerForm.NONE));
                var v=scene(m);
                h.assertTrue(v.stage()==ConsumeVisual.CONSUME&&v.grip()==0&&seen.add(v.variant()),"lost classic clip "+v+" seen="+seen);
            }finally{ConsumeSystem.cancel(p);m.discard();}
        }
        h.assertTrue(seen.equals(java.util.Set.of(ConsumeVariant.DEFAULT,ConsumeVariant.HEAD_STOMP,
                    ConsumeVariant.BEATDOWN,ConsumeVariant.KNEE_HEAD)),"incomplete classic set");
        AbsorbStyle.DYNAMIC.select(p);
        h.assertTrue(AbsorbStyle.read(p)==AbsorbStyle.DYNAMIC,"opt-in was lost");
        AbsorbStyle.CLASSIC.select(p);
        h.assertTrue(AbsorbStyle.read(p)==AbsorbStyle.CLASSIC,"classic reset was lost");
        h.succeed();
    }
    @GameTest(template="wall_test",batch="grip321",timeoutTicks=45)
    public static void classicWalkingCarry(GameTestHelper h){
        var p=player(h);
        var m=EntityType.CHICKEN.create(h.getLevel());
        var next=EntityType.CHICKEN.create(h.getLevel());
        m.moveTo(p.getX(),p.getY(),p.getZ()+1.81,180,0);
        m.setNoAi(true);m.setHealth(.5F);h.assertTrue(h.getLevel().addFreshEntity(m),"spawn");
        try{
            ConsumeSystem.request(p);ConsumeSystem.consume(p);
            tick(p,ConsumeVisual.captureDuration(PowerForm.NONE));
            h.assertTrue(scene(m).stage()==ConsumeVisual.CONSUME&&scene(m).grip()==0&&scene(m).variant()==0,"expected chest pull");
            ConsumeSystem.travelIntent(p,true);
            int carried=0;
            for(int i=0;i<100&&m.isAlive();i++){
                tick(p,1);
                if(scene(m).stage()!=ConsumeVisual.MOBILE_CONSUME)continue;
                carried++;
                var carry=MobileConsumeCarry.state(m,scene(m));
                h.assertTrue(!ConsumeSystem.active(p)&&carry!=null&&carry.slot()==0,"still occupied during walking return");
                if(carried>6)h.assertTrue(m.distanceToSqr(p)<2.3,"carry did not follow player");
                // The fake player has no vanilla travel tick to apply gravity.
                p.move(net.minecraft.world.entity.MoverType.SELF,new Vec3(0,-.08,.1));
                if(carried==10){
                    next.moveTo(p.getX(),p.getY(),p.getZ()+2.05,180,0);
                    next.setNoAi(true);h.assertTrue(h.getLevel().addFreshEntity(next),"second spawn");
                    ConsumeSystem.request(p);
                    h.assertTrue(scene(next).stage()==ConsumeVisual.CAPTURE && scene(m).stage()==ConsumeVisual.MOBILE_CONSUME,"next grab blocked, ground="+p.onGround()+" next="+scene(next)+" first="+scene(m));
                    ConsumeSystem.cancel(p);
                }
            }
            tick(p,10);
            h.assertTrue(carried>=24&&m.isRemoved()&&next.isAlive()&&ModAttachments.getData(p, ModAttachments.GROWTH).absorbed()==1,"lost walking return or duplicate payout, ticks="+carried);
            System.out.println("CLASSIC322 walkingTicks="+carried+" chain=true");
        }finally{ConsumeSystem.cancel(p);ConsumeSystem.cancelTails(p);m.discard();next.discard();}
        h.succeed();
    }
}
