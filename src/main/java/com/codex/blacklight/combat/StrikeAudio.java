package com.codex.blacklight.combat;

import com.codex.blacklight.power.PowerForm;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import java.util.WeakHashMap;

/** A surface receipt chooses one transient. Keep a second, quieter body only if spatially distinct. */
final class StrikeAudio {
    private StrikeAudio() {}
    private static final WeakHashMap<ServerPlayer, Echo> ECHOES = new WeakHashMap<>();

    static final class Echo {
        private long at = Long.MIN_VALUE;
        private Vec3 origin;
        private boolean secondary;
        boolean admit(long tick, Vec3 point, boolean primary) {
            if (primary || origin==null || tick<at || tick-at>4) {
                at=tick;
                origin=point;
                secondary=false;
                return true;
            }
            if (secondary || origin.distanceToSqr(point)<2.25) return false;
            secondary=true;
            return true;
        }
    }
    static boolean admit(ServerPlayer owner, Vec3 point, boolean primary) {
        return owner==null || ECHOES.computeIfAbsent(owner,ignore->new Echo())
                .admit(owner.level().getGameTime(),point,primary);
    }
    static boolean cutting(WeaponCutContact.Report contact) {
        if (contact==null || contact.contacts().isEmpty()) return false;
        if (contact.kind()==WeaponCutContact.Kind.PUNCTURE) return true;
        if (contact.kind()!=WeaponCutContact.Kind.SLICE) return false;
        for(var c:contact.contacts()) if (c.travel().lengthSqr()>.0009) return true;
        return false;
    }
    /** A claw palm or the flat of a blade cannot play the wet edge. */
    static PowerForm bank(PowerForm form, WeaponCutContact.Report contact) {
        if ((form==PowerForm.CLAWS || form==PowerForm.BLADE) && contact!=null && !cutting(contact))
            return PowerForm.NONE;
        return form;
    }
    /** One body layer per primary weapon hit. Keep the edge finisher when available. */
    static String weightAccent(PowerForm bank, WeaponCutContact.Report contact, boolean heavy, boolean finisher) {
        if (finisher) {
            var edge=finishingAccent(bank,contact);
            if (edge!=null) return edge;
        }
        return switch (bank) {
            case CLAWS, BLADE, WHIPFIST, TENDRILS -> heavy ? "consume.crush" : "consume.heart_slap";
            case HAMMERFISTS -> "consume.beat_crush";
            case MUSCLE_MASS -> heavy ? "consume.beat_crush" : "consume.beat_cross";
            case NONE -> heavy ? "consume.beat_cross" : "consume.beat_jab";
            default -> null;
        };
    }
    static String finishingAccent(PowerForm form, WeaponCutContact.Report contact) {
        if (!cutting(contact)) return null;
        return switch (form) {
            case CLAWS -> "consume.claw_shear";
            case BLADE -> "consume.blade_split";
            case WHIPFIST -> contact.kind()==WeaponCutContact.Kind.PUNCTURE ? "consume.lash_bite" : "consume.hook_rend";
            default -> null;
        };
    }
}
