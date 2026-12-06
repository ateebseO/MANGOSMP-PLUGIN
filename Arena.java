package net.mangosmp.practice.arenas;

import org.bukkit.Location;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.List;

public final class Arena {

    public enum Type { DUEL, FFA }

    public static final int SIZE = 40;
    public static final int FLOOR_Y = 64;
    public static final int WALL_HEIGHT = 5;

    private final String id;
    private final Type type;
    private final World world;
    private final int originX;
    private final int originZ;
    private boolean inUse;

    Arena(String id, Type type, World world, int originX, int originZ) {
        this.id = id;
        this.type = type;
        this.world = world;
        this.originX = originX;
        this.originZ = originZ;
    }

    public String id() { return id; }
    public Type type() { return type; }
    public World world() { return world; }
    public int originX() { return originX; }
    public int originZ() { return originZ; }
    public boolean inUse() { return inUse; }
    public void setInUse(boolean inUse) { this.inUse = inUse; }

    /** Duel spawn 0 is on the west side facing east, spawn 1 is on the east side facing west. */
    public Location duelSpawn(int index) {
        double cx = originX + SIZE / 2.0;
        double cz = originZ + SIZE / 2.0;
        if (index == 0) return new Location(world, cx - 10, FLOOR_Y + 1, cz, -90f, 0f);
        return new Location(world, cx + 10, FLOOR_Y + 1, cz, 90f, 0f);
    }

    /** Spot above the middle of the arena, used for spectators. */
    public Location center() {
        return new Location(world, originX + SIZE / 2.0, FLOOR_Y + 4, originZ + SIZE / 2.0);
    }

    public List<Location> ffaSpawns() {
        List<Location> spawns = new ArrayList<>();
        double cx = originX + SIZE / 2.0;
        double cz = originZ + SIZE / 2.0;
        for (int i = 0; i < 8; i++) {
            double angle = Math.toRadians(i * 45.0);
            spawns.add(new Location(world, cx + 12 * Math.cos(angle), FLOOR_Y + 1, cz + 12 * Math.sin(angle), 0f, 0f));
        }
        return spawns;
    }

    public boolean contains(Location l) {
        return l.getWorld() == world
                && l.getX() >= originX && l.getX() < originX + SIZE
                && l.getZ() >= originZ && l.getZ() < originZ + SIZE;
    }
}
