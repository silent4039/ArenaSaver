package me.silent.arenasaver.arena;

import me.silent.arenasaver.ArenaSaverPlugin;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

public final class ArenaManager {

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_-]{1,32}");

    private final ArenaSaverPlugin plugin;
    private final Map<String, Arena> arenas = new ConcurrentHashMap<>();
    /** Compressed per-chunk snapshot data, keyed by arena key. */
    private final Map<String, Map<Long, byte[]>> snapshotCache = new ConcurrentHashMap<>();
    /** Fast path for protection checks: arenas grouped by world. Rebuilt on change (main thread). */
    private volatile Map<String, List<Arena>> byWorld = Map.of();

    public ArenaManager(ArenaSaverPlugin plugin) {
        this.plugin = plugin;
    }

    public CompletableFuture<Void> loadAll() {
        return plugin.database().loadArenas().thenAccept(list -> plugin.sync(() -> {
            arenas.clear();
            for (Arena a : list) {
                a.countdown(a.intervalSeconds());
                arenas.put(a.key(), a);
            }
            rebuildIndex();
            plugin.getLogger().info("Loaded " + list.size() + " arena(s).");
        }));
    }

    public static boolean validName(String name) {
        return NAME.matcher(name).matches();
    }

    public Arena get(String name) {
        return name == null ? null : arenas.get(name.toLowerCase(Locale.ROOT));
    }

    public Collection<Arena> all() {
        List<Arena> list = new ArrayList<>(arenas.values());
        list.sort(Comparator.comparing(Arena::name, String.CASE_INSENSITIVE_ORDER));
        return Collections.unmodifiableList(list);
    }

    public List<String> names() {
        List<String> names = new ArrayList<>();
        for (Arena a : all()) names.add(a.name());
        return names;
    }

    public Arena create(String name, World world) {
        Arena a = new Arena(name, world.getName(), plugin.cfg().defaultFlags(),
                plugin.cfg().defaultAutoReset(), plugin.cfg().defaultIntervalSeconds());
        arenas.put(a.key(), a);
        rebuildIndex();
        save(a);
        return a;
    }

    public CompletableFuture<Void> delete(Arena a) {
        arenas.remove(a.key());
        snapshotCache.remove(a.key());
        rebuildIndex();
        return plugin.database().deleteArena(a.name());
    }

    /** Persist arena settings asynchronously. Call after every change. */
    public void save(Arena a) {
        rebuildIndex();
        plugin.database().saveArena(a.copy()).exceptionally(err -> {
            plugin.getLogger().severe("Could not save arena " + a.name() + ": " + err.getMessage());
            return null;
        });
    }

    public void rebuildIndex() {
        Map<String, List<Arena>> map = new ConcurrentHashMap<>();
        for (Arena a : arenas.values()) {
            if (!a.hasAnyZone()) continue;
            map.computeIfAbsent(a.world(), k -> new ArrayList<>()).add(a);
        }
        byWorld = map;
    }

    // ------------------------------------------------------------------ lookups (hot path)

    public ZoneHit zoneAt(World world, int x, int z) {
        List<Arena> list = byWorld.get(world.getName());
        if (list == null) return null;
        for (int i = 0, n = list.size(); i < n; i++) {
            Arena a = list.get(i);
            int zone = a.zoneIndexAt(x, z);
            if (zone >= 0) return new ZoneHit(a, zone);
        }
        return null;
    }

    public ZoneHit zoneAt(Location loc) {
        if (loc.getWorld() == null) return null;
        return zoneAt(loc.getWorld(), loc.getBlockX(), loc.getBlockZ());
    }

    // ------------------------------------------------------------------ snapshot cache

    public CompletableFuture<Map<Long, byte[]>> snapshot(Arena a) {
        Map<Long, byte[]> cached = snapshotCache.get(a.key());
        if (cached != null) return CompletableFuture.completedFuture(cached);
        return plugin.database().loadSnapshot(a.name()).thenApply(map -> {
            if (!map.isEmpty()) snapshotCache.put(a.key(), map);
            return map;
        });
    }

    public void cacheSnapshot(Arena a, Map<Long, byte[]> data) {
        snapshotCache.put(a.key(), data);
    }
}
