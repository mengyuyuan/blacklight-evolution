package com.codex.blacklight.city;

import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.network.TheaterView.Relief;
import com.codex.blacklight.registry.ModEntities;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameRules;

/** External detachments have a separate finite allowance. Once embodied, only the original soldier owns his cargo. */
final class OutsideRelief {
    private static final int LOTS=3;
    private static final class Trip {
        UUID post;BlockPos to,gate;List<BlockPos> road;long ready,signed;int leaf=-1;boolean returning;
        final List<List<BlockPos>> diverted=new ArrayList<>(Collections.nCopies(4,null));
        final CompoundTag returned=new CompoundTag();
        List<BlockPos> road(int i){return diverted.get(i)==null?road:diverted.get(i);}
        final UUID[] ids=new UUID[4]; final int[] legs=new int[4],state=new int[4]; // marching, embodied, signed in, lost
        BlockPos last;int deliveredFood,deliveredWall;boolean held;
        boolean done(){return Arrays.stream(state).allMatch(n->n>=2);}
    }
    private final int[] used=new int[2];private final Trip[] trips=new Trip[2];private long lastTick=Long.MIN_VALUE;
    static boolean supported(ServerLevel l){return l.dimension()==CityTravel.CITY&&CitySystem.futian(l);}
    static boolean enabled(ServerLevel l){return supported(l)&&MilitaryCampaignConfig.REINFORCEMENTS.get()&&MilitaryCampaignSystem.enabled(l)&&CityConfig.SPAWNS.get()&&CityData.get(l).population&&l.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)&&l.getDifficulty()!=net.minecraft.world.Difficulty.PEACEFUL;}
    boolean request(ServerLevel l,MilitaryCampaignData d,DistrictCampaign.Post post){
        if(!enabled(l)||d.occupied(post.box)||post.retreat>0)return false;
        int s=post.watch?1:0;var old=trips[s];if(used[s]>=LOTS||old!=null&&!old.done())return false;
        var road=ReliefRoads.to(post.box);if(road.isEmpty())return false;
        var t=new Trip();t.post=post.id;t.to=post.box;t.road=road;t.signed=l.getGameTime();t.ready=t.signed+200;t.last=t.gate=road.getFirst();
        var army=d.theaters.get(post.watch);if(army!=null&&army.fronts.containsKey(post.id))t.leaf=army.fronts.get(post.id).leaf;
        for(int i=0;i<4;i++)t.ids[i]=UUID.randomUUID();used[s]++;trips[s]=t;d.setDirty();return true;
    }
    Relief view(ServerLevel l,MilitaryCampaignData d,CommandAccess.Office office){
        if(office==null||!supported(l))return Relief.NONE;int s=office.watch()?1:0;var t=trips[s];
        var post=t==null?null:DistrictOperations.post(d,t.post);
        if(t==null||!(post!=null?office.commands(post):t.leaf<0?office.grade()==TheaterArmy.Grade.CORPS:office.army().covers(office.grade(),office.leaf(),t.leaf)))return new Relief(LOTS-used[s],null,null,null,0,0,0,0,0);
        int arrived=(int)Arrays.stream(t.state).filter(n->n==2).count(),lost=(int)Arrays.stream(t.state).filter(n->n==3).count();
        return new Relief(LOTS-used[s],t.gate,t.last,t.to,t.done()?t.returning?7:4:t.returning?6:post==null?5:t.held?3:l.getGameTime()<t.ready?1:2,arrived,lost,t.deliveredFood,t.deliveredWall);
    }
    void remember(UUID owner,MilitaryCampaignData d,CommandAccess.Office office){
        var t=trips[office.watch()?1:0];var post=t==null?null:DistrictOperations.post(d,t.post);
        if(post!=null&&!t.done()&&office.commands(post))d.trails.plan(owner,t.ids[0],t.gate,t.to,t.signed);
    }
    boolean divert(ServerLevel l,MilitaryCampaignData d,CommandAccess.Office office,DistrictCampaign.Post dest,boolean back){
        if(office==null||!enabled(l)||!office.commands(dest))return false;
        var t=trips[office.watch()?1:0];if(t==null||t.done()||t.returning||view(l,d,office).to()==null)return false;
        if(!back&&(dest.id.equals(t.post)||d.occupied(dest.box)||dest.retreat>0))return false;
        BlockPos goal=back?t.gate:dest.box;var paths=new HashMap<BlockPos,List<BlockPos>>();var starts=new BlockPos[4];
        for(int i=0;i<4;i++)if(t.state[i]<2){var old=t.road(i);var body=l.getEntity(t.ids[i]);
            starts[i]=body!=null?body.blockPosition():old.get(Math.clamp(t.legs[i]-1,0,old.size()-1));
            if(paths.computeIfAbsent(starts[i],p->ReliefRoads.between(p,goal)).isEmpty())return false;
        }
        for(int i=0;i<4;i++)if(starts[i]!=null){t.diverted.set(i,paths.get(starts[i]));t.legs[i]=0;}
        t.returning=back;t.held=false;t.post=dest.id;t.leaf=office.army().fronts.get(dest.id).leaf;t.to=goal;t.signed=l.getGameTime();d.setDirty();return true;
    }
    void step(ServerLevel l,MilitaryCampaignData d){
        long now=l.getGameTime();if(now%20!=0||now==lastTick||!enabled(l))return;lastTick=now;
        for(int s=0;s<2;s++){
            var t=trips[s];
            if((t==null||t.done())&&used[s]<LOTS-1&&now%600==0){ // keep the final detachment for a player order
                for(var line:d.lines)for(var p:line.posts)if((s==1)==p.watch&&(line.natural||line.headquarters)&&p.stock==0&&p.waiting>0&&p.hunger>=3&&p.censusAt>=now-80){if(request(l,d,p))break;}
                t=trips[s];
            }
            if(t==null||t.done()||now<t.ready)continue;
            var post=DistrictOperations.post(d,t.post);
            t.held=!t.returning&&(post==null||d.occupied(post.box)||post.retreat>0);if(t.held)continue;
            for(int i=0;i<4;i++)if(t.state[i]<2)advance(l,post,t,i,s==1);
            d.setDirty();
        }
    }
    private static void advance(ServerLevel l,DistrictCampaign.Post post,Trip t,int i,boolean watch){
        var road=t.road(i);int n=t.legs[i];var next=n<road.size()?road.get(n):t.to;
        if(t.state[i]==0){
            boolean seen=l.players().stream().anyMatch(p->p.isAlive()&&!p.isSpectator()&&Math.hypot(p.getX()-next.getX(),p.getZ()-next.getZ())<=72);
            if(!seen&&n<road.size()-1){t.last=next;t.legs[i]++;return;}
            if(t.returning&&!seen&&n>=road.size()-1){t.state[i]=4;t.returned.putInt("cargo"+i,i<2?4:2);return;}
            if(!l.isPositionEntityTicking(next)||BattlefieldBudget.remaining(l.getServer())<=0){t.held=true;return;}
            int live=0;for(var e:l.getAllEntities())if(e instanceof MilitarySoldier s&&s.isAlive()&&!s.isTrafficCrew())live++;
            if(live>=CityConfig.MILITARY_GARRISON_LIMIT.get()){t.held=true;return;}
            var ground=l.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,next);
            if(Math.abs(ground.getY()-next.getY())>8){t.held=true;return;}
            var soldier=(watch?ModEntities.BLACKWATCH_SOLDIER:ModEntities.MILITARY_SOLDIER).get().create(l);
            if(soldier==null)return;
            for(var at:SwarmFieldBattle.ground(l,ground)){
                soldier.setPos(at.getBottomCenter());if(!l.noCollision(soldier)||!l.getEntities(soldier,soldier.getBoundingBox()).isEmpty())continue;
                soldier.setUUID(t.ids[i]);soldier.setPersistenceRequired();soldier.setAutomaticUnitJoin(false);
                soldier.getPersistentData().putBoolean("OutsideCarrier",true);
                if(!soldier.initializeNativeLoadout("outside:"+t.ids[i])||!BattlefieldBudget.take(l.getServer()))return;
                soldier.setItemSlot(EquipmentSlot.OFFHAND,new ItemStack(i<2?Items.BREAD:Items.COBBLESTONE_WALL,i<2?4:2));soldier.setDropChance(EquipmentSlot.OFFHAND,1);
                if(l.addFreshEntity(soldier)){t.state[i]=1;t.last=at;}return;
            }t.held=true;return;
        }
        if(!(l.getEntity(t.ids[i]) instanceof MilitarySoldier soldier)||!soldier.tacticsAvailable()||soldier.getTarget()!=null){t.held=true;return;}
        t.last=soldier.blockPosition();
        if(n<road.size()&&next.closerToCenterThan(soldier.position(),6)){t.legs[i]++;return;}
        if(!t.to.closerToCenterThan(soldier.position(),6)||!UrbanSurvey.sees(soldier,t.to)){
            if(!l.isPositionEntityTicking(next)){t.held=true;return;}
            var delta=next.getBottomCenter().subtract(soldier.position());var step=delta.lengthSqr()>144?BlockPos.containing(soldier.position().add(delta.normalize().scale(10))):next;
            soldier.marchForDistrict(step,2);return;
        }
        if(t.returning){t.state[i]=4;t.returned.put("body"+i,soldier.saveWithoutId(new CompoundTag()));soldier.discard();return;}
        Container bin=DistrictOperations.box(l,post.box);if(bin==null){t.held=true;return;}
        var cargo=soldier.getOffhandItem();
        if(cargo.is(Items.BREAD)||cargo.is(Items.COBBLESTONE_WALL)){
            for(int slot=0;slot<bin.getContainerSize()&&!cargo.isEmpty();slot++){
                var stack=bin.getItem(slot);if(!stack.isEmpty()&&!ItemStack.isSameItemSameComponents(stack,cargo)||!bin.canPlaceItem(slot,cargo))continue;
                int amount=Math.min(cargo.getCount(),bin.getMaxStackSize(cargo)-stack.getCount());if(amount<=0)continue;
                if(cargo.is(Items.BREAD))t.deliveredFood+=amount;else t.deliveredWall+=amount;
                bin.setItem(slot,cargo.copyWithCount(stack.getCount()+amount));cargo.shrink(amount);bin.setChanged();
            }
            if(!cargo.isEmpty()){t.held=true;return;}
        }
        t.state[i]=2;soldier.getPersistentData().remove("OutsideCarrier");post.guards.add(soldier.getUUID());post.stock=DistrictOperations.stock(bin);
    }
    void removed(UUID id){for(var t:trips)if(t!=null)for(int i=0;i<4;i++)if(t.state[i]==1&&id.equals(t.ids[i]))t.state[i]=3;}
    CompoundTag save(){var tag=new CompoundTag();tag.putIntArray("used",used);for(int s=0;s<2;s++){
        var t=trips[s];if(t==null)continue;var n=new CompoundTag();n.putUUID("post",t.post);n.putLong("to",t.to.asLong());n.putLong("last",t.last.asLong());n.putLong("ready",t.ready);
        n.putLong("gate",t.gate.asLong());n.putLong("signed",t.signed);n.putInt("leaf",t.leaf);n.putBoolean("returning",t.returning);n.put("returned",t.returned.copy());
        n.putIntArray("legs",t.legs);n.putIntArray("state",t.state);n.putInt("food",t.deliveredFood);n.putInt("wall",t.deliveredWall);for(int i=0;i<4;i++){n.putUUID("id"+i,t.ids[i]);if(t.diverted.get(i)!=null)n.putLong("start"+i,t.diverted.get(i).getFirst().asLong());}tag.put("trip"+s,n);
    }return tag;}
    void load(CompoundTag tag){var counts=tag.getIntArray("used");if(counts.length!=2)return;for(int s=0;s<2;s++){
        used[s]=counts[s];var n=tag.getCompound("trip"+s);if(!n.hasUUID("post"))continue;var t=new Trip();t.post=n.getUUID("post");t.to=BlockPos.of(n.getLong("to"));t.road=ReliefRoads.to(t.to);if(t.road.isEmpty())continue;
        t.last=BlockPos.of(n.getLong("last"));t.ready=n.getLong("ready");t.signed=n.contains("signed")?n.getLong("signed"):t.ready-200;t.leaf=n.contains("leaf")?n.getInt("leaf"):-1;t.gate=n.contains("gate")?BlockPos.of(n.getLong("gate")):t.road.getFirst();t.returning=n.getBoolean("returning");t.returned.merge(n.getCompound("returned"));
        t.deliveredFood=n.getInt("food");t.deliveredWall=n.getInt("wall");for(int i=0;i<4;i++){t.legs[i]=n.getIntArray("legs")[i];t.state[i]=n.getIntArray("state")[i];t.ids[i]=n.getUUID("id"+i);if(n.contains("start"+i))t.diverted.set(i,ReliefRoads.between(BlockPos.of(n.getLong("start"+i)),t.to));}trips[s]=t;
    }}
}
