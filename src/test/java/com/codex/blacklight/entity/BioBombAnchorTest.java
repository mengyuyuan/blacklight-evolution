package com.codex.blacklight.entity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BioBombAnchorTest {
    private static BioBombAnchor onFace(int id, BlockPos block, Direction face) {
        Vec3 normal = Vec3.atLowerCornerOf(face.getNormal());
        return new BioBombAnchor(id, block, face, Vec3.atCenterOf(block).add(normal.scale(.5)));
    }

    private static BioBombAnchor wall(int id, int x) {
        return onFace(id, new BlockPos(x, 0, 0), Direction.SOUTH);
    }

    // The static offsets follow a variable number of dynamic entity and prop links.
    private static List<BioBombAnchor> roundTrip(Vec3 origin, List<BioBombAnchor> anchors,
                                                 List<Vec3> moving, boolean residue) {
        List<Vec3> offsets = new ArrayList<>(moving);
        StringBuilder tags = new StringBuilder();
        for (BioBombAnchor anchor : anchors) {
            anchor.describe(tags, BlockPos.containing(origin));
            offsets.add(anchor.point().subtract(origin));
        }
        StringBuilder frame = new StringBuilder();
        for (Vec3 offset : offsets) {
            if (frame.length() > 0) frame.append(';');
            frame.append(offset.x).append(',').append(offset.y).append(',').append(offset.z);
        }
        frame.append(residue ? ";!R" : ";!A").append(tags).append(";@2147483650");
        for (int i = 0; i < moving.size(); i++) frame.append(':').append(900 + i);
        return BioBombAnchor.decode(frame.toString(), origin, offsets);
    }

    @Test void allSixFacesRoundTripAtLargeSignedCoordinatesAfterMovingLinks() {
        Vec3 origin = new Vec3(-29_000_000.875, -17.25, 24_000_000.125);
        BlockPos base = BlockPos.containing(origin);
        List<BioBombAnchor> expected = new ArrayList<>();
        int id = 0;
        for (Direction face : Direction.values()) {
            BioBombAnchor a = onFace(id++, base.relative(face.getOpposite(), 3), face);
            assertEquals(Vec3.atLowerCornerOf(face.getNormal()), a.normal());
            assertEquals(face != Direction.UP && face != Direction.DOWN, a.wall());
            expected.add(a);
        }
        List<Vec3> moving = List.of(new Vec3(-1, 0, 2), new Vec3(1.5, -.25, 0));
        assertEquals(expected, roundTrip(origin, expected, moving, false));
    }

    @Test void wireTagPreservesPartialBlockAndExplicitOwnerOfAnEdge() {
        Vec3 origin = new Vec3(-10.125, 64.75, 2.5);
        BlockPos base = BlockPos.containing(origin);
        BlockPos block = base.offset(-4, -1, 2);
        Vec3 edge = Vec3.atLowerCornerOf(block).add(1, .5, .125);
        var anchor = new BioBombAnchor(71, block, Direction.UP, edge);
        var encoded = new StringBuilder();
        anchor.describe(encoded, base);
        assertEquals(":71/1/-4/-1/2", encoded.toString());
        assertNotEquals(block, BlockPos.containing(edge));
        assertEquals(List.of(anchor), roundTrip(origin, List.of(anchor), List.of(), false));
    }

    @Test void removingNeighboursAndMovingLinksKeepsSurvivingIdsAndPointsDuringResidue() {
        Vec3 origin = new Vec3(.25, .75, 4);
        var first = wall(2, -4);
        var middle = wall(33, 0);
        var last = wall(12, 4);
        var active = roundTrip(origin, List.of(first, middle, last), List.of(new Vec3(2, 1, 1)), false);
        var residue = roundTrip(origin, List.of(middle, last), List.of(), true);
        assertEquals(List.of(middle, last), residue);
        assertEquals(active.subList(1, 3), residue);
        assertThrows(UnsupportedOperationException.class, () -> residue.remove(0));
    }

    @Test void samplingSpreadsAcrossTheWholeWallBeforeFillingItsFirstCorner() {
        var pool = List.of(wall(0, 0), wall(1, 1), wall(2, 2), wall(3, 4), wall(4, 8));
        List<BioBombAnchor> chosen = new ArrayList<>();
        BioBombAnchor.choose(pool, chosen, 3, 0);
        assertEquals(List.of(pool.get(0), pool.get(4), pool.get(3)), chosen);
        List<BioBombAnchor> repeated = new ArrayList<>();
        BioBombAnchor.choose(pool, repeated, 3, 0);
        assertEquals(chosen, repeated);
    }

    @Test void adjacentSeamAndDuplicateHitsDoNotConsumeAdditionalSlots() {
        var first = new BioBombAnchor(0, BlockPos.ZERO, Direction.SOUTH, new Vec3(.95, .1, 1));
        var sameBlock = new BioBombAnchor(1, BlockPos.ZERO, Direction.NORTH, new Vec3(.05, .9, 0));
        var seam = new BioBombAnchor(2, new BlockPos(1, 0, 0), Direction.SOUTH, new Vec3(1.05, .1, 1));
        var other = wall(3, 3);
        List<BioBombAnchor> chosen = new ArrayList<>();
        BioBombAnchor.choose(List.of(first, first, sameBlock, seam, other), chosen, 10, 0);
        assertEquals(List.of(first, other), chosen);
        BioBombAnchor.choose(List.of(seam, other), chosen, 10, 0);
        assertEquals(List.of(first, other), chosen);
    }

    @Test void wallCeilingAndGroundSelectionsRemainDistinctAndFitOneFullFrame() {
        List<BioBombAnchor> pool = new ArrayList<>();
        for (int i = 0; i < 13; i++) pool.add(wall(i, i - 6));
        for (int i = 0; i < 4; i++)
            pool.add(onFace(60 + i, new BlockPos(i - 2, 5, 0), Direction.DOWN));
        for (int i = 0; i < 10; i++)
            pool.add(onFace(48 + i, new BlockPos(i - 5, -3, 0), Direction.UP));
        List<BioBombAnchor> chosen = new ArrayList<>();
        BioBombAnchor.choose(pool, chosen, 10, 0);
        BioBombAnchor.choose(pool, chosen, 2, 1);
        BioBombAnchor.choose(pool, chosen, 6, 2);
        assertEquals(10, chosen.stream().filter(BioBombAnchor::wall).count());
        assertEquals(2, chosen.stream().filter(a -> a.face() == Direction.DOWN).count());
        assertEquals(6, chosen.stream().filter(a -> a.face() == Direction.UP).count());
        assertEquals(BioBombAnchor.LIMIT, chosen.size());
        assertEquals(chosen, roundTrip(new Vec3(0, 0, 3), chosen, Collections.nCopies(18, Vec3.ZERO), false));
    }

    @Test void legacyMissingAndMalformedDataNeverProducesAPartialContactList() {
        Vec3 center = new Vec3(.5, .5, .5);
        List<Vec3> offsets = List.of(center, center);
        for (String frame : List.of("", "0,0,1;@35:93", ";!A;@35", ";!R:0/2/0/0/0",
                ";@35;!A:0/2/0/0/0", ";!A:1/2/0/0;@35", ";!A:1/2/0/0/0/9;@35",
                ";!A:0/2/0/0/0:bad/2/0/0/0;@35", ";!A:0/2/0/0/0:1/2/0/0/x;@35",
                ";!R:-1/2/0/0/0;@35", ";!A:72/2/0/0/0;@35", ";!X:0/2/0/0/0;@35", ";!A:0/2/0/0/0:0/2/0/0/0;@35", ";!A:0/-1/0/0/0;@35",
                ";!R:0/6/0/0/0;@35", ";!A:0/2/2147483648/0/0;@35")) {
            assertTrue(BioBombAnchor.decode(frame, Vec3.ZERO, offsets).isEmpty(), frame);
        }
        String tag = ":0/2/0/0/0";
        String oversized = ";!A" + tag.repeat(BioBombAnchor.LIMIT + 1) + ";@35";
        assertTrue(BioBombAnchor.decode(oversized, Vec3.ZERO,
                Collections.nCopies(BioBombAnchor.LIMIT + 1, center)).isEmpty());
        assertTrue(BioBombAnchor.decode(";!A" + tag + ";@35", Vec3.ZERO, List.of()).isEmpty());
    }

    @Test void contactMustBeFiniteAndNearItsClaimedBlock() {
        String frame = ";!A:0/2/0/0/0;@35";
        for (Vec3 offset : List.of(new Vec3(Double.NaN, 0, 0), new Vec3(0, Double.POSITIVE_INFINITY, 0),
                new Vec3(0, 0, Double.NEGATIVE_INFINITY), new Vec3(8, .5, .5))) {
            assertTrue(BioBombAnchor.decode(frame, Vec3.ZERO, List.of(offset)).isEmpty(), offset.toString());
        }
    }

    @Test void weaponContactKeepsItsWorldPositionAcrossMovementAndPacketSkew() {
        var point=new Vec3(4.0,7.125,-2.75);
        var relative=new Vec3(3.75,.625,1.5);
        var expected=new BioBombAnchor(7,new BlockPos(4,7,-3),Direction.WEST,point);
        String snap="3.75,.625,1.5;#0.25/6.5/-4.25;!A:7/4/4/1/2;@125";
        for (Vec3 current:List.of(Vec3.ZERO,new Vec3(-2,6,-4),new Vec3(4,7,-1))) {
            assertEquals(List.of(expected),BioBombAnchor.decode(snap,current,List.of(relative)));
        }
        for (String invalid:List.of("NaN","1234567890","-Infinity","abc")) {
            assertTrue(BioBombAnchor.decode(snap.replace("0.25",invalid),Vec3.ZERO,List.of(relative)).isEmpty());
        }
    }
}
