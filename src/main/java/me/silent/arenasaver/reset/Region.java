package me.silent.arenasaver.reset;

import me.silent.arenasaver.arena.Cuboid;
import me.silent.arenasaver.util.Util;
import org.bukkit.World;

/** A full 3D box: the arena's X/Z bounds from world min height to max height. */
public record Region(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {

    public static Region of(Cuboid c, World world) {
        return new Region(c.minX(), world.getMinHeight(), c.minZ(), c.maxX(), world.getMaxHeight() - 1, c.maxZ());
    }

    public long[] chunkKeys() {
        int cx0 = minX >> 4, cx1 = maxX >> 4, cz0 = minZ >> 4, cz1 = maxZ >> 4;
        long[] keys = new long[(cx1 - cx0 + 1) * (cz1 - cz0 + 1)];
        int i = 0;
        for (int cx = cx0; cx <= cx1; cx++) {
            for (int cz = cz0; cz <= cz1; cz++) {
                keys[i++] = Util.chunkKey(cx, cz);
            }
        }
        return keys;
    }
}
