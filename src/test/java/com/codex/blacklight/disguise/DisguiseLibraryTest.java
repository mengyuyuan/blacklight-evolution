package com.codex.blacklight.disguise;

import io.netty.buffer.Unpooled;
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
}
