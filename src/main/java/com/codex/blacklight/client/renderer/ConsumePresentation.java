package com.codex.blacklight.client.renderer;

import net.minecraft.world.phys.Vec3;

/** Shared, presentation-only envelopes for the contact and absorption passes. */
final class ConsumePresentation {
    private ConsumePresentation() {}

    private static double ease(double value) {
        double t=Math.max(0, Math.min(1, value));
        return t*t*(3-2*t);
    }

    // s runs from performer to receiver. The bulge travels the other way,
    // on the same return clock as the dissolving receiver and its sound.
    static double transfer(double s,double flow) {
        double wave=1.12-1.40*flow;
        double crest=1-ease(Math.abs(s-wave)/.30);
        double release=ease((flow-.16-.60*(1-s))/.24);
        return (1+.49*crest*ease(flow/.08))*(1-.64*release);
    }

    // A shorter second contraction follows the main bolus. At rest both are dark.
    static double bolus(double s,double flow) {
        double p=1.06-1.34*flow;
        double head=1-ease(Math.abs(s-p)/.18);
        double tail=1-ease(Math.abs(s-p-.24)/.095);
        return (head+.47*tail)*ease(flow/.075)*ease((1-flow)/.14);
    }

    static double bridgeScale(double elapsed,double s,double flow) {
        return ease(elapsed/.075)*(1-flow)*transfer(s,flow);
    }

    static double detail(double distance) {
        return 1-ease((distance-12)/16);
    }

    static double lens(double distance) {
        return .25+.75*ease((distance-.18)/.52);
    }

    // Contact is reported in world space at the simulation tick. The caller's
    // pose stack already includes the interpolated body origin and carry offset.
    static Vec3 localSocket(Vec3 contact,Vec3 tickOrigin) {
        return contact.subtract(tickOrigin);
    }

    record FloorBeat(Vec3 position,float gain,float pitch) {}

    static FloorBeat floorBeat(Vec3 floor, boolean mounted, int ordinal, boolean heavy) {
        if(floor==null)return null;
        if(!mounted)return new FloorBeat(floor,heavy?1.28F:1.12F,heavy?.79F:.89F);
        int beat=Math.max(0,Math.min(2,ordinal));
        return new FloorBeat(floor,(heavy?.68F:.54F)+.16F*beat,(heavy?.79F:.87F)-.07F*beat);
    }
}
