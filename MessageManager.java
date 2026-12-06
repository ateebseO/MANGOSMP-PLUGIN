package net.mangosmp.practice.managers;

import net.mangosmp.practice.MangoPractice;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

public final class MessageManager {

    private final MangoPractice plugin;
    private YamlConfiguration yml;

    public MessageManager(MangoPractice plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) plugin.saveResource("messages.yml", false);
        yml = YamlConfiguration.loadConfiguration(file);
        // Fall back to the messages bundled in the jar so newer keys always exist.
        try (InputStream in = plugin.getResource("messages.yml")) {
            if (in != null) {
                yml.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Could not load default messages: " + e.getMessage());
        }
    }

    public String get(String key) {
        String raw = yml.getString(key, "&cMissing message: " + key);
        return color(raw.replace("{prefix}", yml.getString("prefix", "")));
    }

    /** Returns the message with pairs of placeholder, value replacements applied. */
    public String format(String key, String... replacements) {
        return applyReplacements(get(key), replacements);
    }

    /** Returns the colored lines of a list message, without replacements. */
    public List<String> getList(String key) {
        return yml.getStringList(key).stream().map(MessageManager::color).toList();
    }

    public void send(CommandSender sender, String key, String... replacements) {
        sender.sendMessage(format(key, replacements));
    }

    /** Sends every line of a list message, applying the replacements to each line. */
    public void sendList(CommandSender sender, String key, String... replacements) {
        for (String line : getList(key)) {
            sender.sendMessage(applyReplacements(line, replacements));
        }
    }

    public static String color(String s) {
        return ChatColor.translateAlternateColorCodes('&', s);
    }

    private static String applyReplacements(String text, String... replacements) {
        String out = text;
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            out = out.replace(replacements[i], replacements[i + 1]);
        }
        return out;
    }
}
