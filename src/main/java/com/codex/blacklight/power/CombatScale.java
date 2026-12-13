package com.codex.blacklight.power;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;

/** Health units are converted once, after armor/resistance and before absorption.
 * Authored attack windows, AI damage attributes and ordinary survival retain their units.
 */
@EventBusSubscriber(modid="blacklight")
public final class CombatScale {
    public static final float UNITS=5;
    private static final ResourceLocation HEALTH=ResourceLocation.fromNamespaceAndPath("blacklight","health_units");
    private static final ResourceLocation SPEED=ResourceLocation.fromNamespaceAndPath("blacklight","combat_speed");
    private static final ResourceLocation ABSORPTION=ResourceLocation.fromNamespaceAndPath("blacklight","absorption_units");
    private static final ResourceLocation ATTACK_SPEED=ResourceLocation.fromNamespaceAndPath("blacklight","combat_attack_speed");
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
        return attributes!=null&&attributes.hasModifier(Attributes.MAX_HEALTH,HEALTH)?UNITS:1;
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
        var old=attribute.getModifier(id);
        if(old!=null&&old.operation()==operation&&(old.amount()==amount||(amount!=0&&Math.abs(old.amount()-amount)<tolerance)))return false;
        if(old!=null)attribute.removeModifier(id);
        if(amount!=0)attribute.addPermanentModifier(new AttributeModifier(id,amount,operation));
        return old!=null||amount!=0;
    }
    public static void attributes(LivingEntity entity,boolean scaled){
        float oldUnits=units(entity),absorption=entity.getAbsorptionAmount();
        if(!scaled && entity instanceof Mob nativeMob)com.codex.blacklight.infection.NativeInfection.clear(nativeMob);
        boolean healthScaled=scaled&&!com.codex.blacklight.infection.NativeInfection.preserve(entity)&&!com.codex.blacklight.compat.CultivationCompatibility.nativeHealthUnits(entity)&&!com.codex.blacklight.infection.InfectionStatScaling.nativeHealthUnits(entity);
        modifier(entity.getAttribute(Attributes.MAX_HEALTH),HEALTH,healthScaled?UNITS-1:0,AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        modifier(entity.getAttribute(Attributes.MAX_ABSORPTION),ABSORPTION,healthScaled?UNITS-1:0,AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        if(oldUnits!=units(entity))entity.setAbsorptionAmount(absorption*units(entity)/oldUnits);
        boolean enhanced=scaled && (entity instanceof Mob || entity instanceof Player p && PrototypeMetabolism.active(p));
        modifier(entity.getAttribute(Attributes.MOVEMENT_SPEED),SPEED,enhanced?.08:0,AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        modifier(entity.getAttribute(Attributes.ATTACK_SPEED),ATTACK_SPEED,enhanced?.15:0,AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    }
    public static void preserveHealthFraction(LivingEntity entity,float previousMaximum,float previousHealth){
        float currentMax=entity.getMaxHealth();
        if(!Float.isFinite(previousMaximum)||!Float.isFinite(previousHealth)||!Float.isFinite(currentMax)
                ||previousMaximum<=0F||currentMax<=0F||previousMaximum==currentMax)return;
        float scaled=(float)(Math.max(0D,previousHealth)/previousMaximum*currentMax);
        entity.setHealth(Float.isFinite(scaled)?Math.clamp(scaled,0F,currentMax):currentMax);
    }
    /** Also migrates saved ordinary mobs that carry the old global modifiers. */
    public static void synchronizeMob(Mob mob){
        if(mob.level().isClientSide||mob.isRemoved())return;
        if(com.codex.blacklight.disguise.MorphBodyManager.isMorphBody(mob)
                ||com.codex.blacklight.disguise.MorphBodyManager.isAimAnchor(mob))return;
        boolean infected=com.codex.blacklight.infection.BlacklightInfectionSystem.isInfected(mob);
        float before=mob.getMaxHealth(),health=mob.getHealth();
        attributes(mob,infected);preserveHealthFraction(mob,before,health);
        if(mob instanceof com.codex.blacklight.entity.EncounterMob boss && boss.greeneOutbreak())boss.spider.synchronizeShellHealth();
        INFECTION_STATE.put(mob,infected);
    }
    @SubscribeEvent public static void tick(net.neoforged.neoforge.event.tick.EntityTickEvent.Post event){
        if(!(event.getEntity() instanceof Mob mob)||mob.level().isClientSide||mob.isRemoved())return;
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
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void damage(LivingDamageEvent.Pre event){
        if(event.getEntity().level().isClientSide)return;
        float raw=event.getNewDamage();
        if(!Float.isFinite(raw)){event.setNewDamage(0F);return;}
        if(raw<=0F)return;
        float afterCult=com.codex.blacklight.compat.CultivationCompatibility.afterCultivationDefense(event.getEntity(),event.getSource(),raw);
        if(!Float.isFinite(afterCult)||afterCult<=0F){event.setNewDamage(0F);return;}
        float scaled = com.codex.blacklight.infection.TissueCompetition.finalDamage(event.getEntity(),event.getSource(),com.codex.blacklight.combat.CrossModCombat.defend(event.getEntity(), event.getSource(),
                    InfiniteEvolutionSystem.damage(event.getEntity(),event.getSource(),
                            (float)Math.min(Float.MAX_VALUE,(double)afterCult*units(event.getEntity())))));
        event.setNewDamage(Float.isFinite(scaled)?com.codex.blacklight.combat.ConsumeContactDamage.limitDamage(event.getEntity(),event.getSource(),scaled):0F);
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
