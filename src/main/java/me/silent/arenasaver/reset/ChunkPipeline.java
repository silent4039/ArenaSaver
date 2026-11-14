package me.silent.arenasaver.reset;

import me.silent.arenasaver.ArenaSaverPlugin;
import me.silent.arenasaver.util.Util;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.World;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Loads chunks asynchronously (Paper getChunkAtAsync), takes a cheap ChunkSnapshot on the
 * main thread, then hands the snapshot to a worker thread. Only {@code parallel} chunks
 * are in flight at once so huge arenas never spike memory or chunk loading.
 */
final class ChunkPipeline {

    interface Work {
        void process(int cx, int cz, ChunkSnapshot snapshot) throws Exception;
    }

    private ChunkPipeline() {
    }

    /**
     * @param tickets if non-null, a plugin chunk ticket is added to each chunk (keeping it loaded)
     *                and its key is stored here; the caller must release them later.
     */
    static CompletableFuture<Void> run(ArenaSaverPlugin plugin, World world, long[] keys, int parallel,
                                       Set<Long> tickets, Work work) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        if (keys.length == 0) {
            done.complete(null);
            return done;
        }
        AtomicInteger next = new AtomicInteger();
        AtomicInteger inFlight = new AtomicInteger();

        Runnable[] pump = new Runnable[1];
        pump[0] = () -> {
            if (done.isDone()) return;
            while (inFlight.get() < parallel && next.get() < keys.length) {
                long key = keys[next.getAndIncrement()];
                int cx = Util.chunkX(key);
                int cz = Util.chunkZ(key);
                inFlight.incrementAndGet();
                world.getChunkAtAsync(cx, cz, true).whenComplete((chunk, err) -> plugin.sync(() -> {
                    if (done.isDone()) return;
                    if (err != null || chunk == null) {
                        done.completeExceptionally(err != null ? err : new IllegalStateException("Chunk " + cx + "," + cz + " failed to load"));
                        return;
                    }
                    ChunkSnapshot snap = takeSnapshot(plugin, chunk, key, tickets);
                    CompletableFuture.runAsync(() -> {
                        try {
                            work.process(cx, cz, snap);
                        } catch (Exception e) {
                            throw new CompletionException(e);
                        }
                    }, plugin.workers()).whenComplete((v, workErr) -> plugin.sync(() -> {
                        int left = inFlight.decrementAndGet();
                        if (done.isDone()) return;
                        if (workErr != null) {
                            done.completeExceptionally(workErr);
                        } else if (next.get() >= keys.length && left == 0) {
                            done.complete(null);
                        } else {
                            pump[0].run();
                        }
                    }));
                }));
            }
        };
        plugin.sync(pump[0]);
        return done;
    }

    private static ChunkSnapshot takeSnapshot(ArenaSaverPlugin plugin, Chunk chunk, long key, Set<Long> tickets) {
        if (tickets != null && chunk.addPluginChunkTicket(plugin)) tickets.add(key);
        return chunk.getChunkSnapshot(false, false, false);
    }
}
