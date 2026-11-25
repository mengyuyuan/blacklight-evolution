package com.codex.blacklight.city;

import com.codex.blacklight.registry.ModEntities;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid="blacklight",value=Dist.DEDICATED_SERVER)
public final class CivicDuo {
    static final BlockPos HOME=new BlockPos(214,64,78),A=HOME.east(84).south(3),B=HOME.east(124).south(3);
    static int stage,age;static boolean done;static UUID person;static long leftAt;static final Path DIR=Path.of(System.getProperty("duo.output","."));
    static String phase(){return System.getProperty("duo.phase");}
    static void check(boolean b,String why){if(!b)throw new IllegalStateException(why);}
    static void place(ServerPlayer p,ServerLevel l,BlockPos at){p.setGameMode(GameType.CREATIVE);p.teleportTo(l,at.getX()+.5,at.getY()+.5,at.getZ()+.5,0,5);p.getAbilities().flying=true;p.onUpdateAbilities();}
    static int stock(ServerLevel l,BlockPos at){return DistrictOperations.stock(DistrictOperations.box(l,at));}
    static void log(String s)throws Exception{Files.writeString(DIR.resolve(phase()+"-civic.txt"),s+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);}
    @SubscribeEvent public static void tick(ServerTickEvent.Post e){if(done||phase()==null)return;try{var s=e.getServer();if(++age>(Boolean.getBoolean("duo.soak")?100000:11000))throw new IllegalStateException("timeout stage="+stage+" phase="+phase());
        var a=s.getPlayerList().getPlayerByName("Commander");var b=s.getPlayerList().getPlayerByName("Observer");if(a==null||b==null)return;var l=s.getLevel(CityTravel.CITY);var d=MilitaryCampaignData.get(l);boolean reload="reload".equals(phase());
        if(stage==0){place(a,l,HOME.north(5));place(b,l,B.north(5));l.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,s);stage++;return;}
        if(stage==1){if(!l.isPositionEntityTicking(HOME)||!l.isPositionEntityTicking(B)||!l.hasChunkAt(A))return;
            if(reload){person=UUID.fromString(Files.readString(DIR.resolve("person.txt")).trim());stage=5;return;}
            for(var p:BlockPos.betweenClosed(HOME.offset(-4,-1,-5),B.offset(4,3,5)))l.setBlock(p,p.getY()==63?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState(),2);
            var c=new DistrictCampaign(HOME.west(2),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),HOME);d.lines.add(c);var army=d.theaters.computeIfAbsent(false,TheaterArmy::new);
            for(var at:List.of(HOME,A,B)){var post=new DistrictCampaign.Post(UUID.randomUUID(),at,false);c.posts.add(post);var f=army.register(post.id,at);f.built=2;f.nextMuster=l.getGameTime()+10000;
                l.setBlockAndUpdate(at,Blocks.BARREL.defaultBlockState());DistrictOperations.box(l,at).setItem(0,new ItemStack(Items.BREAD,at==HOME?1:at==A?7:4));post.stock=stock(l,at);
                for(int n=0;n<2;n++){var wall=DistrictEngineers.site(at,n);l.setBlockAndUpdate(wall,Blocks.COBBLESTONE_WALL.defaultBlockState());army.works.add(wall.asLong());var g=ModEntities.MILITARY_SOLDIER.get().create(l);g.setPos(at.south(3).east(n*2).getBottomCenter());g.setAutomaticUnitJoin(false);g.setPersistenceRequired();g.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0);l.addFreshEntity(g);post.guards.add(g.getUUID());}}
            c.posts.getLast().retreat=100000;c.posts.getFirst().retreat=100000;var source=c.posts.getFirst();var home=HOME.south(1);var r=ModEntities.CITY_RESIDENT.get().create(l);var n=r.saveWithoutId(new CompoundTag());n.putLong("Residence",home.asLong());n.putLong("NextMeal",l.getGameTime()+240000);r.load(n);r.setPos(home.getBottomCenter());r.setPersistenceRequired();r.setHealth(13);l.addFreshEntity(r);person=r.getUUID();Files.writeString(DIR.resolve("person.txt"),person.toString());
            check(d.civil.network(d,new CommandAccess.Office(army,TheaterArmy.Grade.CORPS,0,false),source,home,null,l.getGameTime()),"issued");stage++;return;}
        var c=d.lineAt(HOME.west(2));if(c==null)return;var first=c.posts.get(1);var last=c.posts.get(2);
        if((stage<6||stage==8)&&age%400==0)log("stage="+stage+" capacity="+CivilProtection.capacity(l,d,first)+"/"+CivilProtection.capacity(l,d,last)+" beds="+first.campBeds+"/"+last.campBeds+" loaded="+l.isPositionEntityTicking(HOME)+"/"+l.isPositionEntityTicking(B)+" resident="+l.getEntity(person));
        if(stage==2){if(!first.campBeds.containsKey(person)||!Files.exists(DIR.resolve("first-Commander-seen.txt")))return;check(!last.campBeds.containsKey(person)&&stock(l,A)==7&&stock(l,B)==4,"no pre-delivery");last.retreat=0;first.retreat=100000;place(a,l,HOME.west(650));place(b,l,B.east(650));d.setDirty();stage++;return;}
        if(stage==3){if(l.getChunkSource().getChunkNow(HOME.getX()>>4,HOME.getZ()>>4)!=null||l.getChunkSource().getChunkNow(B.getX()>>4,B.getZ()>>4)!=null)return;log("both original chunks unloaded; original="+person);place(b,l,B.north(24));place(a,l,HOME.north(12));stage++;return;}
        if(stage==6){if(l.isPositionEntityTicking(HOME)||l.isPositionEntityTicking(B))return;leftAt=l.getGameTime();s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),"tick sprint 72000t");stage=7;return;}
        if(stage==7){if(l.getGameTime()-leftAt<72000)return;var stores=d.households.save().getCompound("stores");long missed=0;for(var k:stores.getAllKeys())missed+=stores.getLongArray(k)[2];
            check(!l.isPositionEntityTicking(HOME)&&!l.isPositionEntityTicking(B)&&s.getPlayerList().getPlayerCount()==2&&missed>0,"offline camp and working city");log("two separate connected clients; unobserved original, elapsed server ticks="+(l.getGameTime()-leftAt)+" city missed meals="+missed);place(a,l,HOME.north(5));place(b,l,B.north(24));stage=8;return;}
        if(stage==4||stage==5||stage==8){if(!Boolean.TRUE.equals(last.campBeds.get(person))||!(l.getEntity(person) instanceof CityResident r)||!Files.exists(DIR.resolve(phase()+"-Observer-seen.txt")))return;
            if(stage==4&&Boolean.getBoolean("duo.soak")){place(a,l,HOME.west(650));place(b,l,B.east(650));stage=6;return;}
            check(!first.campBeds.containsKey(person)&&r.residence().equals(HOME.south())&&r.getHealth()==13&&stock(l,B)==3,"identity/beds/stores "+person+" food="+stock(l,B));if(l.isPositionEntityTicking(A))check(stock(l,A)==7,"primary spent nothing");
            if(!reload){Files.writeString(DIR.resolve("owners.txt"),a.getUUID()+" "+b.getUUID());}else check(Files.readString(DIR.resolve("owners.txt")).equals(a.getUUID()+" "+b.getUUID()),"reconnected player IDs");
            log("original="+person+" resident="+r.residence()+" arrived="+last.id+" campFood=3 doubleReservation=false clients="+a.getUUID()+"/"+b.getUUID()+" serverTick="+l.getGameTime());s.saveEverything(true,true,true);Files.writeString(DIR.resolve(phase()+".complete"),"PASS "+person);done=true;}
    }catch(Throwable ex){done=true;ex.printStackTrace();try{Files.writeString(DIR.resolve("FAILED"),ex.toString());}catch(Exception ignored){}}}
}
