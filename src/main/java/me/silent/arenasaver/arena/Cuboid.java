package me.silent.arenasaver.arena;

/**
 * A rectangle on the X/Z plane. Height is always the full world height.
 */
public record Cuboid(int minX, int minZ, int maxX, int maxZ) {

    public static Cuboid of(int x1, int z1, int x2, int z2) {
        return new Cuboid(Math.min(x1, x2), Math.min(z1, z2), Math.max(x1, x2), Math.max(z1, z2));
    }

    public boolean contains(int x, int z) {
        return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
    }

    public boolean contains(Cuboid other) {
        return other.minX >= minX && other.maxX <= maxX && other.minZ >= minZ && other.maxZ <= maxZ;
    }

    public Cuboid union(Cuboid other) {
        if (other == null) return this;
        return new Cuboid(Math.min(minX, other.minX), Math.min(minZ, other.minZ),
                Math.max(maxX, other.maxX), Math.max(maxZ, other.maxZ));
    }

    public int sizeX() {
        return maxX - minX + 1;
    }

    public int sizeZ() {
        return maxZ - minZ + 1;
    }

    public String describe() {
        return sizeX() + "x" + sizeZ() + " (" + minX + ", " + minZ + " → " + maxX + ", " + maxZ + ")";
    }
}
