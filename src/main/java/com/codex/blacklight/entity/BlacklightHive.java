package com.codex.blacklight.entity;

import com.codex.blacklight.infection.TerrainWards;
import com.codex.blacklight.world.FieldNotes;
import com.codex.blacklight.registry.*;
import com.codex.blacklight.infection.AirPopulation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;
import net.minecraft.world.damagesource.DamageSource;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.*;
import software.bernie.geckolib.util.GeckoLibUtil;

/** A Blacklight hive sac. Each sac selects a strain for its local infection stage, swells, splits to release one
 * creature, shrinks back and swells again until it is destroyed. */
public final class BlacklightHive extends Monster implements GeoEntity {
    private final AnimatableInstanceCache cache=GeckoLibUtil.createInstanceCache(this);
    private final ServerBossEvent boss=new ServerBossEvent(Component.translatable("entity.blacklight.blacklight_hive"),BossEvent.BossBarColor.RED,BossEvent.BossBarOverlay.NOTCHED_10);
    private static final int FLYER_BROOD=5;
    private int waves,cooldown=80,brood=-1,broodStage=-1;
    private boolean rewarded,pendingHatch;
    private long nextConventionalHit;
    private static final net.minecraft.network.syncher.EntityDataAccessor<Float> GROWTH=net.minecraft.network.syncher.SynchedEntityData.defineId(BlacklightHive.class,net.minecraft.network.syncher.EntityDataSerializers.FLOAT);
    private static final net.minecraft.network.syncher.EntityDataAccessor<Long> HATCHED=net.minecraft.network.syncher.SynchedEntityData.defineId(BlacklightHive.class,net.minecraft.network.syncher.EntityDataSerializers.LONG);
    private float serverGrowth=.3F;
    /** Ticks for a fresh hive to swell from a seed to its full size (original: it grows on Blacklight tissue). */
    public static final int GROW_TICKS=20*20,RELEASE_TICK=8,OPEN_TICKS=20,SHRINK_TICKS=30;
    @Override protected void defineSynchedData(net.minecraft.network.syncher.SynchedEntityData.Builder b){super.defineSynchedData(b);b.define(GROWTH,.3F);b.define(HATCHED,-1000L);}
    public float growth(){return level().isClientSide?entityData.get(GROWTH):serverGrowth;}
    public void setGrowth(float g){
        float finite=Float.isFinite(g)?g:1F;
        float clamped=Math.clamp(finite,.3F,1F);
        serverGrowth=clamped;
        float synced=entityData.get(GROWTH);
        if(Math.abs(clamped-synced)>=0.04F||(clamped==1F&&synced!=1F)||(clamped==.3F&&synced!=.3F)){
            // SynchedEntityData invokes onSyncedDataUpdated on the sender too.
            entityData.set(GROWTH,clamped);
        }
    }
    /** Seconds since the crown last split open to release a brood. */
    public float hatchAge(float partial){return level().getGameTime()-entityData.get(HATCHED)+partial;}
    private boolean rootedGrowth;

    @Override public void onSyncedDataUpdated(net.minecraft.network.syncher.EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (!GROWTH.equals(key)) return;
        // Growing tissue has a fixed root. Vanilla displacement unions every nearby voxel
        // shape and tries to move the hive through its own tissue on each growth step.
        boolean previous = rootedGrowth;
        var velocity = getDeltaMovement();
        rootedGrowth = !level().isClientSide && onGround() && isAlive() && !isPassenger() && !isVehicle()
                && !isNoGravity() && velocity.horizontalDistanceSqr() < 1e-8 && velocity.y <= 0
                && !com.codex.blacklight.disguise.MorphBodyManager.isMorphBody(this);
        try {
            refreshDimensions();
        } finally {
            rootedGrowth = previous;
        }
    }

    @Override public boolean fudgePositionAfterSizeChange(EntityDimensions oldSize) {
        return rootedGrowth || super.fudgePositionAfterSizeChange(oldSize);
    }
    @Override public EntityDimensions getDefaultDimensions(Pose pose){return super.getDefaultDimensions(pose).scale(.45F+.55F*growth());}
    public BlacklightHive(EntityType<? extends BlacklightHive> type,Level level){super(type,level);setPersistenceRequired();xpReward=40;}
    public static AttributeSupplier.Builder attributes(){return Monster.createMonsterAttributes().add(Attributes.MAX_HEALTH,160).add(Attributes.MOVEMENT_SPEED,0).add(Attributes.KNOCKBACK_RESISTANCE,1);}
    @Override protected void registerGoals(){}
    @Override protected boolean shouldDespawnInPeaceful(){return false;}
    @Override public boolean isPushable(){return false;}

    @Override protected void checkSupportingBlock(boolean grounded, net.minecraft.world.phys.Vec3 movement) {
        if (grounded && movement != null && movement.x == 0 && movement.y == 0 && movement.z == 0
                && com.codex.blacklight.infection.HiveSupport.currentSupport(this)) return;
        super.checkSupportingBlock(grounded, movement);
    }
    @Override public void knockback(double strength,double x,double z){}
    @Override public void push(double x,double y,double z){}
    private boolean takeHiveHit(DamageSource source,float amount){
        float before=getHealth();
        boolean accepted=super.hurt(source,amount);
        if(accepted&&getHealth()<before&&source.getEntity() instanceof net.minecraft.world.entity.LivingEntity attacker)
            com.codex.blacklight.infection.HiveAlarm.signal(this,attacker);
        return accepted;
    }
    @Override public boolean hurt(DamageSource source,float amount){
        if(com.codex.blacklight.combat.ConsumeLastChance.executing(this) || com.codex.blacklight.combat.HiveDefense.fullDamage(source))return takeHiveHit(source,amount);
        if(level().isClientSide||level().getGameTime()<nextConventionalHit)return false;
        float chip=com.codex.blacklight.combat.HiveDefense.chipDamage(amount);
        if(chip<=0)return false;
        boolean accepted=takeHiveHit(source,chip);
        // TaCZ clears vanilla invulnerableTime between normal/AP damage and
        // every bullet. Keep a separate server-owned structural hit interval.
        if(accepted)nextConventionalHit=level().getGameTime()+com.codex.blacklight.combat.HiveDefense.CHIP_INTERVAL;
        return accepted;
    }
    @Override public void tick(){
        super.tick();if(level().isClientSide||com.codex.blacklight.disguise.MorphBodyManager.isMorphBody(this))return;
        // Death can occur immediately before the 20-tick audience refresh.
        // Never re-add viewers during the corpse's remaining removal ticks.
        if(!isAlive()||isRemoved()){boss.removeAllPlayers();return;}
        var server=(ServerLevel)level();
        // Original: the sac swells on Blacklight tissue, splits open to release its brood,
        // shrinks back to a seed and swells again. Killing it while it regrows ends the cycle.
        long sinceHatch=level().getGameTime()-entityData.get(HATCHED);
        double spawnMult=com.codex.blacklight.infection.OutbreakData.spawnRateMultiplier(server);
        if(sinceHatch>=OPEN_TICKS&&sinceHatch<OPEN_TICKS+SHRINK_TICKS)setGrowth(1F-.7F*(sinceHatch-OPEN_TICKS+1)/SHRINK_TICKS);
        else if(sinceHatch>=OPEN_TICKS+SHRINK_TICKS&&growth()<1F&&spawnMult>0.0D){
            setGrowth(growth()+(float)(.7D*Math.max(0.1D,spawnMult)/(waves>0&&brood>=0?BROOD_REGROW[brood]:GROW_TICKS)));
            if(tickCount%40==0)playSound(net.minecraft.sounds.SoundEvents.SLIME_SQUISH,1.2F,.4F+.4F*growth());
        }
        if(tickCount%50==0)spreadTissue(server);
        if(!com.codex.blacklight.infection.WorldOutbreakSystem.active(server)){cancelHatch();boss.removeAllPlayers();return;}
        boss.setProgress(getHealth()/getMaxHealth());
        if(tickCount%20==0){
            var nearby=server.getPlayers(p->p.isAlive()&&!p.isSpectator()&&p.distanceToSqr(this)<32*32);
            for(var p:java.util.List.copyOf(boss.getPlayers()))if(!nearby.contains(p))boss.removePlayer(p);
            for(var p:nearby)boss.addPlayer(p);
        }
        // Finish a pending hatch with its selected strain. Legacy saves adopt the current stage.
        if(!pendingHatch && (brood<0 || tickCount%20==0)){
            int stage=com.codex.blacklight.city.CityEcology.stage(server,blockPosition());
            boolean sky=AirPopulation.openSky(server,blockPosition().above());
            if(brood<0 || broodStage>=0 && stage!=broodStage || brood==FLYER_BROOD && !sky){
                brood=rollBrood(stage,random.nextInt(100),sky);applyBroodName();
            }
            broodStage=stage;
        }
        if(spawnMult<=0.0D||boss.getPlayers().isEmpty()||isNoAi()||com.codex.blacklight.combat.ImpactControl.stunned(this)
                ||level().getDifficulty()==net.minecraft.world.Difficulty.PEACEFUL
                ||!level().getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING)){cancelHatch();return;}
        if(pendingHatch){if(sinceHatch>=RELEASE_TICK)releaseBrood(server);return;}
        if(cooldown>0){cooldown--;return;}
        if(growth()<1F||sinceHatch<OPEN_TICKS+SHRINK_TICKS)return;
        // Ripe: one creature of this sac's strain per cycle, while its own brood is below the cap.
        int alive=level().getEntitiesOfClass(Mob.class,getBoundingBox().inflate(48),this::ownGuard).size();
        int cap=com.codex.blacklight.infection.OutbreakData.scaleCap(BROOD_CAP[brood],spawnMult);
        if(alive>=cap||!com.codex.blacklight.infection.WorldOutbreakSystem.broodRoom(server,blockPosition())){cooldown=40;return;}
        pendingHatch=true;entityData.set(HATCHED,level().getGameTime());
        playSound(net.minecraft.sounds.SoundEvents.SLIME_SQUISH,.8F,.4F);
    }
    private void cancelHatch(){
        if(pendingHatch){pendingHatch=false;entityData.set(HATCHED,-1000L);cooldown=40;}
    }
    private void releaseBrood(ServerLevel server){
        // Recheck live population/permission at the opened crown's release frame.
        double spawnMult=com.codex.blacklight.infection.OutbreakData.spawnRateMultiplier(server);
        int alive=level().getEntitiesOfClass(Mob.class,getBoundingBox().inflate(48),this::ownGuard).size();
        int cap=com.codex.blacklight.infection.OutbreakData.scaleCap(BROOD_CAP[brood],spawnMult);
        if(spawnMult<=0.0D||alive>=cap||!com.codex.blacklight.infection.WorldOutbreakSystem.broodRoom(server,blockPosition())){cancelHatch();return;}
        Mob mob=broodType().create(level());
        if(mob==null || !(brood==FLYER_BROOD ? placeFlyer(server,mob) : place(mob,getBbWidth()*.5+1.2,1.5)||placeGuard(mob))){cancelHatch();return;}
        mob.restrictTo(blockPosition(),24);
        mob.getPersistentData().putUUID("BlacklightHiveGuard",getUUID());
        if(!com.codex.blacklight.infection.WorldOutbreakSystem.addBrood(server,mob)){cancelHatch();return;}
        waves++;cooldown=0;pendingHatch=false;
        playSound(net.minecraft.sounds.SoundEvents.SNIFFER_EGG_HATCH,2F,.5F);playSound(net.minecraft.sounds.SoundEvents.SLIME_SQUISH,1.6F,.3F);
        server.sendParticles(new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(.55F,.05F,.05F),2.2F),getX(),getY()+getBbHeight(),getZ(),60,.9,.4,.9,.08);
    }
    private boolean ownGuard(Mob m){return m.isAlive()&&m.getPersistentData().hasUUID("BlacklightHiveGuard")&&m.getPersistentData().getUUID("BlacklightHiveGuard").equals(getUUID());}
    /** Strain keys, regrow time after each hatch, and the cap on this sac's living brood. */
    private static final String[] BROOD_KEYS={"common","stalker","spitter","brute","hunter","flyer","swarmer","reaver","broodmother","amalgam"};
    private static final int[] BROOD_REGROW={20*16,20*20,20*26,20*34,20*40,20*36,20*18,20*32,20*44,20*52},BROOD_CAP={3,2,2,1,1,1,3,2,1,1};
    public EntityType<? extends Mob> broodType(){
        return switch(Math.max(0,brood)){
            case 1->ModEntities.BLACKLIGHT_STALKER.get();case 2->ModEntities.BLACKLIGHT_SPITTER.get();
            case 3->ModEntities.BLACKLIGHT_BRUTE.get();case 4->ModEntities.BLACKLIGHT_HUNTER.get();
            case FLYER_BROOD->EncounterEntities.CREATURES.get(EncounterKind.FLYER).get();
            case 6->ModEntities.BLACKLIGHT_SWARMER.get();case 7->ModEntities.BLACKLIGHT_REAVER.get();
            case 8->ModEntities.BLACKLIGHT_BROODMOTHER.get();case 9->ModEntities.BLACKLIGHT_AMALGAM.get();
            default->ModEntities.COMMON_INFECTED.get();
        };
    }
    /** Saved strain key, or "" while the sac has not chosen one yet. */
    public String brood(){return brood<0?"":BROOD_KEYS[brood];}
    static int rollBrood(int stage,int roll,boolean openSky){
        if(openSky && stage>=1 && roll>= (stage==1?90:stage==2?80:70))return FLYER_BROOD;
        if(stage<=0)return roll<75?0:1;
        if(stage==1)return roll<35?0:roll<60?1:roll<76?2:6;
        if(stage==2)return roll<10?0:roll<24?1:roll<38?2:roll<52?3:roll<64?4:roll<72?6:roll<77?7:8;
        return roll<14?1:roll<28?2:roll<44?3:roll<56?4:roll<62?7:roll<66?8:9;
    }
    private void applyBroodName(){
        boss.setName(brood<0?Component.translatable("entity.blacklight.blacklight_hive")
                :Component.translatable("entity.blacklight.blacklight_hive.brood",broodType().getDescription()));
    }
    /** The hive's tissue carpet creeps outward over soil and stone (gated by mobGriefing). */
    private void spreadTissue(ServerLevel level){
        if(!level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_MOBGRIEFING))return;
        int radius=2+Math.round(growth()*4);
        for(int i=0;i<3;i++){
            var at=blockPosition().offset(random.nextInt(radius*2+1)-radius,0,random.nextInt(radius*2+1)-radius);
            if (TerrainWards.protects(level, at)) continue;
            for(int dy=1;dy>=-2;dy--){
                var ground=at.offset(0,dy-1,0);
                if(!level.hasChunkAt(ground)||!level.isInWorldBounds(ground))continue;
                var state=level.getBlockState(ground);
                if(!level.getBlockState(ground.above()).isAir()&&!level.getBlockState(ground.above()).canBeReplaced())continue;
                if(state.is(ModBlocks.HIVE_FLESH.get())||state.is(ModBlocks.HIVE_CARAPACE.get())||state.is(ModBlocks.HIVE_SAC.get()))break;
                boolean soil=state.is(net.minecraft.tags.BlockTags.DIRT)||state.is(net.minecraft.tags.BlockTags.SAND)||state.is(net.minecraft.tags.BlockTags.BASE_STONE_OVERWORLD)
                        ||state.is(net.minecraft.world.level.block.Blocks.GRAVEL)||state.is(net.minecraft.world.level.block.Blocks.COBBLESTONE)||state.is(net.minecraft.world.level.block.Blocks.STONE_BRICKS);
                if(!soil||level.getBlockEntity(ground)!=null)continue;
                var block=random.nextInt(9)==0?ModBlocks.HIVE_SAC.get():random.nextInt(4)==0?ModBlocks.HIVE_CARAPACE.get():ModBlocks.HIVE_FLESH.get();
                level.setBlock(ground,block.defaultBlockState(),2);break;
            }
        }
    }
    private boolean placeFlyer(ServerLevel level,Mob flyer){
        for(int i=0;i<8;i++){
            double angle=(i+random.nextDouble())*Math.PI/4;
            var point=net.minecraft.core.BlockPos.containing(getX()+4*Math.cos(angle),getY()+getBbHeight()+2,getZ()+4*Math.sin(angle));
            if(AirPopulation.placeInOpenAir(level,flyer,point))return true;
        }
        return false;
    }
    private boolean placeGuard(Mob mob){return place(mob,7,5);}
    private boolean place(Mob mob,double minRadius,double spread){
        for(int attempt=0;attempt<12;attempt++){
            double angle=random.nextDouble()*Math.PI*2,radius=minRadius+random.nextDouble()*spread;
            double x=getX()+Math.cos(angle)*radius,z=getZ()+Math.sin(angle)*radius;
            for(int step=0;step<=8;step++){
                int offset=step==0?0:(step%2==1?(step+1)/2:-step/2);
                var at=net.minecraft.core.BlockPos.containing(x,getY()+offset,z);
                if(at.getY()<=level().getMinBuildHeight()||at.getY()+mob.getBbHeight()>=level().getMaxBuildHeight())continue;
                mob.moveTo(x,at.getY(),z,random.nextFloat()*360,0);
                var box=mob.getBoundingBox();
                if(!level().hasChunksAt(net.minecraft.core.BlockPos.containing(box.minX,box.minY-1,box.minZ),
                        net.minecraft.core.BlockPos.containing(box.maxX,box.maxY,box.maxZ))
                        ||!level().getWorldBorder().isWithinBounds(box)||!level().getBlockState(at.below()).isSolid()
                        ||level().containsAnyLiquid(box)||!level().noCollision(mob))continue;
                return true;
            }
        }
        return false;
    }
    @Override protected void dropCustomDeathLoot(net.minecraft.server.level.ServerLevel level,DamageSource source,boolean recentlyHit){
        super.dropCustomDeathLoot(level,source,recentlyHit);
        // Vanilla calls this inside doMobLoot and NeoForge's captured LivingDrops flow.
        if(!rewarded){
            spawnAtLocation(ModItems.BLACKLIGHT_SAMPLE.get(),2);
            spawnAtLocation(ModItems.LIVING_HIVE_TISSUE.get());
            spawnAtLocation(net.minecraft.world.item.Items.EMERALD,3);
        }
    }
    /** Supreme Parasite injection: the hive dies at once and expels the Supreme Hunter. */
    public boolean parasiteBurst(ServerPlayer player){
        if(level().isClientSide||!isAlive())return false;
        var source = com.codex.blacklight.combat.DevastatorDamage.source(player);
        invulnerableTime = 0;
        boolean accepted = com.codex.blacklight.combat.ConsumeLastChance.execute(this, () -> hurt(source, getMaxHealth()*10));
        if (!accepted || isAlive() || !rewarded) return false;
        if(level() instanceof ServerLevel s)s.sendParticles(new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(.6F,.02F,.03F),3F),getX(),getY()+1.5,getZ(),120,1.6,1.2,1.6,.1);
        SupremeHunterRewards.parasiteRelease(this,player);
        return true;
    }
    @Override public void die(DamageSource source){
        super.die(source);
        // LivingDeath may be cancelled by another mod; only accepted deaths pay out.
        if(!level().isClientSide&&dead&&!rewarded){
            rewarded=true;
            com.codex.blacklight.city.MilitaryCampaignSystem.hiveDefeated(this);
            com.codex.blacklight.city.CityEcology.cleared((ServerLevel)level(),blockPosition());
            if(source.getEntity() instanceof ServerPlayer player){
                com.codex.blacklight.power.GrowthSystem.award(player,"hive_breaker");
                FieldNotes.record(player, Component.translatable("message.blacklight.hive_cleared"));
            }
            boss.removeAllPlayers();
        }
    }
    @Override public void remove(RemovalReason reason){boss.removeAllPlayers();super.remove(reason);}
    @Override public void addAdditionalSaveData(CompoundTag tag){super.addAdditionalSaveData(tag);tag.putBoolean("BlacklightRewarded",rewarded);tag.putFloat("BlacklightGrowth",growth());tag.putInt("BlacklightWaves",waves);tag.putInt("BlacklightWaveCooldown",cooldown);if(broodStage>=0)tag.putInt("BlacklightBroodStage",broodStage);if(brood>=0)tag.putString("BlacklightBrood",BROOD_KEYS[brood]);
        // Keep only the active post-release interval. Unloaded time does not advance growth.
        long age = level().getGameTime() - entityData.get(HATCHED);
        if (!pendingHatch && waves > 0 && age >= RELEASE_TICK && age < OPEN_TICKS + SHRINK_TICKS) {
            tag.putInt("BlacklightPostHatchAge", (int) age);
        } else {
            tag.remove("BlacklightPostHatchAge");
        }
    }
    @Override public void readAdditionalSaveData(CompoundTag tag){super.readAdditionalSaveData(tag);getPersistentData().remove("BlacklightColossusEvolution");getPersistentData().remove("BlacklightHiveAcceleration");getPersistentData().remove("BlacklightHiveAccelerationHost");rewarded=tag.getBoolean("BlacklightRewarded");setGrowth(tag.contains("BlacklightGrowth")?tag.getFloat("BlacklightGrowth"):1F);entityData.set(GROWTH,serverGrowth);refreshDimensions();waves=Math.max(0,tag.getInt("BlacklightWaves"));cooldown=Math.clamp(tag.getInt("BlacklightWaveCooldown"),0,240);broodStage=tag.contains("BlacklightBroodStage")?tag.getInt("BlacklightBroodStage"):-1;brood=java.util.Arrays.asList(BROOD_KEYS).indexOf(tag.getString("BlacklightBrood"));applyBroodName();
        // A previous release must shrink before it can open again. Never replay its payout.
        int age = tag.getInt("BlacklightPostHatchAge");
        pendingHatch = false;
        entityData.set(HATCHED, waves > 0 && age >= RELEASE_TICK && age < OPEN_TICKS + SHRINK_TICKS
                ? level().getGameTime() - age : -1000L);
    }
    public int waves(){return waves;}
    @Override public void registerControllers(AnimatableManager.ControllerRegistrar c){c.add(new AnimationController<>(this,"core",0,s->s.setAndContinue(RawAnimation.begin().thenLoop("idle"))));}
    @Override public AnimatableInstanceCache getAnimatableInstanceCache(){return cache;}
}
