package com.codex.blacklight.power;

import com.codex.blacklight.infection.EvolutionGain;
import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.state.GrowthProgress;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;

/** Player projection of the shared meal ledger. The attachment is authoritative.
 * CombatScale converts health and healing from base units exactly once. */
public final class PlayerInheritance {
    private PlayerInheritance(){}

    /** Some gains are below 0.001 per meal. Compare exactly, keeping the same modifier
     * identity across refreshes. The ordinary combat rounding tolerance is too coarse here. */
    static final class Projection {
        private final ResourceLocation key;
        Projection(String name){key=ResourceLocation.fromNamespaceAndPath("blacklight",name);}
        void apply(AttributeInstance attribute,double amount,AttributeModifier.Operation operation){
            CombatScale.exactModifier(attribute,key,amount,operation);
        }
    }
    private static final Projection HEALTH=new Projection("inherited_health");
    private static final Projection ATTACK=new Projection("inherited_attack");
    private static final Projection ARMOR=new Projection("inherited_armor");
    private static final Projection TOUGHNESS=new Projection("inherited_toughness");
    private static final Projection RESISTANCE=new Projection("inherited_resistance");
    private static final Projection REFLEX=new Projection("inherited_reflex");

    public static EvolutionGain gain(ServerPlayer player){return gain((Player)player);}
    public static EvolutionGain gain(Player player){
        return ModAttachments.peekData(player,ModAttachments.GROWTH,GrowthProgress.EMPTY).inheritance();
    }
    static void apply(ServerPlayer p,EvolutionGain gain){
        var add=AttributeModifier.Operation.ADD_VALUE;
        HEALTH.apply(p.getAttribute(Attributes.MAX_HEALTH),gain.totalHealth(),add);
        ATTACK.apply(p.getAttribute(Attributes.ATTACK_DAMAGE),gain.totalAttack(),add);
        ARMOR.apply(p.getAttribute(Attributes.ARMOR),gain.totalArmor(),add);
        TOUGHNESS.apply(p.getAttribute(Attributes.ARMOR_TOUGHNESS),gain.toughness(),add);
        RESISTANCE.apply(p.getAttribute(Attributes.KNOCKBACK_RESISTANCE),gain.traits().resistanceBonus(),add);
        REFLEX.apply(p.getAttribute(Attributes.ATTACK_SPEED),gain.traits().reflexBonus(),
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    }

    /** Authored moves supply their own base instead of reading ATTACK_DAMAGE.
     * Never add this again to the final damage event or vanilla attacks. */
    public static float attackBonus(Player p){
        return PrototypeMetabolism.active(p)?(float)Math.min(Float.MAX_VALUE,gain(p).totalAttack()):0;
    }
    /** Only post-contact frames may be shortened. A hit and its active frames are never skipped. */
    public static int response(Player player,int contactEnd,int normal) {
        if (normal<=contactEnd || !PrototypeMetabolism.active(player)) return normal;
        return accelerate(contactEnd,normal,gain(player).traits().reflexBonus());
    }
    static int accelerate(int contactEnd,int normal,double bonus) {
        if (normal<=contactEnd || !(bonus>0)) return normal;
        return contactEnd+Math.max(1,(int)Math.round((normal-contactEnd)/(1+bonus)));
    }
    public static int flinch(ServerPlayer player,int ticks) {
        return !PrototypeMetabolism.active(player) ? ticks :
                accelerate(0,ticks,gain(player).traits().resistanceBonus());
    }
    static double agility(Player p){return gain(p).traits().speedBonus();}
    static double burst(Player p){return gain(p).traits().burstBonus();}
    public static double perception(Player p){
        return PrototypeMetabolism.active(p)?gain(p).traits().perceptionBonus():0;
    }
    /** Better assimilation converts more of a future meal to healing and overflow.
     * Neither the donor snapshot nor the EP and organ rewards depend on this multiplier. */
    static float assimilatedHealing(ServerPlayer p,float raw){
        return (float)Math.min(Float.MAX_VALUE,raw*(1+gain(p).traits().potentialBonus()));
    }
    static float saturation(ServerPlayer p){
        return (float)Math.min(20,.6*(1+gain(p).traits().metabolismBonus()));
    }
    /** Called once per second by the existing growth tick. */
    static void regenerate(ServerPlayer p){
        if(!p.isAlive()||p.isSpectator()||p.getHealth()>=p.getMaxHealth()||BiomassSystem.active(p))return;
        double recovery=gain(p).totalRegen();
        if(recovery>0)p.heal((float)Math.min(recovery,p.getMaxHealth()));
    }
}
