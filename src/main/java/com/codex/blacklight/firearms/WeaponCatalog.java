package com.codex.blacklight.firearms;
import java.util.List;
/** Original gameplay tuning, not a claim about real-world firearm specifications. */
public final class WeaponCatalog {
    public static final WeaponDefinition RIFLE=new WeaponDefinition("military_rifle","rifle_round",30,4,40,9,160,WeaponDefinition.Kind.BULLET,0);
    public static final WeaponDefinition CARBINE=new WeaponDefinition("military_carbine","rifle_round",24,3,32,7,128,WeaponDefinition.Kind.BULLET,0);
    public static final WeaponDefinition MACHINE_GUN=new WeaponDefinition("military_machine_gun","machine_gun_round",60,3,65,11,192,WeaponDefinition.Kind.BULLET,0);
    public static final WeaponDefinition GRENADE=new WeaponDefinition("grenade_launcher","grenade_round",6,14,55,24,96,WeaponDefinition.Kind.GRENADE,4.5F);
    public static final WeaponDefinition ROCKET=new WeaponDefinition("rocket_launcher","rocket_round",1,22,65,42,192,WeaponDefinition.Kind.ROCKET,5);
    public static final WeaponDefinition MISSILE=new WeaponDefinition("missile_launcher","missile_round",1,28,75,52,224,WeaponDefinition.Kind.MISSILE,6);
    public static final WeaponDefinition THERMOBARIC=new WeaponDefinition("thermobaric_launcher","thermobaric_round",1,25,70,48,160,WeaponDefinition.Kind.THERMOBARIC,5);
    public static final WeaponDefinition INFECTION=new WeaponDefinition("infection_launcher","infection_round",1,25,60,0,80,WeaponDefinition.Kind.INFECTION,5);
    public static final List<WeaponDefinition> ALL=List.of(RIFLE,CARBINE,MACHINE_GUN,GRENADE,ROCKET,MISSILE,THERMOBARIC,INFECTION);
    private static final WeaponDefinition[] PROJECTILES=new WeaponDefinition[WeaponDefinition.Kind.values().length];
    static {
        for(var weapon:ALL){
            int index=weapon.kind().ordinal();
            if(PROJECTILES[index]==null)PROJECTILES[index]=weapon;
        }
    }
    static WeaponDefinition projectileByIndex(int index){
        return index>=0&&index<PROJECTILES.length&&PROJECTILES[index]!=null?PROJECTILES[index]:GRENADE;
    }
    public static WeaponDefinition projectile(WeaponDefinition.Kind kind){
        return kind==null?GRENADE:projectileByIndex(kind.ordinal());
    }
    private WeaponCatalog(){}
}
