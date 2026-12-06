package net.mangosmp.practice.backup;

import net.mangosmp.practice.MangoPractice;
import net.mangosmp.practice.managers.MessageManager;
import net.mangosmp.practice.practice.PendingStateStore.Status;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/**
 * Admin GUI for backups. Left click inspects. Right click opens a confirmation screen that expires
 * after BackupService.CONFIRM_MS. The restore itself is checked again by BackupService.
 */
public final class BackupGui implements Listener {

    private static final int LIST_SLOTS = 45;
    private static final int BACK = 45;
    private static final int STATUS = 47;
    private static final int REFRESH = 49;
    private static final int YES = 11;
    private static final int NO = 15;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(ZoneId.systemDefault());

    private static final class ListHolder implements InventoryHolder {
        final List<BackupService.Entry> entries;
        Inventory inventory;

        ListHolder(List<BackupService.Entry> entries) {
            this.entries = entries;
        }

        @Override
        public Inventory getInventory() { return inventory; }
    }

    private static final class ConfirmHolder implements InventoryHolder {
        final UUID target;
        final long createdAt;
        Inventory inventory;

        ConfirmHolder(UUID target, long createdAt) {
            this.target = target;
            this.createdAt = createdAt;
        }

        @Override
        public Inventory getInventory() { return inventory; }
    }

    private final MangoPractice plugin;
    private final BackupService service;

    public BackupGui(MangoPractice plugin, BackupService service) {
        this.plugin = plugin;
        this.service = service;
    }

    public void openList(Player player) {
        if (!service.requirePermission(player, BackupService.VIEW)) return;
        List<BackupService.Entry> entries = service.list();
        ListHolder holder = new ListHolder(entries);
        Inventory inv = Bukkit.createInventory(holder, 54, MessageManager.color("&6&lBackups"));
        holder.inventory = inv;
        fill(inv);
        for (int i = 0; i < entries.size() && i < LIST_SLOTS; i++) {
            BackupService.Entry e = entries.get(i);
            boolean corrupt = e.status() == Status.CORRUPT;
            Material material = corrupt ? Material.REDSTONE_BLOCK : Material.CHEST;
            List<String> lore = corrupt
                    ? List.of("&7Unreadable, kept for manual recovery", "&7File: &f" + e.file().getName(),
                              "&eLeft click &7inspect")
                    : List.of("&7UUID: &f" + e.id(),
                              "&7Saved: &f" + TIME.format(Instant.ofEpochMilli(e.savedAt())),
                              "&eLeft click &7inspect", "&cRight click &7restore (confirm)");
            inv.setItem(i, item(material, (corrupt ? "&c" : "&e") + e.name(), lore));
        }
        inv.setItem(BACK, item(Material.ARROW, "&eBack", List.of("&7Return to the admin menu")));
        inv.setItem(STATUS, item(Material.BOOK, "&6Status", List.of("&7Counts and storage status")));
        inv.setItem(REFRESH, item(Material.CLOCK, "&6Refresh", List.of("&7Reload the backup list")));
        player.openInventory(inv);
    }

    private void openConfirm(Player player, UUID target, String name) {
        service.requestConfirmation(player, target, "restore");
        ConfirmHolder holder = new ConfirmHolder(target, System.currentTimeMillis());
        Inventory inv = Bukkit.createInventory(holder, 27, MessageManager.color("&c&lConfirm restore"));
        holder.inventory = inv;
        fill(inv);
        inv.setItem(4, item(Material.PAPER, "&6Restore " + name,
                List.of("&7Applies this Survival backup to the player.",
                        "&7Refused if they hold any Survival items.",
                        "&7Expires in " + (BackupService.CONFIRM_MS / 1000) + " seconds.")));
        inv.setItem(YES, item(Material.LIME_WOOL, "&aYes, restore", List.of("&7Restore now")));
        inv.setItem(NO, item(Material.RED_WOOL, "&cNo, cancel", List.of("&7Do nothing")));
        player.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (event.getInventory().getHolder() instanceof ListHolder holder) {
            event.setCancelled(true);
            if (!(event.getWhoClicked() instanceof Player player)) return;
            if (event.getClickedInventory() != event.getInventory()) return;
            int slot = event.getRawSlot();
            if (slot == BACK) {
                plugin.mainMenu().openAdmin(player);
                return;
            }
            if (slot == STATUS) {
                player.closeInventory();
                service.handleCommand(player, "backup", new String[]{"backup", "status"});
                return;
            }
            if (slot == REFRESH) {
                openList(player);
                return;
            }
            if (slot >= LIST_SLOTS || slot >= holder.entries.size()) return;
            BackupService.Entry entry = holder.entries.get(slot);
            if (entry.status() == Status.CORRUPT) {
                if (event.isRightClick()) {
                    plugin.messages().send(player, "backup-refused-corrupt", "{file}", entry.file().getName());
                } else {
                    service.inspect(player, entry.file().getName());
                }
                return;
            }
            if (event.isRightClick()) {
                if (!service.requirePermission(player, BackupService.RESTORE)) return;
                openConfirm(player, entry.id(), entry.name());
            } else {
                service.inspect(player, entry.id().toString());
            }
            return;
        }
        if (event.getInventory().getHolder() instanceof ConfirmHolder holder) {
            event.setCancelled(true);
            if (!(event.getWhoClicked() instanceof Player player)) return;
            if (event.getClickedInventory() != event.getInventory()) return;
            if (event.getRawSlot() == YES) {
                player.closeInventory();
                if (System.currentTimeMillis() - holder.createdAt > BackupService.CONFIRM_MS) {
                    plugin.messages().send(player, "backup-restore-expired", "{player}", "player");
                    return;
                }
                service.restore(player, holder.target, true);
            } else if (event.getRawSlot() == NO) {
                player.closeInventory();
                plugin.messages().send(player, "backup-restore-cancelled");
            }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof ListHolder || event.getInventory().getHolder() instanceof ConfirmHolder) {
            event.setCancelled(true);
        }
    }

    private static void fill(Inventory inv) {
        ItemStack filler = item(Material.BLACK_STAINED_GLASS_PANE, " ", List.of());
        for (int i = 0; i < inv.getSize(); i++) inv.setItem(i, filler);
    }

    private static ItemStack item(Material material, String name, List<String> lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(MessageManager.color(name));
            meta.setLore(lore.stream().map(MessageManager::color).toList());
            stack.setItemMeta(meta);
        }
        return stack;
    }
}
