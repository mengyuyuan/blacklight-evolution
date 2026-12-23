package com.codex.blacklight.gametest;

import com.codex.blacklight.firearms.*;
import com.mojang.authlib.GameProfile;
import com.codex.blacklight.military.vehicle.VehicleWeaponDefinition;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Real shots, native ticks, actual damage events. Only this isolated test range supplies chunk tickets. */
@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class ArsenalGameTest {
    private static final class Range implements AutoCloseable {
        final GameTestHelper h;
        final List<ChunkPos> tickets=new ArrayList<>();
        final List<Entity> actors=new ArrayList<>();
        final List<BlockPos> walls=new ArrayList<>();
        final Vec3 origin;
        final ServerPlayer gunner;
        int age=0,impact=-1;
        boolean done;
        Mob core,outer,covered,distant;
        Range(GameTestHelper h,int length) {
            this.h=h;
            origin=h.absoluteVec(new Vec3(12.5,124,4.5));
            var level=h.getLevel();
            for(int z=-10;z<=length+22;z+=8)for(int x=-17;x<=23;x+=10){
                var chunk=new ChunkPos(BlockPos.containing(origin.add(x,0,z)));
                if(!level.getForcedChunks().contains(chunk.toLong())&&level.setChunkForced(chunk.x,chunk.z,true))
                    tickets.add(chunk);
            }
            gunner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"arsenal-qa"));
            gunner.setGameMode(GameType.SURVIVAL);
            gunner.setPos(origin);
            gunner.setYRot(0);
            gunner.setXRot(0);
        }
        Mob body(Vec3 point,boolean fixed){
            Mob mob=EntityType.PIG.create(h.getLevel());
            mob.setNoGravity(true);mob.setNoAi(true);mob.setPersistenceRequired();
            mob.setPos(point);mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(180);mob.setHealth(180);
            if(fixed)mob.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
            h.assertTrue(h.getLevel().addFreshEntity(mob),"target joins the test lane");
            actors.add(mob);
            return mob;
        }
        void block(BlockPos pos,boolean water){
            h.getLevel().setBlock(pos,(water?Blocks.WATER:Blocks.BEDROCK).defaultBlockState(),2);
            walls.add(pos);
        }
        void shoot(WeaponDefinition gun){
            FirearmsCombat.fire(gunner,gun,FirearmAim.direction(gunner,gun),1);
        }
        void pass(){done=true;close();h.succeed();}
        @Override public void close(){
            actors.forEach(Entity::discard);
            for(var p:walls)h.getLevel().setBlock(p,Blocks.AIR.defaultBlockState(),2);
            for(var c:tickets)h.getLevel().setChunkForced(c.x,c.z,false);
            tickets.clear();
        }
    }
    private static void run(GameTestHelper h,int length,Consumer<Range> test){
        var r=new Range(h,length);
        h.onEachTick(()->{
            if(r.done||h.getTick()<25)return;
            try{
                h.assertTrue(r.age<146,"timed out in firing lane");
                test.accept(r);
                r.age++;
            }catch(RuntimeException|AssertionError e){r.done=true;r.close();throw e;}
        });
    }

    @GameTest(template="blackwatch_arena",batch="arsenalBurst",timeoutTicks=190)
    public static void crosshairAndActualBurstAt150Blocks(GameTestHelper h){
        run(h,164,r->{
            if(r.age==0){
                r.core=r.body(r.gunner.getEyePosition().add(0,-.42,150),true);
                var eye=r.gunner.getEyePosition();
                var contact=FirearmsCombat.firstBulletBody(h.getLevel(),r.gunner,eye,eye.add(0,0,160));
                h.assertTrue(contact!=null&&contact.getEntity()==r.core&&Math.abs(contact.getLocation().y-eye.y)<1e-6,
                        "sight contact stays at reticle height instead of snapping to the feet");
                var aim=FirearmAim.direction(r.gunner,WeaponCatalog.RIFLE);
                h.assertTrue(aim.y>0&&aim.y<.002,"the lower muzzle must converge upward on the eye ray");
                r.shoot(WeaponCatalog.CARBINE);
                h.assertTrue(r.core.getHealth()==180,"shorter carbine cannot hit outside its 128-block envelope");
                r.shoot(WeaponCatalog.RIFLE);
                h.assertTrue(r.core.getHealth()==171,"150-block rifle hit lands for 9 HP");
                r.shoot(WeaponCatalog.RIFLE);
                h.assertTrue(r.core.getHealth()==171,"same-tick repeat cannot bypass damage resistance");
            }
            if(r.age==4||r.age==8){
                r.shoot(WeaponCatalog.RIFLE);
                h.assertTrue(r.core.getHealth()==171-9*r.age/4,"each valid rifle round counts once, health="+r.core.getHealth());
            }
            if(r.age==12){
                r.block(BlockPos.containing(r.gunner.getEyePosition().add(0,0,67)),false);
                r.shoot(WeaponCatalog.RIFLE);
                h.assertTrue(r.core.getHealth()==153,"intervening wall blocks the fourth round");
                r.pass();
            }
        });
    }

    @GameTest(template="blackwatch_arena",batch="arsenalLong",timeoutTicks=190)
    public static void unguidedReticleConvergesForArcsAndPoweredRounds(GameTestHelper h){
        run(h,223,r->{
            if(r.age==0){
                var guns=new WeaponDefinition[]{WeaponCatalog.GRENADE,WeaponCatalog.ROCKET,WeaponCatalog.MISSILE,WeaponCatalog.THERMOBARIC};
                for(int i=0;i<guns.length;i++){
                    var gun=guns[i];
                    r.gunner.setPos(r.origin.add(i*3,0,0));
                    var body=r.body(r.gunner.getEyePosition().add(0,-.38,gun.range()-2),true);
                    r.shoot(gun);
                    h.assertTrue(body.getHealth()==180,gun.id()+" travels physically");
                }
            }
            if(r.age==103){
                for(int i=0;i<4;i++){
                    var target=(Mob)r.actors.get(i);
                    float expected=new float[]{24,42,52,48}[i];
                    h.assertTrue(target.getHealth()<=180-expected*.98,"target "+i+" received centered impact, health="+target.getHealth());
                }
                r.pass();
            }
        });
    }

    private static void heat(GameTestHelper h,boolean wet){
        run(h,42,r->{
            if(r.age==0){
                var wall=BlockPos.containing(r.gunner.getEyePosition().add(0,0,21));
                r.block(wall,false);
                if(wet)r.block(wall.north(),true);
                Vec3 p=Vec3.atCenterOf(wall).add(0,-.35,-.54);
                r.core=r.body(p.add(2,0,-1),true);
                r.outer=r.body(p.add(10,0,-2),false);
                r.covered=r.body(p.add(-10,0,-2),true);
                r.distant=r.body(p.add(17,0,-2),true);
                for(int y=-2;y<=3;y++)for(int z=-5;z<=1;z++)r.block(wall.offset(-5,y,z),false);
                r.shoot(WeaponCatalog.THERMOBARIC);
            }
            if(r.core.getHealth()<180&&r.impact<0){
                r.impact=r.age;
                h.assertTrue(r.age>=4&&r.age<14,"projectile reaches the backstop on schedule");
                h.assertTrue(r.outer.getHealth()==180,"no instantaneous outer hit");
                h.assertTrue(r.core.isOnFire()!=wet,"core ignition respects water");
            }
            if(r.impact<0){h.assertTrue(r.age<18,"core did not detonate");return;}
            int elapsed=r.age-r.impact;
            if(elapsed<2)h.assertTrue(r.outer.getHealth()==180,"outer contact precedes its wave");
            if(elapsed==6){
                float damage=180-r.outer.getHealth();
                h.assertTrue(wet?damage>4&&damage<10:damage>10&&damage<20,"one attenuated outer hit, damage="+damage);
                h.assertTrue(r.outer.isOnFire()!=wet,"underwater produces steam without ignition");
                h.assertTrue(r.outer.getDeltaMovement().x>.08,"pressure pushes outward");
            }
            if(elapsed==14){
                h.assertTrue(r.covered.getHealth()==180&&!r.covered.isOnFire(),"solid cover blocks heat");
                h.assertTrue(r.distant.getHealth()==180&&!r.distant.isOnFire(),"pressure ends at 15");
                h.assertTrue(r.core.getHealth()>128&&r.outer.getHealth()>160,"no overlapping impact and wave damage");
                r.pass();
            }
        });
    }
    @GameTest(template="blackwatch_arena",batch="arsenalHullRounds",timeoutTicks=190)
    public static void vehicleRoundsFlyToTheirAdvertisedRangesAndStop(GameTestHelper h){
        var lanes=List.of("autocannon","vehicle_rocket","tank_he","tank_ap","tank_ap");
        var targets=new ArrayList<Mob>();
        var rounds=new ArrayList<VehicleOrdnanceProjectile>();
        run(h,264,r->{
            if(r.age==0){
                for(int i=0;i<lanes.size();i++){
                    var mount=VehicleWeaponDefinition.require(lanes.get(i));
                    var start=r.origin.add(-12+7*i,1,0);
                    var round=new VehicleOrdnanceProjectile(h.getLevel(),r.gunner,r.gunner,mount.weapon().id());
                    round.setPos(start);
                    round.setDeltaMovement(0,0,mount.speed());
                    targets.add(r.body(start.add(0,-.42,mount.weapon().range()+(i==4?3:-2)),true));
                    h.assertTrue(h.getLevel().addFreshEntity(round),"round launched from "+lanes.get(i));
                    rounds.add(round);
                    r.actors.add(round);
                }
            }
            if(r.age==83){
                var last=rounds.get(4);
                h.assertTrue(last.isRemoved()&&last.tickCount==66&&Math.abs(last.getZ()-r.origin.z-256)<1e-5,
                        "AP expires on the same tick as its final sweep, tick="+last.tickCount+
                                " relative="+last.position().subtract(r.origin)+" removed="+last.isRemoved());
                for(int i=0;i<targets.size();i++){
                    var definition=VehicleWeaponDefinition.require(lanes.get(i)).weapon();
                    float actual=180-targets.get(i).getHealth();
                    float expected=i==4?0:definition.damage();
                    h.assertTrue(Math.abs(actual-expected)<.01,definition.id()+" lane "+i+" expected "+expected+" but got "+actual);
                    h.assertTrue(rounds.get(i).isRemoved(),"round retained past its range "+i+" at "+rounds.get(i).position().subtract(r.origin)+" tick "+rounds.get(i).tickCount);
                }
                r.pass();
            }
        });
    }

    @GameTest(template="blackwatch_arena",batch="arsenalHeat",timeoutTicks=190)
    public static void thermalFrontArrivesAfterCoreAndRespectsCover(GameTestHelper h){heat(h,false);}
    @GameTest(template="blackwatch_arena",batch="arsenalSteam",timeoutTicks=190)
    public static void submergedFrontIsWeakerAndDoesNotIgnite(GameTestHelper h){heat(h,true);}
}
