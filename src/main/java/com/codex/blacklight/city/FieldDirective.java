package com.codex.blacklight.city;

import com.codex.blacklight.network.CityFrontView;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Mob;

/** A short-lived decision signed by two actual game entities. Only the server issues orders. */
record FieldDirective(UUID chief, UUID captain, String chiefName, String captainName, CityFrontView.Intent intent,
                      BlockPos goal, int followers, boolean acting, long until) {
    static FieldDirective issue(Mob chief, Mob captain, CityFrontView.Intent intent, BlockPos goal, int count,
                                long now) {
        boolean acting = chief instanceof com.codex.blacklight.entity.ChoirMind mind ? !mind.arbiter()
                : chief instanceof com.codex.blacklight.entity.MilitarySoldier officer &&
                officer.commandRole().defaultRank().ordinal()<com.codex.blacklight.military.MilitaryRank.LIEUTENANT.ordinal();
        return new FieldDirective(chief.getUUID(), captain.getUUID(), title(chief), title(captain),
                intent, goal.immutable(), count, acting, now + 65);
    }
    private static String title(Mob mob) {
        if (mob instanceof com.codex.blacklight.entity.MilitarySoldier s){
            var post=s.getPersistentData().getCompound(TheaterCommand.POSTING);
            if(post.hasUUID("army")&&post.contains("grade",3)){
                int n=post.getInt("grade");
                if(n>=0&&n<TheaterArmy.Grade.values().length)return TheaterArmy.Grade.values()[n].key(s.faction()==com.codex.blacklight.military.MilitaryFaction.BLACKWATCH);
            }
            return "role.blacklight." + s.commandRole().id();
        }
        return mob.getType().getDescriptionId();
    }
    CityFrontView.Chain view(UUID post,boolean infected) {
        return new CityFrontView.Chain(post,infected,chief,captain,followers,intent,goal,chiefName,captainName,acting);
    }
    CompoundTag save() {
        var t=new CompoundTag();t.putUUID("chief",chief);t.putUUID("captain",captain);t.putString("chiefName",chiefName);
        t.putString("captainName",captainName);t.putString("intent",intent.name());t.putLong("goal",goal.asLong());
        t.putInt("followers",followers);t.putBoolean("acting",acting);t.putLong("until",until);return t;
    }
    static FieldDirective load(CompoundTag t) {
        if(!t.hasUUID("chief")||!t.hasUUID("captain"))return null;
        return new FieldDirective(t.getUUID("chief"),t.getUUID("captain"),t.getString("chiefName"),t.getString("captainName"),
                CityFrontView.Intent.valueOf(t.getString("intent")),BlockPos.of(t.getLong("goal")),t.getInt("followers"),t.getBoolean("acting"),t.getLong("until"));
    }
}
