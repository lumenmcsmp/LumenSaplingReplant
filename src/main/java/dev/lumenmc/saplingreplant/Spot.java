package dev.lumenmc.saplingreplant;

/** One registered sapling position. Pure data, no Minecraft classes (unit-testable). */
public final class Spot {
    public final String dim;
    public final int x, y, z;
    /** Block id of the sapling to plant, e.g. minecraft:oak_sapling. */
    public final String sapling;
    /** Game time when the spot was first seen ready to replant, or -1. Runtime only, never saved. */
    public transient long readySince = -1;

    public Spot(String dim, int x, int y, int z, String sapling) {
        this.dim = dim;
        this.x = x;
        this.y = y;
        this.z = z;
        this.sapling = sapling;
    }

    public String key() {
        return key(dim, x, y, z);
    }

    public static String key(String dim, int x, int y, int z) {
        return dim + "|" + x + "," + y + "," + z;
    }
}
