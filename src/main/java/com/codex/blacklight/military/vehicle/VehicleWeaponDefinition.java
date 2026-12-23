package com.codex.blacklight.military.vehicle;

import com.codex.blacklight.firearms.WeaponDefinition;
import java.util.List;

/** Minecraft gameplay balance; identities remain explicit even when projectile kinds are shared. */
public record VehicleWeaponDefinition(WeaponDefinition weapon,DamageClass damageClass,String breech,String muzzle,double speed) {
    public enum DamageClass { BULLET,AUTOCANNON,EXPLOSIVE,AP }
    public VehicleWeaponDefinition {
        if(weapon==null||damageClass==null||breech==null||muzzle==null||!breech.matches("breech_[a-z_]+")||!muzzle.matches("muzzle_[a-z_]+")
                ||!Double.isFinite(speed)||speed<0||speed>8||!Float.isFinite(weapon.damage())||weapon.damage()>500
                ||!Double.isFinite(weapon.range())||weapon.range()>256||!Float.isFinite(weapon.radius())||weapon.radius()>6)
            throw new IllegalArgumentException("Invalid vehicle weapon");
    }
    public static final List<VehicleWeaponDefinition> ALL=List.of(
            create("autocannon","autocannon_round",6,17,192,WeaponDefinition.Kind.GRENADE,2.2F,DamageClass.AUTOCANNON,3.8,false),
            create("vehicle_rocket","rocket_round",30,42,192,WeaponDefinition.Kind.ROCKET,5,DamageClass.EXPLOSIVE,3.45,true),
            create("tank_he","tank_he_shell",80,56,224,WeaponDefinition.Kind.ROCKET,6,DamageClass.EXPLOSIVE,3.75,false),
            create("tank_ap","tank_ap_shell",80,82,256,WeaponDefinition.Kind.ROCKET,1,DamageClass.AP,3.88,false),
            create("coaxial_machine_gun","machine_gun_round",4,9,160,WeaponDefinition.Kind.BULLET,0,DamageClass.BULLET,0,true),
            create("helicopter_hellfire","rocket_round",60,60,256,WeaponDefinition.Kind.MISSILE,4,DamageClass.EXPLOSIVE,3,true),
            create("helicopter_70mm","rocket_round",5,12,256,WeaponDefinition.Kind.ROCKET,4,DamageClass.EXPLOSIVE,7.5,true),
            // Keep the original cadence and mount identities. Reach and damage use game units.
            create("helicopter_30mm","helicopter_cannon_round",4,30,256,WeaponDefinition.Kind.BULLET,0,DamageClass.AUTOCANNON,0,false));
    private static VehicleWeaponDefinition create(String id,String ammo,int cooldown,float damage,double range,WeaponDefinition.Kind kind,float radius,DamageClass impact,double speed,boolean secondary){
        return new VehicleWeaponDefinition(new WeaponDefinition(id,ammo,1,cooldown,cooldown,damage,range,kind,radius),impact,
                secondary?"breech_secondary":"breech_primary",secondary?"muzzle_secondary":"muzzle_primary",speed);
    }
    public static VehicleWeaponDefinition require(String id){return ALL.stream().filter(value->value.weapon.id().equals(id)).findFirst().orElseThrow(()->new IllegalArgumentException("Unknown vehicle weapon: "+id));}
    public float mechanicalDamage(float amount,VehicleDefinition.Armor armor){
        if(!Float.isFinite(amount)||amount<0||armor==null)throw new IllegalArgumentException("Invalid mechanical impact");
        float coefficient=switch(damageClass){
            case BULLET->armor==VehicleDefinition.Armor.LIGHT?1:armor==VehicleDefinition.Armor.ARMORED?.25F:.10F;
            case AUTOCANNON->armor==VehicleDefinition.Armor.LIGHT?1:armor==VehicleDefinition.Armor.ARMORED?.70F:.30F;
            case EXPLOSIVE->armor==VehicleDefinition.Armor.LIGHT?1:armor==VehicleDefinition.Armor.ARMORED?.75F:.50F;
            case AP->1;
        };
        return amount*coefficient;
    }
}
