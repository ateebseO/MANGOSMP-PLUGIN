package net.mangosmp.practice.gui;

import net.mangosmp.practice.MangoPractice;
import net.mangosmp.practice.kits.KitManager.Kit;
import net.mangosmp.practice.managers.MessageManager;
import net.mangosmp.practice.modes.Mode;
import net.mangosmp.practice.stats.StatsManager;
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

import java.util.ArrayList;
import java.util.List;

public final class MainMenuGui implements Listener {

    private static final int KIT_SLOTS = 45;
    private static final int BACK_SLOT = 49;
    private static final int LEAVE_SLOT = 45;
    private static final int[] MODE_SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34};

    private final MangoPractice plugin;

    public MainMenuGui(MangoPractice plugin) {
        this.plugin = plugin;
    }

    /** Marks inventories owned by MangoPractice so listeners can recognize them. */
    public static final class Holder implements InventoryHolder {
        private final String menu;
        private Inventory inventory;

        Holder(String menu) {
            this.menu = menu;
        }

        public String menu() { return menu; }

        @Override
        public Inventory getInventory() { return inventory; }
    }

    public void openMain(Player player) {
        Holder holder = new Holder("main");
        Inventory inv = Bukkit.createInventory(holder, 27, MessageManager.color("&6&lMango&8&lPractice"));
        holder.inventory = inv;
        fill(inv);
        inv.setItem(11, item(Material.IRON_SWORD, "&6Kits", List.of("&7Browse the ready-made kits")));
        inv.setItem(13, item(Material.COMPASS, "&6Game Modes", List.of("&7Queue for duels or join FFA", "&8Click to open")));
        inv.setItem(15, item(Material.BOOK, "&6Statistics", List.of("&7Leaderboards and your stats", "&8Click to open")));
        if (player.hasPermission("mangopractice.admin") || player.hasPermission("mangopractice.backup.view")) {
            inv.setItem(23, item(Material.COMMAND_BLOCK, "&6Admin", List.of("&7Backup recovery and admin tools", "&8Click to open")));
        }
        inv.setItem(21, item(Material.PLAYER_HEAD, "&6Party", List.of("&7Create a party and play together", "&8Click to open")));
        player.openInventory(inv);
    }

    public void openKits(Player player) {
        Holder holder = new Holder("kits");
        Inventory inv = Bukkit.createInventory(holder, 54, MessageManager.color("&6&lKits"));
        holder.inventory = inv;
        fill(inv);
        List<Kit> kits = new ArrayList<>(plugin.kits().all());
        for (int i = 0; i < kits.size() && i < KIT_SLOTS; i++) {
            Kit kit = kits.get(i);
            inv.setItem(i, item(kit.icon(), kit.displayName(), List.of("&7Kit preview")));
        }
        inv.setItem(BACK_SLOT, item(Material.ARROW, "&eBack", List.of("&7Return to the menu")));
        player.openInventory(inv);
    }

    public void openModes(Player player) {
        Holder holder = new Holder("modes");
        Inventory inv = Bukkit.createInventory(holder, 54, MessageManager.color("&6&lGame Modes"));
        holder.inventory = inv;
        fill(inv);
        List<Mode> modes = new ArrayList<>(plugin.modes().all());
        for (int i = 0; i < modes.size() && i < MODE_SLOTS.length; i++) {
            Mode mode = modes.get(i);
            List<String> lore = new ArrayList<>();
            lore.add(mode.duel() ? "&7Duel: &aavailable" : "&7Duel: &cnot available");
            lore.add(mode.ranked() ? "&7Ranked: &aavailable" : "&7Ranked: &cnot available");
            lore.add(mode.ffa() ? "&7FFA: &aavailable" : "&7FFA: &cnot available");
            lore.add("&eLeft click &7- unranked queue");
            lore.add("&eRight click &7- ranked queue");
            lore.add("&eShift click &7- join FFA");
            inv.setItem(MODE_SLOTS[i], item(mode.icon(), mode.displayName(), lore));
        }
        inv.setItem(LEAVE_SLOT, item(Material.BARRIER, "&cLeave", List.of("&7Leave your queue, duel, FFA or spectating")));
        inv.setItem(BACK_SLOT, item(Material.ARROW, "&eBack", List.of("&7Return to the menu")));
        player.openInventory(inv);
    }

    public void openStats(Player player) {
        Holder holder = new Holder("stats");
        Inventory inv = Bukkit.createInventory(holder, 27, MessageManager.color("&6&lLeaderboards"));
        holder.inventory = inv;
        fill(inv);
        inv.setItem(10, item(Material.BOOK, "&6Top Wins", List.of("&7Click to show the top 10 in chat")));
        inv.setItem(11, item(Material.DIAMOND_SWORD, "&6Top Kills", List.of("&7Click to show the top 10 in chat")));
        inv.setItem(12, item(Material.NETHER_STAR, "&6Top Elo", List.of("&7Click to show the top 10 in chat")));
        inv.setItem(13, item(Material.BLAZE_POWDER, "&6Top Win Streaks", List.of("&7Click to show the top 10 in chat")));
        inv.setItem(15, item(Material.PAPER, "&6My Stats", List.of("&7Show your own statistics")));
        inv.setItem(22, item(Material.ARROW, "&eBack", List.of("&7Return to the menu")));
        player.openInventory(inv);
    }

    public void openAdmin(Player player) {
        if (!player.hasPermission("mangopractice.admin") && !player.hasPermission("mangopractice.backup.view")) {
            plugin.messages().send(player, "no-permission");
            return;
        }
        Holder holder = new Holder("admin");
        Inventory inv = Bukkit.createInventory(holder, 27, MessageManager.color("&6&lAdmin"));
        holder.inventory = inv;
        fill(inv);
        inv.setItem(11, item(Material.CHEST, "&6Backup manager", List.of("&7View, inspect and restore backups", "&8Click to open")));
        inv.setItem(13, item(Material.REDSTONE, "&6Reload", List.of("&7Reload configuration and messages", "&8Admins only")));
        inv.setItem(15, item(Material.BOOK, "&6Backup status", List.of("&7Backup counts and storage status")));
        inv.setItem(22, item(Material.ARROW, "&eBack", List.of("&7Return to the menu")));
        player.openInventory(inv);
    }

    private void handleAdminClick(Player player, int slot) {
        switch (slot) {
            case 11 -> plugin.backups().gui().openList(player);
            case 13 -> {
                if (!player.hasPermission("mangopractice.admin")) {
                    plugin.messages().send(player, "no-permission");
                    return;
                }
                player.closeInventory();
                player.performCommand("mp reload");
            }
            case 15 -> {
                player.closeInventory();
                plugin.backups().handleCommand(player, "backup", new String[]{"backup", "status"});
            }
            case 22 -> openMain(player);
            default -> { }
        }
    }

    public void openParty(Player player) {
        Holder holder = new Holder("party");
        Inventory inv = Bukkit.createInventory(holder, 27, MessageManager.color("&6&lParty"));
        holder.inventory = inv;
        fill(inv);
        inv.setItem(10, item(Material.LIME_DYE, "&aCreate party", List.of("&7Start a new party")));
        inv.setItem(11, item(Material.PAPER, "&6Party info", List.of("&7Leader and members")));
        inv.setItem(12, item(Material.GREEN_DYE, "&aAccept invite", List.of("&7Accept a pending party invite")));
        inv.setItem(13, item(Material.RED_DYE, "&cDecline invite", List.of("&7Decline a pending party invite")));
        inv.setItem(14, item(Material.IRON_SWORD, "&6Party FFA", List.of("&7Every member joins FFA", "&7Uses the first FFA mode")));
        inv.setItem(15, item(Material.DIAMOND_SWORD, "&6Party split", List.of("&7Split into two teams", "&7Uses the first duel mode")));
        inv.setItem(16, item(Material.BARRIER, "&cLeave party", List.of("&7Leave your party")));
        inv.setItem(22, item(Material.TNT, "&cDisband party", List.of("&7Leader only")));
        inv.setItem(26, item(Material.ARROW, "&eBack", List.of("&7Return to the menu")));
        player.openInventory(inv);
    }

    private void handlePartyClick(Player player, int slot) {
        if (slot == 26) {
            openMain(player);
            return;
        }
        String command = switch (slot) {
            case 10 -> "mp party create";
            case 11 -> "mp party info";
            case 12 -> "mp party accept";
            case 13 -> "mp party decline";
            case 14 -> modeCommand("ffa", true);
            case 15 -> modeCommand("split", false);
            case 16 -> "mp party leave";
            case 22 -> "mp party disband";
            default -> null;
        };
        if (command != null) {
            player.closeInventory();
            player.performCommand(command);
        }
    }

    private String modeCommand(String sub, boolean ffa) {
        return plugin.modes().all().stream()
                .filter(m -> ffa ? m.ffa() : m.duel())
                .findFirst()
                .map(m -> "mp party " + sub + " " + m.id())
                .orElse("mp party info");
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (event.getClickedInventory() != event.getInventory()) return;

        int slot = event.getRawSlot();
        switch (holder.menu()) {
            case "main" -> {
                if (slot == 11) openKits(player);
                else if (slot == 13) openModes(player);
                else if (slot == 15) openStats(player);
                else if (slot == 21) openParty(player);
                else if (slot == 23) openAdmin(player);
            }
            case "kits" -> {
                if (slot == BACK_SLOT) {
                    openMain(player);
                } else if (slot < KIT_SLOTS) {
                    List<Kit> kits = new ArrayList<>(plugin.kits().all());
                    if (slot < kits.size()) {
                        plugin.messages().send(player, "kit-selected", "{kit}", kits.get(slot).id());
                    }
                }
            }
            case "modes" -> {
                if (slot == BACK_SLOT) {
                    openMain(player);
                    return;
                }
                if (slot == LEAVE_SLOT) {
                    if (!plugin.practice().leaveCurrent(player)) {
                        plugin.messages().send(player, "not-in-practice");
                    }
                    return;
                }
                int index = indexOfModeSlot(slot);
                List<Mode> modes = new ArrayList<>(plugin.modes().all());
                if (index < 0 || index >= modes.size()) return;
                Mode mode = modes.get(index);
                if (event.isShiftClick()) {
                    plugin.ffa().join(player, mode);
                } else {
                    plugin.queues().join(player, mode, event.isRightClick());
                }
                player.closeInventory();
            }
            case "stats" -> {
                if (slot == BACK_SLOT || slot == 22) {
                    openMain(player);
                    return;
                }
                if (slot == 15) {
                    player.closeInventory();
                    player.performCommand("mp stats");
                    return;
                }
                StatsManager.Category category = switch (slot) {
                    case 10 -> StatsManager.Category.WINS;
                    case 11 -> StatsManager.Category.KILLS;
                    case 12 -> StatsManager.Category.ELO;
                    case 13 -> StatsManager.Category.WIN_STREAK;
                    default -> null;
                };
                if (category != null) {
                    player.closeInventory();
                    plugin.showTop(player, category);
                }
            }
            case "party" -> handlePartyClick(player, slot);
            case "admin" -> handleAdminClick(player, slot);
            default -> { }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }

    private static int indexOfModeSlot(int slot) {
        for (int i = 0; i < MODE_SLOTS.length; i++) {
            if (MODE_SLOTS[i] == slot) return i;
        }
        return -1;
    }

    private void fill(Inventory inv) {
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
