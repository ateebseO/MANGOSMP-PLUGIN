package net.mangosmp.practice.kits;

import net.mangosmp.practice.MangoPractice;
import net.mangosmp.practice.managers.MessageManager;
import net.mangosmp.practice.practice.PracticeItems;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

public final class KitManager {

    public record Kit(String id, String displayName, Material icon, ItemStack[] items,
                      ItemStack helmet, ItemStack chest, ItemStack legs, ItemStack boots) {}

    private final MangoPractice plugin;
    private final Map<String, Kit> kits = new LinkedHashMap<>();

    public KitManager(MangoPractice plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        kits.clear();
        File file = new File(plugin.getDataFolder(), "kits.yml");
        if (!file.exists()) plugin.saveResource("kits.yml", false);
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yml.getConfigurationSection("kits");
        if (root == null) return;

        for (String id : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(id);
            if (s == null) continue;

            ItemStack[] items = new ItemStack[36];
            int next = 0;
            for (Map<?, ?> m : s.getMapList("items")) {
                ItemStack stack = parseItem(m);
                if (stack == null) continue;
                int slot = m.get("slot") instanceof Integer i ? i : next++;
                if (slot >= 0 && slot < items.length) items[slot] = stack;
            }

            ConfigurationSection armor = s.getConfigurationSection("armor");
            Material icon = Material.matchMaterial(s.getString("icon", "STONE"));
            kits.put(id, new Kit(
                    id,
                    MessageManager.color(s.getString("display-name", id)),
                    icon == null ? Material.STONE : icon,
                    items,
                    armorPiece(armor, "helmet"),
                    armorPiece(armor, "chestplate"),
                    armorPiece(armor, "leggings"),
                    armorPiece(armor, "boots")));
        }
        plugin.getLogger().info("Loaded " + kits.size() + " kit(s).");
    }

    public Collection<Kit> all() {
        return Collections.unmodifiableCollection(kits.values());
    }

    public Optional<Kit> get(String id) {
        return Optional.ofNullable(kits.get(id.toLowerCase(Locale.ROOT)));
    }

    /**
     * Clears the player and gives them the kit. Every item is marked with the player's current
     * practice session, so it can later be told apart from Survival items.
     */
    public void apply(Player player, Kit kit) {
        player.getInventory().clear();
        for (int i = 0; i < kit.items().length; i++) {
            if (kit.items()[i] != null) {
                player.getInventory().setItem(i, tag(player, kit.items()[i].clone()));
            }
        }
        // Armor order for setArmorContents: boots, leggings, chestplate, helmet.
        player.getInventory().setArmorContents(new ItemStack[]{
                tag(player, clone(kit.boots())),
                tag(player, clone(kit.legs())),
                tag(player, clone(kit.chest())),
                tag(player, clone(kit.helmet()))
        });

        var maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
        player.setHealth(maxHealth != null ? maxHealth.getValue() : 20.0);
        player.setFoodLevel(20);
        player.setSaturation(20f);
        player.setFireTicks(0);
        for (PotionEffect effect : new ArrayList<>(player.getActivePotionEffects())) {
            player.removePotionEffect(effect.getType());
        }
    }

    private ItemStack tag(Player player, ItemStack item) {
        return PracticeItems.tag(plugin, item, plugin.practice().sessionIdOf(player));
    }

    private static ItemStack armorPiece(ConfigurationSection armor, String key) {
        if (armor == null) return null;
        ConfigurationSection s = armor.getConfigurationSection(key);
        return s == null ? null : parseItem(s.getValues(false));
    }

    private static ItemStack parseItem(Map<?, ?> m) {
        Material material = Material.matchMaterial(String.valueOf(m.get("material")));
        if (material == null) return null;
        int amount = m.get("amount") instanceof Integer a ? a : 1;
        ItemStack stack = new ItemStack(material, Math.max(1, amount));

        if (m.get("enchants") instanceof List<?> list) {
            for (Object entry : list) {
                String[] parts = String.valueOf(entry).split(":");
                Enchantment enchantment = Registry.ENCHANTMENT.get(
                        NamespacedKey.minecraft(parts[0].trim().toLowerCase(Locale.ROOT)));
                if (enchantment == null) continue;
                int level = 1;
                if (parts.length > 1) {
                    try {
                        level = Integer.parseInt(parts[1].trim());
                    } catch (NumberFormatException ignored) {
                        // Keep level 1 for malformed entries.
                    }
                }
                stack.addUnsafeEnchantment(enchantment, level);
            }
        }
        return stack;
    }

    private static ItemStack clone(ItemStack stack) {
        return stack == null ? null : stack.clone();
    }
}
