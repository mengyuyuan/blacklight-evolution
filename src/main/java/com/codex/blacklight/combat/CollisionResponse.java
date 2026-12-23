package com.codex.blacklight.combat;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Passive surfaces. Only normal speed feeds damage. Tangential motion continues along the face. */
enum CollisionResponse {
    SOLID(.12, .17, .63, 1, 4), PADDED(.04, .06, .38, .34, 1),
    SPRING(.77, 1.42, .84, .12, 0), BRITTLE(.09, .15, .56, .84, 5),
    TIMBER(.16, .24, .59, .79, 3);

    private final double elasticity, maxBounce, slide, trauma;
    private final int chips;
    CollisionResponse(double elasticity, double maxBounce, double slide, double trauma, int chips) {
        this.elasticity=elasticity;
        this.maxBounce=maxBounce;
        this.slide=slide;
        this.trauma=trauma;
        this.chips=chips;
    }

    static CollisionResponse surface(BlockState state, SoundType sound) {
        if (state.is(Blocks.SLIME_BLOCK)) return SPRING;
        if (state.is(Blocks.HONEY_BLOCK) || state.is(Blocks.HAY_BLOCK)
                || sound==SoundType.WOOL || sound==SoundType.SNOW || sound==SoundType.MOSS) return PADDED;
        if (sound==SoundType.GLASS) return BRITTLE;
        if (sound==SoundType.WOOD || sound==SoundType.BAMBOO_WOOD) return TIMBER;
        return SOLID;
    }

    Vec3 rebound(Vec3 incoming, Vec3 normal) {
        double into = Math.max(0, -incoming.dot(normal));
        return incoming.add(normal.scale(into)).scale(slide)
                .add(normal.scale(Math.min(maxBounce, into * elasticity))).add(0,-.06,0);
    }

    float severity(double speed) {
        return (float)Math.min(1, (.18 + speed * speed * .54) * trauma);
    }
    int debris(double speed) { return (int)Math.round(chips * (.25 + .75 * severity(speed))); }
    float damage(double speed) { return (float)(Math.min(.90, .18 + .48 * speed) * trauma); }

    // Transfer a bounded component of the attacker's motion without overriding a scripted launcher.
    static Vec3 launch(Vec3 forward, double speed, double lift, Vec3 actorMotion,
                       double vertical, boolean blunt, boolean tethered) {
        double drive = Math.max(-.25, Math.min(.90, actorMotion.dot(forward)));
        double along = speed * (1 + drive * .22 + (blunt ? .085 : tethered ? -.15 : 0));
        double side = Math.max(-.32, Math.min(.32, actorMotion.x * forward.z - actorMotion.z * forward.x));
        double lateral = speed * side * (blunt ? .28 : .48);
        return new Vec3(forward.x * along + lateral * forward.z,
                Math.max(vertical, lift * (blunt ? 1.14 : tethered ? 1.22 : 1)),
                forward.z * along - lateral * forward.x);
    }
}
