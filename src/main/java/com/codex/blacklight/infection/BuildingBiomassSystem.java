package com.codex.blacklight.infection;

import com.codex.blacklight.registry.ModBlocks;
import com.codex.blacklight.world.BuildingBiomassBlock;
import com.codex.blacklight.world.BuildingInfectionCoreBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.BlockSnapshot;

/** One cell per shared colony-work operation, using normal chunk/block synchronization. */
public final class BuildingBiomassSystem {
    private static final ThreadLocal<Boolean> UPDATING=ThreadLocal.withInitial(()->false);
    private BuildingBiomassSystem() {}
    public static boolean clearAfterDeath(ServerLevel level,BuildingInfectionData.Colony c,BlockPos pos){
        if(!c.dead)return false;var state=level.getBlockState(pos);if(!state.is(ModBlocks.BUILDING_BIOMASS.get())&&!state.is(ModBlocks.TISSUE_ATTACHMENT.get()))return false;
        boolean updating=UPDATING.get();UPDATING.set(true);
        try{boolean cleared=NaturalInfectionPlacement.place(level,pos,net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());if(cleared&&state.is(ModBlocks.BUILDING_BIOMASS.get()))c.massBlocks=Math.max(0,c.massBlocks-1);return cleared;}
        finally{if(updating)UPDATING.set(true);else UPDATING.remove();}
    }
    private static boolean mouthCell(BlockPos origin,net.minecraft.core.Direction facing,BlockPos pos){
        int x=pos.getX()-origin.getX(),z=pos.getZ()-origin.getZ(),forward=x*facing.getStepX()+z*facing.getStepZ(),side=x*facing.getStepZ()-z*facing.getStepX(),y=pos.getY()-origin.getY();
        return forward>=1&&forward<=2&&side==0&&y>=0&&y<2;
    }
    public static boolean openMouth(ServerLevel level,BuildingInfectionData.Colony c){
        var root=level.getBlockState(c.origin);if(!root.hasProperty(BuildingInfectionCoreBlock.FACING))return false;var facing=root.getValue(BuildingInfectionCoreBlock.FACING);
        for(int distance=1;distance<=2;distance++)for(int y=0;y<2;y++){
            var pos=c.origin.relative(facing,distance).above(y);if(!level.hasChunkAt(pos)||!BuildingInfectionSystem.allowedSite(level,pos))continue;
            var state=level.getBlockState(pos);if(state.is(ModBlocks.BUILDING_BIOMASS.get())){change(level,c,pos,state,net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),false);return true;}
        }return false;
    }
    public static void removed(ServerLevel level,BlockPos pos) {
        if(UPDATING.get())return;
        var data=BuildingInfectionData.get(level);
        for(var c:data.colonies)if(c.mass!=null&&Math.abs(c.origin.getX()-pos.getX())<=BuildingInfectionConfig.RADIUS.get()
                &&Math.abs(c.origin.getZ()-pos.getZ())<=BuildingInfectionConfig.RADIUS.get()&&Math.abs(c.origin.getY()-pos.getY())<=BuildingInfectionConfig.HEIGHT.get()) {
            if(c.severed.size()<BuildingBiomassPlan.CELL_LIMIT)c.severed.add(pos.asLong());
            c.massBlocks=Math.max(0,c.massBlocks-1);data.setDirty();
        }
    }
    public static boolean step(ServerLevel level,BuildingInfectionData.Colony c) {
        var apex = com.codex.blacklight.apex.ApexWorldData.get(level);
        if(c.mass==null) {
            if((c.stage<1 && !apex.active()) || c.activeTicks-c.massAttempt<40)return false;
            c.massAttempt=c.activeTicks;
            var core=level.getBlockState(c.origin);if(!core.hasProperty(BuildingInfectionCoreBlock.FACING))return false;
            c.mass=BuildingBiomassPlan.find(level,c.origin,core.getValue(BuildingInfectionCoreBlock.FACING));
            if(c.mass==null)return false;
        }
        var cells=c.mass.cells();if(cells.isEmpty())return false;
        if(c.activeTicks-c.massSupportCheck>=100){c.massDisabled=c.mass.disabled(level,c.massDisabled);c.massSupportCheck=c.activeTicks;}
        int ageScale = Math.max(1, apex.effectiveGrowthSpeed());
        int age=(int)Math.min(24000,12000L*Math.max(20L,c.activeTicks)*ageScale/(BuildingInfectionConfig.MATURITY.get()*20L));
        var root=level.getBlockState(c.origin);
        boolean hasFacing = root.hasProperty(BuildingInfectionCoreBlock.FACING);
        var facing = hasFacing ? root.getValue(BuildingInfectionCoreBlock.FACING) : net.minecraft.core.Direction.NORTH;
        int probes = Math.min(cells.size(), 32);
        for (int probe = 0; probe < probes; probe++) {
            var cell=cells.get(Math.floorMod(c.massCursor++,cells.size()));
            var pos=c.origin.offset(cell.x(),cell.y(),cell.z());
            if(c.severed.contains(pos.asLong())||level.isOutsideBuildHeight(pos)||!level.getWorldBorder().isWithinBounds(pos)
                    ||Math.abs(cell.x())>BuildingInfectionConfig.RADIUS.get()||Math.abs(cell.z())>BuildingInfectionConfig.RADIUS.get()
                    ||Math.abs(cell.y())>BuildingInfectionConfig.HEIGHT.get()||!level.hasChunkAt(pos)||!level.isPositionEntityTicking(pos)
                    ||!BuildingInfectionSystem.allowedSite(level,pos))continue;
            var before=level.getBlockState(pos);boolean own=before.is(ModBlocks.BUILDING_BIOMASS.get());
            if(hasFacing&&mouthCell(c.origin,facing,pos)){
                if(own && change(level,c,pos,before,net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),false)) return true;
                continue;
            }
            if(!own&&!before.isAir()&&!before.is(ModBlocks.TISSUE_ATTACHMENT.get()))continue;
            int mask=BuildingBiomassField.mask(c.mass.stems,cell.x(),cell.y(),cell.z(),age,c.massDisabled);
            if(mask==0){
                if(own && change(level,c,pos,before,net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),false)) return true;
                continue;
            }
            double phase=(cell.y()+c.origin.getY())*.10+Math.atan2(cell.x()+.5,cell.z()+.5)*2;
            int material=Math.sin(phase)>.72?1:Math.cos(phase*.7)>.93?2:0;
            var desired=ModBlocks.BUILDING_BIOMASS.get().defaultBlockState().setValue(BuildingBiomassBlock.CORNERS,mask).setValue(BuildingBiomassBlock.MATERIAL,material);
            if(!before.equals(desired) && change(level,c,pos,before,desired,!own)) return true;
        }
        return false;
    }
    private static boolean change(ServerLevel level,BuildingInfectionData.Colony c,BlockPos pos,BlockState before,BlockState next,boolean placed) {
        if(placed&&!c.supply.pay(2))return false;boolean committed=false;
        var snapshot=BlockSnapshot.create(level.dimension(),level,pos);boolean updating=UPDATING.get();UPDATING.set(true);
        try {
            if(placed) {
                if(!NaturalInfectionPlacement.permits(level,snapshot,next)) {
                    if(c.severed.size()<BuildingBiomassPlan.CELL_LIMIT)c.severed.add(pos.asLong());
                    return false;
                }
                if(!level.getBlockState(pos).equals(before))return false;
            }
            if(!level.setBlock(pos,next,3))return false;
            if(!level.getBlockState(pos).equals(next))return false;
            if(placed)c.massBlocks++;else if(next.isAir())c.massBlocks=Math.max(0,c.massBlocks-1);
            committed=true;BuildingInfectionData.get(level).setDirty();
            return true;
        }finally{if(placed&&!committed)c.supply.refund(2);if(updating)UPDATING.set(true);else UPDATING.remove();}
    }
}
