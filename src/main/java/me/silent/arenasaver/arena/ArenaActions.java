package me.silent.arenasaver.arena;

import me.silent.arenasaver.ArenaSaverPlugin;
import me.silent.arenasaver.config.PluginConfig;
import me.silent.arenasaver.selection.SelectionManager;
import me.silent.arenasaver.util.Util;
import org.bukkit.entity.Player;

/** Shared setup actions used by both the commands and the panel. Main thread only. */
public final class ArenaActions {

    private final ArenaSaverPlugin plugin;

    public ArenaActions(ArenaSaverPlugin plugin) {
        this.plugin = plugin;
    }

    private PluginConfig cfg() {
        return plugin.cfg();
    }

    public boolean setZoneFromSelection(Player p, Arena arena, int index) {
        SelectionManager.Selection sel = plugin.selections().peek(p.getUniqueId());
        if (sel == null || !sel.complete()) {
            cfg().send(p, "need-selection");
            return false;
        }
        if (!sel.world().getName().equals(arena.world())) {
            if (arena.hasAnyZone()) {
                cfg().send(p, "selection-world-mismatch");
                return false;
            }
            arena.world(sel.world().getName()); // first zone decides the world
        }
        Cuboid c = sel.cuboid();
        arena.zone(index, c);
        plugin.arenas().save(arena);
        cfg().send(p, "zone-set", Util.ph("zone", index + 1), Util.ph("arena", arena.name()), Util.ph("size", c.describe()));

        // nesting sanity check: zone 1 inside 2 inside 3
        for (int i = 0; i < Arena.ZONES - 1; i++) {
            Cuboid inner = arena.zone(i);
            for (int j = i + 1; j < Arena.ZONES; j++) {
                Cuboid outer = arena.zone(j);
                if (inner != null && outer != null && !outer.contains(inner)) {
                    cfg().send(p, "zone-nesting-warning", Util.ph("zone", i + 1), Util.ph("outer", j + 1));
                }
            }
        }
        if (arena.hasSnapshot()) {
            p.sendMessage(cfg().parse("<prefix><yellow>Zones changed - run <white>/arenasaver save " + arena.name()
                    + "</white> so the snapshot covers the new area."));
        }
        return true;
    }

    public void setFlag(Arena arena, int index, ZoneFlag flag, boolean value) {
        arena.flags(index).set(flag, value);
        plugin.arenas().save(arena);
    }

    public void toggleFlag(Arena arena, int index, ZoneFlag flag) {
        setFlag(arena, index, flag, !arena.flags(index).get(flag));
    }

    public void setInterval(Arena arena, int seconds) {
        arena.intervalSeconds(seconds);
        arena.countdown(arena.intervalSeconds());
        plugin.arenas().save(arena);
    }

    public void setAutoReset(Arena arena, boolean value) {
        arena.autoReset(value);
        if (value) arena.countdown(arena.intervalSeconds());
        plugin.arenas().save(arena);
    }
}
