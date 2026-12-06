package net.mangosmp.practice.practice;

import net.mangosmp.practice.MangoPractice;
import net.mangosmp.practice.practice.PracticeManager.SavedState;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Stores player backups on disk. Layout under plugins/MangoPractice/:
 *   pending/<uuid>.yml          live backup, waiting to be applied or retired
 *   pending/<uuid>.applying     journal marker: a restore was started for this backup
 *   pending/consumed-*.yml      retired backups (applied and verified). Kept as an audit record.
 *   pending/corrupt-*.yml       unreadable backups moved aside. Kept for manual recovery.
 *   aside/aside-*.yml           items found on a player at practice exit that were not practice items.
 *
 * No method in this class deletes a backup. A backup is only renamed (retire or quarantine).
 * The only file removed is the journal marker, which is not a backup.
 */
public final class PendingStateStore {

    public enum Status { NONE, OK, CORRUPT }

    public record Loaded(Status status, SavedState state, String name, long savedAt) {}

    private static final int CONTENTS_SIZE = 36;
    private static final int ARMOR_SIZE = 4;
    private static final int ENDER_SIZE = 27;

    private final MangoPractice plugin;
    private final File dir;
    private final File asideDir;

    public PendingStateStore(MangoPractice plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "pending");
        this.asideDir = new File(plugin.getDataFolder(), "aside");
        if (!dir.exists() && !dir.mkdirs()) plugin.getLogger().severe("Could not create the pending folder.");
        if (!asideDir.exists() && !asideDir.mkdirs()) plugin.getLogger().severe("Could not create the aside folder.");
    }

    public File directory() { return dir; }
    public File asideDirectory() { return asideDir; }

    private File fileOf(UUID id) { return new File(dir, id + ".yml"); }
    private File applyingMarker(UUID id) { return new File(dir, id + ".applying"); }

    /** Writes a backup atomically. Returns false if it could not be written safely. */
    public boolean save(UUID id, String name, SavedState s) {
        YamlConfiguration yml = new YamlConfiguration();
        yml.set("name", name);
        yml.set("saved-at", System.currentTimeMillis());
        yml.set("session", s.sessionId() == null ? "" : s.sessionId().toString());
        writeItems(yml, "contents", s.contents());
        writeItems(yml, "armor", s.armor());
        if (s.offhand() != null) yml.set("offhand", s.offhand());
        yml.set("ender-known", s.enderChest() != null);
        if (s.enderChest() != null) writeItems(yml, "ender", s.enderChest());
        yml.set("health", s.health());
        yml.set("food", s.food());
        yml.set("saturation", (double) s.saturation());
        yml.set("level", s.level());
        yml.set("exp", (double) s.exp());
        yml.set("effects", new ArrayList<>(s.effects()));
        yml.set("gamemode", s.gameMode().name());
        Location loc = s.location();
        if (loc != null && loc.getWorld() != null) {
            yml.set("location.world", loc.getWorld().getName());
            yml.set("location.x", loc.getX());
            yml.set("location.y", loc.getY());
            yml.set("location.z", loc.getZ());
            yml.set("location.yaw", (double) loc.getYaw());
            yml.set("location.pitch", (double) loc.getPitch());
        }
        return writeAtomic(fileOf(id), yml.saveToString(), "backup for " + id);
    }

    /** Reads a backup without changing it. Files from before session markers still load (session null). */
    public Loaded read(UUID id) {
        File file = fileOf(id);
        if (!file.exists()) return new Loaded(Status.NONE, null, "", 0L);
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        String name = yml.getString("name", "");
        long savedAt = yml.getLong("saved-at", file.lastModified());
        if (!yml.contains("health") || !yml.contains("gamemode")) {
            return new Loaded(Status.CORRUPT, null, name, savedAt);
        }
        ItemStack[] contents = readItems(yml, "contents", CONTENTS_SIZE);
        ItemStack[] armor = readItems(yml, "armor", ARMOR_SIZE);
        ItemStack offhand = yml.get("offhand") instanceof ItemStack item ? item : null;
        ItemStack[] ender = yml.getBoolean("ender-known", false) ? readItems(yml, "ender", ENDER_SIZE) : null;
        UUID session = parseUuid(yml.getString("session", ""));
        List<PotionEffect> effects = new ArrayList<>();
        for (Object o : yml.getList("effects", new ArrayList<>())) {
            if (o instanceof PotionEffect effect) effects.add(effect);
        }
        SavedState state = new SavedState(contents, armor, offhand, ender,
                yml.getDouble("health", 20.0),
                yml.getInt("food", 20),
                (float) yml.getDouble("saturation", 20.0),
                readLocation(yml),
                parseGameMode(yml.getString("gamemode", "SURVIVAL")),
                yml.getInt("level", 0),
                (float) yml.getDouble("exp", 0.0),
                effects,
                session);
        return new Loaded(Status.OK, state, name, savedAt);
    }

    /** Renames an applied, verified backup to consumed-*.yml. Nothing is deleted. */
    public boolean retire(UUID id) {
        File file = fileOf(id);
        if (!file.exists()) return false;
        File moved = new File(dir, "consumed-" + id + "-" + System.currentTimeMillis() + ".yml");
        if (file.renameTo(moved)) return true;
        plugin.getLogger().severe("Could not retire backup for " + id + "; it remains active.");
        return false;
    }

    /** Renames an unreadable backup to corrupt-*.yml so it is never applied. Nothing is deleted. */
    public boolean quarantine(UUID id) {
        File file = fileOf(id);
        if (!file.exists()) return false;
        File moved = new File(dir, "corrupt-" + id + "-" + System.currentTimeMillis() + ".yml");
        if (file.renameTo(moved)) {
            plugin.getLogger().severe("Backup for " + id + " was unreadable and moved to " + moved.getName()
                    + ". It was NOT applied and is kept for manual recovery.");
            return true;
        }
        plugin.getLogger().severe("Backup for " + id + " is unreadable and could not be moved aside.");
        return false;
    }

    /** Saves items found on a player at practice exit that were not practice items. Nothing is deleted. */
    public boolean writeAside(UUID id, List<ItemStack> items) {
        YamlConfiguration yml = new YamlConfiguration();
        yml.set("owner", id.toString());
        yml.set("saved-at", System.currentTimeMillis());
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i) != null) yml.set("items." + i, items.get(i));
        }
        File target = new File(asideDir, "aside-" + id + "-" + System.currentTimeMillis() + ".yml");
        return writeAtomic(target, yml.saveToString(), "aside items for " + id);
    }

    /** Records that a restore has started for this backup, so an interrupted restore can be detected. */
    public boolean markApplying(UUID id) {
        return writeAtomic(applyingMarker(id), Long.toString(System.currentTimeMillis()), "restore journal for " + id);
    }

    public boolean isApplying(UUID id) {
        return applyingMarker(id).exists();
    }

    /** Clears the restore journal marker. This is not a backup file. */
    public void clearApplying(UUID id) {
        File marker = applyingMarker(id);
        if (marker.exists() && !marker.delete()) {
            plugin.getLogger().warning("Could not clear the restore journal marker for " + id);
        }
    }

    /** Number of live backups (excludes consumed and corrupt files). */
    public int countPending() {
        File[] files = dir.listFiles((d, name) -> name.endsWith(".yml")
                && !name.startsWith("corrupt-") && !name.startsWith("consumed-"));
        return files == null ? 0 : files.length;
    }

    public int countAside() {
        File[] files = asideDir.listFiles((d, name) -> name.endsWith(".yml"));
        return files == null ? 0 : files.length;
    }

    private boolean writeAtomic(File target, String text, String what) {
        File temp = new File(target.getParentFile(), target.getName() + ".tmp");
        try {
            Files.writeString(temp.toPath(), text, StandardCharsets.UTF_8);
            try {
                Files.move(temp.toPath(), target.toPath(),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException e) {
            plugin.getLogger().severe("Could not write " + what + ": " + e.getMessage());
            return false;
        }
    }

    private static void writeItems(YamlConfiguration yml, String path, ItemStack[] items) {
        if (items == null) return;
        for (int i = 0; i < items.length; i++) {
            if (items[i] != null) yml.set(path + "." + i, items[i]);
        }
    }

    private static ItemStack[] readItems(YamlConfiguration yml, String path, int size) {
        ItemStack[] out = new ItemStack[size];
        ConfigurationSection section = yml.getConfigurationSection(path);
        if (section == null) return out;
        for (String key : section.getKeys(false)) {
            try {
                int index = Integer.parseInt(key);
                if (index >= 0 && index < size && yml.get(path + "." + key) instanceof ItemStack item) {
                    out[index] = item;
                }
            } catch (NumberFormatException ignored) {
                // Not a slot number.
            }
        }
        return out;
    }

    private static Location readLocation(YamlConfiguration yml) {
        World world = Bukkit.getWorld(yml.getString("location.world", ""));
        if (world == null) return null;
        return new Location(world,
                yml.getDouble("location.x"),
                yml.getDouble("location.y"),
                yml.getDouble("location.z"),
                (float) yml.getDouble("location.yaw"),
                (float) yml.getDouble("location.pitch"));
    }

    private static UUID parseUuid(String text) {
        if (text == null || text.isEmpty()) return null;
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static GameMode parseGameMode(String name) {
        try {
            return GameMode.valueOf(name);
        } catch (IllegalArgumentException e) {
            return GameMode.SURVIVAL;
        }
    }
}
