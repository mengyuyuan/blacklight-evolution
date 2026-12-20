package com.codex.blacklight.power;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;

/** Health units are converted once, after armor/resistance and before absorption.
 * Authored attack windows, AI damage attributes and ordinary survival retain their units.
 */
@EventBusSubscriber(modid="blacklight")
public final class CombatScale {
    public static final float UNITS=5;
    private static final ResourceLocation HEALTH=new ResourceLocation("blacklight","health_units");
    private static final ResourceLocation SPEED=new ResourceLocation("blacklight","combat_speed");
    private static final ResourceLocation ATTACK_SPEED=new ResourceLocation("blacklight","combat_attack_speed");
    private static final java.util.Map<Mob,Boolean> INFECTION_STATE=new java.util.WeakHashMap<>();
    private CombatScale(){}
    public static float expectedMobUnits(Mob body, boolean nativeInfected) {
        boolean scaled = (nativeInfected || (body != null && com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(body)))
                && (body == null || (!com.codex.blacklight.infection.NativeInfection.preserve(body)
                    && !com.codex.blacklight.compat.CultivationCompatibility.nativeHealthUnits(body)
                    && !com.codex.blacklight.infection.InfectionStatScaling.nativeHealthUnits(body)));
        return scaled ? UNITS : 1.0F;
    }
    public static float units(LivingEntity entity){
        var attributes=entity==null?null:entity.getAttributes();
        return attributes!=null&&attributes.hasModifier(Attributes.MAX_HEALTH,modifierId(HEALTH))?UNITS:1;
    }
    /** Ordinary creatures have vanilla HP. Authored weapon hits are expressed in Blacklight health units. */
    public static float weaponContact(LivingEntity victim,float authored) {
        if (victim instanceof Mob mob && !com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(mob))
            return authored * (UNITS / units(mob));
        return authored;
    }
    public static float originalMaximum(LivingEntity entity){return entity.getMaxHealth()/units(entity);}
    public static boolean modifier(AttributeInstance attribute,ResourceLocation id,double amount,AttributeModifier.Operation operation){
        return putModifier(attribute,id,amount,operation,1e-3);
    }
    /** Permanent receipt projections must apply small per-meal increases immediately. */
    public static boolean exactModifier(AttributeInstance attribute,ResourceLocation id,double amount,AttributeModifier.Operation operation){
        return putModifier(attribute,id,amount,operation,0);
    }
    private static boolean putModifier(AttributeInstance attribute,ResourceLocation id,double amount,AttributeModifier.Operation operation,double tolerance){
        if(attribute==null||!Double.isFinite(amount))return false;
        var key=modifierId(id);
        var old=attribute.getModifier(key);
        if(old!=null&&old.getOperation()==operation&&(old.getAmount()==amount||(amount!=0&&Math.abs(old.getAmount()-amount)<tolerance)))return false;
        if(old!=null)attribute.removeModifier(key);
        if(amount!=0)attribute.addPermanentModifier(new AttributeModifier(key,id.toString(),amount,operation));
        return old!=null||amount!=0;
    }
    public static void attributes(LivingEntity entity,boolean scaled){
        float oldUnits=units(entity),absorption=entity.getAbsorptionAmount();
        if(!scaled && entity instanceof Mob nativeMob)com.codex.blacklight.infection.NativeInfection.clear(nativeMob);
        boolean healthScaled=scaled&&!com.codex.blacklight.infection.NativeInfection.preserve(entity)&&!com.codex.blacklight.compat.CultivationCompatibility.nativeHealthUnits(entity)&&!com.codex.blacklight.infection.InfectionStatScaling.nativeHealthUnits(entity);
        modifier(entity.getAttribute(Attributes.MAX_HEALTH),HEALTH,healthScaled?UNITS-1:0,AttributeModifier.Operation.MULTIPLY_TOTAL);
        if(oldUnits!=units(entity))entity.setAbsorptionAmount(absorption*units(entity)/oldUnits);
        boolean enhanced=scaled && (entity instanceof Mob || entity instanceof Player p && PrototypeMetabolism.active(p));
        modifier(entity.getAttribute(Attributes.MOVEMENT_SPEED),SPEED,enhanced?.08:0,AttributeModifier.Operation.MULTIPLY_TOTAL);
        modifier(entity.getAttribute(Attributes.ATTACK_SPEED),ATTACK_SPEED,enhanced?.15:0,AttributeModifier.Operation.MULTIPLY_TOTAL);
    }
    public static void preserveHealthFraction(LivingEntity entity,float previousMaximum,float previousHealth){
        float currentMax=entity.getMaxHealth();
        if(!Float.isFinite(previousMaximum)||!Float.isFinite(previousHealth)||!Float.isFinite(currentMax)
                ||previousMaximum<=0F||currentMax<=0F||previousMaximum==currentMax)return;
        float scaled=(float)(Math.max(0D,previousHealth)/previousMaximum*currentMax);
        entity.setHealth(Float.isFinite(scaled)?com.codex.blacklight.util.MathCompat.clamp(scaled,0F,currentMax):currentMax);
    }
    /** Also migrates saved ordinary mobs that carry the old global modifiers. */
    public static void synchronizeMob(Mob mob){
        if(mob.level().isClientSide||!com.codex.blacklight.registry.ModAttachments.available(mob))return;
        if(com.codex.blacklight.disguise.MorphBodyManager.isMorphBody(mob)
                ||com.codex.blacklight.disguise.MorphBodyManager.isAimAnchor(mob))return;
        boolean infected=com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(mob);
        float before=mob.getMaxHealth(),health=mob.getHealth();
        attributes(mob,infected);preserveHealthFraction(mob,before,health);
        if(mob instanceof com.codex.blacklight.entity.EncounterMob boss && boss.greeneOutbreak())boss.spider.synchronizeShellHealth();
        INFECTION_STATE.put(mob,infected);
    }
    @SubscribeEvent public static void tick(com.codex.blacklight.combat.ForgeEntityTickEvent.Post event){
        if(!(event.getEntity() instanceof Mob mob)||mob.level().isClientSide||!com.codex.blacklight.registry.ModAttachments.available(mob))return;
        if(mob.tickCount%20!=0&&INFECTION_STATE.containsKey(mob))return;
        if(com.codex.blacklight.disguise.MorphBodyManager.isMorphBody(mob)
                ||com.codex.blacklight.disguise.MorphBodyManager.isAimAnchor(mob))return;
        boolean infected=com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(mob);
        Boolean previous=INFECTION_STATE.get(mob);
        if(previous==null||previous!=infected||((units(mob)>1)!=(infected&&!com.codex.blacklight.infection.NativeInfection.preserve(mob)&&!com.codex.blacklight.compat.CultivationCompatibility.nativeHealthUnits(mob)&&!com.codex.blacklight.infection.InfectionStatScaling.nativeHealthUnits(mob))))synchronizeMob(mob);
    }
    @SubscribeEvent public static void join(EntityJoinLevelEvent event){
        if(!(event.getLevel() instanceof net.minecraft.server.level.ServerLevel sl)||!sl.getServer().isSameThread()||!(event.getEntity() instanceof Mob mob))return;
        if(com.codex.blacklight.disguise.MorphBodyManager.isMorphBody(mob)
                ||com.codex.blacklight.disguise.MorphBodyManager.isAimAnchor(mob))return;
        synchronizeMob(mob);
    }
    private static final java.util.UUID HEALTH_KEY=derive(HEALTH),SPEED_KEY=derive(SPEED),ATTACK_SPEED_KEY=derive(ATTACK_SPEED);
    public static java.util.UUID modifierId(ResourceLocation id){
        if(HEALTH.equals(id))return HEALTH_KEY;
        if(SPEED.equals(id))return SPEED_KEY;
        if(ATTACK_SPEED.equals(id))return ATTACK_SPEED_KEY;
        return derive(id);
    }
    private static java.util.UUID derive(ResourceLocation id){
        return java.util.UUID.nameUUIDFromBytes(id.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    public static float damageUnits(LivingEntity entity,float amount){
        if(!Float.isFinite(amount))return 0F;
        return !entity.level().isClientSide&&amount>0F
                ?(float)Math.min(Float.MAX_VALUE,(double)amount*units(entity)):amount;
    }
    /** Forge applies this once at its actual damage-before-absorption boundary. */
    public static float finalDamage(LivingEntity entity,net.minecraft.world.damagesource.DamageSource source,float damage){
        if(!Float.isFinite(damage)||damage<=0F)return 0F;
        damage=com.codex.blacklight.compat.CultivationCompatibility.afterCultivationDefense(entity,source,damage);
        if(!Float.isFinite(damage)||damage<=0F)return 0F;
        float scaled = com.codex.blacklight.infection.TissueCompetition.finalDamage(entity,source,
                com.codex.blacklight.combat.CrossModCombat.defend(entity,source,
                        InfiniteEvolutionSystem.damage(entity,source,damageUnits(entity,AssimilationSystem.damage(entity,source,damage)))));
        return Float.isFinite(scaled)?com.codex.blacklight.combat.ConsumeContactDamage.limitDamage(entity,source,scaled):0F;
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void heal(LivingHealEvent event){
        if (event.getEntity().getPersistentData().getBoolean("adaptive_passives:healing")) return;
        if(event.getEntity().level().isClientSide)return;
        float amount=event.getAmount();
        if(!Float.isFinite(amount)){event.setAmount(0F);return;}
        if(amount>0F)event.setAmount((float)Math.min(Float.MAX_VALUE,(double)amount*units(event.getEntity())));
    }
}
