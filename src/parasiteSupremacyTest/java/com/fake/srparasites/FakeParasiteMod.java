package com.fake.srparasites;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegisterEvent;

/** Simulated external parasite mod in a foreign package & namespace to exercise live Mixins and StackWalker. */
@Mod.EventBusSubscriber(modid = "blacklight", bus = Mod.EventBusSubscriber.Bus.MOD)
public final class FakeParasiteMod {
    public static final ResourceLocation COTH_ID = ResourceLocation.tryParse("srparasites:coth");
    public static final ResourceLocation ADAPTED_ID = ResourceLocation.tryParse("srparasites:adapted_longarms");

    public static MobEffect cothEffect;
    public static EntityType<FakeAdaptedParasite> adaptedType;

    private FakeParasiteMod() {}

    @SubscribeEvent
    public static void onRegister(RegisterEvent event) {
        if (event.getRegistryKey().equals(Registries.MOB_EFFECT)) {
            event.register(Registries.MOB_EFFECT, COTH_ID, () -> {
                cothEffect = new MobEffect(MobEffectCategory.HARMFUL, 0x6A8F1C) {};
                return cothEffect;
            });
        } else if (event.getRegistryKey().equals(Registries.ENTITY_TYPE)) {
            event.register(Registries.ENTITY_TYPE, ADAPTED_ID, () -> {
                adaptedType = EntityType.Builder.of(FakeAdaptedParasite::new, MobCategory.MONSTER)
                        .sized(1.1F, 2.6F)
                        .build(ADAPTED_ID.toString());
                return adaptedType;
            });
        }
    }

    @SubscribeEvent
    public static void onAttributes(EntityAttributeCreationEvent event) {
        if (adaptedType != null) {
            event.put(adaptedType, FakeAdaptedParasite.createAttributes().build());
        }
    }

    public static MobEffect coth() {
        return cothEffect != null ? cothEffect : ForgeRegistries.MOB_EFFECTS.getValue(COTH_ID);
    }

    public static boolean tryApplyCoth(LivingEntity target) {
        MobEffect effect = coth();
        boolean normal = target.addEffect(new MobEffectInstance(effect, 200, 1));
        target.forceAddEffect(new MobEffectInstance(effect, 200, 1), null);
        return normal || target.hasEffect(effect);
    }

    public static void tryForceDiscard(Entity target) {
        target.discard();
    }

    public static void tryForceSetHealthZero(LivingEntity target) {
        target.setHealth(0.0F);
    }

    public static final class FakeAdaptedParasite extends Monster {
        public FakeAdaptedParasite(EntityType<? extends Monster> type, Level level) {
            super(type, level);
        }

        public static AttributeSupplier.Builder createAttributes() {
            return Monster.createMonsterAttributes()
                    .add(Attributes.MAX_HEALTH, 500.0D)
                    .add(Attributes.ATTACK_DAMAGE, 35.0D)
                    .add(Attributes.MOVEMENT_SPEED, 0.3D);
        }

        @Override
        public boolean canBeAffected(MobEffectInstance effect) {
            return false;
        }

        @Override
        public boolean hurt(DamageSource source, float amount) {
            // Simulate parasite damage cap: clamp any hit down to 10.0 HP unless handled by apex piercing.
            return super.hurt(source, Math.min(amount, 10.0F));
        }
    }
}
