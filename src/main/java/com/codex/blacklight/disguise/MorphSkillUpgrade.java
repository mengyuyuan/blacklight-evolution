package com.codex.blacklight.disguise;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import com.codex.blacklight.registry.ModAttachments;

/** Map obsolete autonomous behaviors to the player's corresponding action without recapturing the mob. */
final class MorphSkillUpgrade {
    private MorphSkillUpgrade() {}

    static MorphProfile profile(String type, MorphProfile old) {
        if (!type.startsWith("blacklight:") || old.skills().isEmpty()) return old;
        var directed=MorphIntrinsicSkills.skillFor(type);
        List<CapturedSkill> next=new ArrayList<>();
        boolean found=false;
        for (var skill:old.skills()) {
            if (directed!=null && (skill.skillId().equals(directed.skillId())
                    || skill.skillId().equals("goal:FireTeamGoal")
                    || (type.equals("blacklight:recon_uav") && skill.skillId().equals("preset:phantom_swoop")))) {
                if (!found) next.add(directed.withKey(skill.boundKeyCode()));
                found=true;
            } else if (skill.kind()!=CapturedSkill.SkillKind.AI_GOAL ||
                    !(skill.meta().startsWith("com.codex.blacklight.") || skill.skillId().equals("goal:GuardPostGoal")
                            || skill.skillId().equals("goal:BossGoal"))) {
                next.add(skill);
            }
        }
        if (!found && directed!=null && next.size()<MorphProfile.MAX_SKILLS) {
            boolean available=old.skills().stream().anyMatch(s->s.boundKeyCode()!=0)
                    && next.stream().noneMatch(s->s.boundKeyCode()==MorphKeyPool.MOUSE_RIGHT);
            next.add(Math.min(1,next.size()),directed.withKey(available?MorphKeyPool.MOUSE_RIGHT:0));
        }
        if (next.isEmpty() || next.equals(old.skills())) return old;
        return new MorphProfile(old.stats(),next,old.favorite());
    }

    private static DisguiseIdentity migrate(DisguiseIdentity entry) {
        if (entry==null || !entry.valid() || entry.isPlayerDisguise()) return entry;
        var upgraded=profile(entry.type(),entry.profile());
        return upgraded==entry.profile()?entry:new DisguiseIdentity(entry.type(),entry.family(),entry.appearance(),upgraded).compact();
    }

    static void refresh(ServerPlayer player) {
        var library=ModAttachments.getData(player, ModAttachments.DISGUISE_LIBRARY);
        var active=ModAttachments.getData(player, ModAttachments.DISGUISE_IDENTITY);
        var updated=library;
        for (var entry:library.identities()) {
            var next=migrate(entry);
            if (entry!=next) updated=updated.replaceMatching(next);
        }
        if (updated!=library) ModAttachments.setData(player, ModAttachments.DISGUISE_LIBRARY, updated);
        var next=migrate(active);
        if (next!=active) ModAttachments.setData(player, ModAttachments.DISGUISE_IDENTITY, next);
    }
}
