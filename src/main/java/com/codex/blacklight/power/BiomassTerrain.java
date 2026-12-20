package com.codex.blacklight.power;

import com.codex.blacklight.infection.TerrainWards;
import com.codex.blacklight.entity.BiomassHusk;
import net.minecraft.core.BlockPos;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import com.codex.blacklight.registry.ModBlocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.BlockEvent;

/** Bounded server crater and persistent tissue blocks joined by the husk renderer. */
public final class BiomassTerrain {
    private static final ThreadLocal<BlockEvent.BreakEvent> OWN_BREAK=new ThreadLocal<>();
    private static final ThreadLocal<BlockEvent.EntityPlaceEvent> OWN_PLACE=new ThreadLocal<>();
    private BiomassTerrain(){}
    public static boolean ownsPlaceEvent(BlockEvent.EntityPlaceEvent event){return OWN_PLACE.get()==event;}
    public static boolean ownsBreakEvent(BlockEvent.BreakEvent event){return OWN_BREAK.get()==event;}
    public static CompoundTag erupt(ServerPlayer owner,BiomassHusk husk){
        CompoundTag debris=new CompoundTag();debris.putBoolean("tissueWorld",true);var level=(net.minecraft.server.level.ServerLevel)husk.level();
        if(!owner.mayBuild()||!level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING))return debris;
        BlockPos center=husk.blockPosition().below();int broken=0,kept=0;
        // A shallow radial crater is resolved in this tick, with no unbounded job
        // or chunk loading. Containers, liquids and unbreakable blocks stay intact.
        for(int layer=0;layer<3;layer++)for(int x=-5;x<=5;x++)for(int z=-5;z<=5;z++){
            int radius=layer==0?5:layer==1?4:2;
            if(broken>=160||x*x+z*z>radius*radius)continue;
            BlockPos pos=center.offset(x,-layer,z);
            if(!level.isInWorldBounds(pos)||!level.hasChunkAt(pos)||TerrainWards.protects(level,pos)||!level.mayInteract(owner,pos))continue;
            var state=level.getBlockState(pos);float hardness=state.getDestroySpeed(level,pos);
            if(state.isAir()||!state.getFluidState().isEmpty()||state.hasBlockEntity()||hardness<0||hardness>5)continue;
            var event=new BlockEvent.BreakEvent(level,pos,state,owner);var old=OWN_BREAK.get();OWN_BREAK.set(event);
            try{MinecraftForge.EVENT_BUS.post(event);}finally{if(old==null)OWN_BREAK.remove();else OWN_BREAK.set(old);}
            if(event.isCanceled()||!level.getBlockState(pos).equals(state)||TerrainWards.protects(level,pos))continue;
            if(!level.destroyBlock(pos,true,owner))continue;
            broken++;

        }
        // A small real tissue base supports the strands; it is not a flat rendered puddle.
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)if(x*x+z*z<=1)
            place(level,owner,center.offset(x,0,z),(x==0&&z==0?ModBlocks.HIVE_FLESH:ModBlocks.TISSUE_FIBER).get().defaultBlockState());
        place(level,owner,center.below(),ModBlocks.HIVE_FLESH.get().defaultBlockState());
        long seed=husk.getUUID().getMostSignificantBits()^husk.getUUID().getLeastSignificantBits();
        var random=net.minecraft.util.RandomSource.create(seed);
        int planned=6+random.nextInt(7);debris.putInt("planned",planned);debris.putLong("seed",seed);
        var used=new java.util.HashSet<BlockPos>();
        double rotation=random.nextDouble()*Math.PI*2;
        for(int arm=0;arm<planned;arm++){
            double angle=rotation+arm*Math.PI*2/planned+(random.nextDouble()-.5)*.3, radius=7+random.nextDouble()*4;
            var target=husk.position().add(Math.cos(angle)*radius,random.nextDouble()*5,Math.sin(angle)*radius);
            BlockPos pos=null;boolean existing=false;
            // Most strands latch onto actual nearby walls, terrain or placed blocks.
            // A few grow new tissue masses so the rupture still has its own biomass.
            if(arm%3!=0){
                pos=anchor(level,owner,husk.position().add(0,1,0),target,husk);
                if(pos==null)pos=anchor(level,owner,target.add(0,3,0),target.add(0,-8,0),husk);
                existing=pos!=null;
            }
            BlockState core;
            if(existing){core=level.getBlockState(pos);if(!used.add(pos))continue;}
            else{
                pos=BlockPos.containing(target);core=arm%2==0?ModBlocks.TISSUE_FIBER.get().defaultBlockState():ModBlocks.HIVE_FLESH.get().defaultBlockState();
                if(!used.add(pos)||!place(level,owner,pos,core))continue;
                place(level,owner,pos.above(),ModBlocks.TISSUE_FIBER.get().defaultBlockState());
                place(level,owner,pos.offset(arm%2==0?1:-1,0,0),ModBlocks.HIVE_VEIN.get().defaultBlockState());
                place(level,owner,pos.offset(0,0,arm%2==0?1:-1),ModBlocks.HIVE_FLESH.get().defaultBlockState());
            }
            debris.put("block"+kept,NbtUtils.writeBlockState(core));debris.putLong("pos"+kept,pos.asLong());debris.putBoolean("existing"+kept,existing);kept++;
        }
        debris.putInt("count",kept);return debris;
    }
    public static void trail(ServerPlayer p){
        var level=p.serverLevel();var rules=level.getGameRules();
        if(!p.onGround()||!p.mayBuild()||!rules.getBoolean(BiomassRules.TERRAIN)||!rules.getBoolean(GameRules.RULE_MOBGRIEFING))return;
        var root=p.getPersistentData();var history=root.getCompound("blacklightSlimeTrail");
        int limit=Math.max(0,Math.min(256,rules.getInt(BiomassRules.LIMIT)));
        if(history.getInt("count")>=limit)return;
        BlockPos pos=BlockPos.containing(p.getX(),p.getY()-.05,p.getZ());
        if (TerrainWards.protects(level, pos)) return;
        String key=level.dimension().location()+":"+pos.asLong();var visited=history.getCompound("visited");
        if(visited.contains(key)||visited.getAllKeys().size()>=256)return;
        visited.putBoolean(key,true);history.put("visited",visited);root.put("blacklightSlimeTrail",history);
        if(!level.hasChunkAt(pos)||!level.mayInteract(p,pos)||level.random.nextInt(100)>=Math.max(0,Math.min(100,rules.getInt(BiomassRules.CHANCE))))return;
        var before=level.getBlockState(pos);
        if(before.hasBlockEntity()||!before.getFluidState().isEmpty())return;
        boolean soil=before.is(net.minecraft.world.level.block.Blocks.GRASS_BLOCK)||before.is(net.minecraft.world.level.block.Blocks.DIRT)||before.is(net.minecraft.world.level.block.Blocks.COARSE_DIRT)||before.is(net.minecraft.world.level.block.Blocks.ROOTED_DIRT)||before.is(net.minecraft.world.level.block.Blocks.PODZOL)||before.is(net.minecraft.world.level.block.Blocks.MYCELIUM);
        boolean stone=before.is(net.minecraft.world.level.block.Blocks.STONE)||before.is(net.minecraft.world.level.block.Blocks.DEEPSLATE)||before.is(net.minecraft.world.level.block.Blocks.ANDESITE)||before.is(net.minecraft.world.level.block.Blocks.DIORITE)||before.is(net.minecraft.world.level.block.Blocks.GRANITE)||before.is(net.minecraft.world.level.block.Blocks.TUFF);
        if(!soil&&!stone)return;
        var broken=new BlockEvent.BreakEvent(level,pos,before,p);var previous=OWN_BREAK.get();OWN_BREAK.set(broken);
        try{MinecraftForge.EVENT_BUS.post(broken);}finally{if(previous==null)OWN_BREAK.remove();else OWN_BREAK.set(previous);}
        if(broken.isCanceled()||!level.getBlockState(pos).equals(before)||TerrainWards.protects(level,pos))return;
        var tissue=(soil?ModBlocks.INFECTED_SOIL:ModBlocks.INFECTED_STONE).get().defaultBlockState();
        var snapshot=BlockSnapshot.create(level.dimension(),level,pos);
        if(!level.setBlock(pos,tissue,2))return;
        var placed=new BlockEvent.EntityPlaceEvent(snapshot,level.getBlockState(pos.below()),p);var old=OWN_PLACE.get();OWN_PLACE.set(placed);
        try{MinecraftForge.EVENT_BUS.post(placed);}finally{if(old==null)OWN_PLACE.remove();else OWN_PLACE.set(old);}
        if(placed.isCanceled()){if(level.getBlockState(pos).equals(tissue))level.setBlock(pos,before,3);return;}
        if(!level.getBlockState(pos).equals(tissue))return;
        level.blockUpdated(pos,tissue.getBlock());history.putInt("count",history.getInt("count")+1);root.put("blacklightSlimeTrail",history);
        level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(net.minecraft.core.particles.ParticleTypes.BLOCK,tissue),pos.getX()+.5,pos.getY()+1.03,pos.getZ()+.5,5,.3,.02,.3,.02);
    }
    private static BlockPos anchor(net.minecraft.server.level.ServerLevel level,ServerPlayer owner,net.minecraft.world.phys.Vec3 from,net.minecraft.world.phys.Vec3 to,BiomassHusk husk){
        // Check the entire short ray before clipping: never force-load a neighbor chunk.
        for(int i=0;i<=16;i++)if(!level.hasChunkAt(BlockPos.containing(from.lerp(to,i/16D))))return null;
        var hit=level.clip(new net.minecraft.world.level.ClipContext(from,to,net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,husk));
        if(hit.getType()!=net.minecraft.world.phys.HitResult.Type.BLOCK)return null;
        var pos=hit.getBlockPos();var state=level.getBlockState(pos);
        if(pos.distSqr(husk.blockPosition())<9||!level.mayInteract(owner,pos)||state.isAir()||!state.getFluidState().isEmpty())return null;
        return pos;
    }
    private static boolean place(net.minecraft.server.level.ServerLevel level,ServerPlayer owner,BlockPos pos,BlockState tissue){
        if(!level.isInWorldBounds(pos)||!level.hasChunkAt(pos)||TerrainWards.protects(level,pos)||!level.mayInteract(owner,pos))return false;
        var before=level.getBlockState(pos);
        if(!before.isAir()||!level.getEntities((net.minecraft.world.entity.Entity)null,new AABB(pos),e->e instanceof net.minecraft.world.entity.LivingEntity||e.isPickable()).isEmpty())return false;
        var snapshot=BlockSnapshot.create(level.dimension(),level,pos);
        if(!level.setBlock(pos,tissue,2))return false;
        var event=new BlockEvent.EntityPlaceEvent(snapshot,level.getBlockState(pos.below()),owner);
        var old=OWN_PLACE.get();OWN_PLACE.set(event);
        try{MinecraftForge.EVENT_BUS.post(event);}finally{if(old==null)OWN_PLACE.remove();else OWN_PLACE.set(old);}
        if(event.isCanceled()){
            if(level.getBlockState(pos).equals(tissue))level.setBlock(pos,before,3);
            return false;
        }
        if(!level.getBlockState(pos).equals(tissue))return false;
        level.blockUpdated(pos,tissue.getBlock());return true;
    }
}
