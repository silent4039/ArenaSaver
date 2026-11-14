package me.silent.arenasaver.reset;

import me.silent.arenasaver.ArenaSaverPlugin;
import me.silent.arenasaver.arena.Arena;
import me.silent.arenasaver.config.PluginConfig;
import me.silent.arenasaver.util.Util;

/** Runs once per second on the main thread: counts down, broadcasts warnings, triggers resets. */
public final class AutoResetTask implements Runnable {

    private final ArenaSaverPlugin plugin;

    public AutoResetTask(ArenaSaverPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        PluginConfig cfg = plugin.cfg();
        for (Arena arena : plugin.arenas().all()) {
            if (!arena.autoReset() || !arena.hasSnapshot() || arena.busy()) continue;
            int left = arena.countdown() - 1;
            arena.countdown(left);
            if (left <= 0) {
                plugin.snapshots().reset(arena, null);
                continue;
            }
            if (cfg.broadcastWarnings() && cfg.warnings().contains(left)) {
                cfg.broadcast("broadcast-warning", Util.ph("arena", arena.name()), Util.ph("time", Util.formatTime(left)));
                if (left <= 5 || left == cfg.warnings().stream().mapToInt(Integer::intValue).max().orElse(-1)) {
                    cfg.playToAll(cfg.warningSound());
                }
            }
        }
        plugin.panels().refreshOpen();
    }
}
