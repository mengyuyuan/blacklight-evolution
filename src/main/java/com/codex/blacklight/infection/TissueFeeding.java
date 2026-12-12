package com.codex.blacklight.infection;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.registry.ModAttachments;
import java.util.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

/** Real stack consumption and a bounded local scavenging query, shared by every species. */
@EventBusSubscriber(modid="blacklight")
public final class TissueFeeding {
    private static final TagKey<net.minecraft.world.item.Item> GRIND=TagKey.create(Registries.ITEM,new ResourceLocation("blacklight","tissue_grindable"));
    private static final TagKey<net.minecraft.world.item.Item> FERMENT=TagKey.create(Registries.ITEM,new ResourceLocation("blacklight","tissue_fermentable"));
    private static final TagKey<net.minecraft.world.item.Item> FILTER=TagKey.create(Registries.ITEM,new ResourceLocation("blacklight","tissue_filterable"));
    private static final Map<Level,Budget> BUDGETS=new WeakHashMap<>();
    private static final class Budget {long tick=Long.MIN_VALUE;int queries;}
    public record Food(TissueDigestion.Kind kind,int value,ItemStack remainder){}
    private TissueFeeding(){}
    public static Food food(BlacklightInfectedHost host,ItemStack stack){return food(host,host.digestiveProfile(),stack);}
    public static Food food(net.minecraft.world.entity.Mob mob,TissueDigestion.Profile profile,ItemStack stack){
        if(stack.isEmpty())return null;
        var properties=stack.getFoodProperties(mob);
        if(properties!=null&&properties.getNutrition()>0){
            int value=(int)com.codex.blacklight.forge.WingMath.clamp((long)properties.getNutrition()*2,1,64);
            return new Food(properties.isMeat()?TissueDigestion.Kind.MEAT:TissueDigestion.Kind.SOFT,value,com.codex.blacklight.forge.ForgeFoodRemainder.of(stack));
        }
        if(profile.gizzard()>0&&stack.is(GRIND))return new Food(TissueDigestion.Kind.FIBRE,6,ItemStack.EMPTY);
        if(profile.ferment()>0&&stack.is(FERMENT))return new Food(TissueDigestion.Kind.FERMENT,8,ItemStack.EMPTY);
        if(profile.filter()>0&&mob.isInWater()&&stack.is(FILTER))return new Food(TissueDigestion.Kind.FILTER,2,ItemStack.EMPTY);
        return null;
    }
    public static boolean free(BlacklightInfectedHost host){return !host.level().isClientSide&&host.isAlive()&&!host.isRemoved()&&!host.hasMultipartBody()&&!host.devourerIdentity()
            &&!DevourerFeedingSystem.isDevourer(host)&&!host.isMetamorphosing()&&!host.isPassenger()
            &&host.organActionCore()==null&&host.tissueStrikeElapsed(0)<0&&!TissueCompetition.controls(host)
            &&!com.codex.blacklight.registry.ModAttachments.getData(host, ModAttachments.CONSUME_VISUAL).active()&&com.codex.blacklight.power.BiomassSystem.claimant(host)==null
            &&!com.codex.blacklight.combat.ImpactControl.stunned(host);}
    private static boolean visible(BlacklightInfectedHost host,net.minecraft.world.entity.Entity target){
        return host.level().clip(new ClipContext(host.getEyePosition(),target.getBoundingBox().getCenter(),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,host)).getType()==HitResult.Type.MISS;
    }
    /** One accepted portion consumes exactly one item; a full crop leaves the original stack intact. */
    public static boolean playerFeed(BlacklightInfectedHost host,Player player,net.minecraft.world.InteractionHand hand){
        if(!free(host)||player.level()!=host.level()||player.distanceToSqr(host)>Math.pow(3+host.getBbWidth()*.5,2)||!visible(host,player))return false;
        var stack=player.getItemInHand(hand);var food=food(host,stack);if(food==null||!host.offerTissueFood(food.kind,food.value))return false;
        if(!player.getAbilities().instabuild){stack.shrink(1);if(!food.remainder.isEmpty()){var remaining=food.remainder.copy();if(stack.isEmpty())player.setItemInHand(hand,remaining);else {player.getInventory().add(remaining);if(!remaining.isEmpty())player.drop(remaining,false);}}}
        sound(host);return true;
    }
    private static boolean available(BlacklightInfectedHost host,ItemEntity item){
        if(!item.isAlive()||item.isRemoved()||item.hasPickUpDelay()||item.getItem().isEmpty())return false;
        var target=((com.codex.blacklight.mixin.ItemPickupTargetAccess)item).blacklight$pickupTarget();
        return target==null||target.equals(host.getUUID());
    }
    private static boolean maySeek(BlacklightInfectedHost host,TissueDigestion.Profile profile){
        // Mature ground hosts only. No goal or target is installed; combat keeps its own navigation.
        return (profile.gizzard()>0||profile.ferment()>0)&&host.tissueAge()>=TissueGrowth.MATURITY_TICKS
                &&host.digestion().queued()==0&&!host.isEvolved()&&host.family().equals("ground")
                &&host.onGround()&&!host.isInWater()&&!host.isInLava()&&!host.isOnFire()
                &&host.getTarget()==null&&!host.isAggressive()&&host.hurtTime==0&&!host.isColossusStaggered()
                &&host.nativeAction().isEmpty()&&!host.isLeashed()&&!host.isVehicle()
                &&!host.vascular().active()&&!host.vascular().seeking()&&TissueGrapples.owner(host)==null
                &&host.getNavigation().isDone()&&host.getDeltaMovement().horizontalDistanceSqr()<.0025;
    }
    public static long scavenge(BlacklightInfectedHost host,long next){
        long now=host.level().getGameTime();if(next>now)return next;
        if(!free(host)||host.isNoAi()||host.tissueNutrition()>=TissueMetabolism.MAX_RESERVE/4
                ||host.getTarget()!=null&&host.getTarget().isAlive()&&host.distanceToSqr(host.getTarget())<16)return now+40;
        var profile=host.digestiveProfile();
        if(host.digestion().queued()>=profile.capacity())return now+40;
        if(!takeQuery(host.level()))return now+1+Math.floorMod(host.getId(),5);
        if(!net.minecraftforge.event.ForgeEventFactory.getMobGriefingEvent(host.level(),host))return now+40;
        long retry=now+40+Math.floorMod(host.getId(),13);
        double reach=host.isInWater()&&profile.filter()>0?2:1.25;
        var touch=host.getBoundingBox().inflate(reach,.7,reach);
        boolean seek=maySeek(host,profile);
        var scan=seek?host.getBoundingBox().inflate(6,1,6):touch;
        var nearby=new ArrayList<ItemEntity>();
        host.level().getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(ItemEntity.class),
                scan,item->available(host,item),nearby,32);
        nearby.sort(Comparator.comparingDouble(host::distanceToSqr));
        ItemEntity candidate=null;
        for(int i=0;i<Math.min(16,nearby.size());i++){
            var item=nearby.get(i);
            boolean contact=touch.intersects(item.getBoundingBox());
            if(!contact&&(!seek||candidate!=null||host.distanceToSqr(item)>36
                    ||!host.isWithinRestriction(item.blockPosition())||!host.level().hasChunkAt(item.blockPosition())))continue;
            var stack=item.getItem();var food=food(host,profile,stack);
            if(food==null||food.kind==TissueDigestion.Kind.FILTER&&!item.isInWater()||!visible(host,item))continue;
            if(!contact){candidate=item;continue;}
            // Only the original contact box can pay a meal, even when the search was wider.
            if(!host.offerTissueFood(food.kind,food.value))continue;
            stack.shrink(1);if(stack.isEmpty())item.discard();else item.setItem(stack.copy());
            if(!food.remainder.isEmpty())host.spawnAtLocation(food.remainder.copy());
            sound(host);return retry;
        }
        if(candidate!=null&&available(host,candidate)&&free(host)&&maySeek(host,profile)){
            // At most one short, complete route per existing query. Never reserve the
            // item: arrival must pass a new query, sight, ownership and food checks.
            var navigation=host.getNavigation();
            var path=navigation.createPath(candidate.blockPosition(),0);
            if(path!=null&&path.canReach()&&path.getNodeCount()<=10&&host.getTarget()==null&&navigation.isDone())
                navigation.moveTo(path,.95);
        }
        return retry;
    }
    private static void sound(BlacklightInfectedHost host){host.playSound(net.minecraft.sounds.SoundEvents.GENERIC_EAT,.6F,.75F);}
    /** Hosts and colony mouths share the same per-dimension item-query budget. */
    public static boolean takeQuery(Level level){long now=level.getGameTime();var budget=BUDGETS.computeIfAbsent(level,k->new Budget());if(budget.tick!=now){budget.tick=now;budget.queries=0;}if(budget.queries>=8)return false;budget.queries++;return true;}
    @SubscribeEvent public static void stopped(net.minecraftforge.event.server.ServerStoppedEvent event){BUDGETS.clear();}
}
