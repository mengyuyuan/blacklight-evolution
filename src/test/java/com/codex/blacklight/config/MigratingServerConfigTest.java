package com.codex.blacklight.config;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import com.electronwill.nightconfig.core.io.WritingMode;
import com.electronwill.nightconfig.toml.TomlParser;
import com.electronwill.nightconfig.toml.TomlWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraftforge.common.ForgeConfigSpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class MigratingServerConfigTest {
    @TempDir Path directory;

    @Test void diskMigrationIsGuardedAndCustomValuesSurviveReload() throws Exception {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        var spec = InfectionEcologyConfig.SPEC;
        var old = CommentedConfig.inMemory();
        spec.correct(old);
        old.set("worldInfectedCap", 48);
        old.set("cityInfectedCap", 143);
        old.set("worldRegionalShare", .25);
        old.set("cityRegionalShare", .63);
        var path = directory.resolve("ecology.toml");
        Files.writeString(path, new TomlWriter().writeToString(old));
        var owner = new AtomicReference<MigratingServerConfig>();
        var wrapper = new MigratingServerConfig(spec, () -> {
            assertTrue(CompletableFuture.supplyAsync(() -> owner.get().isCorrecting()).join());
            InfectionEcologyConfig.migrateDensityDefaults();
            assertTrue(owner.get().isCorrecting());
        });
        owner.set(wrapper);
        try (var file = CommentedFileConfig.builder(path).sync().preserveInsertionOrder()
                .autosave().writingMode(WritingMode.REPLACE).build()) {
            file.load();
            wrapper.acceptConfig(file);
            assertFalse(wrapper.isCorrecting());
            var saved = new TomlParser().parse(Files.readString(path));
            assertTrue(wrapper.isCorrect(saved));
            assertEquals(Boolean.TRUE, saved.get("densityDefaultsMigrated"));
            assertEquals(96, (int)saved.get("worldInfectedCap"));
            assertEquals(143, (int)saved.get("cityInfectedCap"));
            assertEquals(.35, (double)saved.get("worldRegionalShare"));
            assertEquals(.63, (double)saved.get("cityRegionalShare"));
            // After migration a server owner may deliberately choose the previous value.
            saved.set("worldInfectedCap", 48);
            Files.writeString(path, new TomlWriter().writeToString(saved));
            file.load();
            wrapper.afterReload();
            assertEquals(48, InfectionEcologyConfig.WORLD_CAP.get().intValue());
            wrapper.acceptConfig(file);
            assertEquals(48, InfectionEcologyConfig.WORLD_CAP.get().intValue());
            assertTrue(spec.isCorrect(new TomlParser().parse(Files.readString(path))));
        } finally {
            wrapper.acceptConfig(null);
        }
    }

    @Test void remoteValuesAndUnloadDoNotRunFileMigrations() {
        var builder = new ForgeConfigSpec.Builder();
        var value = builder.define("enabled", true);
        var calls = new AtomicInteger();
        var wrapper = new MigratingServerConfig(builder.build(), calls::incrementAndGet);
        var packet = CommentedConfig.inMemory();
        wrapper.correct(packet);
        packet.set("enabled", false);
        wrapper.acceptConfig(packet);
        assertFalse(value.get());
        wrapper.acceptConfig(null);
        assertFalse(wrapper.delegate().isLoaded());
        assertFalse(wrapper.isCorrecting());
        assertEquals(0, calls.get());
    }

    @Test void aFailedMigrationCannotDisableLaterReloads() {
        var builder = new ForgeConfigSpec.Builder();
        builder.define("enabled", false);
        var wrapper = new MigratingServerConfig(builder.build(), () -> { throw new IllegalStateException("migration"); });
        try (var file = CommentedFileConfig.builder(directory.resolve("case.toml")).sync().build()) {
            var thrown = assertThrows(IllegalStateException.class, () -> wrapper.acceptConfig(file));
            assertEquals("migration", thrown.getMessage());
            assertFalse(wrapper.isCorrecting());
        } finally {
            wrapper.acceptConfig(null);
        }
    }
}
