package me.silent.arenasaver.gui;

import me.silent.arenasaver.ArenaSaverPlugin;
import me.silent.arenasaver.arena.Arena;
import me.silent.arenasaver.arena.Cuboid;
import me.silent.arenasaver.arena.ZoneFlag;
import me.silent.arenasaver.arena.ZoneFlags;
import me.silent.arenasaver.config.PluginConfig;
import me.silent.arenasaver.util.ItemBuilder;
import me.silent.arenasaver.util.Util;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * /arenasaver panel - main list of arenas and a per-arena setup screen.
 *
 * Arena screen layout (54 slots):
 *   row 0-2 : zone 1/2/3 - [icon: set from wand]  [pvp] [swords] [place] [break] [restore]
 *   row 4   : save snapshot, auto reset, interval clock, reset now, wand, show borders
 *   row 5   : back, info, close
 */
public final class PanelManager implements Listener {

    private static final ZoneFlag[] FLAG_ORDER = {ZoneFlag.PVP, ZoneFlag.SWORDS_ONLY, ZoneFlag.PLACE, ZoneFlag.BREAK, ZoneFlag.RESET};
    private static final Material[] FLAG_ICONS = {Material.IRON_SWORD, Material.DIAMOND_SWORD, Material.GRASS_BLOCK, Material.IRON_PICKAXE, Material.COMPARATOR};
    private static final Material[] ZONE_ICONS = {Material.LIME_WOOL, Material.YELLOW_WOOL, Material.RED_WOOL};
    private static final int FLAG_START_COL = 2;

    private static final int SLOT_SAVE = 37, SLOT_AUTO = 39, SLOT_INTERVAL = 40, SLOT_RESET = 41, SLOT_WAND = 43, SLOT_SHOW = 44;
    private static final int SLOT_BACK = 45, SLOT_INFO = 49, SLOT_CLOSE = 53;

    private static final Sound CLICK = Sound.sound(Key.key("ui.button.click"), Sound.Source.MASTER, 0.6f, 1.2f);

    enum Type {MAIN, ARENA}

    static final class Holder implements InventoryHolder {
        final Type type;
        final String arenaKey;
        Inventory inventory;

        Holder(Type type, String arenaKey) {
            this.type = type;
            this.arenaKey = arenaKey;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    private final ArenaSaverPlugin plugin;

    public PanelManager(ArenaSaverPlugin plugin) {
        this.plugin = plugin;
    }

    private PluginConfig cfg() {
        return plugin.cfg();
    }

    // ------------------------------------------------------------------ open

    public void openMain(Player p) {
        Holder h = new Holder(Type.MAIN, null);
        h.inventory = Bukkit.createInventory(h, 54, PluginConfig.mm("<gradient:#ff6b6b:#feca57><bold>ArenaSaver</bold></gradient> <dark_gray>» Arenas"));
        renderMain(h.inventory);
        p.openInventory(h.inventory);
    }

    public void openArena(Player p, Arena arena) {
        Holder h = new Holder(Type.ARENA, arena.key());
        h.inventory = Bukkit.createInventory(h, 54, PluginConfig.mm("<gradient:#ff6b6b:#feca57><bold>ArenaSaver</bold></gradient> <dark_gray>» <white>" + arena.name()));
        renderArena(h.inventory, arena);
        p.openInventory(h.inventory);
    }

    /** Called every second so countdowns in open panels stay live. */
    public void refreshOpen() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!(p.getOpenInventory().getTopInventory().getHolder(false) instanceof Holder h)) continue;
            if (h.type == Type.MAIN) {
                renderMain(h.inventory);
            } else {
                Arena a = plugin.arenas().get(h.arenaKey);
                if (a == null) p.closeInventory();
                else renderArena(h.inventory, a);
            }
        }
    }

    // ------------------------------------------------------------------ render

    private void renderMain(Inventory inv) {
        inv.clear();
        int slot = 0;
        for (Arena a : plugin.arenas().all()) {
            if (slot >= 45) break;
            Material mat = a.busy() ? Material.ORANGE_CONCRETE
                    : a.hasSnapshot() ? Material.LIME_CONCRETE : Material.RED_CONCRETE;
            int zones = 0;
            for (int i = 0; i < Arena.ZONES; i++) if (a.zone(i) != null) zones++;
            inv.setItem(slot++, new ItemBuilder(mat)
                    .name("<white><bold>" + a.name())
                    .lore("<gray>World: <white>" + a.world(),
                            "<gray>Zones set: <white>" + zones + "/3",
                            "<gray>Snapshot: " + (a.hasSnapshot() ? "<green>saved" : "<red>missing"),
                            "<gray>Auto reset: " + cfg().onOff(a.autoReset()) + " <gray>every <white>" + Util.formatTime(a.intervalSeconds()),
                            "<gray>Next reset: <white>" + nextReset(a),
                            "",
                            "<yellow>Left-click <gray>to configure",
                            "<red>Shift + right-click <gray>to reset now")
                    .build());
        }
        inv.setItem(SLOT_INFO, new ItemBuilder(Material.BOOK).name("<gold>How to set up")
                .lore("<gray>1. <white>/arenasaver create <name>",
                        "<gray>2. <white>/arenasaver wand",
                        "<gray>3. Select each square, then set",
                        "<gray>   zone 1 / 2 / 3 in its panel",
                        "<gray>4. Click <white>Save snapshot",
                        "<gray>5. Pick the auto reset time")
                .build());
        inv.setItem(SLOT_CLOSE, new ItemBuilder(Material.BARRIER).name("<red>Close").build());
        fill(inv);
    }

    private void renderArena(Inventory inv, Arena a) {
        inv.clear();
        for (int i = 0; i < Arena.ZONES; i++) {
            int row = i * 9;
            Cuboid c = a.zone(i);
            inv.setItem(row, new ItemBuilder(ZONE_ICONS[i])
                    .name(cfg().zoneName(i))
                    .lore(c == null ? "<red>Not set" : "<gray>" + c.describe(),
                            "<dark_gray>Full height Y",
                            "",
                            "<yellow>Click <gray>to set from your wand selection")
                    .glow(c != null)
                    .build());
            ZoneFlags f = a.flags(i);
            for (int j = 0; j < FLAG_ORDER.length; j++) {
                ZoneFlag flag = FLAG_ORDER[j];
                boolean on = f.get(flag);
                inv.setItem(row + FLAG_START_COL + j, new ItemBuilder(FLAG_ICONS[j])
                        .name((on ? "<green>" : "<red>") + flag.display() + ": " + (on ? "ON" : "OFF"))
                        .lore(flagHelp(flag), "", "<yellow>Click <gray>to toggle")
                        .glow(on)
                        .build());
            }
        }

        inv.setItem(SLOT_SAVE, new ItemBuilder(Material.WRITABLE_BOOK)
                .name("<aqua>Save snapshot")
                .lore("<gray>Saves the arena exactly as it looks now.",
                        "<gray>Resets restore to this state.",
                        "<gray>Last saved: <white>" + (a.hasSnapshot() ? ago(a.snapshotTime()) : "never"),
                        "",
                        "<yellow>Click <gray>to save")
                .build());
        inv.setItem(SLOT_AUTO, new ItemBuilder(a.autoReset() ? Material.REDSTONE_TORCH : Material.LEVER)
                .name("<gold>Auto reset: " + cfg().onOff(a.autoReset()))
                .lore("<gray>Resets on a timer with a global", "<gray>countdown message.", "", "<yellow>Click <gray>to toggle")
                .glow(a.autoReset())
                .build());
        inv.setItem(SLOT_INTERVAL, new ItemBuilder(Material.CLOCK)
                .name("<gold>Reset every <white>" + Util.formatTime(a.intervalSeconds()))
                .lore("<gray>Next reset: <white>" + nextReset(a),
                        "",
                        "<yellow>Left <gray>+1 min  <yellow>Right <gray>-1 min",
                        "<yellow>Shift-left <gray>+5 min  <yellow>Shift-right <gray>-5 min")
                .build());
        inv.setItem(SLOT_RESET, new ItemBuilder(Material.TNT)
                .name("<red>Reset now")
                .lore(a.busy() ? "<gold>Working..." : "<gray>Restores the arena right away.", "", "<yellow>Click <gray>to reset")
                .build());
        inv.setItem(SLOT_WAND, new ItemBuilder(cfg().wandMaterial()).name("<yellow>Get selection wand")
                .lore("<gray>Left-click = pos1, right-click = pos2").build());
        inv.setItem(SLOT_SHOW, new ItemBuilder(Material.ENDER_EYE).name("<light_purple>Show zone borders")
                .lore("<gray>Particles for 15 seconds").build());

        inv.setItem(SLOT_BACK, new ItemBuilder(Material.ARROW).name("<gray>Back").build());
        inv.setItem(SLOT_INFO, new ItemBuilder(Material.PAPER).name("<white>" + a.name())
                .lore("<gray>World: <white>" + a.world(),
                        "<gray>Last reset: <white>" + (a.lastReset() > 0 ? ago(a.lastReset()) : "never"))
                .build());
        inv.setItem(SLOT_CLOSE, new ItemBuilder(Material.BARRIER).name("<red>Close").build());
        fill(inv);
    }

    private static String flagHelp(ZoneFlag flag) {
        return switch (flag) {
            case PVP -> "<gray>Players can damage each other";
            case SWORDS_ONLY -> "<gray>Only melee sword hits count";
            case PLACE -> "<gray>Players can place blocks";
            case BREAK -> "<gray>Players can break blocks";
            case RESET -> "<gray>Blocks here are restored on reset";
        };
    }

    private String nextReset(Arena a) {
        if (a.busy()) return "resetting...";
        if (!a.hasSnapshot()) return "no snapshot";
        if (!a.autoReset()) return "off";
        return Util.formatTime(a.countdown());
    }

    private static String ago(long time) {
        long s = (System.currentTimeMillis() - time) / 1000;
        return Util.formatTime((int) Math.min(Integer.MAX_VALUE, s)) + " ago";
    }

    private static void fill(Inventory inv) {
        ItemStack pane = new ItemBuilder(Material.GRAY_STAINED_GLASS_PANE).name(" ").build();
        for (int i = 0; i < inv.getSize(); i++) {
            if (inv.getItem(i) == null) inv.setItem(i, pane);
        }
    }

    // ------------------------------------------------------------------ clicks

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder(false) instanceof Holder) e.setCancelled(true);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder(false) instanceof Holder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        int slot = e.getRawSlot();
        if (slot < 0 || slot >= e.getInventory().getSize()) return;
        if (!p.hasPermission("arenasaver.admin")) {
            p.closeInventory();
            return;
        }
        if (h.type == Type.MAIN) clickMain(p, slot, e.getClick());
        else clickArena(p, h, slot, e.getClick());
    }

    private void clickMain(Player p, int slot, ClickType click) {
        if (slot == SLOT_CLOSE) {
            p.closeInventory();
            return;
        }
        List<Arena> list = new ArrayList<>(plugin.arenas().all());
        if (slot >= 45 || slot >= list.size()) return;
        Arena a = list.get(slot);
        p.playSound(CLICK);
        if (click == ClickType.SHIFT_RIGHT) {
            plugin.snapshots().reset(a, p);
            refreshOpen();
        } else {
            openArena(p, a);
        }
    }

    private void clickArena(Player p, Holder h, int slot, ClickType click) {
        Arena a = plugin.arenas().get(h.arenaKey);
        if (a == null) {
            p.closeInventory();
            return;
        }
        int row = slot / 9, col = slot % 9;
        if (row < Arena.ZONES) {
            if (col == 0) {
                p.playSound(CLICK);
                plugin.actions().setZoneFromSelection(p, a, row);
            } else if (col >= FLAG_START_COL && col < FLAG_START_COL + FLAG_ORDER.length) {
                p.playSound(CLICK);
                plugin.actions().toggleFlag(a, row, FLAG_ORDER[col - FLAG_START_COL]);
            }
            renderArena(h.inventory, a);
            return;
        }
        switch (slot) {
            case SLOT_SAVE -> {
                p.playSound(CLICK);
                plugin.snapshots().capture(a, p);
            }
            case SLOT_AUTO -> {
                p.playSound(CLICK);
                plugin.actions().setAutoReset(a, !a.autoReset());
            }
            case SLOT_INTERVAL -> {
                int delta = switch (click) {
                    case LEFT -> 60;
                    case RIGHT -> -60;
                    case SHIFT_LEFT -> 300;
                    case SHIFT_RIGHT -> -300;
                    default -> 0;
                };
                if (delta != 0) {
                    p.playSound(CLICK);
                    plugin.actions().setInterval(a, Math.max(60, a.intervalSeconds() + delta));
                }
            }
            case SLOT_RESET -> {
                p.playSound(CLICK);
                plugin.snapshots().reset(a, p);
            }
            case SLOT_WAND -> {
                p.getInventory().addItem(plugin.selections().createWand());
                cfg().send(p, "wand-given");
            }
            case SLOT_SHOW -> {
                p.closeInventory();
                plugin.visualizer().show(p, a);
                cfg().send(p, "showing-zones", Util.ph("arena", a.name()));
                return;
            }
            case SLOT_BACK -> {
                openMain(p);
                return;
            }
            case SLOT_CLOSE -> {
                p.closeInventory();
                return;
            }
            default -> {
            }
        }
        renderArena(h.inventory, a);
    }
}
