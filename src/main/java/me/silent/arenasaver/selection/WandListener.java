package me.silent.arenasaver.selection;

import me.silent.arenasaver.ArenaSaverPlugin;
import me.silent.arenasaver.arena.Cuboid;
import me.silent.arenasaver.util.Util;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;

public final class WandListener implements Listener {

    private final ArenaSaverPlugin plugin;

    public WandListener(ArenaSaverPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Action action = e.getAction();
        if (action != Action.LEFT_CLICK_BLOCK && action != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        if (!plugin.selections().isWand(p.getInventory().getItemInMainHand())) return;
        e.setCancelled(true);
        if (!p.hasPermission("arenasaver.admin")) return;

        Block b = e.getClickedBlock();
        if (b == null) return;
        World w = b.getWorld();
        SelectionManager.Selection sel = plugin.selections().get(p.getUniqueId());
        boolean first = action == Action.LEFT_CLICK_BLOCK;
        if (first) sel.pos1(w, b.getX(), b.getZ());
        else sel.pos2(w, b.getX(), b.getZ());

        Cuboid c = sel.cuboid();
        plugin.cfg().send(p, first ? "pos1" : "pos2",
                Util.ph("x", b.getX()), Util.ph("z", b.getZ()),
                Util.ph("miny", w.getMinHeight()), Util.ph("maxy", w.getMaxHeight() - 1),
                Util.ph("size", c == null ? "-" : c.sizeX() + "x" + c.sizeZ()));
    }

    /** Creative players would otherwise break the block they click with the wand. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (plugin.selections().isWand(e.getPlayer().getInventory().getItemInMainHand())) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        plugin.selections().clear(e.getPlayer().getUniqueId());
    }
}
