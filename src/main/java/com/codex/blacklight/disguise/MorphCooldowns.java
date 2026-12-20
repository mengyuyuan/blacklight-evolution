package com.codex.blacklight.disguise;

import java.util.HashMap;

/** Skills may move slots on a form change. Key by the actual move, never by the input. */
final class MorphCooldowns {
    record Window(long readyAt,int duration) {
        boolean active(long now){return readyAt>now && readyAt-now<=duration;}
    }
    private record Key(CapturedSkill.SkillKind kind,String id,String origin){}
    private final HashMap<Key,Window> timers=new HashMap<>();

    private static Key key(DisguiseIdentity identity,CapturedSkill skill){
        // Generic attack adapters delegate to different species implementations.
        String origin=switch(skill.kind()){
            case AI_GOAL,ANIM_ACTION,RANGED_MOB -> MorphBodyManager.resolvedSpeciesType(identity);
            default -> "";
        };
        return new Key(skill.kind(),skill.skillId(),origin);
    }

    void start(DisguiseIdentity identity,CapturedSkill skill,long now,long until,int duration){
        timers.values().removeIf(w->!w.active(now));
        var window=new Window(until,duration);
        if(window.active(now))timers.put(key(identity,skill),window);
    }

    Window read(DisguiseIdentity identity,CapturedSkill skill,long now){
        var window=timers.get(key(identity,skill));
        return window!=null && window.active(now)?window:null;
    }
}
