package me.silent.arenasaver.listener;

import me.silent.arenasaver.ArenaSaverPlugin;
import me.silent.arenasaver.arena.ArenaManager;
import me.silent.arenasaver.arena.ZoneHit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Enforces the per-zone rules: pvp, swords-only, place, break.
 * Only positions inside an arena zone are touched; the rest of the world is left alone.
 */
public final class ProtectionListener implements Listener {

    private final ArenaSaverPlugin plugin;
    private final Map<UUID, Long> lastDeny = new ConcurrentHashMap<>();

    public ProtectionListener(ArenaSaverPlugin plugin) {
        this.plugin = plugin;
    }

    private ArenaManager arenas() {
        return plugin.arenas();
    }

    private ZoneHit zone(Block b) {
        return arenas().zoneAt(b.getWorld(), b.getX(), b.getZ());
    }

    /** Op, creative or permissions alone never bypass: only /arenasaver bypass does. */
    private boolean bypass(Player p) {
        return plugin.isBypassing(p.getUniqueId());
    }

    private void deny(Player p, String key) {
        long now = System.currentTimeMillis();
        Long last = lastDeny.get(p.getUniqueId());
        if (last != null && now - last < plugin.cfg().denyCooldownMs()) return;
        lastDeny.put(p.getUniqueId(), now);
        plugin.cfg().send(p, key);
    }

    private boolean blocksPlace(ZoneHit hit) {
        return hit != null && !hit.flags().place();
    }

    private boolean blocksBreak(ZoneHit hit) {
        return hit != null && !hit.flags().breakBlocks();
    }

    // ------------------------------------------------------------------ player building

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (blocksPlace(zone(e.getBlockPlaced())) && !bypass(e.getPlayer())) {
            e.setCancelled(true);
            deny(e.getPlayer(), "deny-place");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (blocksBreak(zone(e.getBlock())) && !bypass(e.getPlayer())) {
            e.setCancelled(true);
            deny(e.getPlayer(), "deny-break");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) {
        if (blocksPlace(zone(e.getBlock())) && !bypass(e.getPlayer())) {
            e.setCancelled(true);
            deny(e.getPlayer(), "deny-place");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent e) {
        if (blocksBreak(zone(e.getBlockClicked())) && !bypass(e.getPlayer())) {
            e.setCancelled(true);
            deny(e.getPlayer(), "deny-break");
        }
    }

    /** End crystals, boats, minecarts, armor stands. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent e) {
        Player p = e.getPlayer();
        if (blocksPlace(zone(e.getBlock())) && (p == null || !bypass(p))) {
            e.setCancelled(true);
            if (p != null) deny(p, "deny-place");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingPlace(HangingPlaceEvent e) {
        Player p = e.getPlayer();
        if (blocksPlace(zone(e.getBlock())) && (p == null || !bypass(p))) {
            e.setCancelled(true);
            if (p != null) deny(p, "deny-place");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingBreak(HangingBreakEvent e) {
        ZoneHit hit = arenas().zoneAt(e.getEntity().getLocation());
        if (!blocksBreak(hit)) return;
        if (e instanceof HangingBreakByEntityEvent be && be.getRemover() instanceof Player p) {
            if (bypass(p)) return;
            deny(p, "deny-break");
        }
        e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        Player p = e.getPlayer();
        if (blocksPlace(zone(e.getBlock())) && (p == null || !bypass(p))) {
            e.setCancelled(true);
            if (p != null) deny(p, "deny-place");
        }
    }

    // ------------------------------------------------------------------ world changes

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        filterExplosion(e.blockList());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        filterExplosion(e.blockList());
    }

    private void filterExplosion(List<Block> blocks) {
        blocks.removeIf(b -> blocksBreak(zone(b)));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        if (blocksBreak(zone(e.getBlock()))) e.setCancelled(true);
    }

    /** Stops water / lava flowing into a no-place zone from outside it. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent e) {
        ZoneHit to = zone(e.getToBlock());
        if (!blocksPlace(to)) return;
        ZoneHit from = zone(e.getBlock());
        if (from == null || from.arena() != to.arena() || from.zoneIndex() != to.zoneIndex()) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent e) {
        if (pistonBlocked(e.getBlock(), e.getBlocks(), e.getDirection())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent e) {
        if (pistonBlocked(e.getBlock(), e.getBlocks(), e.getDirection())) e.setCancelled(true);
    }

    private boolean pistonBlocked(Block piston, List<Block> moved, BlockFace dir) {
        if (lockedZone(zone(piston.getRelative(dir)))) return true;
        for (Block b : moved) {
            if (lockedZone(zone(b)) || lockedZone(zone(b.getRelative(dir)))) return true;
        }
        return false;
    }

    private boolean lockedZone(ZoneHit hit) {
        return hit != null && (!hit.flags().place() || !hit.flags().breakBlocks());
    }

    /** Endermen, ravagers, falling blocks, etc. (players are handled by place/break). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent e) {
        if (e.getEntity() instanceof Player) return;
        if (lockedZone(zone(e.getBlock()))) e.setCancelled(true);
    }

    // ------------------------------------------------------------------ pvp

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        Player attacker = resolveAttacker(e);
        if (attacker == null || attacker.equals(victim)) return;

        ZoneHit vz = arenas().zoneAt(victim.getLocation());
        ZoneHit az = arenas().zoneAt(attacker.getLocation());
        if (vz == null && az == null) return;

        if ((vz != null && !vz.flags().pvp()) || (az != null && !az.flags().pvp())) {
            e.setCancelled(true);
            deny(attacker, "deny-pvp");
            return;
        }

        boolean swordsOnly = (vz != null && vz.flags().swordsOnly()) || (az != null && az.flags().swordsOnly());
        if (swordsOnly) {
            boolean melee = e.getDamager().equals(attacker)
                    && (e.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                    || e.getCause() == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK);
            if (!melee || !isSword(attacker.getInventory().getItemInMainHand().getType())) {
                e.setCancelled(true);
                deny(attacker, "deny-swords-only");
            }
        }
    }

    private static boolean isSword(Material m) {
        return m.name().endsWith("_SWORD");
    }

    private static Player resolveAttacker(EntityDamageByEntityEvent e) {
        Entity causing = e.getDamageSource().getCausingEntity();
        if (causing instanceof Player p) return p;
        Entity d = e.getDamager();
        if (d instanceof Player p) return p;
        if (d instanceof Projectile proj && proj.getShooter() instanceof Player p) return p;
        if (d instanceof TNTPrimed tnt && tnt.getSource() instanceof Player p) return p;
        return null;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSplash(PotionSplashEvent e) {
        if (!(e.getPotion().getShooter() instanceof Player thrower)) return;
        ZoneHit tz = arenas().zoneAt(thrower.getLocation());
        boolean throwerBlocked = tz != null && (!tz.flags().pvp() || tz.flags().swordsOnly());
        for (LivingEntity target : e.getAffectedEntities()) {
            if (!(target instanceof Player victim) || victim.equals(thrower)) continue;
            Location l = victim.getLocation();
            ZoneHit vz = arenas().zoneAt(l);
            boolean victimBlocked = vz != null && (!vz.flags().pvp() || vz.flags().swordsOnly());
            if (throwerBlocked || victimBlocked) e.setIntensity(victim, 0);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        lastDeny.remove(e.getPlayer().getUniqueId());
        plugin.setBypassing(e.getPlayer().getUniqueId(), false);
    }
}
