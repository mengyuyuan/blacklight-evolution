package com.codex.blacklight.infection;

import com.codex.blacklight.entity.BlacklightInfectedHost;
import com.codex.blacklight.mixin.LivingDeathAccess;
import com.codex.blacklight.power.CombatScale;
import com.codex.blacklight.registry.ModAttachments;
import java.lang.ref.WeakReference;
import java.util.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;

/** Death events are only candidates. Observe again after the full hurt/die override
 * has returned; a cancelled death, restored HP, source cure/unload or conversion
 * cannot pay a meal. The bounded queue holds weak entities and value data only. */
@EventBusSubscriber(modid="blacklight")
public final class NativeTissueMeals {
    private static final int LIMIT=512;
    private static final String PAID="BlacklightTissueMealSettled";
    private static final class Candidate {
        final UUID victim;
        final WeakReference<Mob> prey,actor;
        final int meal;
        final EvolutionGain gain;
        boolean eaten;
        Candidate(Mob prey,Mob actor,int meal){
            this.victim=prey.getUUID();
            this.prey=new WeakReference<>(prey);
            this.actor=new WeakReference<>(actor);
            this.meal=meal;
            this.gain=EvolutionLedger.quote(prey);
        }
    }
    private static final ArrayDeque<Candidate> PENDING=new ArrayDeque<>();
    private static final Map<UUID,Candidate> QUEUED=new HashMap<>();
    private NativeTissueMeals(){}
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void death(LivingDeathEvent event){
        if(event.isCanceled()||!(event.getEntity() instanceof Mob prey)||!(prey.level() instanceof ServerLevel level)
                ||!level.getServer().isSameThread()||!(event.getSource().getEntity() instanceof Mob actor)
                ||actor==prey||!ModAttachments.available(actor)||!actor.isAlive()||actor.level()!=level
                ||!(actor instanceof BlacklightInfectedHost)&&!NativeInfection.active(actor)
                ||prey instanceof BlacklightInfectedHost||BlacklightInfectionSystem.isInfected(prey)
                ||prey.getPersistentData().getBoolean(PAID)||PENDING.size()>=LIMIT||QUEUED.containsKey(prey.getUUID()))return;
        // Converted hosts already own their nutrition logic in killedEntity. Record only
        // their receipt here. Preserved-native mobs eat once the death has been confirmed.
        int meal=0;
        if(!(actor instanceof BlacklightInfectedHost)){
            meal=TissueMetabolism.meal(CombatScale.originalMaximum(prey),NativeTissue.knownCore(actor));
            if(meal<=0)return;
        }
        var candidate=new Candidate(prey,actor,meal);
        QUEUED.put(candidate.victim,candidate);
        PENDING.addLast(candidate);
    }
    /** Called only by a converted host after its actual reserve or digestion queue changed. */
    public static void accepted(BlacklightInfectedHost eater,Mob victim){
        if(!(eater.level() instanceof ServerLevel level)||!level.getServer().isSameThread())return;
        var candidate=QUEUED.get(victim.getUUID());
        if(candidate!=null&&candidate.prey.get()==victim&&candidate.actor.get()==eater)candidate.eaten=true;
    }
    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent event){
        if(event.phase!=TickEvent.Phase.END)return;
        int count=Math.min(LIMIT,PENDING.size());
        for(int i=0;i<count;i++){
            var candidate=PENDING.removeFirst();
            QUEUED.remove(candidate.victim);
            var prey=candidate.prey.get();
            var actor=candidate.actor.get();
            if(prey==null||!ModAttachments.available(actor)||!actor.isAlive()||prey.level()!=actor.level()
                    ||prey.isAlive()||prey.getHealth()>0||prey.getKillCredit()!=actor
                    ||!((LivingDeathAccess)prey).blacklight$deathAccepted()||BlacklightInfectionSystem.isInfected(prey))continue;
            boolean paid=prey.getPersistentData().getBoolean(PAID);
            if(actor instanceof BlacklightInfectedHost){
                if(!candidate.eaten||!paid)continue;
            }else{
                if(paid||!NativeInfection.active(actor))continue;
                // Reserve this corpse before publication can re-enter a death callback.
                prey.getPersistentData().putBoolean(PAID,true);
                if(!NativeTissueDigestion.acceptMeal(actor,candidate.meal))continue;
            }
            EvolutionLedger.accept(actor,candidate.victim,candidate.gain);
        }
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event){PENDING.clear();QUEUED.clear();}
}
