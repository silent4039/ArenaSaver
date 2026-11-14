package me.silent.arenasaver.arena;

/** Result of looking up which arena zone a position is in. */
public record ZoneHit(Arena arena, int zoneIndex) {

    public ZoneFlags flags() {
        return arena.flags(zoneIndex);
    }

    public int zoneNumber() {
        return zoneIndex + 1;
    }
}
