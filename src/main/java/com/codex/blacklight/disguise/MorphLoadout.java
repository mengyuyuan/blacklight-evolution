package com.codex.blacklight.disguise;

import com.codex.blacklight.infection.TissueCore;
import java.util.ArrayList;
import java.util.List;

/**
 * Persist a stable organ code, never a client-provided skill or a seventh key.
 * The six captured species skills and their bindings are left untouched.
 */
public final class MorphLoadout {
    static final String KEY="OrganSlot";
    public static final int CYCLE=3;
    private record View(DisguiseIdentity form,List<CapturedSkill> skills) {}
    // Client HUD and input often request the same immutable identity many times within a frame.
    private static final ThreadLocal<View> LAST=new ThreadLocal<>();
    private MorphLoadout() {}

    private static int slot(DisguiseIdentity form) {
        var skills=form.profile().skills();
        for(int i=0;i<skills.size();i++)if(skills.get(i).skillId().startsWith("organ:"))return i;
        return skills.size()==MorphProfile.MAX_SKILLS?1:-1;
    }
    private static MorphOrgans.Ability selected(DisguiseIdentity form) {
        var code=form.appearance().getByte(KEY)&255;
        var core=MorphGrafts.choice(code);
        return core!=null && MorphGrafts.has(form,core)?MorphOrgans.ability(core):null;
    }

    static List<CapturedSkill> active(DisguiseIdentity form) {
        var base=form.profile().skills();
        if(form.appearance()==null || !form.appearance().contains(KEY,1))return base;
        var cached=LAST.get();
        if(cached!=null && cached.form==form)return cached.skills;
        int slot=slot(form);
        var selected=selected(form);
        if(slot<0 || selected==null)return base;
        var result=new ArrayList<>(base);
        var original=base.get(slot);
        for(int i=0;i<base.size();i++)if(i!=slot && base.get(i).skillId().equals(selected.id())){
            result.set(i,original.withKey(base.get(i).boundKeyCode()));
            break;
        }
        result.set(slot,selected.skill(original.boundKeyCode()));
        var view=new View(form,List.copyOf(result));
        LAST.set(view);
        return view.skills;
    }

    private static List<MorphOrgans.Ability> choices(DisguiseIdentity form) {
        int slot=slot(form);
        if(slot<0 || !form.profile().stats().nativeInfected() || !MorphGrafts.eligible(form.appearance()))return List.of();
        var cores=MorphGrafts.grafts(form.appearance());
        TissueCore nativeCore=MorphGrafts.nativeCore(form.appearance());
        if(nativeCore!=null)cores.add(nativeCore);
        var result=new ArrayList<MorphOrgans.Ability>();
        var base=form.profile().skills().get(slot).skillId();
        for(var core:cores) {
            var ability=MorphOrgans.ability(core);
            if(ability!=null && !ability.id().equals(base))result.add(ability);
        }
        return result;
    }

    public static int cycleSlot(DisguiseIdentity form) {
        int slot=slot(form);
        return slot>=0 && !choices(form).isEmpty()?slot:-1;
    }
    private static MorphOrgans.Ability next(DisguiseIdentity form, List<MorphOrgans.Ability> options) {
        var current=selected(form);
        int index=(current==null?-1:options.indexOf(current))+1;
        return index>=options.size()?null:options.get(index);
    }
    public static String nextName(DisguiseIdentity form) {
        var options=choices(form);
        if(options.isEmpty())return "";
        var ability=next(form,options);
        return ability==null ? MorphOrgans.skillName(form.profile().skills().get(slot(form)))
                : net.minecraft.locale.Language.getInstance().getOrDefault(ability.translation, ability.name);
    }
    static DisguiseIdentity cycle(DisguiseIdentity form) {
        var options=choices(form);
        return options.isEmpty()?form:choose(form,next(form,options));
    }
    private static DisguiseIdentity choose(DisguiseIdentity form,MorphOrgans.Ability choice) {
        var tag=form.appearance().copy();
        if(choice==null)tag.remove(KEY);
        else tag.putByte(KEY,(byte)MorphGrafts.code(choice.core));
        return new DisguiseIdentity(form.type(),form.family(),tag,form.profile()).compact();
    }
    static DisguiseIdentity retain(DisguiseIdentity old,DisguiseIdentity updated) {
        if(!old.appearance().contains(KEY,1) || slot(updated)<0)return updated;
        var selection=selected(old);
        return selection!=null && MorphGrafts.has(updated,selection.core)?choose(updated,selection):updated;
    }
}
