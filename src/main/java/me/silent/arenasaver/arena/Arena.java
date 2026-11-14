package me.silent.arenasaver.arena;

/**
 * An arena made of up to three nested squares.
 * Index 0 = zone 1 (inner), 1 = zone 2 (middle), 2 = zone 3 (outer).
 * Mutated on the main thread only; use {@link #copy()} before handing to async code.
 */
public final class Arena {

    public static final int ZONES = 3;

    private final String name;
    private String world;
    private final Cuboid[] zones = new Cuboid[ZONES];
    private final ZoneFlags[] flags = new ZoneFlags[ZONES];
    private boolean autoReset;
    private int intervalSeconds;
    private long lastReset;
    private long snapshotTime;

    // runtime only
    private int countdown;
    private boolean resetting;
    private boolean saving;

    public Arena(String name, String world, ZoneFlags[] defaults, boolean autoReset, int intervalSeconds) {
        this.name = name;
        this.world = world;
        for (int i = 0; i < ZONES; i++) {
            this.flags[i] = defaults[i].copy();
        }
        this.autoReset = autoReset;
        this.intervalSeconds = intervalSeconds;
        this.countdown = intervalSeconds;
    }

    public Arena copy() {
        Arena a = new Arena(name, world, flags, autoReset, intervalSeconds);
        System.arraycopy(zones, 0, a.zones, 0, ZONES);
        a.lastReset = lastReset;
        a.snapshotTime = snapshotTime;
        a.countdown = countdown;
        return a;
    }

    /**
     * @return the zone index (0..2) at this column, or -1 if outside the arena.
     */
    public int zoneIndexAt(int x, int z) {
        for (int i = 0; i < ZONES; i++) {
            Cuboid c = zones[i];
            if (c != null && c.contains(x, z)) return i;
        }
        return -1;
    }

    /** Bounding box of every zone that has been set, or null. */
    public Cuboid bounds() {
        Cuboid result = null;
        for (Cuboid c : zones) {
            if (c == null) continue;
            result = result == null ? c : result.union(c);
        }
        return result;
    }

    public boolean hasAnyZone() {
        return bounds() != null;
    }

    public String name() {
        return name;
    }

    public String key() {
        return name.toLowerCase(java.util.Locale.ROOT);
    }

    public String world() {
        return world;
    }

    public void world(String world) {
        this.world = world;
    }

    public Cuboid zone(int index) {
        return zones[index];
    }

    public void zone(int index, Cuboid cuboid) {
        zones[index] = cuboid;
    }

    public ZoneFlags flags(int index) {
        return flags[index];
    }

    public boolean autoReset() {
        return autoReset;
    }

    public void autoReset(boolean autoReset) {
        this.autoReset = autoReset;
    }

    public int intervalSeconds() {
        return intervalSeconds;
    }

    public void intervalSeconds(int seconds) {
        this.intervalSeconds = Math.max(30, seconds);
        if (countdown > this.intervalSeconds) countdown = this.intervalSeconds;
    }

    public long lastReset() {
        return lastReset;
    }

    public void lastReset(long lastReset) {
        this.lastReset = lastReset;
    }

    public long snapshotTime() {
        return snapshotTime;
    }

    public void snapshotTime(long snapshotTime) {
        this.snapshotTime = snapshotTime;
    }

    public boolean hasSnapshot() {
        return snapshotTime > 0;
    }

    public int countdown() {
        return countdown;
    }

    public void countdown(int countdown) {
        this.countdown = countdown;
    }

    public boolean resetting() {
        return resetting;
    }

    public void resetting(boolean resetting) {
        this.resetting = resetting;
    }

    public boolean saving() {
        return saving;
    }

    public void saving(boolean saving) {
        this.saving = saving;
    }

    public boolean busy() {
        return resetting || saving;
    }
}
