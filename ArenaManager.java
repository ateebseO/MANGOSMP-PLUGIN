package net.mangosmp.practice.arenas;

import net.mangosmp.practice.MangoPractice;
import org.bukkit.Bukkit;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.generator.ChunkGenerator;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Owns the practice arena world. Arenas are generated in code on a separate void world
 * named "mangopractice", so the Survival world is never read or written by this plugin.
 */
public final class ArenaManager {

    public static final String WORLD_NAME = "mangopractice";
    private static final int SPACING = 80;
    private static final Material FLOOR = Material.POLISHED_BLACKSTONE;
    private static final Material WALL = Material.POLISHED_BLACKSTONE_BRICKS;
    private static final Material CORNER = Material.GOLD_BLOCK;

    private final MangoPractice plugin;
    private final List<Arena> duelArenas = new ArrayList<>();
    private final List<Arena> ffaArenas = new ArrayList<>();
    private World arenaWorld;
    private File file;
    private YamlConfiguration yml;
    private Location lobby;

    public ArenaManager(MangoPractice plugin) {
        this.plugin = plugin;
        reload();
    }

    /** Creates the arena world and builds every arena. Called once on enable. */
    public void init() {
        arenaWorld = createArenaWorld();
        if (arenaWorld == null) {
            plugin.getLogger().severe("Could not create the practice arena world. Duels and FFA are disabled.");
            return;
        }
        int duelCount = Math.max(1, plugin.getConfig().getInt("arenas.duel-count", 6));
        int ffaCount = Math.max(1, plugin.getConfig().getInt("arenas.ffa-count", 1));
        int slot = 0;
        for (int i = 1; i <= duelCount; i++) {
            duelArenas.add(new Arena("duel-" + i, Arena.Type.DUEL, arenaWorld, slot * SPACING, 0));
            slot++;
        }
        for (int i = 1; i <= ffaCount; i++) {
            ffaArenas.add(new Arena("ffa-" + i, Arena.Type.FFA, arenaWorld, slot * SPACING, 0));
            slot++;
        }
        for (Arena arena : duelArenas) build(arena);
        for (Arena arena : ffaArenas) build(arena);
        plugin.getLogger().info("Built " + duelArenas.size() + " duel arena(s) and " + ffaArenas.size() + " FFA arena(s).");
    }

    private World createArenaWorld() {
        World world = Bukkit.getWorld(WORLD_NAME);
        if (world == null) {
            world = Bukkit.createWorld(new WorldCreator(WORLD_NAME)
                    .environment(World.Environment.NORMAL)
                    .generator(new VoidGenerator()));
        }
        if (world == null) return null;
        world.setGameRule(GameRule.DO_MOB_SPAWNING, false);
        world.setGameRule(GameRule.DO_WEATHER_CYCLE, false);
        world.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);
        world.setGameRule(GameRule.DO_FIRE_TICK, false);
        world.setGameRule(GameRule.MOB_GRIEFING, false);
        world.setTime(6000L);
        world.setStorm(false);
        world.setThundering(false);
        return world;
    }

    /** Returns a free duel arena and marks it in use, or empty if all are busy. */
    public Optional<Arena> acquire(Arena.Type type) {
        if (type != Arena.Type.DUEL) return Optional.empty();
        for (Arena arena : duelArenas) {
            if (!arena.inUse()) {
                arena.setInUse(true);
                return Optional.of(arena);
            }
        }
        return Optional.empty();
    }

    /** Frees a duel arena and rebuilds it so the next match starts from a clean template. */
    public void release(Arena arena) {
        arena.setInUse(false);
        build(arena);
    }

    /** The practice world, or null if it could not be created. */
    public World world() {
        return arenaWorld;
    }

    public Optional<Arena> ffaArena() {
        return ffaArenas.isEmpty() ? Optional.empty() : Optional.of(ffaArenas.get(0));
    }

    private void build(Arena arena) {
        World world = arena.world();
        int ox = arena.originX();
        int oz = arena.originZ();
        int size = Arena.SIZE;
        int floor = Arena.FLOOR_Y;
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                world.getBlockAt(ox + x, floor, oz + z).setType(FLOOR, false);
                boolean border = x == 0 || z == 0 || x == size - 1 || z == size - 1;
                boolean corner = (x == 0 || x == size - 1) && (z == 0 || z == size - 1);
                for (int y = floor + 1; y <= floor + Arena.WALL_HEIGHT; y++) {
                    Material material;
                    if (!border) material = Material.AIR;
                    else if (corner) material = CORNER;
                    else material = WALL;
                    world.getBlockAt(ox + x, y, oz + z).setType(material, false);
                }
            }
        }
    }

    public Location getLobby() {
        return lobby == null ? null : lobby.clone();
    }

    public void setLobby(Location location) {
        lobby = location.clone();
        yml.set("lobby.world", lobby.getWorld().getName());
        yml.set("lobby.x", lobby.getX());
        yml.set("lobby.y", lobby.getY());
        yml.set("lobby.z", lobby.getZ());
        yml.set("lobby.yaw", (double) lobby.getYaw());
        yml.set("lobby.pitch", (double) lobby.getPitch());
        save();
    }

    public void reload() {
        file = new File(plugin.getDataFolder(), "arenas.yml");
        if (!file.exists()) plugin.saveResource("arenas.yml", false);
        yml = YamlConfiguration.loadConfiguration(file);
        lobby = readLocation(yml.getConfigurationSection("lobby"));
    }

    private void save() {
        try {
            yml.save(file);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save arenas.yml: " + e.getMessage());
        }
    }

    private static Location readLocation(ConfigurationSection s) {
        if (s == null) return null;
        World world = Bukkit.getWorld(s.getString("world", ""));
        if (world == null) return null;
        return new Location(world,
                s.getDouble("x"), s.getDouble("y"), s.getDouble("z"),
                (float) s.getDouble("yaw"), (float) s.getDouble("pitch"));
    }

    private static final class VoidGenerator extends ChunkGenerator {
    }
}
