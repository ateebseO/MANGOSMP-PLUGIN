package net.mangosmp.practice.modes;

import net.mangosmp.practice.MangoPractice;
import net.mangosmp.practice.managers.MessageManager;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

public final class ModeManager {

    private final MangoPractice plugin;
    private final Map<String, Mode> modes = new LinkedHashMap<>();

    public ModeManager(MangoPractice plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        modes.clear();
        File file = new File(plugin.getDataFolder(), "modes.yml");
        if (!file.exists()) plugin.saveResource("modes.yml", false);
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yml.getConfigurationSection("modes");
        if (root == null) return;

        for (String key : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(key);
            if (s == null) continue;
            String id = key.toLowerCase(Locale.ROOT);
            Material icon = Material.matchMaterial(s.getString("icon", "STONE"));
            modes.put(id, new Mode(
                    id,
                    MessageManager.color(s.getString("display-name", key)),
                    s.getString("kit", id).toLowerCase(Locale.ROOT),
                    icon == null ? Material.STONE : icon,
                    s.getBoolean("duel", false),
                    s.getBoolean("ffa", false),
                    s.getBoolean("ranked", false)));
        }
        plugin.getLogger().info("Loaded " + modes.size() + " game mode(s).");
    }

    public Optional<Mode> get(String id) {
        return Optional.ofNullable(modes.get(id.toLowerCase(Locale.ROOT)));
    }

    public Collection<Mode> all() {
        return Collections.unmodifiableCollection(modes.values());
    }
}
