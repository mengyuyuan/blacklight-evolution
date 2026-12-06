package com.codex.blacklight.disguise;

import com.codex.blacklight.world.FieldNotes;
import com.codex.blacklight.registry.ModAttachments;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.TickEvent.PlayerTickEvent;

/** Player-owned projectiles and bounded movement, never copied mob AI or client-supplied targets. */
public final class SpeciesAbilities {
    private SpeciesAbilities() {}
    public static SpeciesTrait trait(net.minecraft.world.entity.player.Player p) {
        if (p == null || !ModAttachments.available(p)) return SpeciesTrait.NONE;
        var identity = ModAttachments.peekData(p,ModAttachments.DISGUISE_IDENTITY, DisguiseIdentity.EMPTY);
        SpeciesTrait t = SpeciesTrait.of(identity.type());
        if (t == SpeciesTrait.NONE && "blacklight:infected_host".equals(identity.type())) {
            String hostType = identity.appearance().getCompound("BlacklightHost").getString("Type");
            if (hostType.isBlank()) hostType = identity.appearance().getString("Type");
            if (!hostType.isBlank()) t = SpeciesTrait.of(hostType);
        }
        return t;
    }
    public static boolean activate(ServerPlayer p) {
        if(!DisguiseSystem.canSync(p)||!DisguiseSystem.active(p)||p.isSpectator()||DisguiseSystem.busy(p))return false;
        DisguiseIdentity identity = ModAttachments.getData(p, ModAttachments.DISGUISE_IDENTITY);
        var world = com.codex.blacklight.apex.ApexWorldData.get(p.server);
        int stage = com.codex.blacklight.apex.ApexVirusEngine.effectiveMorphStage(p);
        var limits = com.codex.blacklight.apex.ApexMorphLimits.forStage(stage, world.active());
        var skills = identity.profile().skills();
        for (int i = 0; i < skills.size(); i++) {
            if (skills.get(i).kind() == CapturedSkill.SkillKind.SPECIES_TRAIT && i >= limits.maxSkillSlots()) {
                int reqStage = com.codex.blacklight.apex.ApexMorphLimits.requiredStageForSlot(i);
                Component msg = Component.literal("需要上位基因阶段 " + reqStage + " 才可使用第 " + (i + 1) + " 个技能槽");
                p.displayClientMessage(msg, true);
                FieldNotes.record(p, msg);
                return false;
            }
        }
        SpeciesTrait trait=trait(p);long now=p.level().getGameTime();
        if(trait==SpeciesTrait.NONE)return false;
        long left=ModAttachments.getData(p,ModAttachments.SPECIES_READY_AT)-now;
        if(left>0) {
            FieldNotes.record(p, Component.translatable("message.blacklight.species_cooldown",(left+19)/20));
            return false;
        }
        Vec3 look=p.getLookAngle();boolean accepted=switch(trait) {
            case CLIMB -> {
                Vec3 horizontal=new Vec3(look.x,0,look.z).normalize();
                var hit=p.level().clip(new ClipContext(p.position().add(0,.6,0),p.position().add(0,.6,0).add(horizontal.scale(1.2)),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p));
                if(hit.getType()!=HitResult.Type.BLOCK||hit.getDirection().getAxis().isVertical())yield false;
                impulse(p,new Vec3(0,.38,0));yield true;
            }
            case FLAP -> { if(p.isInWater()||p.isInLava())yield false;impulse(p,new Vec3(look.x*.28,.38,look.z*.28));yield true; }
            case LEAP -> { if(!p.onGround())yield false;impulse(p,new Vec3(look.x*.42,.65,look.z*.42));yield true; }
            case SWIM -> { if(!p.isInWater())yield false;impulse(p,look.scale(.85));yield true; }
            case BLINK -> blink(p,look);
            case ARROW -> {
                var arrow=EntityType.ARROW.create(p.level());if(arrow==null)yield false;
                arrow.setOwner(p);arrow.getPersistentData().putUUID(MorphBodyManager.OWNER_TAG,p.getUUID());
                arrow.setPos(p.getX(),p.getEyeY()-.12,p.getZ());
                arrow.setBaseDamage(3);arrow.pickup=AbstractArrow.Pickup.DISALLOWED;
                arrow.shootFromRotation(p,p.getXRot(),p.getYRot(),0,2.5F,1);
                yield p.serverLevel().addFreshEntity(arrow);
            }
            case FIREBALL -> {
                net.minecraft.world.entity.projectile.SmallFireball fireball = MorphSkillExecutor.canMorphGriefBlocks(p, p.serverLevel())
                        ? new net.minecraft.world.entity.projectile.SmallFireball(p.serverLevel(), p, look.x, look.y, look.z)
                        : new net.minecraft.world.entity.projectile.SmallFireball(p.serverLevel(), p, look.x, look.y, look.z) {
                            @Override
                            protected void onHitBlock(net.minecraft.world.phys.BlockHitResult result) {
                                if (!this.level().isClientSide) this.discard();
                            }
                        };
                fireball.setOwner(p);fireball.getPersistentData().putUUID(MorphBodyManager.OWNER_TAG,p.getUUID());
                fireball.setPos(p.getEyePosition().add(look.scale(.5)));
                fireball.setDeltaMovement(look.scale(.7));
                yield p.serverLevel().addFreshEntity(fireball);
            }
            case EXPLODE -> {
                // Entity attribution, protection events and gamerules stay on the normal explosion path.
                // This species action never edits terrain and never damages its own source entity.
                p.level().explode(p,p.getX(),p.getY()+.3,p.getZ(),2.5F,Level.ExplosionInteraction.NONE);
                yield true;
            }
            default -> false;
        };
        if(!accepted){FieldNotes.record(p, Component.translatable("message.blacklight.species_conditions"));return false;}
        ModAttachments.setData(p,ModAttachments.SPECIES_READY_AT,now+trait.cooldown);
        MorphSkillExecutor.syncSpeciesTraitCooldown(p, now + trait.cooldown, trait.cooldown);
        if(trait==SpeciesTrait.ARROW||trait==SpeciesTrait.FIREBALL||trait==SpeciesTrait.EXPLODE)DisguiseSystem.speciesAttack(p);
        p.serverLevel().sendParticles(ParticleTypes.SMOKE,p.getX(),p.getY()+.6,p.getZ(),6,.15,.2,.15,.01);
        p.level().playSound(null,p.blockPosition(),trait==SpeciesTrait.ARROW?SoundEvents.SKELETON_SHOOT:
                trait==SpeciesTrait.FIREBALL?SoundEvents.BLAZE_SHOOT:SoundEvents.SCULK_CATALYST_BLOOM,SoundSource.PLAYERS,.6F,1.15F);
        return true;
    }
    private static void impulse(ServerPlayer p,Vec3 velocity) {
        p.setDeltaMovement(velocity);p.hurtMarked=true;
    }
    private static boolean blink(ServerPlayer p,Vec3 look) {
        var level=p.serverLevel();
        var end=p.getEyePosition().add(look.scale(8));
        var from=p.blockPosition();
        var to=net.minecraft.core.BlockPos.containing(end);
        if(!level.hasChunksAt(new net.minecraft.core.BlockPos(Math.min(from.getX(),to.getX()),Math.min(from.getY(),to.getY()),Math.min(from.getZ(),to.getZ())),
                new net.minecraft.core.BlockPos(Math.max(from.getX(),to.getX()),Math.max(from.getY(),to.getY()),Math.max(from.getZ(),to.getZ()))))return false;
        var hit=level.clip(new ClipContext(p.getEyePosition(),p.getEyePosition().add(look.scale(8)),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p));
        double distance=Math.min(8,p.getEyePosition().distanceTo(hit.getLocation())-.7);
        for(double d=distance;d>=1.5;d-=.5) {
            Vec3 next=p.position().add(look.scale(d));var box=p.getBoundingBox().move(next.subtract(p.position()));
            if(next.y<level.getMinBuildHeight()||box.maxY>level.getMaxBuildHeight()
                    ||!level.hasChunksAt(net.minecraft.core.BlockPos.containing(box.minX,box.minY,box.minZ),net.minecraft.core.BlockPos.containing(box.maxX,box.maxY,box.maxZ))
                    ||!level.getWorldBorder().isWithinBounds(box)||!level.noCollision(p,box))continue;
            if (p.connection == null) return false;
            level.sendParticles(ParticleTypes.PORTAL,p.getX(),p.getY()+.7,p.getZ(),24,.3,.5,.3,.1);
            p.connection.teleport(next.x,next.y,next.z,p.getYRot(),p.getXRot());
            p.setDeltaMovement(Vec3.ZERO);p.resetFallDistance();p.hurtMarked=true;
            level.sendParticles(ParticleTypes.PORTAL,next.x,next.y+.7,next.z,24,.3,.5,.3,.1);return true;
        }
        return false;
    }
    @SubscribeEvent public static void tick(PlayerTickEvent e) {
        if(e.phase!=net.minecraftforge.event.TickEvent.Phase.END||!ModAttachments.available(e.player))return;
        if(!(e.player instanceof ServerPlayer p)||!DisguiseSystem.canSync(p)||!DisguiseSystem.active(p)||DisguiseSystem.busy(p))return;
        var trait=trait(p);
        if(trait==SpeciesTrait.SWIM&&p.isUnderWater())p.setAirSupply(p.getMaxAirSupply());
    }
    @SubscribeEvent public static void fire(LivingAttackEvent e) {
        if(e.getEntity() instanceof ServerPlayer p&&DisguiseSystem.active(p)
                &&MorphMovementProfile.isFireproof(MorphBodyManager.activeBody(p),ModAttachments.getData(p,ModAttachments.DISGUISE_IDENTITY))
                &&e.getSource().is(DamageTypeTags.IS_FIRE)) {
            e.setCanceled(true);
            p.clearFire();
        }
    }
}
