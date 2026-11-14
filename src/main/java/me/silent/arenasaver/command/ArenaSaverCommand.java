package me.silent.arenasaver.command;

import me.silent.arenasaver.ArenaSaverPlugin;
import me.silent.arenasaver.arena.Arena;
import me.silent.arenasaver.arena.ArenaManager;
import me.silent.arenasaver.arena.Cuboid;
import me.silent.arenasaver.arena.ZoneFlag;
import me.silent.arenasaver.arena.ZoneHit;
import me.silent.arenasaver.config.PluginConfig;
import me.silent.arenasaver.util.Util;
import net.kyori.adventure.text.Component;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

public final class ArenaSaverCommand implements TabExecutor {

    private static final List<String> SUBS = List.of("help", "panel", "reset", "bypass", "wand", "create", "setzone", "save",
            "interval", "toggle", "flag", "show", "info", "list", "delete", "reload");

    private final ArenaSaverPlugin plugin;

    public ArenaSaverCommand(ArenaSaverPlugin plugin) {
        this.plugin = plugin;
    }

    private PluginConfig cfg() {
        return plugin.cfg();
    }

    private ArenaManager arenas() {
        return plugin.arenas();
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!sender.hasPermission("arenasaver.admin")) {
            cfg().send(sender, "no-permission");
            return true;
        }
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "panel", "gui", "menu" -> panel(sender, args);
            case "reset" -> reset(sender, args);
            case "bypass" -> bypass(sender);
            case "wand" -> wand(sender);
            case "create" -> create(sender, args);
            case "setzone", "zone" -> setZone(sender, args);
            case "save", "snapshot" -> save(sender, args);
            case "interval", "time" -> interval(sender, args);
            case "toggle", "auto" -> toggle(sender, args);
            case "flag" -> flag(sender, args);
            case "show" -> show(sender, args);
            case "info" -> info(sender, args);
            case "list" -> list(sender);
            case "delete", "remove" -> delete(sender, args);
            case "reload" -> {
                cfg().load();
                cfg().send(sender, "reloaded");
            }
            default -> cfg().help().forEach(sender::sendMessage);
        }
        return true;
    }

    // ------------------------------------------------------------------ subcommands

    private void panel(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) {
            cfg().send(sender, "player-only");
            return;
        }
        if (args.length >= 2) {
            Arena a = arena(sender, args[1]);
            if (a != null) plugin.panels().openArena(p, a);
        } else {
            plugin.panels().openMain(p);
        }
    }

    private void reset(CommandSender sender, String[] args) {
        if (args.length >= 2 && args[1].equalsIgnoreCase("all")) {
            for (Arena a : arenas().all()) {
                if (a.hasSnapshot()) plugin.snapshots().reset(a, sender);
            }
            return;
        }
        Arena target = null;
        if (args.length >= 2) {
            target = arena(sender, args[1]);
            if (target == null) return;
        } else {
            Collection<Arena> all = arenas().all();
            if (sender instanceof Player p) {
                ZoneHit hit = arenas().zoneAt(p.getLocation());
                if (hit != null) target = hit.arena();
            }
            if (target == null && all.size() == 1) target = all.iterator().next();
            if (target == null) {
                cfg().send(sender, "reset-which");
                return;
            }
        }
        plugin.snapshots().reset(target, sender);
    }

    private void bypass(CommandSender sender) {
        if (!(sender instanceof Player p)) {
            cfg().send(sender, "player-only");
            return;
        }
        if (!p.isOp() || !p.hasPermission("arenasaver.bypass")) {
            cfg().send(p, "no-permission");
            return;
        }
        boolean now = !plugin.isBypassing(p.getUniqueId());
        plugin.setBypassing(p.getUniqueId(), now);
        cfg().send(p, now ? "bypass-on" : "bypass-off");
    }

    private void wand(CommandSender sender) {
        if (!(sender instanceof Player p)) {
            cfg().send(sender, "player-only");
            return;
        }
        p.getInventory().addItem(plugin.selections().createWand());
        cfg().send(p, "wand-given");
    }

    private void create(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) {
            cfg().send(sender, "player-only");
            return;
        }
        if (args.length < 2) {
            usage(sender, "/arenasaver create <name>");
            return;
        }
        String name = args[1];
        if (!ArenaManager.validName(name)) {
            cfg().send(sender, "invalid-name");
            return;
        }
        if (arenas().get(name) != null) {
            cfg().send(sender, "arena-exists", Util.ph("arena", name));
            return;
        }
        arenas().create(name, p.getWorld());
        cfg().send(sender, "arena-created", Util.ph("arena", name));
    }

    private void setZone(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) {
            cfg().send(sender, "player-only");
            return;
        }
        if (args.length < 3) {
            usage(sender, "/arenasaver setzone <arena> <1|2|3>");
            return;
        }
        Arena a = arena(sender, args[1]);
        if (a == null) return;
        int zone = zoneArg(sender, args[2]);
        if (zone < 0) return;
        plugin.actions().setZoneFromSelection(p, a, zone);
    }

    private void save(CommandSender sender, String[] args) {
        if (args.length < 2) {
            usage(sender, "/arenasaver save <arena>");
            return;
        }
        Arena a = arena(sender, args[1]);
        if (a != null) plugin.snapshots().capture(a, sender);
    }

    private void interval(CommandSender sender, String[] args) {
        if (args.length < 3) {
            usage(sender, "/arenasaver interval <arena> <minutes>");
            return;
        }
        Arena a = arena(sender, args[1]);
        if (a == null) return;
        double minutes;
        try {
            minutes = Double.parseDouble(args[2]);
        } catch (NumberFormatException e) {
            usage(sender, "/arenasaver interval <arena> <minutes>");
            return;
        }
        if (minutes < 0.5) minutes = 0.5;
        plugin.actions().setInterval(a, (int) Math.round(minutes * 60));
        cfg().send(sender, "interval-set", Util.ph("arena", a.name()), Util.ph("time", Util.formatTime(a.intervalSeconds())));
    }

    private void toggle(CommandSender sender, String[] args) {
        if (args.length < 2) {
            usage(sender, "/arenasaver toggle <arena>");
            return;
        }
        Arena a = arena(sender, args[1]);
        if (a == null) return;
        plugin.actions().setAutoReset(a, !a.autoReset());
        cfg().send(sender, "auto-reset-toggled", Util.ph("arena", a.name()), Util.phParsed("value", cfg().onOff(a.autoReset())));
    }

    private void flag(CommandSender sender, String[] args) {
        String usage = "/arenasaver flag <arena> <1|2|3> <pvp|swords-only|place|break|reset> <true|false>";
        if (args.length < 5) {
            usage(sender, usage);
            return;
        }
        Arena a = arena(sender, args[1]);
        if (a == null) return;
        int zone = zoneArg(sender, args[2]);
        if (zone < 0) return;
        ZoneFlag flag = ZoneFlag.fromId(args[3]);
        if (flag == null) {
            usage(sender, usage);
            return;
        }
        boolean value = args[4].equalsIgnoreCase("true") || args[4].equalsIgnoreCase("on") || args[4].equalsIgnoreCase("yes");
        plugin.actions().setFlag(a, zone, flag, value);
        cfg().send(sender, "zone-flag-set", Util.ph("zone", zone + 1), Util.ph("flag", flag.id()),
                Util.phParsed("value", cfg().onOff(value)));
    }

    private void show(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) {
            cfg().send(sender, "player-only");
            return;
        }
        if (args.length < 2) {
            usage(sender, "/arenasaver show <arena>");
            return;
        }
        Arena a = arena(sender, args[1]);
        if (a == null) return;
        plugin.visualizer().show(p, a);
        cfg().send(p, "showing-zones", Util.ph("arena", a.name()));
    }

    private void info(CommandSender sender, String[] args) {
        if (args.length < 2) {
            usage(sender, "/arenasaver info <arena>");
            return;
        }
        Arena a = arena(sender, args[1]);
        if (a == null) return;
        List<Component> lines = new ArrayList<>();
        lines.add(cfg().parse("<prefix><white><bold>" + a.name() + "</bold> <gray>in <white>" + a.world()));
        for (int i = 0; i < Arena.ZONES; i++) {
            Cuboid c = a.zone(i);
            var f = a.flags(i);
            lines.add(cfg().parse("<dark_gray> • </dark_gray>" + cfg().zoneName(i) + "<gray>: <white>"
                    + (c == null ? "<red>not set" : c.describe())
                    + " <dark_gray>| <gray>pvp " + cfg().onOff(f.pvp())
                    + " <gray>swords " + cfg().onOff(f.swordsOnly())
                    + " <gray>place " + cfg().onOff(f.place())
                    + " <gray>break " + cfg().onOff(f.breakBlocks())
                    + " <gray>restore " + cfg().onOff(f.reset())));
        }
        lines.add(cfg().parse("<dark_gray> • <gray>Snapshot: " + (a.hasSnapshot() ? "<green>saved" : "<red>missing")
                + " <dark_gray>| <gray>Auto reset: " + cfg().onOff(a.autoReset())
                + " <gray>every <white>" + Util.formatTime(a.intervalSeconds())
                + " <dark_gray>| <gray>next in <white>" + Util.formatTime(a.countdown())));
        lines.forEach(sender::sendMessage);
    }

    private void list(CommandSender sender) {
        Collection<Arena> all = arenas().all();
        cfg().send(sender, "list-header", Util.ph("count", all.size()));
        for (Arena a : all) {
            String next = !a.hasSnapshot() ? "no snapshot" : a.autoReset() ? Util.formatTime(a.countdown()) : "off";
            cfg().send(sender, "list-entry", Util.ph("arena", a.name()), Util.ph("world", a.world()),
                    Util.phParsed("auto", cfg().onOff(a.autoReset())), Util.ph("time", next));
        }
    }

    private void delete(CommandSender sender, String[] args) {
        if (args.length < 2) {
            usage(sender, "/arenasaver delete <arena> confirm");
            return;
        }
        Arena a = arena(sender, args[1]);
        if (a == null) return;
        if (args.length < 3 || !args[2].equalsIgnoreCase("confirm")) {
            sender.sendMessage(cfg().parse("<prefix><yellow>This deletes the arena and its snapshot. Type <white>/arenasaver delete "
                    + a.name() + " confirm"));
            return;
        }
        if (a.busy()) {
            cfg().send(sender, "already-resetting", Util.ph("arena", a.name()));
            return;
        }
        arenas().delete(a);
        cfg().send(sender, "arena-deleted", Util.ph("arena", a.name()));
    }

    // ------------------------------------------------------------------ helpers

    private Arena arena(CommandSender sender, String name) {
        Arena a = arenas().get(name);
        if (a == null) cfg().send(sender, "unknown-arena", Util.ph("arena", name));
        return a;
    }

    private int zoneArg(CommandSender sender, String arg) {
        try {
            int z = Integer.parseInt(arg);
            if (z >= 1 && z <= Arena.ZONES) return z - 1;
        } catch (NumberFormatException ignored) {
        }
        sender.sendMessage(cfg().parse("<prefix><red>Zone must be 1, 2 or 3."));
        return -1;
    }

    private void usage(CommandSender sender, String usage) {
        sender.sendMessage(cfg().parse("<prefix><red>Usage: <white>" + escape(usage)));
    }

    private static String escape(String s) {
        return s.replace("<", "\\<");
    }

    // ------------------------------------------------------------------ tab complete

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (!sender.hasPermission("arenasaver.admin")) return List.of();
        if (args.length == 1) return filter(SUBS, args[0]);
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2 && !sub.equals("create") && !sub.equals("wand") && !sub.equals("bypass") && !sub.equals("list") && !sub.equals("reload")) {
            List<String> names = new ArrayList<>(arenas().names());
            if (sub.equals("reset")) names.add("all");
            return filter(names, args[1]);
        }
        if (args.length == 3 && (sub.equals("setzone") || sub.equals("flag"))) return filter(List.of("1", "2", "3"), args[2]);
        if (args.length == 3 && sub.equals("interval")) return filter(List.of("5", "10", "15", "30"), args[2]);
        if (args.length == 3 && sub.equals("delete")) return filter(List.of("confirm"), args[2]);
        if (args.length == 4 && sub.equals("flag")) {
            List<String> ids = new ArrayList<>();
            for (ZoneFlag f : ZoneFlag.values()) ids.add(f.id());
            return filter(ids, args[3]);
        }
        if (args.length == 5 && sub.equals("flag")) return filter(List.of("true", "false"), args[4]);
        return List.of();
    }

    private static List<String> filter(List<String> options, String prefix) {
        String p = prefix.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String o : options) if (o.toLowerCase(Locale.ROOT).startsWith(p)) out.add(o);
        return out;
    }
}
