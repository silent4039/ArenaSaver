package me.silent.arenasaver;

import me.silent.arenasaver.arena.ArenaActions;
import me.silent.arenasaver.arena.ArenaManager;
import me.silent.arenasaver.arena.ZoneVisualizer;
import me.silent.arenasaver.command.ArenaSaverCommand;
import me.silent.arenasaver.config.PluginConfig;
import me.silent.arenasaver.gui.PanelManager;
import me.silent.arenasaver.listener.ProtectionListener;
import me.silent.arenasaver.reset.AutoResetTask;
import me.silent.arenasaver.reset.BlockApplier;
import me.silent.arenasaver.reset.SnapshotService;
import me.silent.arenasaver.selection.SelectionManager;
import me.silent.arenasaver.selection.WandListener;
import me.silent.arenasaver.storage.Database;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class ArenaSaverPlugin extends JavaPlugin {

    private PluginConfig config;
    private ExecutorService workers;
    private Database database;
    private ArenaManager arenas;
    private ArenaActions actions;
    private SelectionManager selections;
    private BlockApplier applier;
    private SnapshotService snapshots;
    private PanelManager panels;
    private ZoneVisualizer visualizer;
    private final Set<UUID> bypassing = ConcurrentHashMap.newKeySet();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        config = new PluginConfig(this);
        config.load();

        AtomicInteger n = new AtomicInteger();
        workers = Executors.newFixedThreadPool(config.workerThreads(), r -> {
            Thread t = new Thread(r, "ArenaSaver-Worker-" + n.incrementAndGet());
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        });

        database = new Database(this);
        try {
            database.connect();
        } catch (Exception e) {
            getLogger().severe("Could not connect to the database: " + e.getMessage());
            getLogger().severe("Check the database section of config.yml. Disabling ArenaSaver.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        arenas = new ArenaManager(this);
        actions = new ArenaActions(this);
        selections = new SelectionManager(this);
        applier = new BlockApplier(this);
        snapshots = new SnapshotService(this);
        panels = new PanelManager(this);
        visualizer = new ZoneVisualizer(this);

        arenas.loadAll().exceptionally(err -> {
            getLogger().severe("Failed to load arenas: " + err);
            return null;
        });

        var pm = getServer().getPluginManager();
        pm.registerEvents(new WandListener(this), this);
        pm.registerEvents(new ProtectionListener(this), this);
        pm.registerEvents(panels, this);

        PluginCommand cmd = getCommand("arenasaver");
        if (cmd != null) {
            ArenaSaverCommand executor = new ArenaSaverCommand(this);
            cmd.setExecutor(executor);
            cmd.setTabCompleter(executor);
        }

        applier.start();
        getServer().getScheduler().runTaskTimer(this, new AutoResetTask(this), 20L, 20L);
        getLogger().info("ArenaSaver enabled.");
    }

    @Override
    public void onDisable() {
        getServer().getScheduler().cancelTasks(this);
        if (applier != null) applier.stop();
        if (workers != null) {
            workers.shutdownNow();
            try {
                workers.awaitTermination(3, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (database != null) database.close();
    }

    /** Run on the main thread (immediately if already on it). */
    public void sync(Runnable task) {
        if (Bukkit.isPrimaryThread()) {
            task.run();
        } else if (isEnabled()) {
            getServer().getScheduler().runTask(this, task);
        }
    }

    public boolean isBypassing(UUID id) {
        return bypassing.contains(id);
    }

    public void setBypassing(UUID id, boolean value) {
        if (value) bypassing.add(id);
        else bypassing.remove(id);
    }

    public PluginConfig cfg() {
        return config;
    }

    public ExecutorService workers() {
        return workers;
    }

    public Database database() {
        return database;
    }

    public ArenaManager arenas() {
        return arenas;
    }

    public ArenaActions actions() {
        return actions;
    }

    public SelectionManager selections() {
        return selections;
    }

    public BlockApplier applier() {
        return applier;
    }

    public SnapshotService snapshots() {
        return snapshots;
    }

    public PanelManager panels() {
        return panels;
    }

    public ZoneVisualizer visualizer() {
        return visualizer;
    }
}
