package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.city.CityResident;
import com.codex.blacklight.entity.MilitarySoldier;
import com.codex.blacklight.entity.MilitaryVehicle;
import com.codex.blacklight.infection.BlacklightInfectionSystem;
import java.util.Comparator;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Removable service equipment. Each successful job spends one item from this chassis. */
public enum FieldEquipment {
    NONE, KITCHEN, MEDICAL, WORKSHOP, AIR_DEFENCE, HOWITZER, RECON_HUMVEE;
    public static final int CAPACITY = 16;
    public String id() { return name().toLowerCase(Locale.ROOT); }
    public static FieldEquipment from(int n) { return n>=0&&n<values().length?values()[n]:NONE; }
    public Item material() {
        return switch(this) {
            case KITCHEN -> Items.BREAD;
            case MEDICAL -> Items.HONEY_BOTTLE;
            case WORKSHOP -> VehicleRegistry.item("vehicle_repair_parts");
            case AIR_DEFENCE, RECON_HUMVEE -> VehicleRegistry.item("autocannon_round");
            case HOWITZER -> VehicleRegistry.item("tank_he_shell");
            case NONE -> Items.AIR;
        };
    }
    public boolean service(ServerLevel level,MilitaryVehicle vehicle) {
        var area=vehicle.getBoundingBox().inflate(5);
        return switch(this) {
            case KITCHEN -> level.getEntitiesOfClass(CityResident.class,area,r->r.isAlive()&&!r.isTrafficCrew()&&r.hungry()&&!BlacklightInfectionSystem.isInfected(r))
                    .stream().min(Comparator.comparingDouble(vehicle::distanceToSqr)).map(CityResident::feed).orElse(false);
            case MEDICAL -> {
                var patient=level.getEntitiesOfClass(LivingEntity.class,area,e->e.isAlive()&&e.getHealth()<e.getMaxHealth()
                        && (e instanceof CityResident r && !r.isTrafficCrew()
                            || e instanceof MilitarySoldier s && !s.isTrafficCrew() && !com.codex.blacklight.military.CasualtyRescueSystem.isDowned(s) && s.faction()==vehicle.faction())
                        && !BlacklightInfectionSystem.isInfected(e))
                        .stream().min(Comparator.comparingDouble(e->e.getHealth()/e.getMaxHealth())).orElse(null);
                if(patient==null)yield false;
                float before=patient.getHealth();
                patient.heal(4); yield patient.getHealth()>before;
            }
            case WORKSHOP -> level.getEntitiesOfClass(MilitaryVehicle.class,area,v->v!=vehicle&&v.health()>0
                            &&v.faction()==vehicle.faction()&&v.health()<v.maxHealth()&&v.driveLoad()==0&&!v.controlLocked())
                    .stream().min(Comparator.comparingDouble(vehicle::distanceToSqr)).map(v->v.repair(20)>0).orElse(false);
            case AIR_DEFENCE,HOWITZER,RECON_HUMVEE,NONE -> false;
        };
    }
    public boolean armed(){return this==AIR_DEFENCE||this==HOWITZER||this==RECON_HUMVEE;}
    public boolean supports(String weapon){
        return switch(this){case AIR_DEFENCE,RECON_HUMVEE->"autocannon".equals(weapon);case HOWITZER->"tank_he".equals(weapon);default->true;};
    }
    public boolean accepts(LivingEntity target){
        if(!armed()||this==RECON_HUMVEE)return true;
        boolean flying=target instanceof com.codex.blacklight.entity.EncounterMob e&&e.kind().flying
                ||target instanceof net.minecraft.world.entity.FlyingMob||target instanceof net.minecraft.world.entity.animal.FlyingAnimal
                ||target instanceof com.codex.blacklight.entity.BlacklightInfectedHost host&&host.getNavigation() instanceof net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
        return this==AIR_DEFENCE?flying:!flying;
    }
    public static InteractionResult use(Player player,MilitaryVehicle vehicle,ItemStack stack) {
        if(!player.isShiftKeyDown())return InteractionResult.PASS;
        var module=vehicle.fieldEquipment();
        var item=stack.getItem();
        boolean fitting=item instanceof Kit;
        boolean loading=module!=NONE && !module.armed() && stack.is(module.material()) && stack.getComponentsPatch().isEmpty();
        boolean removing=module!=NONE && stack.is(Items.SHEARS);
        if(!fitting&&!loading&&!removing)return InteractionResult.PASS;
        if(!player.mayBuild()||vehicle.controlLocked()||vehicle.driveLoad()!=0||player.isSpectator()
                || vehicle.playerOwner()!=null&&!vehicle.playerOwner().equals(player.getUUID())
                || !vehicle.level().mayInteract(player,vehicle.blockPosition()))return InteractionResult.FAIL;
        if(fitting) {
            var next=((Kit)item).module;
            if(module!=NONE || next==AIR_DEFENCE&&!vehicle.chassisId().equals("apc") || next==HOWITZER&&!vehicle.chassisId().equals("tank")
                    || vehicle.chassisId().equals("tank")&&!next.armed())return InteractionResult.FAIL;
            vehicle.fitEquipment(next);
            spend(player,stack,1);
        } else if(removing) {
            if(vehicle.fixedEquipment()
                    || vehicle.getPersistentData().getBoolean(com.codex.blacklight.military.FieldMedicalEvacSystem.TAG_HOSPITAL_AMBULANCE)
                    || vehicle.getPersistentData().getBoolean(com.codex.blacklight.military.ArmoredConvoySystem.TAG_CONVOY_ASSET)
                    || vehicle.getPersistentData().hasUUID(com.codex.blacklight.military.logistics.TheaterLogisticsNetwork.TAG_LOGISTICS_SHIPMENT)
                    || !module.armed()&&vehicle.serviceStock()!=0)return InteractionResult.FAIL;
            var removed=VehicleRegistry.item(module.id()+"_module").getDefaultInstance();
            vehicle.fitEquipment(NONE);
            if(!player.getInventory().add(removed))player.drop(removed,false);
        } else {
            int accepted=vehicle.loadServiceStock(stack.getCount());
            if(accepted==0)return InteractionResult.FAIL;
            spend(player,stack,accepted);
            if(module==MEDICAL){
                var bottles=new ItemStack(Items.GLASS_BOTTLE,accepted);
                if(!player.getInventory().add(bottles))player.drop(bottles,false);
            }
        }
        player.getInventory().setChanged();
        player.displayClientMessage(Component.translatable("civil.blacklight.equipment",Component.translatable("civil.blacklight."+vehicle.fieldEquipment().id()),
                vehicle.serviceStock(),CAPACITY),true);
        return InteractionResult.CONSUME;
    }
    private static void spend(Player player,ItemStack stack,int n){
        if(player.getAbilities().instabuild){
            var remainder=stack.copy();remainder.shrink(n);
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,remainder);
        }else stack.shrink(n);
    }
    static final class Kit extends Item {
        final FieldEquipment module;
        Kit(FieldEquipment module) { super(new Item.Properties().stacksTo(1)); this.module=module; }
    }
}
