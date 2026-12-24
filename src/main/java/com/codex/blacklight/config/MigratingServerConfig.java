package com.codex.blacklight.config;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.core.file.FileConfig;
import com.electronwill.nightconfig.core.utils.UnmodifiableConfigWrapper;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.config.IConfigSpec;

/**
 * Forge 47 registers its file watcher before accepting the server config.
 * Its isCorrecting check normally covers default insertion only. Keep that
 * gate closed through our first-load migrations too: each ConfigValue.set
 * can autosave, and a concurrent load replaces the map being migrated.
 * Each file owns its own gate. Subsequent edits use the normal Forge watcher.
 */
public final class MigratingServerConfig extends UnmodifiableConfigWrapper<ForgeConfigSpec>
        implements IConfigSpec<MigratingServerConfig> {
    private final Runnable migrate;
    private volatile boolean loading;

    public MigratingServerConfig(ForgeConfigSpec spec, Runnable migrate) {
        super(spec);
        this.migrate = migrate;
    }

    @Override public synchronized void acceptConfig(CommentedConfig data) {
        loading = true;
        try {
            config.acceptConfig(data);
            // Never migrate a remote server's synchronized values, or an unload.
            if (data instanceof FileConfig) migrate.run();
        } finally {
            loading = false;
        }
    }

    @Override public boolean isCorrecting() { return loading || config.isCorrecting(); }
    @Override public boolean isCorrect(CommentedConfig data) { return config.isCorrect(data); }
    @Override public int correct(CommentedConfig data) { return config.correct(data); }
    @Override public void afterReload() { config.afterReload(); }

    public ForgeConfigSpec delegate() { return config; }
}
