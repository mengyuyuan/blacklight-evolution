package com.codex.blacklight.city;

import com.codex.blacklight.firearms.WeaponCatalog;
import com.codex.blacklight.firearms.WeaponDefinition;
import com.codex.blacklight.military.MilitaryLoadoutProfile;
import com.codex.blacklight.military.vehicle.*;
import java.util.Arrays;
import java.util.BitSet;
import com.codex.blacklight.network.FormationBook;
import net.minecraft.nbt.CompoundTag;

/** Finite campaign issue. Counts are map-design values; damage and magazines come from this game's catalog. */
final class CorpsStores {
    enum Asset {
        RIFLE(null,null,0), APC("apc","autocannon",128), TANK("tank","tank_he",64), AIR_DEFENCE("apc","autocannon",32),
        HOWITZER("tank","tank_he",32), AIR_GROUP(null,"helicopter_30mm",16);
        final String chassis,weapon;
        final int roster;
        Asset(String chassis,String weapon,int roster){this.chassis=chassis;this.weapon=weapon;this.roster=roster;}
        WeaponDefinition profile(){return this==RIFLE?WeaponCatalog.RIFLE:VehicleWeaponDefinition.require(weapon).weapon();}
        int load(){
            if(this==RIFLE){var gun=MilitaryLoadoutProfile.forDuty(MilitaryLoadoutProfile.Duty.RIFLE).primary();return gun.magazine()+gun.reserve();}
            return this==AIR_GROUP?240:CATALOG.require(chassis).ammunitionCapacities().get(profile().ammoId());
        }
        String type(){return this==AIR_DEFENCE?"air_defence":this==HOWITZER?"howitzer":chassis;}
    }
    enum Extra {
        APC_ROCKET(Asset.APC,"vehicle_rocket",4),TANK_AP(Asset.TANK,"tank_ap",8),TANK_COAX(Asset.TANK,"coaxial_machine_gun",240),
        AIR_MISSILE(Asset.AIR_GROUP,"helicopter_hellfire",8),AIR_POD(Asset.AIR_GROUP,"helicopter_70mm",com.codex.blacklight.military.aircraft.HelicopterRapidMagazine.CAPACITY*2);
        final Asset asset;final WeaponDefinition gun;final int load;
        Extra(Asset asset,String id,int load){this.asset=asset;this.gun=VehicleWeaponDefinition.require(id).weapon();
            this.load=asset.chassis==null?load:CATALOG.require(asset.chassis).ammunitionCapacities().get(gun.ammoId());}
    }
    private static final VehicleCatalog CATALOG=VehicleCatalog.loadDefault();
    final int[] hulls=new int[Asset.values().length], rounds=new int[hulls.length];
    final int[] extras=new int[Extra.values().length];
    final BitSet serials=new BitSet();
    long spent;
    double carry;
    static CorpsStores issue(int personnel){
        return issue(personnel,personnel/512);}
    static CorpsStores issue(int personnel,int pools){
        var s=new CorpsStores();
        for(int b=0;b<pools;b++)for(int j=0;j<FormationBook.Kit.ofPackage(b).slots.size();j++){int id=b*8+j;s.serials.set(id);s.hulls[asset(id).ordinal()]++;}
        for(var k:Asset.values()){int i=k.ordinal();s.rounds[i]=k.load()*(k==Asset.RIFLE?personnel:s.hulls[i]);}
        for(var k:Extra.values())s.extras[k.ordinal()]=k.load*s.hulls[k.asset.ordinal()];
        return s;
    }
    /** Issue organic vehicles and non-rifle ordnance for one newly opened escalated battalion pool into this depot. */
    static void issuePool(CorpsStores s,int pool){
        for(int j=0;j<FormationBook.Kit.ofPackage(pool).slots.size();j++){
            int id=pool*8+j;
            if(s.serials.get(id))continue;
            s.serials.set(id);
            var k=asset(id);
            int idx=k.ordinal();
            s.hulls[idx]++;
            long nextRounds=(long)s.rounds[idx]+k.load();
            s.rounds[idx]=(int)Math.min(Integer.MAX_VALUE/2,nextRounds);
            for(var ex:Extra.values()){
                if(ex.asset==k){
                    long nextEx=(long)s.extras[ex.ordinal()]+ex.load;
                    s.extras[ex.ordinal()]=(int)Math.min(Integer.MAX_VALUE/2,nextEx);
                }
            }
        }
    }
    static Asset asset(int serial){return Asset.values()[1+FormationBook.Kit.ofPackage(serial/8).slots.get(serial%8).ordinal()];}
    static float maximum(Asset k){return (float)CATALOG.require(k.chassis).maxHealth();}
    int drawSerial(Asset k,int pack){
        int best=-1,distance=Integer.MAX_VALUE;
        for(int id=serials.nextSetBit(0);id>=0;id=serials.nextSetBit(id+1))if(asset(id)==k){
            int d=Math.abs(id/8-pack);if(d<distance){best=id;distance=d;if(d==0)break;}
        }
        if(best>=0)serials.clear(best);return best;
    }
    static void allocate(CorpsStores depot,TheaterArmy.Front front,int[] packs,boolean returning,FutianForce.Layout layout){
        allocate(depot,front,packs,returning,b->layout!=null&&b<layout.pools?layout.size(3,b):512);
    }
    static void allocate(CorpsStores depot,TheaterArmy.Front front,int[] packs,boolean returning,java.util.function.IntUnaryOperator poolStrength){
        for(int b=0;b<packs.length;b++){
            int pack=packs[b],size=FormationBook.Kit.ofPackage(pack).slots.size();
            int denom=Math.max(1,poolStrength.applyAsInt(b));
            int issued=(int)Math.min(size,(long)front.reinforcements[b]*size/denom);
            var from=returning?front.arms:depot;var to=returning?depot:front.arms;
            for(int j=returning?issued:0;j<(returning?size:issued);j++){
                int id=pack*8+j;if(!from.serials.get(id))continue;int type=asset(id).ordinal();
                from.serials.clear(id);to.serials.set(id);from.hulls[type]--;to.hulls[type]++;
            }
        }
    }
    void supply(CorpsStores front,int personnel){
        for(var k:Asset.values()){
            int i=k.ordinal(),count=k==Asset.RIFLE?personnel:front.hulls[i];
            int n=Math.min(rounds[i],Math.max(0,count*k.load()-front.rounds[i]));
            rounds[i]-=n;front.rounds[i]+=n;
        }
        for(var k:Extra.values()){int i=k.ordinal(),n=Math.min(extras[i],Math.max(0,front.hulls[k.asset.ordinal()]*k.load-front.extras[i]));
            extras[i]-=n;front.extras[i]+=n;}
    }
    void recover(CorpsStores front){
        serials.or(front.serials);front.serials.clear();
        for(int i=0;i<hulls.length;i++){hulls[i]+=front.hulls[i];front.hulls[i]=0;rounds[i]+=front.rounds[i];front.rounds[i]=0;}
        for(int i=0;i<extras.length;i++){extras[i]+=front.extras[i];front.extras[i]=0;}
        spent+=front.spent;front.spent=0;front.carry=0;
    }
    int fire(int tick,int infantry,int attackers,boolean air,boolean watch){
        double hp=carry;
        var soldiers=com.codex.blacklight.military.MilitaryCombatProfile.of(watch?com.codex.blacklight.military.MilitaryFaction.BLACKWATCH:
                com.codex.blacklight.military.MilitaryFaction.MILITARY,false);
        boolean hePresent=rounds[Asset.TANK.ordinal()]>0;
        for(var k:Asset.values()){
            if(k==Asset.AIR_DEFENCE&&!air)continue;
            int i=k.ordinal();var weapon=k.profile();
            // Count animation/cooldown opportunities in this 20-tick simulation window.
            int cooldown=weapon.cooldownTicks();
            int active=k==Asset.RIFLE?infantry:Math.min(infantry,hulls[i]);
            long possible;
            if(k==Asset.RIFLE){
                var plan=com.codex.blacklight.military.MilitaryFireControl.plan(weapon,soldiers);
                int burst=Math.ceilDiv(plan.fireTicks(),cooldown);
                long numerator=(long)active*burst*weapon.capacity(),period=(long)plan.cycleTicks()*weapon.capacity()+weapon.reloadTicks()*burst;
                possible=numerator*(tick+20L)/period-numerator*tick/period;
            }else possible=(long)active*((tick+20)/cooldown-tick/cooldown);
            int shots=(int)Math.min(rounds[i],possible);
            int group=attackers>=StrategicHorde.FRONTAGE?1+(int)weapon.radius()/2:1;
            hp+=shots*(k==Asset.RIFLE?soldiers.damage():weapon.damage())*group;rounds[i]-=shots;spent+=shots;
        }
        for(var k:Extra.values()){
            if(k==Extra.TANK_AP&&hePresent)continue;
            int i=k.ordinal(),active=Math.min(infantry,hulls[k.asset.ordinal()]),cd=k.gun.cooldownTicks();
            int shots=Math.min(extras[i],active*((tick+20)/cd-tick/cd));
            extras[i]-=shots;spent+=shots;hp+=shots*k.gun.damage()*(attackers>=StrategicHorde.FRONTAGE?1+(int)k.gun.radius()/2:1);
        }
        int kills=Math.min(attackers,(int)(hp/BlacklightCommonHealth.BASE));carry=kills==attackers?0:hp-kills*BlacklightCommonHealth.BASE;
        return kills;
    }
    int draw(Asset kind,int maximum){
        int i=kind.ordinal(),n=Math.min(maximum,rounds[i]);rounds[i]-=n;return n;
    }
    int ammunition(){return Arrays.stream(rounds).sum()+Arrays.stream(extras).sum();}
    boolean canFireGround(){for(var k:Asset.values())if(k!=Asset.AIR_DEFENCE&&rounds[k.ordinal()]>0&&(k==Asset.RIFLE||hulls[k.ordinal()]>0))return true;
        for(var k:Extra.values())if(hulls[k.asset.ordinal()]>0&&extras[k.ordinal()]>0)return true;return false;}
    int vehicles(){return Arrays.stream(hulls).sum();}
    CompoundTag save(){var n=new CompoundTag();n.putLongArray("serials",serials.toLongArray());n.putIntArray("hulls",hulls);n.putIntArray("ammo",rounds);n.putIntArray("extra",extras);n.putLong("spent",spent);n.putDouble("hp",carry);return n;}
    void read(CompoundTag n){var h=n.getIntArray("hulls");var a=n.getIntArray("ammo");
        if(h.length!=hulls.length||a.length!=rounds.length)throw new IllegalArgumentException("Invalid depot manifest");
        System.arraycopy(h,0,hulls,0,h.length);System.arraycopy(a,0,rounds,0,a.length);Arrays.fill(extras,0);
        serials.clear();serials.or(BitSet.valueOf(n.getLongArray("serials")));
        var ex=n.getIntArray("extra");if(ex.length==extras.length)System.arraycopy(ex,0,extras,0,ex.length);
        spent=n.getLong("spent");carry=n.getDouble("hp");}
}
