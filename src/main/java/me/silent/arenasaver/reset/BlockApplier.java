package me.silent.arenasaver.reset;

import me.silent.arenasaver.ArenaSaverPlugin;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * The only part of a reset that touches the world. Runs every tick on the main thread and
 * stops as soon as the configured time budget (reset.max-ms-per-tick) is used up, so a reset
 * can never drop TPS no matter how many blocks changed.
 */
public final class BlockApplier implements Runnable {

    public record BlockChange(int x, int y, int z, BlockData data) {
    }

    public static final class Job {
        final World world;
        final ConcurrentLinkedQueue<BlockChange> queue = new ConcurrentLinkedQueue<>();
        volatile boolean producing = true;
        final Runnable onDone;
        long applied;

        Job(World world, Runnable onDone) {
            this.world = world;
            this.onDone = onDone;
        }

        public void add(BlockChange change) {
            queue.add(change);
        }

        /** No more changes will be added; the job finishes once its queue is drained. */
        public void finishProducing() {
            producing = false;
        }

        public long applied() {
            return applied;
        }
    }

    private final ArenaSaverPlugin plugin;
    private final List<Job> jobs = new ArrayList<>();
    private BukkitTask task;

    public BlockApplier(ArenaSaverPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this, 1L, 1L);
    }

    public void stop() {
        if (task != null) task.cancel();
        jobs.clear();
    }

    /** Main thread only. */
    public Job newJob(World world, Runnable onDone) {
        Job job = new Job(world, onDone);
        jobs.add(job);
        return job;
    }

    @Override
    public void run() {
        if (jobs.isEmpty()) return;
        long deadline = System.nanoTime() + plugin.cfg().maxNanosPerTick();
        int counter = 0;
        outer:
        for (Job job : jobs) {
            BlockChange c;
            while ((c = job.queue.poll()) != null) {
                job.world.getBlockAt(c.x(), c.y(), c.z()).setBlockData(c.data(), false);
                job.applied++;
                if ((++counter & 31) == 0 && System.nanoTime() >= deadline) break outer;
            }
        }
        List<Job> finished = null;
        Iterator<Job> it = jobs.iterator();
        while (it.hasNext()) {
            Job job = it.next();
            if (!job.producing && job.queue.isEmpty()) {
                it.remove();
                if (finished == null) finished = new ArrayList<>(2);
                finished.add(job);
            }
        }
        if (finished == null) return;
        for (Job job : finished) {
            try {
                job.onDone.run();
            } catch (Exception e) {
                plugin.getLogger().severe("Error finishing reset: " + e);
            }
        }
    }
}
