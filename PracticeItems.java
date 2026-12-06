package net.mangosmp.practice.practice;

import net.mangosmp.practice.MangoPractice;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.UUID;

/**
 * Ownership markers for practice items.
 *
 * Each kit item carries a marker holding the session ID of the backup it belongs to. An item is
 * "owned" by a session only when its marker matches that session exactly. Anything else is foreign
 * and is never overwritten or deleted by the plugin.
 *
 * Legacy support: items tagged by the earlier marker format (key "practice-kit") are owned only by
 * backups that have no session ID, which are backups created before session markers existed.
 */
public final class PracticeItems {

    private PracticeItems() {}

    public static NamespacedKey sessionKey(MangoPractice plugin) {
        return new NamespacedKey(plugin, "practice-session");
    }

    public static NamespacedKey legacyKey(MangoPractice plugin) {
        return new NamespacedKey(plugin, "practice-kit");
    }

    public static boolean isEmpty(ItemStack item) {
        return item == null || item.getType().isAir();
    }

    /** Marks an item as belonging to a session. Null session or empty item leaves it unchanged. */
    public static ItemStack tag(MangoPractice plugin, ItemStack item, UUID session) {
        if (isEmpty(item) || session == null) return item;
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.getPersistentDataContainer().set(sessionKey(plugin), PersistentDataType.STRING, session.toString());
            item.setItemMeta(meta);
        }
        return item;
    }

    /** True if the item belongs to the given session. Empty items are never foreign. */
    public static boolean isOwned(MangoPractice plugin, ItemStack item, UUID session) {
        if (isEmpty(item)) return true;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return false;
        if (session != null) {
            String value = meta.getPersistentDataContainer().get(sessionKey(plugin), PersistentDataType.STRING);
            return session.toString().equals(value);
        }
        return meta.getPersistentDataContainer().has(legacyKey(plugin), PersistentDataType.BYTE);
    }

    /** True if storage, armor, or offhand holds any item not owned by the session. */
    public static boolean hasForeign(MangoPractice plugin, PlayerInventory inv, UUID session) {
        for (ItemStack item : inv.getStorageContents()) {
            if (!isOwned(plugin, item, session)) return true;
        }
        for (ItemStack item : inv.getArmorContents()) {
            if (!isOwned(plugin, item, session)) return true;
        }
        return !isOwned(plugin, inv.getItemInOffHand(), session);
    }
}
