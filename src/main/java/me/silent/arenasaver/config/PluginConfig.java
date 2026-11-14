package me.silent.arenasaver.config;

import me.silent.arenasaver.ArenaSaverPlugin;
import me.silent.arenasaver.arena.ZoneFlags;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

public final class PluginConfig {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private final ArenaSaverPlugin plugin;

    // database
    private String dbType;
    private String sqliteFile;
    private String tablePrefix;
    private String mysqlHost;
    private int mysqlPort;
    private String mysqlDatabase;
    private String mysqlUser;
    private String mysqlPassword;
    private boolean mysqlSsl;
    private int mysqlPoolSize;

    // wand
    private Material wandMaterial;
    private String wandName;
    private List<String> wandLore;

    // defaults
    private boolean defaultAutoReset;
    private int defaultIntervalSeconds;
    private final ZoneFlags[] defaultFlags = new ZoneFlags[3];
    private final String[] zoneNames = new String[3];

    // reset
    private long maxNanosPerTick;
    private int parallelChunks;
    private int workerThreads;
    private Set<Integer> warnings;
    private boolean broadcastWarnings;
    private boolean broadcastStart;
    private boolean broadcastDone;
    private boolean soundsEnabled;
    private Sound warningSound;
    private Sound doneSound;
    private boolean clearEntities;
    private Set<String> clearEntityTypes;
    private boolean rescueStuckPlayers;

    // protection
    private long denyCooldownMs;

    private ConfigurationSection messages;

    public PluginConfig(ArenaSaverPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        plugin.reloadConfig();
        FileConfiguration c = plugin.getConfig();
        // add any keys introduced by plugin updates to an existing config.yml (comments are kept)
        c.options().copyDefaults(true);
        c.set("protection.bypass-requires-creative", null); // removed option
        plugin.saveConfig();

        dbType = c.getString("database.type", "SQLITE").toUpperCase(Locale.ROOT);
        sqliteFile = c.getString("database.sqlite-file", "arenas.db");
        tablePrefix = c.getString("database.table-prefix", "arenasaver_").replaceAll("[^A-Za-z0-9_]", "");
        mysqlHost = c.getString("database.mysql.host", "localhost");
        mysqlPort = c.getInt("database.mysql.port", 3306);
        mysqlDatabase = c.getString("database.mysql.database", "arenasaver");
        mysqlUser = c.getString("database.mysql.username", "root");
        mysqlPassword = c.getString("database.mysql.password", "");
        mysqlSsl = c.getBoolean("database.mysql.use-ssl", false);
        mysqlPoolSize = Math.max(1, c.getInt("database.mysql.pool-size", 4));

        Material m = Material.matchMaterial(c.getString("wand.material", "BLAZE_ROD"));
        wandMaterial = m == null || !m.isItem() ? Material.BLAZE_ROD : m;
        wandName = c.getString("wand.name", "<gold>ArenaSaver Wand");
        wandLore = c.getStringList("wand.lore");

        defaultAutoReset = c.getBoolean("defaults.auto-reset", true);
        defaultIntervalSeconds = Math.max(30, c.getInt("defaults.reset-interval-minutes", 10) * 60);
        for (int i = 0; i < 3; i++) {
            String path = "defaults.zones." + (i + 1) + ".";
            boolean middle = i == 1;
            defaultFlags[i] = new ZoneFlags(
                    c.getBoolean(path + "pvp", true),
                    c.getBoolean(path + "swords-only", middle),
                    c.getBoolean(path + "place", !middle),
                    c.getBoolean(path + "break", !middle),
                    c.getBoolean(path + "reset", true));
            zoneNames[i] = c.getString(path + "display-name", "Zone " + (i + 1));
        }

        maxNanosPerTick = (long) (Math.max(0.5, c.getDouble("reset.max-ms-per-tick", 4)) * 1_000_000L);
        parallelChunks = Math.max(1, c.getInt("reset.parallel-chunks", 4));
        workerThreads = Math.max(1, c.getInt("reset.worker-threads", 2));
        warnings = new TreeSet<>(c.getIntegerList("reset.warnings"));
        broadcastWarnings = c.getBoolean("reset.broadcast.warnings", true);
        broadcastStart = c.getBoolean("reset.broadcast.start", true);
        broadcastDone = c.getBoolean("reset.broadcast.done", true);
        soundsEnabled = c.getBoolean("reset.sounds.enabled", true);
        warningSound = sound(c.getString("reset.sounds.warning", "block.note_block.pling"));
        doneSound = sound(c.getString("reset.sounds.done", "entity.player.levelup"));
        clearEntities = c.getBoolean("reset.clear-entities.enabled", true);
        clearEntityTypes = new HashSet<>();
        for (String s : c.getStringList("reset.clear-entities.types")) {
            clearEntityTypes.add(s.toLowerCase(Locale.ROOT).replace("minecraft:", ""));
        }
        rescueStuckPlayers = c.getBoolean("reset.rescue-stuck-players", true);

        denyCooldownMs = c.getLong("protection.deny-message-cooldown-ms", 1500);

        messages = c.getConfigurationSection("messages");
    }

    private Sound sound(String key) {
        try {
            return Sound.sound(Key.key(key.toLowerCase(Locale.ROOT)), Sound.Source.MASTER, 1f, 1f);
        } catch (Exception e) {
            plugin.getLogger().warning("Invalid sound key in config: " + key);
            return null;
        }
    }

    // ------------------------------------------------------------------ messages

    public String raw(String key) {
        if (messages == null) return key;
        return messages.getString(key, "<red>Missing message: " + key);
    }

    public Component component(String key, TagResolver... resolvers) {
        return parse(raw(key), resolvers);
    }

    public Component parse(String text, TagResolver... resolvers) {
        TagResolver all = TagResolver.builder()
                .resolver(Placeholder.parsed("prefix", messages == null ? "" : messages.getString("prefix", "")))
                .resolvers(resolvers)
                .build();
        return MM.deserialize(text, all);
    }

    public void send(CommandSender to, String key, TagResolver... resolvers) {
        to.sendMessage(component(key, resolvers));
    }

    public void broadcast(String key, TagResolver... resolvers) {
        Bukkit.broadcast(component(key, resolvers));
    }

    public List<Component> help() {
        List<Component> lines = new ArrayList<>();
        if (messages != null) {
            for (String s : messages.getStringList("help")) lines.add(parse(s));
        }
        return lines;
    }

    public String onOff(boolean value) {
        return raw(value ? "enabled" : "disabled");
    }

    public void playToAll(Sound sound) {
        if (!soundsEnabled || sound == null) return;
        for (Player p : Bukkit.getOnlinePlayers()) p.playSound(sound);
    }

    public static Component mm(String text) {
        return MM.deserialize(text);
    }

    // ------------------------------------------------------------------ getters

    public boolean mysql() {
        return dbType.equals("MYSQL") || dbType.equals("MARIADB");
    }

    public String sqliteFile() {
        return sqliteFile;
    }

    public String tablePrefix() {
        return tablePrefix;
    }

    public String mysqlHost() {
        return mysqlHost;
    }

    public int mysqlPort() {
        return mysqlPort;
    }

    public String mysqlDatabase() {
        return mysqlDatabase;
    }

    public String mysqlUser() {
        return mysqlUser;
    }

    public String mysqlPassword() {
        return mysqlPassword;
    }

    public boolean mysqlSsl() {
        return mysqlSsl;
    }

    public int mysqlPoolSize() {
        return mysqlPoolSize;
    }

    public Material wandMaterial() {
        return wandMaterial;
    }

    public String wandName() {
        return wandName;
    }

    public List<String> wandLore() {
        return wandLore;
    }

    public boolean defaultAutoReset() {
        return defaultAutoReset;
    }

    public int defaultIntervalSeconds() {
        return defaultIntervalSeconds;
    }

    public ZoneFlags[] defaultFlags() {
        return defaultFlags;
    }

    public String zoneName(int index) {
        return zoneNames[index];
    }

    public long maxNanosPerTick() {
        return maxNanosPerTick;
    }

    public int parallelChunks() {
        return parallelChunks;
    }

    public int workerThreads() {
        return workerThreads;
    }

    public Set<Integer> warnings() {
        return warnings;
    }

    public boolean broadcastWarnings() {
        return broadcastWarnings;
    }

    public boolean broadcastStart() {
        return broadcastStart;
    }

    public boolean broadcastDone() {
        return broadcastDone;
    }

    public Sound warningSound() {
        return warningSound;
    }

    public Sound doneSound() {
        return doneSound;
    }

    public boolean clearEntities() {
        return clearEntities;
    }

    public Set<String> clearEntityTypes() {
        return clearEntityTypes;
    }

    public boolean rescueStuckPlayers() {
        return rescueStuckPlayers;
    }

    public long denyCooldownMs() {
        return denyCooldownMs;
    }
}
