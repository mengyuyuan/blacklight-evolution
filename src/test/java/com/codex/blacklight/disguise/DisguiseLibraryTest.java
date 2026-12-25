package com.codex.blacklight.disguise;

import io.netty.buffer.Unpooled;
import com.codex.blacklight.network.MorphPayloads.LibraryEdit;
import io.netty.handler.codec.DecoderException;
import net.minecraft.nbt.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.core.RegistryAccess;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class DisguiseLibraryTest {
    private static DisguiseIdentity identity(int variant){var tag=new CompoundTag();tag.putInt("Variant",variant);return new DisguiseIdentity("minecraft:cat","animal",tag);}
    @Test void distinctAppearancesSurviveAndDuplicatesDoNotEvict(){
        var a=identity(1);var b=identity(2);var library=DisguiseLibrary.EMPTY.remember(a).remember(b);
        assertEquals(List.of(b,a),library.identities());assertSame(library,library.remember(a));
        assertThrows(UnsupportedOperationException.class,()->library.identities().clear());
    }
    @Test void boundedCollectionRejectsStaleOrForgedSelections(){
        var library=DisguiseLibrary.EMPTY;
        for(int n=0;n<100;n++)library=library.remember(identity(n));
        assertEquals(64,library.identities().size());assertEquals(identity(99),library.select(library.revision(),0));
        assertEquals(identity(36),library.select(library.revision(),63));
        assertNull(library.select(library.revision()-1,0));assertNull(library.select(library.revision(),-1));assertNull(library.select(library.revision(),64));
    }
    @Test void cosmeticItemNbtCannotMakeAnOversizedCollectionPacket(){
        var tag=new CompoundTag();tag.putInt("Variant",4);tag.putString("HandItems","x".repeat(100000));
        var original=new DisguiseIdentity("minecraft:cat","animal",tag);var compact=original.compact();
        assertEquals(4,compact.appearance().getInt("Variant"));assertFalse(compact.appearance().contains("HandItems"));
        assertTrue(original.appearance().contains("HandItems"));
        tag=new CompoundTag();tag.putString("Variant","x".repeat(2000));assertTrue(new DisguiseIdentity("minecraft:cat","animal",tag).compact().appearance().isEmpty());
    }
    @Test void savedLibraryRoundTripsAndMalformedSaveIsRejected(){
        var library=DisguiseLibrary.EMPTY.remember(identity(4)).remember(identity(7));
        var nbt=DisguiseLibrary.CODEC.encodeStart(NbtOps.INSTANCE,library).getOrThrow(false, message -> { throw new AssertionError(message); });
        assertEquals(library,DisguiseLibrary.CODEC.parse(NbtOps.INSTANCE,nbt).getOrThrow(false, message -> { throw new AssertionError(message); }));
        var bad=new CompoundTag();bad.putInt("revision",-1);bad.put("identities",new ListTag());
        assertTrue(DisguiseLibrary.CODEC.parse(NbtOps.INSTANCE,bad).error().isPresent());
    }
    @Test void fullLibraryFitsForgeEnvelopeAndRoundTrips(){
        var library=DisguiseLibrary.EMPTY;
        for(int n=0;n<64;n++){var tag=new CompoundTag();tag.putInt("Variant",n);tag.putString("Cosmetic","a".repeat(430));library=library.remember(new DisguiseIdentity("minecraft:"+"a".repeat(118),"a".repeat(32),tag));}
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try{DisguiseLibrary.STREAM_CODEC.encode(buffer,library);assertTrue(buffer.readableBytes()<48000);assertEquals(library,DisguiseLibrary.STREAM_CODEC.decode(buffer));assertFalse(buffer.isReadable());}
        finally{buffer.release();}
    }
    @Test void oversizedNetworkListIsRejectedBeforeEntryAllocation(){
        for(int count:new int[]{-1,65,Integer.MAX_VALUE}){
            var buffer=new FriendlyByteBuf(Unpooled.buffer());
            try{buffer.writeVarInt(0);buffer.writeVarInt(count);assertThrows(DecoderException.class,()->DisguiseLibrary.STREAM_CODEC.decode(buffer));}
            finally{buffer.release();}
        }
    }

    @Test void morphProfileRoundTripsAndRebindsClearDuplicatesPreservingFavorites() {
        var stats = new MorphStatsSnapshot(2500F, 28F, 8F, 2F, 0.32F, 0.75F, 0F, 1.5F, 3.2F, 2.7F, true, true);
        var skills = MorphKeyPool.assignRandomKeys(List.of(
                new CapturedSkill("s1", "Pounce", CapturedSkill.SkillKind.PRESET_BOSS, 60, 0, "pounce"),
                new CapturedSkill("s2", "Slam", CapturedSkill.SkillKind.NATIVE_MELEE, 40, 0, "slam")
        ), 42L);
        var profile = new MorphProfile(stats, skills, false);
        var fullHunter = new DisguiseIdentity("blacklight:blacklight_hunter", "blacklight", new CompoundTag(), profile);

        var lib = DisguiseLibrary.EMPTY.upsertCapture(fullHunter);
        assertEquals(1, lib.identities().size());

        var partialStats = new MorphStatsSnapshot(1750F, 19.6F, 5.6F, 1.4F, 0.32F, 0.75F, 0F, 1.5F, 3.2F, 2.7F, false, false);
        var partialHunter = new DisguiseIdentity("blacklight:blacklight_hunter", "blacklight", new CompoundTag(),
                new MorphProfile(partialStats, List.of(skills.get(0)), false));
        lib = lib.upsertCapture(partialHunter);
        assertTrue(lib.identities().get(0).profile().stats().fullCapture());
        assertEquals(2, lib.identities().get(0).profile().skills().size());

        int key0 = lib.identities().get(0).profile().skills().get(0).boundKeyCode();
        lib = lib.rebindSkill(lib.revision(), 0, 1, key0);
        assertEquals(0, lib.identities().get(0).profile().skills().get(0).boundKeyCode());
        assertEquals(key0, lib.identities().get(0).profile().skills().get(1).boundKeyCode());

        lib = lib.toggleFavorite(lib.revision(), 0);
        assertTrue(lib.identities().get(0).profile().favorite());

        lib = lib.upsertCapture(fullHunter);
        assertTrue(lib.identities().get(0).profile().favorite());
        assertEquals(0, lib.identities().get(0).profile().skills().get(0).boundKeyCode());
        assertEquals(key0, lib.identities().get(0).profile().skills().get(1).boundKeyCode());

        var nbt = DisguiseLibrary.CODEC.encodeStart(NbtOps.INSTANCE, lib).getOrThrow(false, message -> { throw new AssertionError(message); });
        var decoded = DisguiseLibrary.CODEC.parse(NbtOps.INSTANCE, nbt).getOrThrow(false, message -> { throw new AssertionError(message); });
        assertEquals(lib, decoded);
    }

    @Test void infectedHostSpeciesNbtSurvivesCompactAndRemainsDistinct() {
        var wolfHost = new CompoundTag();
        wolfHost.putString("Type", "minecraft:wolf");
        wolfHost.putString("Family", "ground");
        wolfHost.putBoolean("Quadruped", true);
        wolfHost.putFloat("BodyScale", 1.0F);
        var wolfApp = new CompoundTag();
        wolfApp.put("BlacklightHost", wolfHost);
        wolfApp.putLong("BlacklightTissueAge", 4800L);

        var zombieHost = new CompoundTag();
        zombieHost.putString("Type", "minecraft:zombie");
        zombieHost.putString("Family", "ground");
        zombieHost.putBoolean("Humanoid", true);
        zombieHost.putFloat("BodyScale", 1.0F);
        var zombieApp = new CompoundTag();
        zombieApp.put("BlacklightHost", zombieHost);
        zombieApp.putLong("BlacklightTissueAge", 4800L);

        var wolfId = new DisguiseIdentity("blacklight:infected_host", "blacklight", wolfApp).compact();
        var zombieId = new DisguiseIdentity("blacklight:infected_host", "blacklight", zombieApp).compact();

        assertEquals("minecraft:wolf", wolfId.appearance().getCompound("BlacklightHost").getString("Type"));
        assertEquals("minecraft:zombie", zombieId.appearance().getCompound("BlacklightHost").getString("Type"));

        var lib = DisguiseLibrary.EMPTY.upsertCapture(wolfId).upsertCapture(zombieId);
        assertEquals(2, lib.identities().size());

        var nbt = DisguiseLibrary.CODEC.encodeStart(NbtOps.INSTANCE, lib).getOrThrow(false, message -> { throw new AssertionError(message); });
        var decoded = DisguiseLibrary.CODEC.parse(NbtOps.INSTANCE, nbt).getOrThrow(false, message -> { throw new AssertionError(message); });
        assertEquals(lib, decoded);

        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            DisguiseLibrary.STREAM_CODEC.encode(buf, lib);
            assertEquals(lib, DisguiseLibrary.STREAM_CODEC.decode(buf));
            assertFalse(buf.isReadable());
        } finally {
            buf.release();
        }
    }

    @Test void fullMaxSkillModdedLibraryFitsS2cEnvelopeAndRoundTrips() {
        var library = DisguiseLibrary.EMPTY;
        var skills = List.of(
                new CapturedSkill("goal:AcidSpit", "Acid Spit", CapturedSkill.SkillKind.AI_GOAL, 60, MorphKeyPool.MOUSE_LEFT, "com.mod.very.long.package." + "x".repeat(160)),
                new CapturedSkill("goal:SlamAttack", "Slam Attack", CapturedSkill.SkillKind.AI_GOAL, 60, MorphKeyPool.MOUSE_RIGHT, "com.mod.very.long.package." + "y".repeat(160)),
                new CapturedSkill("goal:LeapPounce", "Leap Pounce", CapturedSkill.SkillKind.AI_GOAL, 60, 82, "com.mod.very.long.package." + "z".repeat(160)),
                new CapturedSkill("goal:RoarBlast", "Roar Blast", CapturedSkill.SkillKind.AI_GOAL, 60, 70, "com.mod.very.long.package." + "u".repeat(160)),
                new CapturedSkill("goal:SpineVolley", "Spine Volley", CapturedSkill.SkillKind.AI_GOAL, 60, 86, "com.mod.very.long.package." + "v".repeat(160)),
                new CapturedSkill("goal:FlameSpray", "Flame Spray", CapturedSkill.SkillKind.AI_GOAL, 60, 71, "com.mod.very.long.package." + "w".repeat(160))
        );
        var stats = new MorphStatsSnapshot(200F, 12F, 4F, 1F, 0.3F, 0.7F, 0.1F, 1.0F, 2.0F, 1.8F, true, true);
        var profile = new MorphProfile(stats, skills, false);
        for (int n = 0; n < DisguiseLibrary.LIMIT; n++) {
            var tag = new CompoundTag();
            tag.putInt("Variant", n);
            tag.putString("Cosmetic", "c".repeat(380));
            library = library.remember(new DisguiseIdentity("modid:custom_boss_species_" + n, "modid", tag, profile));
        }
        assertEquals(DisguiseLibrary.LIMIT, library.identities().size());

        var fieldBuf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            DisguiseLibrary.STREAM_CODEC.encode(fieldBuf, library);
            int fieldBytes = fieldBuf.readableBytes();
            assertTrue(fieldBytes > 65_536 && fieldBytes < com.codex.blacklight.forge.ForgePayloadRegistrar.MAX_S2C_PACKET_BYTES,
                    "Unexpected encoded size: " + fieldBytes);
            byte[] encoded = new byte[fieldBytes];
            fieldBuf.getBytes(0, encoded);
            assertEquals(library, DisguiseLibrary.STREAM_CODEC.decode(fieldBuf));
            assertFalse(fieldBuf.isReadable());

            var pkt = new com.codex.blacklight.network.AttachmentSyncPayload(1, java.util.UUID.randomUUID(),
                    new net.minecraft.resources.ResourceLocation("minecraft", "overworld"),
                    java.util.Map.of("disguise_library", encoded));
            var pktBuf = new FriendlyByteBuf(Unpooled.buffer());
            try {
                com.codex.blacklight.network.AttachmentSyncPayload.STREAM_CODEC.encode(pktBuf, pkt);
                assertTrue(pktBuf.readableBytes() <= com.codex.blacklight.forge.ForgePayloadRegistrar.MAX_S2C_PACKET_BYTES);
                var decodedPkt = com.codex.blacklight.network.AttachmentSyncPayload.STREAM_CODEC.decode(pktBuf);
                assertArrayEquals(encoded, decodedPkt.fields().get("disguise_library"));
            } finally {
                pktBuf.release();
            }
        } finally {
            fieldBuf.release();
        }
    }

    @Test void identicalUpsertAtNonZeroIndexPreservesOrderAndRevisionAndEmptyCompactFastPaths() {
        var stats = new MorphStatsSnapshot(40F, 6F, 2F, 0F, 0.25F, 0F, 0F, 0.6F, 1.9F, 1.6F, false, true);
        var skills = List.of(new CapturedSkill("native_melee", "Melee", CapturedSkill.SkillKind.NATIVE_MELEE, 10, MorphKeyPool.MOUSE_LEFT, "doHurtTarget"));
        var profile = new MorphProfile(stats, skills, false);
        var first = new DisguiseIdentity("minecraft:zombie", "undead", new CompoundTag(), profile);
        var second = new DisguiseIdentity("minecraft:skeleton", "undead", new CompoundTag(), profile);

        var mutableEmpty = new CompoundTag();
        var mutableId = new DisguiseIdentity("minecraft:zombie", "undead", mutableEmpty, profile);
        var compacted = mutableId.compact();
        assertEquals(mutableId, compacted);
        mutableEmpty.putInt("Mutated", 1);
        assertTrue(compacted.appearance().isEmpty());

        var oversizedTag = new CompoundTag();
        oversizedTag.putInt("Variant", 3);
        oversizedTag.putString("HandItems", "z".repeat(4096));
        var trimmed = new DisguiseIdentity("minecraft:husk", "undead", oversizedTag, profile).compact();
        assertEquals(3, trimmed.appearance().getInt("Variant"));
        assertFalse(trimmed.appearance().contains("HandItems"));

        var lib = DisguiseLibrary.EMPTY.upsertCapture(first).upsertCapture(second);
        int revBefore = lib.revision();
        assertSame(lib, lib.upsertCapture(first));
        assertEquals(revBefore, lib.revision());
        assertEquals("minecraft:skeleton", lib.identities().get(0).type());

        var overlong = new DisguiseIdentity("x".repeat(200), "other", new CompoundTag(), profile);
        assertSame(lib, lib.remember(overlong));
        assertSame(lib, lib.upsertCapture(overlong));

        var allFavs = DisguiseLibrary.EMPTY;
        var favProfile = new MorphProfile(stats, skills, true);
        for (int i = 0; i < DisguiseLibrary.LIMIT; i++) {
            allFavs = allFavs.upsertCapture(new DisguiseIdentity("mod:fav_" + i, "other", new CompoundTag(), favProfile));
        }
        assertEquals(DisguiseLibrary.LIMIT, allFavs.identities().size());
        var nonFav = new DisguiseIdentity("mod:non_fav", "other", new CompoundTag(), profile);
        assertSame(allFavs, allFavs.upsertCapture(nonFav));

        var infStats = new MorphStatsSnapshot(40F, 6F, 2F, 0F, 0.25F, 0F, 0F, 0.6F, 1.9F, 1.6F, true, true);
        var infZombie = new DisguiseIdentity("minecraft:zombie", "undead", new CompoundTag(), new MorphProfile(infStats, skills, false));
        var plainZombie = new DisguiseIdentity("minecraft:zombie", "undead", new CompoundTag(), profile);
        var mergedLib = DisguiseLibrary.EMPTY.upsertCapture(infZombie).upsertCapture(plainZombie);
        assertTrue(mergedLib.identities().get(0).profile().stats().nativeInfected());
    }

    @Test void volatileInfectionAgeCoreAndEquipmentDeduplicateAndUpgradeToStrongest() {
        var skills = List.of(new CapturedSkill("native_melee", "Melee", CapturedSkill.SkillKind.NATIVE_MELEE, 10, MorphKeyPool.MOUSE_LEFT, "doHurtTarget"));
        var tagA = new CompoundTag();
        tagA.putString("BlacklightNativeCore", "muscle");
        tagA.putLong("BlacklightNativeAge", 240L);
        tagA.putInt("Age", 0);
        tagA.putString("HandItems", "sword");
        var id28 = new DisguiseIdentity("spore:necroptera", "spore", tagA,
                new MorphProfile(new MorphStatsSnapshot(28F, 6F, 2F, 0F, 0.25F, 0F, 0F, 0.9F, 1.2F, 0.9F, true, true), skills, false));

        var tagB = new CompoundTag();
        tagB.putString("BlacklightNativeCore", "tendril");
        tagB.putLong("BlacklightNativeAge", 5400L);
        tagB.putInt("Age", 1200);
        tagB.putString("HandItems", "none");
        var id41 = new DisguiseIdentity("spore:necroptera", "spore", tagB,
                new MorphProfile(new MorphStatsSnapshot(41F, 8F, 3F, 0F, 0.25F, 0F, 0F, 0.9F, 1.2F, 0.9F, true, true), skills, false));

        var tagC = new CompoundTag();
        tagC.putLong("BlacklightNativeAge", 9999L);
        var id31Fav = new DisguiseIdentity("spore:necroptera", "spore", tagC,
                new MorphProfile(new MorphStatsSnapshot(31F, 7F, 2F, 0F, 0.25F, 0F, 0F, 0.9F, 1.2F, 0.9F, true, true), skills, true));

        assertTrue(id28.matchesAppearance(id41));

        var lib = DisguiseLibrary.EMPTY.upsertCapture(id31Fav).upsertCapture(id41);
        assertEquals(1, lib.identities().size());
        assertEquals(41F, lib.identities().get(0).profile().stats().maxHealth(), 0.01F);
        assertTrue(lib.identities().get(0).profile().favorite());

        int rev = lib.revision();
        assertSame(lib, lib.upsertCapture(id28));
        assertEquals(rev, lib.revision());
        assertEquals(41F, lib.identities().get(0).profile().stats().maxHealth(), 0.01F);

        var loaded = new DisguiseLibrary(5, List.of(id28, id41, id31Fav));
        assertEquals(1, loaded.identities().size());
        assertEquals(41F, loaded.identities().get(0).profile().stats().maxHealth(), 0.01F);
        assertTrue(loaded.identities().get(0).profile().favorite());

        var babyTag = new CompoundTag();
        babyTag.putInt("Age", -20000);
        var babyAdultLib = DisguiseLibrary.EMPTY
                .upsertCapture(new DisguiseIdentity("minecraft:cow", "animal", new CompoundTag(), id28.profile()))
                .upsertCapture(new DisguiseIdentity("minecraft:cow", "animal", babyTag, id28.profile()));
        assertEquals(2, babyAdultLib.identities().size());
    }

    @Test void libraryEditMatchesFullSnapshotAndRequestsRepairOnAGap() {
        var owner=new java.util.UUID(1,2);
        var lib=DisguiseLibrary.EMPTY;
        for(int i=0;i<64;i++)lib=lib.remember(identity(i));
        var edit=new LibraryEdit(owner,lib.revision(),64,42,-1,0);
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try {
            DisguiseLibrary.STREAM_CODEC.encode(buffer,lib);
            int full=buffer.readableBytes();
            var client=DisguiseLibrary.STREAM_CODEC.decode(buffer);
            buffer.clear();
            LibraryEdit.STREAM_CODEC.encode(buffer,edit);
            int bytes=buffer.readableBytes();
            assertTrue(bytes<40 && bytes*10<full);
            var decoded=LibraryEdit.STREAM_CODEC.decode(buffer);
            assertEquals(edit,decoded);
            var next=decoded.apply(client);
            assertEquals(lib.toggleFavorite(lib.revision(),42),next);
            assertNull(decoded.apply(next));
            assertNull(decoded.apply(DisguiseLibrary.EMPTY));
            assertNull(new LibraryEdit(owner,client.revision(),63,42,-1,0).apply(client));
            assertNull(new LibraryEdit(owner,client.revision(),64,67,-1,0).apply(client));
            System.out.println("Library owner payload fullBytes="+full+" favoriteBytes="+bytes);
        } finally {buffer.release();}
    }

    @Test void editHandlesKeyConflictsAndRevisionWrap() {
        var stats = new MorphStatsSnapshot(2500F, 28F, 8F, 2F, 0.32F, 0.75F, 0F, 1.5F, 3.2F, 2.7F, true, true);
        var skills = MorphKeyPool.assignRandomKeys(List.of(
                new CapturedSkill("s1", "Pounce", CapturedSkill.SkillKind.PRESET_BOSS, 60, 0, "pounce"),
                new CapturedSkill("s2", "Slam", CapturedSkill.SkillKind.NATIVE_MELEE, 40, 0, "slam")
        ), 42L);
        var profile = new MorphProfile(stats, skills, false);
        var fullHunter = new DisguiseIdentity("blacklight:blacklight_hunter", "blacklight", new CompoundTag(), profile);
        var lib=new DisguiseLibrary(Integer.MAX_VALUE,List.of(fullHunter));
        int first=skills.get(0).boundKeyCode();
        var update=new LibraryEdit(new java.util.UUID(2,3),lib.revision(),1,0,1,first);
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try {
            LibraryEdit.STREAM_CODEC.encode(buffer,update);
            assertTrue(buffer.readableBytes()<40);
            var next=LibraryEdit.STREAM_CODEC.decode(buffer).apply(lib);
            assertEquals(lib.rebindSkill(lib.revision(),0,1,first),next);
            assertEquals(0,next.revision());
            assertEquals(0,next.identities().get(0).profile().skills().get(0).boundKeyCode());
            assertEquals(first,next.identities().get(0).profile().skills().get(1).boundKeyCode());
        } finally {buffer.release();}
    }
}
