package com.codex.blacklight.combat;

import com.codex.blacklight.power.PowerForm;
import net.minecraft.world.phys.Vec3;
import java.util.List;

/** Pure contact model. Distances are in blocks, velocity in blocks per game tick.
 * Only controls existing contact sounds. Never participates in a damage decision. */
public final class ContactResponse {
    private ContactResponse() {}

    public enum Surface {
        STONE("stone",1), WOOD("wood",.95), METAL("metal",1.04), GLASS("glass",.82),
        EARTH("earth",.84), SOFT("soft",.67), BONE("bone",.94), FLESH("flesh",.96), CUSTOM("",1);
        final String key;
        final double transmission;
        Surface(String key,double transmission){this.key=key;this.transmission=transmission;}
        boolean canSkid(){return this==STONE||this==WOOD||this==METAL||this==GLASS;}
    }
    // The stock and contextual SoundType use the same hit events for related blocks.
    // Providers with a custom impact retain their actual hit sound.
    public static Surface material(String key) {
        return switch(key) {
            case "block.wood.hit","block.bamboo.hit","block.bamboo_wood.hit","block.nether_wood.hit",
                 "block.cherry_wood.hit","block.stem.hit","block.ladder.hit","block.scaffolding.hit",
                 "block.hanging_sign.hit","block.bamboo_wood_hanging_sign.hit","block.nether_wood_hanging_sign.hit",
                 "block.cherry_wood_hanging_sign.hit","block.bookshelf.hit","block.chiseled_bookshelf.hit" -> Surface.WOOD;
            case "block.metal.hit","block.anvil.hit","block.chain.hit","block.lantern.hit","block.copper.hit",
                 "block.copper_grate.hit","block.netherite_block.hit","block.lodestone.hit","block.heavy_core.hit",
                 "block.gilded_blackstone.hit","block.bell.hit" -> Surface.METAL;
            case "block.glass.hit","block.amethyst_block.hit","block.amethyst_cluster.hit",
                 "block.small_amethyst_bud.hit","block.medium_amethyst_bud.hit","block.large_amethyst_bud.hit",
                 "block.decorated_pot.hit","block.decorated_pot_shatter.hit" -> Surface.GLASS;
            case "block.grass.hit","block.gravel.hit","block.sand.hit","block.mud.hit","block.muddy_mangrove_roots.hit",
                 "block.rooted_dirt.hit","block.nylium.hit","block.soul_sand.hit","block.soul_soil.hit",
                 "block.hanging_roots.hit","block.crop.hit","block.nether_sprouts.hit","block.suspicious_sand.hit",
                 "block.suspicious_gravel.hit","block.sweet_berry_bush.hit","block.azalea.hit" -> Surface.EARTH;
            case "block.wool.hit","block.snow.hit","block.powder_snow.hit","block.moss.hit","block.moss_carpet.hit",
                 "block.wet_grass.hit","block.spore_blossom.hit","block.mangrove_roots.hit","block.vine.hit",
                 "block.azalea_leaves.hit","block.flowering_azalea.hit","block.cherry_leaves.hit",
                 "block.nether_wart_block.hit","block.hay_block.hit","block.sponge.hit","block.wet_sponge.hit" -> Surface.SOFT;
            case "block.bone_block.hit" -> Surface.BONE;
            case "block.stone.hit","block.deepslate.hit","block.deepslate_bricks.hit","block.deepslate_tiles.hit",
                 "block.polished_deepslate.hit","block.basalt.hit","block.nether_bricks.hit","block.netherrack.hit",
                 "block.nether_ore.hit","block.nether_gold_ore.hit","block.calcite.hit","block.tuff.hit",
                 "block.tuff_bricks.hit","block.polished_tuff.hit","block.dripstone_block.hit","block.pointed_dripstone.hit",
                 "block.mud_bricks.hit","block.packed_mud.hit","block.froglight.hit","block.coral_block.hit",
                 "block.ancient_debris.hit","block.shroomlight.hit" -> Surface.STONE;
            default -> Surface.CUSTOM;
        };
    }

    public static final List<String> SOLIDS=List.of("stone","wood","metal","glass","earth","soft","bone");
    public static final List<String> GLANCING=List.of("scrape_stone","scrape_wood","scrape_metal","scrape_glass");
    record Response(String key, float gain, float pitch) {}
    static String tool(PowerForm form) {
        return switch(form){
            case BLADE,CLAWS,WHIPFIST,MUSCLE_MASS,HAMMERFISTS,TENDRILS,BACKSPINES -> form.id();
            default -> "none";
        };
    }
    static double bound(double v,double lo,double hi){return Double.isFinite(v)?Math.max(lo,Math.min(hi,v)):lo;}
    static double mass(String tool){
        return switch(tool){
            case "hammerfists" -> 2.45;
            case "muscle_mass" -> 1.74;
            case "blade" -> 1.18;
            case "tendrils" -> .96;
            case "claws" -> .88;
            case "whipfist" -> .62;
            case "backspines" -> .50;
            case "round" -> .32;
            default -> .8;
        };
    }
    static boolean edge(String tool) {
        return switch(tool){
            case "blade","claws","backspines","whipfist","round" -> true;
            default -> false;
        };
    }
    static float bodyGain(Vec3 travel,Vec3 normal,double charge){
        // Mesh contacts supply the movement of the striking edge and the skin normal.
        // A quiet glancing cut should not carry the same body as a full perpendicular hit.
        double speed=travel.length();
        double facing=speed<1.e-6||normal.lengthSqr()<1.e-6?1:
                Math.abs(travel.dot(normal))/(speed*normal.length());
        double motion=speed<1.e-6?1:bound(.87+.17*speed,.88,1.09);
        return (float)bound(motion*(.74+.26*bound(facing,0,1))*(1+.14*bound(charge,0,1)),.68,1.21);
    }
    static double materialRate(Surface type,double vanillaRate) {
        // Stock sounds reuse one sample at very different playback rates (iron = 1.5).
        // Our dedicated material recordings already contain the correct resonances.
        // Keep a little block-to-block variation without shrinking the metal plate.
        if(type==Surface.CUSTOM)return vanillaRate;
        return bound(1+.08*(vanillaRate-1),.96,1.045);
    }
    static Response block(String tool, Surface surface, Vec3 velocity, Vec3 normal,
                          double effort, double gain, double pitch, boolean slam) {
        if(!Double.isFinite(velocity.lengthSqr()+normal.lengthSqr()+gain+pitch+effort)
                ||gain<=0||pitch<=0||normal.lengthSqr()<.01||velocity.lengthSqr()<1.e-8)return null;
        double speed=velocity.length();
        double incidence=-velocity.dot(normal)/(speed*normal.length());
        if(incidence<-.085)return null; // moving away from this face
        incidence=bound(incidence,0,1);
        boolean slide=!slam&&incidence<.38&&surface.canSkid();
        double v=bound(speed,.08,1.9);
        double e=.5*mass(tool)*v*v*bound(effort,.15,3);
        double normalEnergy=e*incidence*incidence;
        double friction=Math.max(0,e-normalEnergy)*(slide?.35:.09);
        double impulse=Math.sqrt(normalEnergy+friction);
        double level=(.19+.94*impulse/(.54+impulse))*surface.transmission;
        // Full-force hits excite lower modes. A lateral scrape changes recording, not only pitch.
        double rate=bound(pitch,.62,1.42)*(1.065-.12*impulse/(.6+impulse)+(slide?.035:0));
        String id;
        if(surface==Surface.CUSTOM)id="";
        else if(slide)id="weapon."+(edge(tool)?"edge":"blunt")+".scrape_"+surface.key;
        else if(slam&&surface==Surface.STONE&&!tool.equals("round"))id="weapon."+tool+".ground";
        else id="weapon."+tool+"."+surface.key;
        return new Response(id,(float)bound(level*gain,0,1.18),(float)bound(rate,.66,1.45));
    }
}
