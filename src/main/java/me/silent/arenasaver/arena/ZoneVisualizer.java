package me.silent.arenasaver.arena;

import me.silent.arenasaver.ArenaSaverPlugin;
import org.bukkit.Color;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

/** Draws the border of each zone with coloured particles, only visible to one player. */
public final class ZoneVisualizer {

    private static final Particle.DustOptions[] COLORS = {
            new Particle.DustOptions(Color.LIME, 1.4f),
            new Particle.DustOptions(Color.YELLOW, 1.4f),
            new Particle.DustOptions(Color.RED, 1.4f)
    };

    private final ArenaSaverPlugin plugin;

    public ZoneVisualizer(ArenaSaverPlugin plugin) {
        this.plugin = plugin;
    }

    public void show(Player player, Arena arena) {
        new BukkitRunnable() {
            int runs = 0;

            @Override
            public void run() {
                if (!player.isOnline() || runs++ >= 30 || !player.getWorld().getName().equals(arena.world())) {
                    cancel();
                    return;
                }
                World w = player.getWorld();
                double y = player.getLocation().getY() + 1.2;
                for (int i = 0; i < Arena.ZONES; i++) {
                    Cuboid c = arena.zone(i);
                    if (c != null) drawBorder(player, w, c, y, COLORS[i]);
                }
            }
        }.runTaskTimer(plugin, 0L, 10L);
    }

    private void drawBorder(Player p, World w, Cuboid c, double y, Particle.DustOptions dust) {
        double x0 = c.minX(), x1 = c.maxX() + 1, z0 = c.minZ(), z1 = c.maxZ() + 1;
        double step = Math.max(1.0, Math.max(x1 - x0, z1 - z0) / 150.0);
        for (double x = x0; x <= x1; x += step) {
            p.spawnParticle(Particle.DUST, x, y, z0, 1, dust);
            p.spawnParticle(Particle.DUST, x, y, z1, 1, dust);
        }
        for (double z = z0; z <= z1; z += step) {
            p.spawnParticle(Particle.DUST, x0, y, z, 1, dust);
            p.spawnParticle(Particle.DUST, x1, y, z, 1, dust);
        }
    }
}
