package com.codex.blacklight.city;

import java.nio.file.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;

/** Ordinary overnight shelter: dig three dirt blocks, use a recovered block as the lid, reopen at dawn. */
final class SurvivalCamp {
    private BlockPos surface;
    private boolean sealed,eating;
    private long retryAt;

    private static int slot(Minecraft mc, boolean food) {
        var p=mc.player;
        for(int i=0;i<36;i++){
            var s=p.getInventory().getItem(i);
            if(food ? s.has(DataComponents.FOOD) && !s.is(net.minecraft.world.item.Items.SPIDER_EYE)
                    && !s.is(net.minecraft.world.item.Items.POISONOUS_POTATO) && !s.is(net.minecraft.world.item.Items.PUFFERFISH)
                    : s.getItem() instanceof BlockItem item && (item.getBlock().defaultBlockState().is(BlockTags.DIRT)
                    || item.getBlock()==Blocks.COBBLESTONE || item.getBlock()==Blocks.STONE)) return i;
        }
        return -1;
    }
    private static boolean select(Minecraft mc,int i){
        if(i<0)return false;
        if(i<9){mc.player.getInventory().selected=i;return true;}
        mc.gameMode.handleInventoryMouseClick(mc.player.inventoryMenu.containerId,i,8,ClickType.SWAP,mc.player);
        return false;
    }
    private static boolean safeShaft(Minecraft mc, BlockPos at){
        var l=mc.level;
        if(!mc.player.onGround()||mc.player.isInWater()||!l.getFluidState(at).isEmpty())return false;
        for(int y=1;y<=4;y++){
            var pos=at.below(y);var s=l.getBlockState(pos);
            if(!s.isCollisionShapeFullBlock(l,pos)||!s.getFluidState().isEmpty()||s.hasBlockEntity()||s.getDestroySpeed(l,pos)<0)return false;
            if(y==1&&slot(mc,false)<0&&!s.is(BlockTags.DIRT))return false;
            for(var d:Direction.Plane.HORIZONTAL){var q=pos.relative(d);if(!l.getBlockState(q).isCollisionShapeFullBlock(l,q)||!l.getFluidState(q).isEmpty())return false;}
        }
        return true;
    }
    private static void record(Path dir,String event,Minecraft mc)throws Exception{
        var p=mc.player;Files.writeString(dir.resolve("camp.tsv"),p.level().getGameTime()+"\t"+event+"\t"+p.blockPosition().toShortString()+"\thp="+p.getHealth()+"\tfood="+p.getFoodData().getFoodLevel()+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
    }
    void reset(Minecraft mc){
        surface=null;sealed=false;eating=false;mc.options.keyUse.setDown(false);mc.options.keyAttack.setDown(false);
    }
    boolean tick(Minecraft mc, SurvivalNavigator nav,Path dir,int tick)throws Exception {
        var p=mc.player;var l=mc.level;long day=Math.floorMod(l.getDayTime(),24000);
        boolean makeCamp=day>=10600&&day<23500;
        if(mc.screen!=null)return false;
        int ration=slot(mc,true);
        if(eating&&p.isUsingItem()){mc.options.keyUse.setDown(true);return true;}
        if(eating){mc.options.keyUse.setDown(false);eating=false;}
        if(p.getFoodData().getFoodLevel()<=17&&ration>=0){
            if(nav!=null)nav.cancel();
            SurvivalJourney.stop(mc);
            if(select(mc,ration)){eating=true;mc.options.keyUse.setDown(true);mc.gameMode.useItem(p,InteractionHand.MAIN_HAND);}
            return true;
        }
        if(surface!=null && (p.blockPosition().distSqr(surface)>36||p.getY()<surface.getY()-4)){reset(mc);return false;}
        if(surface==null){
            if(!makeCamp||tick<retryAt||tick%10!=0||!safeShaft(mc,p.blockPosition()))return false;
            surface=p.blockPosition();if(nav!=null)nav.cancel();SurvivalJourney.stop(mc);
            record(dir,"dig",mc);
        }
        var lid=surface.below();var bottom=surface.below(3);
        // Hold a real attack on the selected block. Keep its vanilla destroy progress between ticks.
        if(!makeCamp){
            if(!l.getBlockState(lid).isAir() && p.getY()<lid.getY()){
                var hit=pick(mc,lid.getCenter());if(hit!=null){SurvivalJourney.dig(mc,hit);return true;}
            }
            record(dir,"dawn",mc);SurvivalJourney.stop(mc);reset(mc);return false;
        }
        if(sealed && !l.getBlockState(lid).isAir()){mc.options.keyAttack.setDown(false);return true;}
        if(p.getY()>bottom.getY()+.05){
            // A player touching the rim is still supported even after the centre block breaks.
            // Walk wholly inside the shaft before mining; release attack while falling.
            if(Math.abs(p.getX()-surface.getX()-.5)>.12||Math.abs(p.getZ()-surface.getZ()-.5)>.12){
                SurvivalJourney.centerOver(mc,surface);return true;
            }
            var floor=BlockPos.containing(p.getX(),p.getY()-.1,p.getZ());
            if(p.onGround() && floor.getY()>=bottom.getY()){
                var hit=pick(mc,new Vec3(p.getX(),floor.getY()+.85,p.getZ()));
                if(hit!=null && hit.getBlockPos().equals(floor))SurvivalJourney.dig(mc,hit);
                else SurvivalJourney.stop(mc);
            }else SurvivalJourney.stop(mc);
            return true;
        }
        SurvivalJourney.stop(mc);
        if(!l.getBlockState(lid).isAir()){if(!sealed)record(dir,"sealed",mc);sealed=true;return true;}
        int blocks=slot(mc,false);
        if(blocks<0){if(tick%100==0){retryAt=tick+400;reset(mc);return false;}return true;}
        if(tick%5!=0||!select(mc,blocks))return true;
        for(var d:Direction.Plane.HORIZONTAL){
            var support=lid.relative(d);
            var hit=pick(mc,lid.getCenter().relative(d,.505));
            if(hit==null||!hit.getBlockPos().equals(support)||hit.getDirection()!=d.getOpposite())continue;
            mc.gameMode.useItemOn(p,InteractionHand.MAIN_HAND,hit);break;
        }
        return true;
    }
    private static BlockHitResult pick(Minecraft mc,Vec3 where){
        var p=mc.player;SurvivalJourney.aim(mc,where);
        var hit=p.level().clip(new ClipContext(p.getEyePosition(),where,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,p));
        return hit.getType()==HitResult.Type.BLOCK && hit.getLocation().distanceToSqr(p.getEyePosition())<=p.blockInteractionRange()*p.blockInteractionRange()?hit:null;
    }
}
