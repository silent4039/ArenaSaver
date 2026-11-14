package me.silent.arenasaver.selection;

import me.silent.arenasaver.ArenaSaverPlugin;
import me.silent.arenasaver.arena.Cuboid;
import me.silent.arenasaver.config.PluginConfig;
import me.silent.arenasaver.util.ItemBuilder;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class SelectionManager {

    public static final class Selection {
        private World world;
        private Integer x1, z1, x2, z2;

        public void pos1(World w, int x, int z) {
            if (world != null && !world.equals(w)) {
                x2 = null;
                z2 = null;
            }
            world = w;
            x1 = x;
            z1 = z;
        }

        public void pos2(World w, int x, int z) {
            if (world != null && !world.equals(w)) {
                x1 = null;
                z1 = null;
            }
            world = w;
            x2 = x;
            z2 = z;
        }

        public boolean complete() {
            return world != null && x1 != null && x2 != null;
        }

        public World world() {
            return world;
        }

        public Cuboid cuboid() {
            return complete() ? Cuboid.of(x1, z1, x2, z2) : null;
        }
    }

    private final ArenaSaverPlugin plugin;
    private final NamespacedKey wandKey;
    private final Map<UUID, Selection> selections = new ConcurrentHashMap<>();

    public SelectionManager(ArenaSaverPlugin plugin) {
        this.plugin = plugin;
        this.wandKey = new NamespacedKey(plugin, "wand");
    }

    public Selection get(UUID id) {
        return selections.computeIfAbsent(id, k -> new Selection());
    }

    public Selection peek(UUID id) {
        return selections.get(id);
    }

    public void clear(UUID id) {
        selections.remove(id);
    }

    public ItemStack createWand() {
        PluginConfig cfg = plugin.cfg();
        ItemBuilder b = new ItemBuilder(cfg.wandMaterial()).name(cfg.wandName()).lore(cfg.wandLore()).glow(true);
        ItemMeta meta = b.meta();
        meta.getPersistentDataContainer().set(wandKey, PersistentDataType.BYTE, (byte) 1);
        return b.build();
    }

    public boolean isWand(ItemStack item) {
        if (item == null || item.isEmpty() || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(wandKey, PersistentDataType.BYTE);
    }
}
