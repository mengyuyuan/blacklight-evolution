package com.codex.blacklight.city;

import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.military.MilitaryRole;
import com.codex.blacklight.registry.ModEntities;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("blacklight") @PrefixGameTestTemplate(false)
public final class UrbanCommandGameTest {
    @GameTest(template="blackwatch_arena",batch="authorized_kit_swap")
    public static void twoIdleKitsCanChangeBattalionsOnlyInsideTheOfficersBranch(GameTestHelper h){
        var l=h.getLevel();var at=h.absolutePos(new BlockPos(4,4,4));var d=MilitaryCampaignData.get(l);
        var p=net.neoforged.neoforge.common.util.FakePlayerFactory.get(l,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"KitOfficer"));
        p.setPos(at.getBottomCenter());l.addNewPlayer(p);
        var line=new DistrictCampaign(at,UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),at);
        var post=new DistrictCampaign.Post(UUID.randomUUID(),at,false);line.posts.add(post);d.lines.add(line);
        var army=new TheaterArmy(false);var old=d.theaters.put(false,army);var f=army.register(post.id,BlockPos.ZERO);
        var officer=ModEntities.MILITARY_OFFICER.get().create(l);
        try{
            var q=new com.codex.blacklight.network.FormationBook.Query(post.id,1,0);var publicBook=FormationDesk.inspect(p,q);
            h.assertTrue(publicBook==null&&army.packages[1]==1,"no book or refit from standing beside the post");
            TheaterCommand.post(officer,army,f,TheaterArmy.Grade.BRIGADE);
            var state=p.getData(com.codex.blacklight.registry.ModAttachments.PLAYER_STATE);state.infect();state.setPrototypeMode(true);
            p.setData(com.codex.blacklight.registry.ModAttachments.PLAYER_STATE,state);
            com.codex.blacklight.disguise.DisguiseSystem.captured(p,com.codex.blacklight.disguise.DisguiseIdentity.capture(officer));state.setDisguised(true);
            h.assertTrue(TheaterCommand.permission(p,army,f,false)==TheaterArmy.Grade.BRIGADE,"captured officer recognized");
            var before=(java.util.BitSet)army.depot.serials.clone();var book=FormationDesk.inspect(p,q);
            h.assertTrue(book.exchanged()==0&&army.packages[1]==0&&army.packages[0]==1&&book.hulls().size()==6
                    &&book.hulls().stream().filter(v->v.kind()==com.codex.blacklight.network.FormationBook.Type.TANK).count()==4,"four individually numbered tanks now belong to battalion two");
            h.assertTrue(army.depot.serials.equals(before),"exchange does not generate or remove equipment");
            int other=FutianForce.LAND.first(1);h.assertTrue(FormationDesk.inspect(p,new com.codex.blacklight.network.FormationBook.Query(post.id,other,0))==null&&army.packages[other]==other,"neighbour brigade not authorized");
            army.mobilize(f,TheaterArmy.Grade.BATTALION,FutianForce.LAND.size(3,0));
            h.assertTrue(FormationDesk.inspect(p,new com.codex.blacklight.network.FormationBook.Query(post.id,0,3)).nextKit()<0&&army.packages[0]==1,"issued kit locked");
            var restored=TheaterArmy.load(army.save());h.assertTrue(restored.packages[1]==0&&restored.fronts.get(post.id).arms.serials.cardinality()==4,"new owner survives reload");h.succeed();
        }finally{d.lines.remove(line);if(old==null)d.theaters.remove(false);else d.theaters.put(false,old);p.discard();}
    }
    @GameTest(template="blackwatch_arena",batch="urban_engineers",timeoutTicks=1000)
    public static void oneEngineerCarriesMaterialThroughInterruptionAndBuildsBothDetails(GameTestHelper h){
        var l=h.getLevel();var bin=h.absolutePos(new BlockPos(12,25,12));
        var tickets=new ArrayList<net.minecraft.world.level.ChunkPos>();
        for(int x=(bin.getX()-12)>>4;x<=(bin.getX()+12)>>4;x++)for(int z=(bin.getZ()-9)>>4;z<=(bin.getZ()+20)>>4;z++){
            var chunk=new net.minecraft.world.level.ChunkPos(x,z);
            if(!l.getForcedChunks().contains(chunk.toLong())){l.setChunkForced(x,z,true);tickets.add(chunk);}
            l.getChunk(x,z);
        }
        for(var p:BlockPos.betweenClosed(bin.offset(-12,-1,-9),bin.offset(12,2,11)))
            l.setBlock(p,p.getY()<bin.getY()?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState(),2);
        l.setBlockAndUpdate(bin,Blocks.BARREL.defaultBlockState());var store=DistrictOperations.box(l,bin);
        store.setItem(0,new ItemStack(Items.COBBLESTONE_WALL,8));store.setItem(1,new ItemStack(Items.BREAD,4));
        var d=new MilitaryCampaignData();var line=new DistrictCampaign(bin.south(7),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),bin);
        var post=new DistrictCampaign.Post(UUID.randomUUID(),bin,false);line.posts.add(post);d.lines.add(line);
        var army=new TheaterArmy(false);d.theaters.put(false,army);var f=army.register(post.id,bin);
        var eng=ModEntities.MILITARY_SOLDIER.get().create(l);eng.setPos(bin.south(7).getBottomCenter());eng.setPersistenceRequired();eng.setAutomaticUnitJoin(false);
        l.addFreshEntity(eng);post.guards.add(eng.getUUID());
        var chief=ModEntities.MILITARY_OFFICER.get().create(l);chief.setPos(bin.east(8).getBottomCenter());chief.setCommandRole(MilitaryRole.OFFICER);
        chief.setPersistenceRequired();chief.setAutomaticUnitJoin(false);l.addFreshEntity(chief);post.guards.add(chief.getUUID());
        var grief=l.getGameRules().getRule(GameRules.RULE_MOBGRIEFING);boolean before=grief.get();grief.set(true,l.getServer());
        boolean[] picked={false},peace={false},blocked={false};
        var contact=ModEntities.COMMON_INFECTED.get().create(l);
        h.onEachTick(()->{
            if(h.getTick()%10!=0)return;
            if(peace[0])DistrictCommand.decide(l,d,line,post);
            DistrictEngineers.step(l,d,line,post);
            if(h.getTick()==990)h.fail("engineer="+f.engineer+" state="+f.workState+" built="+f.built+" hand="+eng.getOffhandItem()+" barrel="+store.getItem(0)
                    +" position="+eng.blockPosition().subtract(bin)+" target="+eng.getTarget()+" pressure="+f.pressure+" ward="+post.ward+" retreat="+post.retreat
                    +" protected="+peace[0]+" blocked="+blocked[0]+" occupiedSlots="+java.util.stream.IntStream.range(0,8).filter(i->
                    !l.getEntities(null,new net.minecraft.world.phys.AABB(DistrictEngineers.site(bin,i))).isEmpty()).boxed().toList()
                    +" sites="+java.util.stream.IntStream.range(0,8).mapToObj(i->{var at=DistrictEngineers.site(bin,i);return l.getBlockState(at)+"/"+l.getBlockState(at.below())+"/"+l.isPositionEntityTicking(at);}).toList());
            int held=eng.getOffhandItem().is(Items.COBBLESTONE_WALL)?eng.getOffhandItem().getCount():0;
            h.assertTrue(store.getItem(0).getCount()+held+army.works.size()==8,"wall ledger: bin="+store.getItem(0)+" hand="+eng.getOffhandItem()+" placed="+army.works.size()+" phase="+f.workState);
            if(!picked[0]&&eng.getOffhandItem().is(Items.COBBLESTONE_WALL)){
                picked[0]=true;h.assertTrue(bin.closerToCenterThan(eng.position(),3.4)&&f.built==0,"actual pickup at barrel");
                var soldier=eng.saveWithoutId(new CompoundTag());var copy=TheaterArmy.load(army.save());
                h.assertTrue(copy.fronts.get(post.id).engineer.equals(eng.getUUID())&&soldier.getList("HandItems",10).getCompound(1).getString("id").equals("minecraft:cobblestone_wall"),"carried material and assignment survive save");
                grief.set(false,l.getServer());DistrictEngineers.step(l,d,line,post);
                h.assertTrue(f.workState==DistrictEngineers.SUSPENDED&&f.built==0&&eng.getOffhandItem().getCount()==1,"suspended without loss");
                grief.set(true,l.getServer());
            }
            if(f.built>=2&&!peace[0]){
                DistrictCommand.decide(l,d,line,post);
                if(post.ward!=1)return;
                peace[0]=true;contact.setNoAi(true);contact.setNoGravity(true);contact.setPos(bin.south(20).getBottomCenter());
                contact.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(1000);contact.setHealth(1000);
                l.addFreshEntity(contact);eng.setTarget(contact);
                for(int i=2;i<8;i++)l.setBlockAndUpdate(DistrictEngineers.site(bin,i),Blocks.GLASS.defaultBlockState());
            }else if(peace[0]&&!blocked[0]&&f.workState==DistrictEngineers.BLOCKED){
                blocked[0]=true;h.assertTrue(eng.getOffhandItem().getCount()==1&&f.built==2,"blocked detail retains its material");
                for(int i=2;i<8;i++)l.setBlockAndUpdate(DistrictEngineers.site(bin,i),Blocks.AIR.defaultBlockState());
            }
            if(f.built==8){
                h.assertTrue(picked[0]&&peace[0]&&blocked[0]&&store.getItem(0).isEmpty()&&eng.getOffhandItem().isEmpty(),"both details completed");
                if(post.ward!=2)return;
                store.removeItem(1,4);
                System.out.println("CITY15 engineer="+eng.getUUID()+" preset=2 urgent=8 observedThreat="+contact.getUUID()+" protectedThenIsolated=true material=8");contact.discard();eng.discard();chief.discard();
                 grief.set(before,l.getServer());tickets.forEach(cp->l.setChunkForced(cp.x,cp.z,false));h.succeed();
            }
        });
    }
}
