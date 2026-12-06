package com.codex.blacklight.infection;

import java.util.*;
import static com.codex.blacklight.infection.TissueMorphogenesis.*;

/** Procedural sculpted biomech anatomy (beveled exoskeleton plates, tapered blades,
 * curved scythe limbs, and incandescent crimson nerve seams) for cross-species grafts. */
public final class TissueChimeraSculpt {
    private static final V X = new V(1, 0, 0), Y = new V(0, 1, 0), Z = new V(0, 0, 1);
    private static final float[] ARMOR_UV = {.255F,.02F,.355F,.02F,.355F,.38F,.255F,.38F};
    private static final float[] TENDON_UV = {.135F,.02F,.225F,.02F,.225F,.38F,.135F,.38F};
    private static final float[] VEIN_UV = {.015F,.02F,.105F,.02F,.105F,.38F,.015F,.38F};
    private static final int OBSIDIAN = 0xff22202c;
    private static final int OBSIDIAN_PLATE = 0xff2d2a38;
    private static final int DARK_FLESH = 0xff5a121d;
    private static final int CRIMSON_VEIN = 0xffff2a42;
    private static final int PLASMA_CORE = 0xffffb858;
    private static final float[][] HEX = new float[6][2];
    static {
        for (int i = 0; i < 6; i++) {
            double a = i * Math.PI / 3.0;
            HEX[i][0] = (float) Math.cos(a);
            HEX[i][1] = (float) Math.sin(a);
        }
    }
    private TissueChimeraSculpt() {}

    static void buildWings(List<TissueChimera.Piece> out, String species, Box host, float donorSpan, float floor) {
        V centre = host.centre();
        float width = host.span(0), height = host.span(1), depth = host.span(2);
        float span = com.codex.blacklight.forge.WingMath.clamp(
                Math.max(Math.max(width * 2.1F, Math.max(height, depth) * 1.65F), donorSpan * .95F), 15F, 44F);
        float thick = com.codex.blacklight.forge.WingMath.clamp(span * .055F, .75F, 2.2F);

        for (int side : new int[]{-1, 1}) {
            int role = side < 0 ? 7 : 8;
            V socket = new V(centre.x() + side * width * .40F, host.low().y() + height * .16F, centre.z() + depth * .12F);
            V p0 = socket;
            V p1 = socket.add(new V(side * span * .28F, -span * .30F, span * .12F));
            V p2 = socket.add(new V(side * span * .64F, -span * .58F, span * .24F));
            V p3 = socket.add(new V(side * span * 1.08F, -span * .36F, span * .48F));

            // Articulated obsidian wing spar
            sculptChain(out, species, "wing_spar_" + side, role, socket,
                    new V[]{p0, p1, p2, p3},
                    new float[]{thick * 1.15F, thick * .92F, thick * .75F, .12F},
                    new float[]{thick * .95F, thick * .78F, thick * .62F, .10F},
                    OBSIDIAN_PLATE, -1, true, floor);

            // Molten-crimson nerve vein along leading wing spar
            V lift = new V(0F, -thick * .45F, -thick * .28F);
            sculptChain(out, species, "wing_vein_" + side, role, socket,
                    new V[]{p0.add(lift), p1.add(lift), p2.add(lift), p3},
                    new float[]{thick * .28F, thick * .24F, thick * .20F, .04F},
                    new float[]{thick * .28F, thick * .24F, thick * .20F, .04F},
                    CRIMSON_VEIN, -3, true, floor);

            // Wrist spur talon pointing forward-upward + crimson wrist collar
            V thumbTip = p2.add(new V(side * span * .14F, -span * .20F, -span * .18F));
            sculptBlade(out, species, "wing_talon_" + side, role, socket,
                    p2, p2.add(new V(side * span * .08F, -span * .12F, -span * .07F)), thumbTip,
                    thick * 1.25F, thick * .55F, floor);
            sculptRing(out, species, "wing_joint_" + side, role, socket, p2, p3.sub(p1), thick * 1.05F, thick * .36F, floor);

            // 12 broad overlapping swept obsidian feather-pinions aligned along the wing span
            V spanHint = p3.sub(p0);
            for (int f = 0; f < 12; f++) {
                float t = f / 11F;
                V root = f <= 3 ? lerp(p0, p1, (f + .5F) / 4.0F)
                        : f <= 7 ? lerp(p1, p2, (f - 3) / 4.2F)
                        : lerp(p2, p3, (f - 7) / 4.5F);
                float bladeLen = span * (.42F + .44F * (float) Math.sin(Math.PI * (.16F + .62F * t)));
                float dropY = bladeLen * (.32F + .10F * t);
                float archOut = .26F + .18F * t;
                V mid = root.add(new V(side * bladeLen * archOut, dropY * .40F, bladeLen * (.40F + .02F * t)));
                V tip = root.add(new V(side * bladeLen * (.46F + .30F * t), dropY, bladeLen * (.76F - .10F * t)));
                float bladeW = (span / 9.0F) * (2.15F - .22F * t);
                sculptBlade(out, species, "wing_feather_" + side + "_" + f, role, socket, root, mid, tip, bladeW, thick * .28F, floor, spanHint);
            }
            // Broad inner obsidian wing covert bridging humerus & elbow
            sculptBlade(out, species, "wing_covert_" + side, role, socket,
                    p0, lerp(p1, p2, .48F), p2.add(new V(-side * span * .04F, span * .34F, span * .32F)),
                    span * .32F, thick * .34F, floor, spanHint);

            // Shoulder rupture ring
            V rootIn = new V(centre.x() + side * width * .12F, socket.y() + height * .06F, centre.z());
            sculptChain(out, species, "wing_fusion", 0, socket,
                    new V[]{rootIn, socket},
                    new float[]{width * .12F, thick * 1.05F},
                    new float[]{depth * .12F, thick * .95F},
                    OBSIDIAN, -1, false, floor);
        }
    }

    static void buildArachnidLegs(List<TissueChimera.Piece> out, String species, Box host, int hostPlan, boolean hostWinged, float floor, int pairs, boolean hasWings) {
        V centre = host.centre();
        float width = host.span(0), height = host.span(1), depth = host.span(2);
        int count = com.codex.blacklight.forge.WingMath.clamp(pairs, 2, 3);
        float reach = hostPlan == 0
                ? com.codex.blacklight.forge.WingMath.clamp(Math.max(width * (hasWings ? 2.25F : 2.1F), height * 1.15F), 13F, 26F)
                : hostWinged
                ? com.codex.blacklight.forge.WingMath.clamp(Math.max(width * 1.35F, depth * .92F), 11F, 20F)
                : com.codex.blacklight.forge.WingMath.clamp(Math.max(width * (hasWings ? 1.72F : 1.55F), height * 1.10F), 12F, 24F);
        float thick = com.codex.blacklight.forge.WingMath.clamp(reach * .078F, .65F, 1.55F);

        for (int i = 0; i < count; i++) {
            float tier = count == 1 ? .5F : i / (float) (count - 1);
            for (int side : new int[]{-1, 1}) {
                int role = side < 0 ? 9 : 10;
                V socket, knee, mid, tip;
                if (hostPlan == 0) {
                    float yStart = hasWings ? .34F + .28F * tier : .12F + .34F * tier;
                    socket = new V(centre.x() + side * width * (hasWings ? .38F : .32F), host.low().y() + height * yStart, host.high().z() + depth * .10F);
                    float yawSpread = i == 0 ? .18F : i == 1 ? -.06F : -.34F;
                    knee = socket.add(new V(side * reach * (.62F + (i == 1 ? .24F : .04F)), -reach * (.82F - .44F * tier), reach * (.26F - yawSpread * .45F)));
                    mid = socket.add(new V(side * reach * (.96F + (i == 1 ? .26F : .06F)), -reach * (.34F - .48F * tier), -reach * (.08F + yawSpread * .35F)));
                    float tipY = Math.min(floor - 1.1F, knee.y() + reach * (.82F - .06F * tier));
                    tip = new V(socket.x() + side * reach * (.80F + (i == 1 ? .22F : .02F)), tipY, socket.z() - reach * (.26F + yawSpread * .40F));
                } else if (hostWinged) {
                    socket = new V(centre.x() + side * width * .46F, host.low().y() + height * .58F, host.low().z() + depth * (.22F + .52F * tier));
                    knee = socket.add(new V(side * reach * .58F, -reach * .12F, reach * (.12F - .24F * tier)));
                    mid = socket.add(new V(side * reach * .86F, reach * .24F, reach * (.04F - .28F * tier)));
                    float tipY = Math.min(floor - .95F, socket.y() + reach * .58F);
                    tip = new V(socket.x() + side * reach * .74F, tipY, socket.z() + reach * (-.05F - .32F * tier));
                } else {
                    socket = new V(centre.x() + side * width * (hasWings ? .50F : .42F), host.low().y() + height * (hasWings ? .50F : .30F), host.low().z() + depth * (.18F + .56F * tier));
                    knee = socket.add(new V(side * reach * .64F, -reach * (.62F - .20F * tier), reach * (.18F - .26F * tier)));
                    mid = socket.add(new V(side * reach * .90F, -reach * (.14F - .26F * tier), reach * (.04F - .24F * tier)));
                    float tipY = Math.min(floor - 1.2F, knee.y() + reach * .80F);
                    tip = new V(socket.x() + side * reach * .74F, tipY, socket.z() + reach * (-.12F - .26F * tier));
                }

                // Upper femur armor + glowing knee ring + curved sabre-blade tibia
                sculptChain(out, species, "arachnid_femur_" + i + "_" + side, role, socket,
                        new V[]{socket, lerp(socket, knee, .55F), knee},
                        new float[]{thick * 1.10F, thick * .85F, thick * .95F},
                        new float[]{thick * .95F, thick * .78F, thick * .88F},
                        OBSIDIAN_PLATE, -1, false, floor);
                sculptBlade(out, species, "arachnid_spur_" + i + "_" + side, role, socket,
                        knee, knee.add(new V(side * reach * .08F, -reach * .14F, reach * .08F)),
                        knee.add(new V(side * reach * .14F, -reach * .24F, reach * .16F)),
                        thick * .95F, thick * .42F, floor);
                sculptRing(out, species, "arachnid_knee_" + i + "_" + side, role, socket, knee, mid.sub(socket), thick * 1.12F, thick * .34F, floor);
                sculptBlade(out, species, "arachnid_scythe_" + i + "_" + side, role, socket,
                        knee, mid, tip, thick * 1.20F, thick * .48F, floor);
            }
        }
        for (int side : new int[]{-1, 1}) {
            V end = hostPlan == 0
                    ? new V(centre.x() + side * width * .32F, host.low().y() + height * .28F, host.high().z() + depth * .08F)
                    : new V(centre.x() + side * width * .42F, host.low().y() + height * (hostWinged ? .56F : .30F), centre.z());
            sculptChain(out, species, "radial_limb_fusion", 0, centre,
                    new V[]{centre, end},
                    new float[]{width * .12F, thick * 1.0F},
                    new float[]{depth * .12F, thick * .95F},
                    OBSIDIAN, -1, false, floor);
        }
    }

    static void buildBruteSubArms(List<TissueChimera.Piece> out, String species, Box host, float floor, boolean hasWings) {
        V centre = host.centre();
        float width = host.span(0), height = host.span(1), depth = host.span(2);
        float reach = com.codex.blacklight.forge.WingMath.clamp(height * 1.05F, 13F, 26F);
        float thick = com.codex.blacklight.forge.WingMath.clamp(reach * .135F, 1.35F, 2.75F);

        for (int side : new int[]{-1, 1}) {
            int role = side < 0 ? 2 : 3;
            V socket = new V(centre.x() + side * width * .74F, host.low().y() + (hasWings ? height * .22F : -height * .02F), centre.z() + depth * .10F);
            V elbow = socket.add(new V(side * reach * .78F, hasWings ? -reach * .06F : -reach * .24F, hasWings ? -reach * .12F : reach * .14F));
            V forearmMid = elbow.add(new V(side * reach * .24F, reach * .14F, -reach * .34F));
            V wrist = elbow.add(new V(side * reach * .32F, Math.min(floor - socket.y() - 3.0F, reach * .32F), -reach * .68F));

            // Armored shoulder pauldron + crimson collar + bicep
            sculptChain(out, species, "brute_humerus_" + side, role, socket,
                    new V[]{socket, lerp(socket, elbow, .55F), elbow},
                    new float[]{thick * 1.35F, thick * .95F, thick * 1.10F},
                    new float[]{thick * 1.25F, thick * .92F, thick * 1.05F},
                    OBSIDIAN, -1, false, floor);
            sculptBlade(out, species, "brute_pauldron_" + side, role, socket,
                    socket.add(new V(0, -thick * .4F, 0)),
                    socket.add(new V(side * reach * .24F, -reach * .24F, reach * .08F)),
                    socket.add(new V(side * reach * .38F, -reach * .32F, reach * .22F)),
                    thick * 1.45F, thick * .48F, floor);
            sculptRing(out, species, "brute_elbow_" + side, role, socket, elbow, wrist.sub(socket), thick * 1.18F, thick * .35F, floor);

            // Massive forward forearm gauntlet + crimson inner muscle vein
            sculptChain(out, species, "brute_forearm_" + side, role, socket,
                    new V[]{elbow, forearmMid, wrist},
                    new float[]{thick * 1.02F, thick * 1.28F, thick * .92F},
                    new float[]{thick * .98F, thick * 1.18F, thick * .88F},
                    OBSIDIAN_PLATE, -1, false, floor);
            sculptChain(out, species, "brute_vein_" + side, role, socket,
                    new V[]{socket, elbow.add(new V(0, thick * .3F, 0)), wrist.add(new V(0, thick * .2F, 0))},
                    new float[]{thick * .30F, thick * .32F, thick * .24F},
                    new float[]{thick * .30F, thick * .32F, thick * .24F},
                    CRIMSON_VEIN, -3, false, floor);

            // 3 predatory claws flaring forward from gauntlet
            for (int c = -1; c <= 1; c++) {
                float splay = c * thick * 1.15F;
                V clawRoot = wrist.add(new V(splay * .55F, 0, 0));
                V clawMid = clawRoot.add(new V(splay * .65F, reach * .06F, -reach * .24F));
                V clawTip = clawRoot.add(new V(splay * .45F, Math.min(floor - clawRoot.y() - .5F, reach * .26F), -reach * .46F));
                sculptBlade(out, species, "brute_claw_" + side + "_" + c, role, socket, clawRoot, clawMid, clawTip, thick * .78F, thick * .34F, floor);
            }

            sculptChain(out, species, "heavy_arm_fusion", 0, socket,
                    new V[]{new V(centre.x() + side * width * .16F, socket.y() + height * .08F, centre.z()), socket},
                    new float[]{width * .12F, thick * 1.0F},
                    new float[]{depth * .12F, thick * .95F},
                    OBSIDIAN, -1, false, floor);
        }
    }

    static void buildArmoredTail(List<TissueChimera.Piece> out, String species, Box host, float floor) {
        V centre = host.centre();
        float width = host.span(0), height = host.span(1), depth = host.span(2);
        float len = com.codex.blacklight.forge.WingMath.clamp(Math.max(width, depth) * 1.95F, 16F, 38F);
        float thick = com.codex.blacklight.forge.WingMath.clamp(len * .115F, 1.05F, 2.55F);

        V socket = new V(centre.x(), host.low().y() + height * .26F, host.high().z() + depth * .04F);
        V[] spine = new V[]{
                socket,
                socket.add(new V(len * .10F, Math.min(floor - socket.y() - 1.5F, height * .04F), len * .26F)),
                socket.add(new V(len * .24F, -len * .08F, len * .52F)),
                socket.add(new V(len * .36F, -len * .34F, len * .70F)),
                socket.add(new V(len * .40F, -len * .64F, len * .76F)),
                socket.add(new V(len * .32F, -len * .86F, len * .60F)),
                socket.add(new V(len * .22F, -len * .92F, len * .42F))
        };
        float[] rw = {thick * 1.25F, thick * 1.05F, thick * .88F, thick * .75F, thick * .62F, thick * .48F, thick * .22F};
        float[] rd = {thick * 1.15F, thick * .98F, thick * .82F, thick * .70F, thick * .58F, thick * .44F, thick * .20F};

        sculptChain(out, species, "armored_tail_spine", 6, socket, spine, rw, rd, OBSIDIAN_PLATE, -1, false, floor);
        for (int i = 1; i < spine.length - 1; i++) {
            sculptRing(out, species, "tail_ring_" + i, 6, socket, spine[i], spine[i + 1].sub(spine[i - 1]), rw[i] * 1.08F, thick * .24F, floor);
            if (i >= 2 && i <= 4) {
                V finTip = spine[i].add(new V(0, -thick * 1.45F, thick * 1.10F));
                sculptBlade(out, species, "tail_fin_" + i, 6, socket, spine[i], lerp(spine[i], finTip, .5F), finTip, thick * .95F, thick * .32F, floor);
            }
        }
        V tipBase = spine[spine.length - 1];
        V stingerTip = tipBase.add(new V(-len * .04F, len * .10F, -len * .22F));
        sculptBlade(out, species, "tail_stinger", 6, socket, spine[spine.length - 2], tipBase, stingerTip, thick * 1.10F, thick * .44F, floor);

        sculptChain(out, species, "tail_fusion", 0, socket,
                new V[]{centre, socket},
                new float[]{width * .12F, thick * 1.0F},
                new float[]{height * .12F, thick * .95F},
                OBSIDIAN, -1, false, floor);
    }

    static void buildTendrilWhips(List<TissueChimera.Piece> out, String species, Box host, int hostPlan, float floor, List<String> names, boolean hasWings) {
        if (names.isEmpty()) return;
        V centre = host.centre();
        float width = host.span(0), height = host.span(1), depth = host.span(2);
        float len = com.codex.blacklight.forge.WingMath.clamp(Math.max(width * 1.65F, height * .92F), 10F, 24F);
        float thick = com.codex.blacklight.forge.WingMath.clamp(len * .055F, .42F, 1.05F);
        V root = centre.add(new V(0, height * (hasWings ? .24F : .08F), hostPlan == 0 ? depth * .46F : depth * .30F));

        int total = names.size();
        for (int i = 0; i < total; i++) {
            float t = total == 1 ? 0 : (i / (float) (total - 1) - .5F) * 2F;
            float angle = t * (float) Math.PI * (hostPlan == 0 ? .42F : .58F);
            float sx = (float) Math.sin(angle), cz = (float) Math.cos(angle);
            float tierY = (i % 2 == 0 ? -1F : 1F) * height * .08F;
            V socket = root.add(new V(sx * width * .40F, tierY, cz * depth * .10F));
            float sLen = len * (.82F + .22F * (1F - Math.abs(t)));
            V p1 = socket.add(new V(sx * sLen * .38F, -sLen * .14F + tierY * .5F, cz * sLen * .24F));
            V p2 = socket.add(new V(sx * sLen * .74F, -sLen * .04F, cz * sLen * .46F));
            V p3 = socket.add(new V(sx * sLen * .96F, Math.min(floor - socket.y() - .55F, sLen * .20F), cz * sLen * .62F));
            V p4 = socket.add(new V(sx * sLen * .88F, Math.min(floor - socket.y() - .40F, sLen * .38F), cz * sLen * .48F));

            // Preserve caller-supplied piece name (important for softGraftsExcludeTheTrunk test)
            sculptChain(out, species, names.get(i), 2 + (i & 1), socket,
                    new V[]{socket, p1, p2, p3, p4},
                    new float[]{thick * 1.15F, thick * .95F, thick * .76F, thick * .52F, .08F},
                    new float[]{thick * 1.15F, thick * .95F, thick * .76F, thick * .52F, .08F},
                    DARK_FLESH, -1, true, floor);
            sculptChain(out, species, "tendril_vein_" + i, 2 + (i & 1), socket,
                    new V[]{p2, p3, p4},
                    new float[]{thick * .36F, thick * .32F, .07F},
                    new float[]{thick * .36F, thick * .32F, .07F},
                    CRIMSON_VEIN, -3, true, floor);
        }
        sculptChain(out, species, "soft_body_fusion", 0, root,
                new V[]{centre, root},
                new float[]{width * .12F, thick * 1.05F},
                new float[]{height * .12F, thick * 1.00F},
                OBSIDIAN, -1, false, floor);
    }

    private static void sculptChain(List<TissueChimera.Piece> out, String species, String name, int role,
            V socket, V[] pts, float[] rw, float[] rd, int color, int material, boolean taperedTip, float floor) {
        int segs = pts.length;
        if (segs < 2) return;
        V[] clamped = new V[segs];
        for (int i = 0; i < segs; i++) clamped[i] = clampY(pts[i], floor - .35F);

        var verts = new ArrayList<V>(segs * 6);
        var faces = new ArrayList<int[]>();
        V prevU = null;
        for (int i = 0; i < segs; i++) {
            V tan = i == 0 ? clamped[1].sub(clamped[0])
                    : i == segs - 1 ? clamped[i].sub(clamped[i - 1])
                    : clamped[i + 1].sub(clamped[i - 1]);
            if (tan.length() < .001F) tan = Y;
            else tan = tan.unit();

            V u;
            if (prevU == null) {
                V ref = Math.abs(tan.dot(Y)) < .88F ? Y : X;
                u = tan.cross(ref);
                if (u.length() < .001F) u = Z;
                u = u.unit();
            } else {
                u = prevU.sub(tan.mul(prevU.dot(tan)));
                if (u.length() < .001F) u = tan.cross(Math.abs(tan.dot(X)) < .88F ? X : Z);
                u = u.unit();
            }
            V v = tan.cross(u).unit();
            prevU = u;

            float scaleW = taperedTip && i == segs - 1 ? .06F : rw[i];
            float scaleD = taperedTip && i == segs - 1 ? .06F : rd[i];
            for (int k = 0; k < 6; k++) {
                verts.add(clampY(clamped[i].add(u.mul(HEX[k][0] * scaleW)).add(v.mul(HEX[k][1] * scaleD)), floor - .35F));
            }
        }
        for (int i = 0; i < segs - 1; i++) {
            int r0 = i * 6, r1 = r0 + 6;
            for (int k = 0; k < 6; k++) faces.add(new int[]{r0 + k, r1 + k, r1 + (k + 1) % 6, r0 + (k + 1) % 6});
        }
        faces.add(new int[]{0, 2, 3, 5});
        if (!taperedTip) {
            int last = (segs - 1) * 6;
            faces.add(new int[]{last, last + 5, last + 3, last + 2});
        }
        float[] uv = (material == -3 || material == -4) ? VEIN_UV : color == DARK_FLESH ? TENDON_UV : ARMOR_UV;
        out.add(new TissueChimera.Piece(species, name, role, socket, socket, List.copyOf(verts), List.copyOf(faces),
                Collections.nCopies(faces.size(), uv), Collections.nCopies(faces.size(), color), material));
    }

    private static void sculptBlade(List<TissueChimera.Piece> out, String species, String name, int role,
            V socket, V p0, V p1, V p2, float width, float thick, float floor) {
        sculptBlade(out, species, name, role, socket, p0, p1, p2, width, thick, floor, null);
    }
    private static void sculptBlade(List<TissueChimera.Piece> out, String species, String name, int role,
            V socket, V p0, V p1, V p2, float width, float thick, float floor, V planeHint) {
        p0 = clampY(p0, floor - .35F);
        p1 = clampY(p1, floor - .35F);
        p2 = clampY(p2, floor - .35F);
        V[] pts = {p0, p1, p2};
        float[] ws = {width * .55F, width * .48F, .04F};
        float[] ts = {thick * .75F, thick * .60F, .02F};

        var verts = new ArrayList<V>(12);
        var edgeVerts = new ArrayList<V>(8);
        V prevRight = null;
        for (int i = 0; i < 3; i++) {
            V tan = i == 0 ? pts[1].sub(pts[0]) : i == 2 ? pts[2].sub(pts[1]) : pts[2].sub(pts[0]);
            if (tan.length() < .001F) tan = Y;
            else tan = tan.unit();
            V right;
            if (planeHint != null) {
                right = planeHint.sub(tan.mul(planeHint.dot(tan)));
                if (right.length() < .001F) right = tan.cross(Y);
            } else {
                right = prevRight != null ? prevRight.sub(tan.mul(prevRight.dot(tan)))
                        : tan.cross(Math.abs(tan.dot(Y)) < .88F ? Y : X);
                if (right.length() < .001F) right = tan.cross(Z);
            }
            right = right.unit();
            V normal = tan.cross(right).unit();
            prevRight = right;

            V front = clampY(pts[i].add(right.mul(ws[i])), floor - .35F);
            V back = clampY(pts[i].sub(right.mul(ws[i] * .65F)), floor - .35F);
            V top = clampY(pts[i].add(normal.mul(ts[i])), floor - .35F);
            V bot = clampY(pts[i].sub(normal.mul(ts[i])), floor - .35F);
            verts.add(front); verts.add(top); verts.add(back); verts.add(bot);

            // Narrow molten-crimson strip along leading blade edge
            V eOuter = clampY(front.add(right.mul(Math.max(.02F, ws[i] * .14F))), floor - .35F);
            V eTop = clampY(pts[i].add(right.mul(ws[i] * .72F)).add(normal.mul(ts[i] * .65F)), floor - .35F);
            V eBot = clampY(pts[i].add(right.mul(ws[i] * .72F)).sub(normal.mul(ts[i] * .65F)), floor - .35F);
            edgeVerts.add(eTop); edgeVerts.add(eOuter); edgeVerts.add(eBot);
        }
        var faces = new ArrayList<int[]>();
        for (int i = 0; i < 2; i++) {
            int r0 = i * 4, r1 = r0 + 4;
            for (int k = 0; k < 4; k++) faces.add(new int[]{r0 + k, r1 + k, r1 + (k + 1) % 4, r0 + (k + 1) % 4});
        }
        faces.add(new int[]{0, 1, 2, 3});
        out.add(new TissueChimera.Piece(species, name, role, socket, socket, List.copyOf(verts), List.copyOf(faces),
                Collections.nCopies(faces.size(), ARMOR_UV), Collections.nCopies(faces.size(), OBSIDIAN), -1));

        var edgeFaces = new ArrayList<int[]>();
        for (int i = 0; i < 2; i++) {
            int r0 = i * 3, r1 = r0 + 3;
            edgeFaces.add(new int[]{r0, r1, r1 + 1, r0 + 1});
            edgeFaces.add(new int[]{r0 + 1, r1 + 1, r1 + 2, r0 + 2});
        }
        out.add(new TissueChimera.Piece(species, name + "_edge", role, socket, socket, List.copyOf(edgeVerts), List.copyOf(edgeFaces),
                Collections.nCopies(edgeFaces.size(), VEIN_UV), Collections.nCopies(edgeFaces.size(), CRIMSON_VEIN), -3));
    }

    private static void sculptRing(List<TissueChimera.Piece> out, String species, String name, int role,
            V socket, V center, V axis, float radius, float halfWidth, float floor) {
        sculptRing(out, species, name, role, socket, center, axis, radius, halfWidth, CRIMSON_VEIN, -3, floor);
    }

    private static void sculptRing(List<TissueChimera.Piece> out, String species, String name, int role,
            V socket, V center, V axis, float radius, float halfWidth, int color, int material, float floor) {
        V n = axis.length() < .001F ? Y : axis.unit();
        V p0 = center.sub(n.mul(halfWidth));
        V p1 = center.add(n.mul(halfWidth));
        sculptChain(out, species, name, role, socket, new V[]{p0, p1},
                new float[]{radius, radius}, new float[]{radius, radius}, color, material, false, floor);
    }

    private static V lerp(V a, V b, float t) { return a.mul(1F - t).add(b.mul(t)); }
    private static V clampY(V v, float maxY) { return v.y() > maxY ? new V(v.x(), maxY, v.z()) : v; }

    /** Organ 7: Demon-king curved obsidian brow horns + blazing crimson-gold neural halo ring. */
    static void buildSovereignCrown(List<TissueChimera.Piece> out, String species, Box host, int hostPlan, float floor) {
        V centre = host.centre();
        float width = host.span(0), height = host.span(1), depth = host.span(2);
        float hornScale = com.codex.blacklight.forge.WingMath.clamp(Math.max(width, height) * .82F, 8.5F, 21F);
        float thick = com.codex.blacklight.forge.WingMath.clamp(hornScale * .115F, .72F, 1.85F);
        float crownY = host.low().y() - height * (hostPlan == 0 ? .28F : .30F);
        V crownRoot = new V(centre.x(), crownY, centre.z());

        for (int side : new int[]{-1, 1}) {
            V root = new V(centre.x() + side * width * .24F, crownY + height * .06F, centre.z() - depth * .08F);
            V mid1 = root.add(new V(side * hornScale * .46F, -hornScale * .30F, -hornScale * .06F));
            V mid2 = root.add(new V(side * hornScale * .82F, -hornScale * .76F, hornScale * .14F));
            V tip = root.add(new V(side * hornScale * .64F, -hornScale * 1.24F, hornScale * .32F));
            sculptChain(out, species, "sovereign_crown_horn_" + side, 0, root,
                    new V[]{root, mid1, mid2, tip},
                    new float[]{thick * 1.35F, thick * 1.05F, thick * .70F, .08F},
                    new float[]{thick * 1.20F, thick * .96F, thick * .64F, .08F},
                    OBSIDIAN_PLATE, -1, true, floor);
            sculptBlade(out, species, "sovereign_crown_crest_" + side, 0, root,
                    mid1, mid2, tip, thick * 1.18F, thick * .38F, floor);
            V inner = new V(-side * thick * .22F, -thick * .28F, -thick * .20F);
            sculptChain(out, species, "sovereign_crown_vein_" + side, 0, root,
                    new V[]{root.add(inner), mid1.add(inner), mid2.add(inner), tip},
                    new float[]{thick * .26F, thick * .24F, thick * .18F, .05F},
                    new float[]{thick * .26F, thick * .24F, thick * .18F, .05F},
                    PLASMA_CORE, -4, true, floor);
        }

        // Hovering incandescent neural halo arc soaring behind the horns (8 faceted chords)
        float haloR = com.codex.blacklight.forge.WingMath.clamp(hornScale * .95F, 7.2F, 18.5F);
        V haloCenter = new V(centre.x(), crownY - hornScale * .58F, centre.z() + depth * .42F);
        V[] haloPts = new V[9];
        float[] hw = new float[9], hd = new float[9];
        for (int i = 0; i <= 8; i++) {
            double ang = -Math.PI * .82 + Math.PI * 1.64 * (i / 8.0);
            haloPts[i] = haloCenter.add(new V((float) Math.sin(ang) * haloR, -(float) Math.cos(ang) * haloR * .88F, 0F));
            hw[i] = thick * .72F;
            hd[i] = thick * .72F;
        }
        sculptChain(out, species, "sovereign_halo", 0, crownRoot, haloPts, hw, hd, PLASMA_CORE, -4, false, floor);
        for (int i = 1; i <= 7; i += 2) {
            V dir = haloPts[i].sub(haloCenter).unit();
            V sMid = haloPts[i].add(dir.mul(haloR * .28F));
            V sTip = haloPts[i].add(dir.mul(haloR * .54F));
            sculptBlade(out, species, "sovereign_halo_spike_" + i, 0, haloPts[i],
                    haloPts[i], sMid, sTip, thick * .82F, thick * .32F, floor, Z);
            sculptChain(out, species, "sovereign_halo_spike_vein_" + i, 0, haloPts[i],
                    new V[]{haloPts[i], sMid, sTip},
                    new float[]{thick * .26F, thick * .22F, .05F},
                    new float[]{thick * .26F, thick * .22F, .05F},
                    PLASMA_CORE, -4, true, floor);
        }
    }

    /** Organ 8: 5 tall swept obsidian dorsal fin-blades with molten plasma spine ridges. */
    static void buildDorsalRidge(List<TissueChimera.Piece> out, String species, Box host, int hostPlan, float floor) {
        V centre = host.centre();
        float width = host.span(0), height = host.span(1), depth = host.span(2);
        float len = com.codex.blacklight.forge.WingMath.clamp(Math.max(height, depth) * .88F, 8.5F, 21F);
        float bladeW = com.codex.blacklight.forge.WingMath.clamp(len * .28F, 1.35F, 3.4F);
        for (int i = 0; i < 5; i++) {
            float t = i / 4F;
            V root = hostPlan == 0
                    ? new V(centre.x(), host.low().y() + height * (.04F + .76F * t), host.high().z() + depth * .24F)
                    : new V(centre.x(), host.low().y() - height * .14F, host.low().z() + depth * (.10F + .78F * t));
            float scale = 1.18F - .34F * Math.abs(t - .35F);
            V mid = hostPlan == 0
                    ? root.add(new V(0F, -len * .38F * scale, len * .58F * scale))
                    : root.add(new V(0F, -len * .58F * scale, len * .28F * scale));
            V tip = hostPlan == 0
                    ? root.add(new V(0F, -len * .68F * scale, len * 1.12F * scale))
                    : root.add(new V(0F, -len * 1.05F * scale, len * .62F * scale));
            sculptBlade(out, species, "dorsal_fin_" + i, 0, root, root, mid, tip, bladeW * scale, bladeW * .30F, floor, X);
            sculptChain(out, species, "dorsal_fin_vein_" + i, 0, root,
                    new V[]{root, mid, tip},
                    new float[]{bladeW * .20F, bladeW * .16F, .06F},
                    new float[]{bladeW * .20F, bladeW * .16F, .06F},
                    PLASMA_CORE, -4, true, floor);
        }
    }

    /** Organ 9: Glowing bio-reactor sternum crystal caged inside an obsidian bezel and 3 pairs of curved rib-claws. */
    static void buildBioReactorCore(List<TissueChimera.Piece> out, String species, Box host, int hostPlan, float floor) {
        V centre = host.centre();
        float width = host.span(0), height = host.span(1), depth = host.span(2);
        float r = com.codex.blacklight.forge.WingMath.clamp(Math.max(width * .42F, height * .26F), 2.8F, 6.8F);
        float zPush = hostPlan == 0 ? Math.max(depth * 1.15F, 6.2F) : Math.max(depth * .52F, 4.2F);
        V chest = new V(centre.x(), host.low().y() + height * (hostPlan == 0 ? .32F : .46F), host.low().z() - zPush);
        sculptChain(out, species, "reactor_bezel", 0, chest,
                new V[]{chest.add(new V(0, 0, r * .48F)), chest.add(new V(0, 0, -r * .10F))},
                new float[]{r * 1.32F, r * 1.18F},
                new float[]{r * 1.24F, r * 1.10F},
                OBSIDIAN_PLATE, -1, false, floor);
        sculptChain(out, species, "reactor_core", 0, chest,
                new V[]{chest.add(new V(0, -r * 1.05F, -r * .15F)), chest.add(new V(0, 0, -r * .85F)), chest.add(new V(0, r * 1.05F, -r * .15F))},
                new float[]{r * .42F, r * 1.05F, r * .42F},
                new float[]{r * .36F, r * .88F, r * .36F},
                PLASMA_CORE, -4, false, floor);
        sculptRing(out, species, "reactor_ring", 0, chest, chest.add(new V(0, 0, -r * .35F)), Z,
                r * .92F, r * .22F, PLASMA_CORE, -4, floor);
        for (int i = -1; i <= 1; i++) {
            float dy = i * r * .78F;
            for (int side : new int[]{-1, 1}) {
                V ribRoot = chest.add(new V(side * r * 1.65F, dy - r * .18F, zPush * .85F + r * .35F));
                V ribMid = chest.add(new V(side * r * 1.30F, dy, -r * .58F));
                V ribTip = chest.add(new V(side * r * .44F, dy + r * .10F, -r * .98F));
                sculptBlade(out, species, "reactor_rib_" + i + "_" + side, 0, chest, ribRoot, ribMid, ribTip, r * .52F, r * .22F, floor);
            }
        }
    }

    /** Organ 10: Elevated secondary seraph wing pair soaring above the main wings (4-wing Apex silhouette). */
    static void buildSeraphPinions(List<TissueChimera.Piece> out, String species, Box host, float donorSpan, float floor) {
        V centre = host.centre();
        float width = host.span(0), height = host.span(1), depth = host.span(2);
        float span = com.codex.blacklight.forge.WingMath.clamp(
                Math.max(Math.max(width * 2.3F, Math.max(height, depth) * 1.80F), donorSpan * 1.05F), 18F, 48F);
        float thick = com.codex.blacklight.forge.WingMath.clamp(span * .048F, .65F, 1.95F);

        for (int side : new int[]{-1, 1}) {
            int role = 12;
            V socket = new V(centre.x() + side * width * .32F, host.low().y() + height * .02F, centre.z() + depth * .18F);
            V p0 = socket;
            V p1 = socket.add(new V(side * span * .24F, -span * .44F, span * .14F));
            V p2 = socket.add(new V(side * span * .56F, -span * .78F, span * .26F));
            V p3 = socket.add(new V(side * span * .96F, -span * .64F, span * .44F));

            sculptChain(out, species, "seraph_spar_" + side, role, socket,
                    new V[]{p0, p1, p2, p3},
                    new float[]{thick * 1.05F, thick * .85F, thick * .68F, .10F},
                    new float[]{thick * .90F, thick * .72F, thick * .56F, .08F},
                    OBSIDIAN_PLATE, -1, true, floor);
            V lift = new V(0F, -thick * .40F, -thick * .24F);
            sculptChain(out, species, "seraph_vein_" + side, role, socket,
                    new V[]{p0.add(lift), p1.add(lift), p2.add(lift), p3},
                    new float[]{thick * .30F, thick * .26F, thick * .22F, .05F},
                    new float[]{thick * .30F, thick * .26F, thick * .22F, .05F},
                    PLASMA_CORE, -4, true, floor);

            V spanHint = p3.sub(p0);
            for (int f = 0; f < 7; f++) {
                float t = f / 6F;
                V root = f <= 2 ? lerp(p0, p1, (f + .5F) / 3.0F)
                        : f <= 4 ? lerp(p1, p2, (f - 2) / 2.2F)
                        : lerp(p2, p3, (f - 4) / 2.2F);
                float bladeLen = span * (.34F + .34F * (float) Math.sin(Math.PI * (.20F + .62F * t)));
                float dropY = bladeLen * (.22F + .08F * t);
                V mid = root.add(new V(side * bladeLen * (.32F + .16F * t), dropY * .38F, bladeLen * (.34F + .04F * t)));
                V tip = root.add(new V(side * bladeLen * (.54F + .24F * t), dropY, bladeLen * (.66F - .06F * t)));
                float bladeW = (span / 7.5F) * (1.85F - .25F * t);
                sculptBlade(out, species, "seraph_feather_" + side + "_" + f, role, socket, root, mid, tip, bladeW, thick * .25F, floor, spanHint);
            }
        }
    }

    /** Organ 11: Array of 4-6 hovering detached obsidian + plasma bio-lances arranged in an open-space radial halo arc. */
    static void buildFloatingSpines(List<TissueChimera.Piece> out, String species, Box host, float floor, int count) {
        V centre = host.centre();
        float width = host.span(0), height = host.span(1), depth = host.span(2);
        int spears = com.codex.blacklight.forge.WingMath.clamp(count, 4, 6);
        float radius = com.codex.blacklight.forge.WingMath.clamp(Math.max(width * 2.35F, height * 1.32F), 16.5F, 36F);
        float len = com.codex.blacklight.forge.WingMath.clamp(radius * .74F, 11.5F, 26F);
        float thick = com.codex.blacklight.forge.WingMath.clamp(len * .115F, .95F, 2.0F);
        V arcOrigin = new V(centre.x(), host.low().y() - height * .22F, centre.z() + depth * .88F);

        for (int i = 0; i < spears; i++) {
            float u = spears == 1 ? 0F : (i / (float) (spears - 1) - .5F) * 2F;
            double ang = u * Math.PI * .62;
            V radial = new V((float) Math.sin(ang), -(float) Math.cos(ang), -.18F).unit();
            V sideHint = radial.cross(Z);
            if (sideHint.length() < .1F) sideHint = X;
            V base = arcOrigin.add(new V((float) Math.sin(ang) * radius, -(float) Math.cos(ang) * radius * .86F, radius * .14F));
            V tail = base.sub(radial.mul(len * .35F));
            V mid = base.add(radial.mul(len * .18F));
            V tip = base.add(radial.mul(len * .78F));
            sculptBlade(out, species, "floating_spine_" + i, 11, base, tail, mid, tip, thick * 1.65F, thick * .52F, floor, sideHint);
            sculptChain(out, species, "floating_spine_vein_" + i, 11, base,
                    new V[]{tail, mid, tip},
                    new float[]{thick * .36F, thick * .42F, .06F},
                    new float[]{thick * .36F, thick * .42F, .06F},
                    PLASMA_CORE, -4, true, floor);
            sculptRing(out, species, "floating_spine_ring_" + i, 11, base, base, radial, thick * .95F, thick * .24F, PLASMA_CORE, -4, floor);
        }
    }

    /** Organ 12: Twin lateral armored whip-tails sweeping far outward past haunches and lower wings (Three-Tailed Apex). */
    static void buildTwinWhipTails(List<TissueChimera.Piece> out, String species, Box host, float floor) {
        V centre = host.centre();
        float width = host.span(0), height = host.span(1), depth = host.span(2);
        float len = com.codex.blacklight.forge.WingMath.clamp(Math.max(width, Math.max(height * 1.15F, depth)) * 2.35F, 22F, 46F);
        float thick = com.codex.blacklight.forge.WingMath.clamp(len * .10F, 1.05F, 2.4F);

        for (int side : new int[]{-1, 1}) {
            V socket = new V(centre.x() + side * width * .36F, host.low().y() + height * .46F, host.high().z() + depth * .16F);
            V p1 = socket.add(new V(side * len * .42F, -len * .02F, len * .44F));
            V p2 = socket.add(new V(side * len * .88F, -len * .08F, len * .84F));
            V p3 = socket.add(new V(side * len * 1.18F, -len * .24F, len * 1.10F));
            V p4 = socket.add(new V(side * len * 1.06F, -len * .52F, len * 1.26F));
            sculptChain(out, species, "twin_tail_" + side, 13, socket,
                    new V[]{socket, p1, p2, p3, p4},
                    new float[]{thick * 1.15F, thick * .94F, thick * .76F, thick * .58F, .16F},
                    new float[]{thick * 1.05F, thick * .88F, thick * .70F, thick * .54F, .14F},
                    OBSIDIAN_PLATE, -1, true, floor);
            sculptRing(out, species, "twin_tail_ring_a_" + side, 13, socket, p2, p3.sub(p1), thick * 1.02F, thick * .26F, PLASMA_CORE, -4, floor);
            sculptRing(out, species, "twin_tail_ring_b_" + side, 13, socket, p3, p4.sub(p2), thick * .88F, thick * .24F, PLASMA_CORE, -4, floor);
            V stingerTip = p4.add(new V(-side * len * .10F, -len * .10F, len * .28F));
            sculptBlade(out, species, "twin_tail_stinger_" + side, 13, socket, p3, p4, stingerTip, thick * 1.35F, thick * .45F, floor);
        }
    }

    /** Organ 13: Full obsidian torso cuirass, pelvic fauld plates, and heavy pauldrons that encase vanilla skins on Titans. */
    static void buildApexCarapaceWrap(List<TissueChimera.Piece> out, String species, Box host, int hostPlan, float floor) {
        V centre = host.centre();
        float width = Math.max(4F, host.span(0)), height = Math.max(4F, host.span(1)), depth = Math.max(4F, host.span(2));
        float rw = com.codex.blacklight.forge.WingMath.clamp(width * 1.15F, 6.2F, 15F);
        float rd = com.codex.blacklight.forge.WingMath.clamp(depth * 1.22F, 4.4F, 13F);
        float topY = host.low().y() + height * (hostPlan == 0 ? .01F : .06F);
        float midY = centre.y();
        float botY = Math.min(floor - .45F, host.high().y() + height * .22F);
        V top = new V(centre.x(), topY, centre.z());
        V mid = new V(centre.x(), midY, centre.z());
        V bot = new V(centre.x(), botY, centre.z());
        boolean vertical = Math.abs(bot.sub(top).unit().dot(Y)) >= .88F;
        float[] uArr = vertical ? new float[]{rd * 1.04F, rd * 1.00F, rd * 1.08F} : new float[]{rw * 1.04F, rw * 1.00F, rw * 1.08F};
        float[] vArr = vertical ? new float[]{rw * 1.04F, rw * 1.00F, rw * 1.08F} : new float[]{rd * 1.04F, rd * 1.00F, rd * 1.08F};
        sculptChain(out, species, "apex_carapace_torso", 0, mid,
                new V[]{top, mid, bot}, uArr, vArr,
                OBSIDIAN, -1, false, floor);
        sculptRing(out, species, "apex_carapace_waist_ring", 0, mid,
                new V(centre.x(), botY - height * .18F, centre.z()), Y,
                Math.max(rw, rd) * 1.12F, Math.max(.42F, height * .05F), CRIMSON_VEIN, -3, floor);

        // Draped armored tassets/fauld blades + lateral waist armor covering front/sides/back corners
        for (int i = 0; i < 4; i++) {
            float ang = i * (float) Math.PI * .5F + (float) Math.PI * .25F;
            float dx = (float) Math.sin(ang), dz = (float) Math.cos(ang);
            V sRoot = new V(centre.x() + dx * rw * .74F, botY - height * .34F, centre.z() + dz * rd * .74F);
            V sMid = sRoot.add(new V(dx * rw * .28F, height * .26F, dz * rd * .28F));
            V sTip = sRoot.add(new V(dx * rw * .36F, Math.min(floor - sRoot.y() - .45F, height * .52F), dz * rd * .36F));
            sculptBlade(out, species, "apex_carapace_fauld_" + i, 0, mid, sRoot, sMid, sTip, rw * .95F, .62F, floor);
        }

        // Heavy swept obsidian shoulder pauldrons + lateral flank plates + molten seam rings
        for (int side : new int[]{-1, 1}) {
            V flRoot = new V(centre.x() + side * (width * .56F), midY - height * .16F, centre.z());
            V flMid = flRoot.add(new V(side * rw * .22F, height * .20F, -rd * .06F));
            V flTip = flRoot.add(new V(side * rw * .24F, Math.min(floor - flRoot.y() - .45F, height * .48F), rd * .08F));
            sculptBlade(out, species, "apex_flank_plate_" + side, 0, mid, flRoot, flMid, flTip, rd * 1.05F, .55F, floor, Z);

            V sh = new V(centre.x() + side * (rw * .96F), topY + height * .10F, centre.z());
            V shOut = sh.add(new V(side * rw * .58F, -height * .16F, depth * .12F));
            V shTip = sh.add(new V(side * rw * .90F, -height * .02F, depth * .26F));
            sculptBlade(out, species, "apex_pauldron_" + side, 0, sh, sh, shOut, shTip, rw * .88F, rd * .62F, floor, Y);
            sculptRing(out, species, "apex_pauldron_ring_" + side, 0, sh, shOut, shTip.sub(sh),
                    Math.max(rw, rd) * .45F, .26F, CRIMSON_VEIN, -3, floor);
        }
    }

    /** Organ 14 (Kaiju Archetype): Towering 3-row glowing Godzilla crystalline dorsal sail + shoulder bastions. */
    static void buildKaijuDorsalSpire(List<TissueChimera.Piece> out, String species, Box host, int hostPlan, float floor) {
        V centre = host.centre();
        float width = Math.max(4F, host.span(0)), height = Math.max(4F, host.span(1)), depth = Math.max(4F, host.span(2));
        float spireLen = com.codex.blacklight.forge.WingMath.clamp(Math.max(height, depth) * 1.60F, 15F, 38F);
        float spireW = com.codex.blacklight.forge.WingMath.clamp(spireLen * .24F, 2.0F, 4.8F);

        for (int i = 0; i < 6; i++) {
            float t = i / 5F;
            V root = hostPlan == 0
                    ? new V(centre.x(), host.low().y() + height * (.02F + .82F * t), host.high().z() + depth * .22F)
                    : new V(centre.x(), host.low().y() - height * .10F, host.low().z() + depth * (.04F + .90F * t));
            float env = 1.25F - .42F * Math.abs(t - .38F);
            V mid = hostPlan == 0
                    ? root.add(new V(0F, -spireLen * .42F * env, spireLen * .64F * env))
                    : root.add(new V(0F, -spireLen * .68F * env, spireLen * .34F * env));
            V tip = hostPlan == 0
                    ? root.add(new V(0F, -spireLen * .74F * env, spireLen * 1.18F * env))
                    : root.add(new V(0F, -spireLen * 1.18F * env, spireLen * .68F * env));
            sculptBlade(out, species, "kaiju_spire_center_" + i, 0, root, root, mid, tip, spireW * env, spireW * .34F, floor, X);
            sculptChain(out, species, "kaiju_spire_center_vein_" + i, 0, root,
                    new V[]{root, mid, tip},
                    new float[]{spireW * .24F, spireW * .20F, .07F},
                    new float[]{spireW * .24F, spireW * .20F, .07F},
                    PLASMA_CORE, -4, true, floor);
        }

        for (int side : new int[]{-1, 1}) {
            V bastion = new V(centre.x() + side * width * .52F, host.low().y() + height * .16F, centre.z() - depth * .08F);
            V bMid = bastion.add(new V(side * spireLen * .32F, -spireLen * .30F, spireLen * .14F));
            V bTip = bastion.add(new V(side * spireLen * .58F, -spireLen * .54F, spireLen * .28F));
            sculptBlade(out, species, "kaiju_bastion_" + side, 0, bastion, bastion, bMid, bTip, spireW * 1.05F, spireW * .36F, floor, Z);
            for (int i = 0; i < 4; i++) {
                float t = i / 3F;
                V root = hostPlan == 0
                        ? new V(centre.x() + side * width * .34F, host.low().y() + height * (.10F + .68F * t), host.high().z() + depth * .16F)
                        : new V(centre.x() + side * width * .36F, host.low().y() - height * .02F, host.low().z() + depth * (.12F + .74F * t));
                float env = .82F - .24F * Math.abs(t - .4F);
                V mid = root.add(new V(side * spireLen * .24F * env, -spireLen * .46F * env, spireLen * .42F * env));
                V tip = root.add(new V(side * spireLen * .42F * env, -spireLen * .78F * env, spireLen * .72F * env));
                sculptBlade(out, species, "kaiju_spire_flank_" + side + "_" + i, 0, root, root, mid, tip, spireW * .78F * env, spireW * .26F, floor);
                sculptChain(out, species, "kaiju_spire_flank_vein_" + side + "_" + i, 0, root,
                        new V[]{root, mid, tip},
                        new float[]{spireW * .16F, spireW * .14F, .05F},
                        new float[]{spireW * .16F, spireW * .14F, .05F},
                        CRIMSON_VEIN, -3, true, floor);
            }
        }
    }

    /** Organ 15 (Abyssal Archetype): 6 radial undulating eldritch scythe-tendrils with glowing plasma eye rings. */
    static void buildAbyssalTendrilCrown(List<TissueChimera.Piece> out, String species, Box host, int hostPlan, float floor) {
        V centre = host.centre();
        float width = Math.max(4F, host.span(0)), height = Math.max(4F, host.span(1)), depth = Math.max(4F, host.span(2));
        float len = com.codex.blacklight.forge.WingMath.clamp(Math.max(width * 2.1F, Math.max(height, depth) * 1.75F), 16F, 36F);
        float thick = com.codex.blacklight.forge.WingMath.clamp(len * .07F, .75F, 1.75F);
        V anchor = new V(centre.x(), host.low().y() + height * (hostPlan == 2 ? .12F : .26F), centre.z() + depth * .42F);

        for (int i = 0; i < 6; i++) {
            float u = (i / 5F - .5F) * 2F;
            double ang = u * Math.PI * .68;
            float sx = (float) Math.sin(ang), sy = -(float) Math.cos(ang);
            V socket = anchor.add(new V(sx * width * .36F, sy * height * .18F, depth * .12F));
            V p1 = socket.add(new V(sx * len * .38F, sy * len * .34F, len * .22F));
            V p2 = socket.add(new V(sx * len * .76F, sy * len * .66F, len * .38F));
            V p3 = socket.add(new V(sx * len * 1.02F, Math.min(floor - socket.y() - .45F, sy * len * .82F), len * .16F));
            sculptChain(out, species, "abyssal_tendril_" + i, 11, socket,
                    new V[]{socket, p1, p2, p3},
                    new float[]{thick * 1.25F, thick * .96F, thick * .68F, .14F},
                    new float[]{thick * 1.15F, thick * .90F, thick * .64F, .14F},
                    DARK_FLESH, -1, true, floor);
            sculptBlade(out, species, "abyssal_scythe_" + i, 11, socket, p2, p3,
                    p3.add(new V(sx * len * .22F, sy * len * .14F, -len * .26F)),
                    thick * 1.45F, thick * .42F, floor);
            sculptRing(out, species, "abyssal_node_" + i, 11, socket, p2, p3.sub(p1),
                    thick * 1.05F, thick * .24F, PLASMA_CORE, -4, floor);
        }
    }

    /** Organ 16 (Kaiju Archetype): Forward-swept behemoth brow horns & lower-jaw tusks without an angel halo. */
    static void buildBehemothHorns(List<TissueChimera.Piece> out, String species, Box host, int hostPlan, float floor) {
        V centre = host.centre();
        float width = Math.max(4F, host.span(0)), height = Math.max(4F, host.span(1)), depth = Math.max(4F, host.span(2));
        float len = com.codex.blacklight.forge.WingMath.clamp(Math.max(width, height) * 1.05F, 9.5F, 24F);
        float thick = com.codex.blacklight.forge.WingMath.clamp(len * .13F, .85F, 2.1F);
        float browY = host.low().y() + height * (hostPlan == 0 ? .04F : .14F);
        float frontZ = host.low().z() - depth * .08F;

        for (int side : new int[]{-1, 1}) {
            V root = new V(centre.x() + side * width * .26F, browY, frontZ);
            V mid = root.add(new V(side * len * .42F, -len * .32F, -len * .38F));
            V tip = root.add(new V(side * len * .58F, -len * .76F, -len * .72F));
            sculptChain(out, species, "behemoth_horn_" + side, 0, root,
                    new V[]{root, mid, tip},
                    new float[]{thick * 1.35F, thick * .92F, .12F},
                    new float[]{thick * 1.20F, thick * .82F, .10F},
                    OBSIDIAN_PLATE, -1, true, floor);
            sculptChain(out, species, "behemoth_horn_vein_" + side, 0, root,
                    new V[]{root, mid, tip},
                    new float[]{thick * .34F, thick * .28F, .06F},
                    new float[]{thick * .34F, thick * .28F, .06F},
                    PLASMA_CORE, -4, true, floor);

            V tRoot = new V(centre.x() + side * width * .20F, browY + height * .26F, frontZ - depth * .08F);
            V tMid = tRoot.add(new V(side * len * .16F, -len * .06F, -len * .28F));
            V tTip = tRoot.add(new V(side * len * .22F, -len * .34F, -len * .46F));
            sculptBlade(out, species, "behemoth_tusk_" + side, 0, tRoot, tRoot, tMid, tTip, thick * 1.10F, thick * .35F, floor);
        }
    }
}
