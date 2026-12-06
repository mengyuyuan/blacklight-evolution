package com.codex.blacklight.infection;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.power.CombatScale;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.*;
import net.neoforged.neoforge.common.ModConfigSpec;

/** A distinct super-elite tier; inherited age and organ growth continue normally. */
public final class EvolvedBalance {
    public record Rules(double health,double attack,double armor,double toughness,double speed,double knockback,double hitFraction,double metamorphosisChance,double infiniteGrowthScaleMultiplier,boolean colossusTrampleBlocks){
        public Rules(double health,double attack,double armor,double toughness,double speed,double knockback,double hitFraction){this(health,attack,armor,toughness,speed,knockback,hitFraction,.50,1.0,true);}
        public Rules(double health,double attack,double armor,double toughness,double speed,double knockback,double hitFraction,double metamorphosisChance){this(health,attack,armor,toughness,speed,knockback,hitFraction,metamorphosisChance,1.0,true);}
        public Rules(double health,double attack,double armor,double toughness,double speed,double knockback,double hitFraction,double metamorphosisChance,double infiniteGrowthScaleMultiplier){this(health,attack,armor,toughness,speed,knockback,hitFraction,metamorphosisChance,infiniteGrowthScaleMultiplier,true);}
        public static final Rules DEFAULT=new Rules(6,5,6,4,1.25,.4,.30,.50,1.0,true);
    }
    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.DoubleValue HEALTH,ATTACK,ARMOR,TOUGHNESS,SPEED,KNOCKBACK,HIT_FRACTION,METAMORPHOSIS_CHANCE,INFINITE_GROWTH_SCALE_MULTIPLIER;
    private static final ModConfigSpec.BooleanValue COLOSSUS_TRAMPLE_BLOCKS;
    static{
        var b=new ModConfigSpec.Builder();
        HEALTH=b.comment("Multiplier on the fully grown/inherited host maximum health.").defineInRange("healthMultiplier",6D,1,100);
        ATTACK=b.comment("Multiplier on the evolved's attack attribute, before player armor and blood units.").defineInRange("attackMultiplier",5D,1,100);
        ARMOR=b.defineInRange("additionalArmor",6D,0,30);TOUGHNESS=b.defineInRange("additionalArmorToughness",4D,0,30);
        SPEED=b.defineInRange("movementMultiplier",1.25D,.5,3);KNOCKBACK=b.defineInRange("additionalKnockbackResistance",.4D,0,1);
        HIT_FRACTION=b.comment("Per-contact damage ceiling as a fraction of an infected player's maximum health, before defenses. Does not force damage upward.").defineInRange("maximumPlayerHealthFractionPerHit",.30D,.05,1);
        METAMORPHOSIS_CHANCE=b.comment("Probability (0.0 to 1.0) that a naturally eligible infected host metamorphoses into a humanoid Evolved instead of locking into an uncapped infinite-evolution Chimera lineage. 0.5 = 50/50 split; 0.0 = always stay Chimera; 1.0 = always transform into Evolved.").defineInRange("evolvedMetamorphosisChance",0.5D,0D,1D);
        INFINITE_GROWTH_SCALE_MULTIPLIER=b.comment("Global multiplier applied to uncapped infinite-evolution body growth above 1.0x (both native infected mobs and non-Evolved InfectedHosts). Default 1.0 grows standard ~2-block mobs to ~35-42 blocks tall by 300 Minecraft days at baseline.").defineInRange("infiniteGrowthScaleMultiplier",1.0D,0.1D,10.0D);
        COLOSSUS_TRAMPLE_BLOCKS=b.comment("When true (and gamerule mobGriefing is enabled), giant 6x+ Titans trample leaves, logs, fences, glass, crops, and other fragile obstacles in their stride.").define("colossusTrampleBlocks",true);
        SPEC=b.build();
    }
    public static final double PLAYER_DETECTION=96, PURSUIT_RANGE=128;
    private EvolvedBalance(){}
    public static Rules rules(){return SPEC.isLoaded()?new Rules(HEALTH.get(),ATTACK.get(),ARMOR.get(),TOUGHNESS.get(),SPEED.get(),KNOCKBACK.get(),HIT_FRACTION.get(),METAMORPHOSIS_CHANCE.get(),INFINITE_GROWTH_SCALE_MULTIPLIER.get(),COLOSSUS_TRAMPLE_BLOCKS.get()):Rules.DEFAULT;}
    public static double metamorphosisChance(){return SPEC.isLoaded()?METAMORPHOSIS_CHANCE.get():Rules.DEFAULT.metamorphosisChance();}
    public static double infiniteGrowthScaleMultiplier(){return SPEC.isLoaded()?INFINITE_GROWTH_SCALE_MULTIPLIER.get():Rules.DEFAULT.infiniteGrowthScaleMultiplier();}
    public static boolean colossusTrampleBlocks(){return SPEC.isLoaded()?COLOSSUS_TRAMPLE_BLOCKS.get():Rules.DEFAULT.colossusTrampleBlocks();}
    private static ResourceLocation id(String suffix){return ResourceLocation.fromNamespaceAndPath("blacklight","evolved_"+suffix);}
    public static void apply(BlacklightInfectedHost host){
        boolean active=host.isEvolved();var r=rules();
        var kind=host.evolvedArchetype();
        CombatScale.modifier(host.getAttribute(Attributes.MAX_HEALTH),id("health"),active?r.health*kind.health-1:0,AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        CombatScale.modifier(host.getAttribute(Attributes.ATTACK_DAMAGE),id("attack"),active?r.attack*kind.attack-1:0,AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        CombatScale.modifier(host.getAttribute(Attributes.ARMOR),id("armor"),active?r.armor+kind.armor:0,AttributeModifier.Operation.ADD_VALUE);
        CombatScale.modifier(host.getAttribute(Attributes.ARMOR_TOUGHNESS),id("toughness"),active?r.toughness:0,AttributeModifier.Operation.ADD_VALUE);
        CombatScale.modifier(host.getAttribute(Attributes.MOVEMENT_SPEED),id("speed"),active?r.speed*kind.speed-1:0,AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        CombatScale.modifier(host.getAttribute(Attributes.KNOCKBACK_RESISTANCE),id("knockback"),active?r.knockback:0,AttributeModifier.Operation.ADD_VALUE);
        if(active)host.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(Math.max(PURSUIT_RANGE,host.getAttribute(Attributes.FOLLOW_RANGE).getBaseValue()));
    }
    public static float playerDamage(float incoming,float maximumHealth,float units,float difficulty,Rules rules){
        if(!Float.isFinite(incoming)||incoming<=0||maximumHealth<=0)return 0;
        return (float)Math.min(incoming,Math.max(10,maximumHealth*rules.hitFraction)*difficulty/Math.max(1,units));
    }
}
