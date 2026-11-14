package me.silent.arenasaver.reset;

import me.silent.arenasaver.ArenaSaverPlugin;
import me.silent.arenasaver.arena.Arena;
import me.silent.arenasaver.arena.Cuboid;
import me.silent.arenasaver.config.PluginConfig;
import me.silent.arenasaver.util.Util;
import org.bukkit.Bukkit;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Saving and resetting arenas.
 *
 * Save:  load chunks async -> snapshot on main (cheap copy) -> compress on worker -> SQL on DB thread.
 * Reset: load snapshot (cache/SQL) -> load chunks async -> compare saved vs current on worker
 *        -> only the blocks that changed are queued -> {@link BlockApplier} places them under a
 *        per-tick time budget. Nothing heavy ever runs on the main thread.
 */
public final class SnapshotService {

    private final ArenaSaverPlugin plugin;

    public SnapshotService(ArenaSaverPlugin plugin) {
        this.plugin = plugin;
    }

    private PluginConfig cfg() {
        return plugin.cfg();
    }

    // ------------------------------------------------------------------ save

    public void capture(Arena arena, CommandSender sender) {
        if (arena.busy()) {
            reply(sender, "already-resetting", arena);
            return;
        }
        World world = Bukkit.getWorld(arena.world());
        Cuboid bounds = arena.bounds();
        if (world == null || bounds == null) {
            reply(sender, "no-zones", arena);
            return;
        }
        Region region = Region.of(bounds, world);
        arena.saving(true);
        reply(sender, "snapshot-saving", arena);

        long start = System.currentTimeMillis();
        Map<Long, byte[]> out = new ConcurrentHashMap<>();
        long[] keys = region.chunkKeys();

        ChunkPipeline.run(plugin, world, keys, cfg().parallelChunks(), null,
                        (cx, cz, snap) -> out.put(Util.chunkKey(cx, cz), SnapshotCodec.encode(snap, cx, cz, region)))
                .thenCompose(v -> plugin.database().saveSnapshot(arena.name(), out, start))
                .whenComplete((v, err) -> plugin.sync(() -> {
                    arena.saving(false);
                    if (err != null) {
                        Throwable cause = err.getCause() != null ? err.getCause() : err;
                        plugin.getLogger().severe("Snapshot of " + arena.name() + " failed: " + cause);
                        reply(sender, "snapshot-failed", arena, Util.ph("error", cause.getMessage()));
                        return;
                    }
                    arena.snapshotTime(start);
                    arena.countdown(arena.intervalSeconds());
                    plugin.arenas().cacheSnapshot(arena, out);
                    reply(sender, "snapshot-saved", arena,
                            Util.ph("chunks", out.size()),
                            Util.ph("duration", Util.formatDuration(System.currentTimeMillis() - start)));
                }));
    }

    // ------------------------------------------------------------------ reset

    /** @return true if a reset was started. Main thread only. */
    public boolean reset(Arena arena, CommandSender sender) {
        if (arena.busy()) {
            reply(sender, "already-resetting", arena);
            return false;
        }
        if (!arena.hasSnapshot()) {
            reply(sender, "no-snapshot", arena);
            return false;
        }
        World world = Bukkit.getWorld(arena.world());
        if (world == null) {
            reply(sender, "no-zones", arena);
            return false;
        }
        arena.resetting(true);
        if (sender != null) reply(sender, "reset-requested", arena);
        if (cfg().broadcastStart()) cfg().broadcast("broadcast-start", Util.ph("arena", arena.name()));

        Arena view = arena.copy(); // zones + flags frozen for the worker threads
        long start = System.currentTimeMillis();

        plugin.arenas().snapshot(arena).whenComplete((data, err) -> plugin.sync(() -> {
            if (err != null || data == null || data.isEmpty()) {
                arena.resetting(false);
                if (err != null) plugin.getLogger().severe("Could not load snapshot of " + arena.name() + ": " + err);
                reply(sender, "no-snapshot", arena);
                return;
            }
            runReset(arena, view, world, data, sender, start);
        }));
        return true;
    }

    private void runReset(Arena arena, Arena view, World world, Map<Long, byte[]> data,
                          CommandSender sender, long start) {
        Set<Long> tickets = ConcurrentHashMap.newKeySet();
        Map<String, BlockData> parsed = new ConcurrentHashMap<>();
        AtomicBoolean failed = new AtomicBoolean();
        int worldMin = world.getMinHeight();
        int worldMax = world.getMaxHeight() - 1;

        BlockApplier.Job[] holder = new BlockApplier.Job[1];
        holder[0] = plugin.applier().newJob(world,
                () -> finish(arena, view, world, tickets, holder[0], sender, start, failed.get()));
        BlockApplier.Job job = holder[0];

        long[] keys = data.keySet().stream().mapToLong(Long::longValue).toArray();

        ChunkPipeline.run(plugin, world, keys, cfg().parallelChunks(), tickets, (cx, cz, snap) -> {
            byte[] bytes = data.get(Util.chunkKey(cx, cz));
            if (bytes != null) diff(SnapshotCodec.decode(bytes), snap, view, parsed, worldMin, worldMax, job);
        }).whenComplete((v, err) -> plugin.sync(() -> {
            if (err != null) {
                failed.set(true);
                plugin.getLogger().severe("Reset of " + arena.name() + " hit an error: " + err);
            }
            job.finishProducing();
        }));
    }

    /** Worker thread: queue every block whose current state differs from the snapshot. */
    private static void diff(SnapshotCodec.Decoded d, ChunkSnapshot snap, Arena view,
                             Map<String, BlockData> parsed, int worldMin, int worldMax, BlockApplier.Job job) {
        int dx = d.dx(), dz = d.dz(), x0 = d.x0(), z0 = d.z0();

        boolean[] restore = new boolean[dx * dz];
        boolean any = false;
        for (int z = 0; z < dz; z++) {
            for (int x = 0; x < dx; x++) {
                int zone = view.zoneIndexAt(x0 + x, z0 + z);
                boolean r = zone >= 0 && view.flags(zone).reset();
                restore[z * dx + x] = r;
                any |= r;
            }
        }
        if (!any) return;

        String[] names = d.palette();
        BlockData[] palette = new BlockData[names.length];
        for (int i = 0; i < names.length; i++) {
            BlockData bd = parsed.get(names[i]);
            if (bd == null) {
                try {
                    bd = Bukkit.createBlockData(names[i]);
                    parsed.put(names[i], bd);
                } catch (IllegalArgumentException e) {
                    bd = null; // block no longer exists in this MC version - leave as is
                }
            }
            palette[i] = bd;
        }

        for (int yy = 0; yy < d.height(); yy++) {
            int y = d.minY() + yy;
            if (y < worldMin || y > worldMax) continue;
            for (int z = 0; z < dz; z++) {
                int wz = z0 + z;
                int rowBase = (yy * dz + z) * dx;
                for (int x = 0; x < dx; x++) {
                    if (!restore[z * dx + x]) continue;
                    BlockData saved = palette[d.index(rowBase + x)];
                    if (saved == null) continue;
                    int wx = x0 + x;
                    BlockData current = snap.getBlockData(wx & 15, y, wz & 15);
                    if (!current.equals(saved)) job.add(new BlockApplier.BlockChange(wx, y, wz, saved));
                }
            }
        }
    }

    /** Main thread, called once every queued block has been placed. */
    private void finish(Arena arena, Arena view, World world, Set<Long> tickets, BlockApplier.Job job,
                        CommandSender sender, long start, boolean failed) {
        Cuboid bounds = view.bounds();
        if (bounds != null) {
            if (cfg().clearEntities()) clearEntities(world, view, bounds);
            if (cfg().rescueStuckPlayers()) rescuePlayers(world, bounds);
        }
        for (long key : tickets) {
            world.removePluginChunkTicket(Util.chunkX(key), Util.chunkZ(key), plugin);
        }

        long now = System.currentTimeMillis();
        arena.resetting(false);
        arena.lastReset(now);
        arena.countdown(arena.intervalSeconds());
        plugin.database().updateLastReset(arena.name(), now);

        var arenaPh = Util.ph("arena", arena.name());
        var changedPh = Util.ph("changed", job.applied());
        var durationPh = Util.ph("duration", Util.formatDuration(now - start));
        if (cfg().broadcastDone()) {
            cfg().broadcast("broadcast-done", arenaPh, changedPh, durationPh);
            cfg().playToAll(cfg().doneSound());
        } else if (sender != null && (!(sender instanceof Player p) || p.isOnline())) {
            cfg().send(sender, "broadcast-done", arenaPh, changedPh, durationPh);
        }
        if (failed) plugin.getLogger().warning("Reset of " + arena.name() + " finished with errors (see above).");
    }

    private void clearEntities(World world, Arena view, Cuboid b) {
        BoundingBox box = new BoundingBox(b.minX(), world.getMinHeight(), b.minZ(),
                b.maxX() + 1, world.getMaxHeight(), b.maxZ() + 1);
        Set<String> types = cfg().clearEntityTypes();
        for (Entity e : world.getNearbyEntities(box)) {
            if (e instanceof Player) continue;
            if (!types.contains(e.getType().getKey().getKey())) continue;
            Location l = e.getLocation();
            int zone = view.zoneIndexAt(l.getBlockX(), l.getBlockZ());
            if (zone >= 0 && view.flags(zone).reset()) e.remove();
        }
    }

    private void rescuePlayers(World world, Cuboid b) {
        for (Player p : world.getPlayers()) {
            Location l = p.getLocation();
            if (!b.contains(l.getBlockX(), l.getBlockZ())) continue;
            Block feet = l.getBlock();
            Block head = feet.getRelative(0, 1, 0);
            if (!feet.getType().isSolid() && !head.getType().isSolid()) continue;
            Location safe = world.getHighestBlockAt(l.getBlockX(), l.getBlockZ()).getLocation().add(0.5, 1, 0.5);
            safe.setYaw(l.getYaw());
            safe.setPitch(l.getPitch());
            p.teleportAsync(safe);
        }
    }

    // ------------------------------------------------------------------ helpers

    private void reply(CommandSender sender, String key, Arena arena,
                       net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... extra) {
        if (sender == null) return;
        if (sender instanceof Player p && !p.isOnline()) return;
        var all = new net.kyori.adventure.text.minimessage.tag.resolver.TagResolver[extra.length + 1];
        all[0] = Util.ph("arena", arena.name());
        System.arraycopy(extra, 0, all, 1, extra.length);
        cfg().send(sender, key, all);
    }
}
