package com.codex.blacklight.power;

import com.codex.blacklight.registry.ModAttachments;
import com.codex.blacklight.combat.MultiplayerRules;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/** The server grants one parry on a deliberate raise. Animation and rebuild clocks cannot grant one. */
public final class ShieldGuard {
    private ShieldGuard() {}
    public static final int COOLDOWN = 16;
    public static final int FLANK_WINDOW = 4;
    public static final int FLASH = 6;
    public static final int WINDOW = HellerWeaponRules.PARRY_WINDOW_TICKS;
    public static final ShieldGuard.Timing EMPTY = new Timing(false,-1,0,-1);

    public record Timing(boolean single,long raised,long ready,ParryPulse.Contact pulse) {
        public Timing(boolean single,long raised,long ready,long success) {
            this(single,raised,ready,success<0?ParryPulse.Contact.EMPTY:new ParryPulse.Contact(success,0,0,false,false));
        }
        public long success(){return pulse.at();}
        public boolean allAround(long now){return open(now)&&now-raised<FLANK_WINDOW;}
        public boolean open(long now) {
            return !single && HellerWeaponRules.isPerfectParryWindow(now,raised);
        }
        public boolean flashed(long now) {
            return !single && success()>=0 && now>=success() && now-success()<FLASH;
        }
        public Timing raise(long now,boolean eligible) {
            if(!eligible || single || now<ready)return lower();
            return new Timing(false,now,now+COOLDOWN,-1);
        }
        public Timing lower() {return new Timing(single,-1,ready,-1);}
        public Timing swap() {return new Timing(!single,-1,ready,-1);}
        public Timing consume(long now) {
            return consume(new ParryPulse.Contact(now,0,0,false,false));
        }
        public Timing consume(ParryPulse.Contact contact) {
            return open(contact.at())?new Timing(false,-1,contact.at()+COOLDOWN,contact):this;
        }
    }

    private static Timing state(Player p) {return ModAttachments.getData(p, ModAttachments.UTILITY_STATE).guard();}
    public static boolean dual(Player p) {
        return !state(p).single() && ModAttachments.getData(p, ModAttachments.PLAYER_STATE).hasCombatSkill(CombatSkill.HELLER_SHIELD_PARRY);
    }
    public static boolean window(Player p) {
        return dual(p) && UtilityPowerSystem.shieldReady(p) && !p.isSpectator()
                && !ModAttachments.getData(p, ModAttachments.CONSUMING) && ModAttachments.getData(p, ModAttachments.GRAB_STAGE)==0
                && ModAttachments.getData(p, ModAttachments.WEAPON_VISUAL).spec()==null
                && state(p).open(p.level().getGameTime());
    }
    public static boolean accepts(Player p,boolean front) {
        return window(p)&&(front||state(p).allAround(p.level().getGameTime()));
    }
    public static boolean flash(Player p) {
        return dual(p) && UtilityPowerSystem.shieldReady(p) && state(p).flashed(p.level().getGameTime());
    }
    static boolean allowReturn(ServerPlayer defender,LivingEntity attacker) {
        return defender!=attacker && attacker.isAlive() && !attacker.isRemoved()
                && !MultiplayerRules.areAllies(defender,attacker)
                && (!(attacker instanceof Player player) || MultiplayerRules.canPvpDamage(defender,player));
    }
    // Only the exact counter source bypasses a second shield decision. Other defenses still run.
    private static final ThreadLocal<DamageSource> COUNTER = new ThreadLocal<>();
    static boolean counter(DamageSource source) { return COUNTER.get()==source; }
    static void respond(ServerPlayer defender,LivingEntity attacker,float amount) {
        var source=defender.damageSources().playerAttack(defender);
        var prev=COUNTER.get();
        COUNTER.set(source);
        try {attacker.hurt(source,amount);}
        finally {if(prev==null)COUNTER.remove();else COUNTER.set(prev);}
    }
}
