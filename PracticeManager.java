package net.mangosmp.practice.practice;

import net.mangosmp.practice.MangoPractice;
import net.mangosmp.practice.arenas.Arena;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.potion.PotionEffect;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Practice session state and Survival backups.
 *
 * Rules enforced here:
 *  - A backup is written to disk before any practice item is handed out.
 *  - A backup is applied only onto items that belong to its own session (or to no session, for
 *    old backups). Any other item is never overwritten; see canApply().
 *  - Applying is transactional: a snapshot of the live state is taken first, and it is restored
 *    if anything fails to match afterward.
 *  - A backup is renamed to consumed-*.yml only after the applied state is verified.
 *  - Items a player holds at practice exit that do not belong to their session are moved to an
 *    aside file before the backup is restored. Nothing is deleted.
 */
public final class PracticeManager {

    public enum Session { LOBBY, QUEUE, DUEL, FFA, SPECTATOR }

    public record SavedState(ItemStack[] contents, ItemStack[] armor, ItemStack offhand, ItemStack[] enderChest,
                             double health, int food, float saturation,
                             Location location, GameMode gameMode,
                             int level, float exp, List<PotionEffect> effects,
                             UUID sessionId) {}

    private final MangoPractice plugin;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Map<UUID, Arena> arenas = new HashMap<>();
    private final Map<UUID, SavedState> saved = new HashMap<>();
    private final Map<UUID, UUID> sessionIds = new HashMap<>();
    private final Set<UUID> practiceLobby = new HashSet<>();

    public PracticeManager(MangoPractice plugin) {
        this.plugin = plugin;
    }

    public Session session(Player p) {
        return sessions.getOrDefault(p.getUniqueId(), Session.LOBBY);
    }

    public Optional<Arena> arenaOf(Player p) {
        return Optional.ofNullable(arenas.get(p.getUniqueId()));
    }

    /** Session ID that practice items for this player are marked with, or null outside practice. */
    public UUID sessionIdOf(Player p) {
        return sessionIds.get(p.getUniqueId());
    }

    public boolean isInPracticeLobby(UUID id) {
        return practiceLobby.contains(id);
    }

    /** True if the player has any practice session or an in-memory backup. */
    public boolean isInPractice(UUID id) {
        return sessions.containsKey(id) || saved.containsKey(id);
    }

    public void setSession(Player p, Session session) {
        setSession(p, session, null);
    }

    public void setSession(Player p, Session session, Arena arena) {
        UUID id = p.getUniqueId();
        if (session == Session.LOBBY) {
            sessions.remove(id);
            arenas.remove(id);
            return;
        }
        sessions.put(id, session);
        if (arena != null) arenas.put(id, arena);
        else arenas.remove(id);
    }

    /** Backs up every player before any practice item is handed out. On failure, earlier ones are undone. */
    public boolean backupAll(Player... players) {
        List<Player> done = new ArrayList<>();
        for (Player p : players) {
            if (!backupOne(p)) {
                plugin.messages().send(p, "backup-failed");
                for (Player undo : done) leavePractice(undo, false);
                return false;
            }
            done.add(p);
        }
        return true;
    }

    private boolean backupOne(Player p) {
        UUID id = p.getUniqueId();
        if (saved.containsKey(id)) return true;

        PendingStateStore.Loaded old = plugin.pending().read(id);
        if (old.status() == PendingStateStore.Status.CORRUPT) {
            plugin.pending().quarantine(id);
        } else if (old.status() == PendingStateStore.Status.OK) {
            if (!applyOldBackup(p, old.state())) return false;
        }

        UUID session = UUID.randomUUID();
        SavedState state = new SavedState(
                cloneAll(p.getInventory().getStorageContents()),
                cloneAll(p.getInventory().getArmorContents()),
                cloneItem(p.getInventory().getItemInOffHand()),
                cloneAll(p.getEnderChest().getContents()),
                p.getHealth(),
                p.getFoodLevel(),
                p.getSaturation(),
                p.getLocation(),
                p.getGameMode(),
                p.getLevel(),
                p.getExp(),
                new ArrayList<>(p.getActivePotionEffects()),
                session);
        if (!plugin.pending().save(id, p.getName(), state)) return false;
        saved.put(id, state);
        sessionIds.put(id, session);
        return true;
    }

    /** Applies an older unrecovered backup, then retires it. Only allowed when no Survival item would be overwritten. */
    private boolean applyOldBackup(Player p, SavedState old) {
        UUID id = p.getUniqueId();
        if (plugin.pending().isApplying(id)) {
            if (!verifyBackup(p, old, old.enderChest() != null)) {
                plugin.messages().send(p, "backup-conflict");
                return false;
            }
        } else {
            if (!canApply(p, old)) {
                plugin.messages().send(p, "backup-conflict");
                return false;
            }
            if (!plugin.pending().markApplying(id)) return false;
            if (!applyTransactional(p, old)) {
                plugin.pending().clearApplying(id);
                plugin.messages().send(p, "backup-conflict");
                return false;
            }
        }
        plugin.pending().clearApplying(id);
        return plugin.pending().retire(id);
    }

    /** Practice exit. */
    public void enterLobby(Player p) {
        leavePractice(p, true);
    }

    /**
     * Ends practice state and restores the Survival backup.
     *  1. Practice items are removed from the session. Any item not owned by this session is moved
     *     to an aside file first. If that cannot be written, nothing is changed and the backup stays.
     *  2. The backup is applied, verified, and then retired.
     * With toLobby false, the player goes back to their pre-practice position (used on disconnect).
     */
    public void leavePractice(Player p, boolean toLobby) {
        UUID id = p.getUniqueId();
        boolean wasPracticing = sessions.containsKey(id) || saved.containsKey(id);
        if (wasPracticing) {
            plugin.ffa().forget(id);
            plugin.queues().leave(p);
            setSession(p, Session.LOBBY, null);
            plugin.antiAbuse().onPracticeEnded(id);
        }
        SavedState state = saved.remove(id);
        UUID session = sessionIds.remove(id);

        if (state != null) {
            List<ItemStack> foreign = collectForeign(p, state.sessionId());
            boolean safeToRestore = true;
            if (!foreign.isEmpty()) {
                if (plugin.pending().writeAside(id, foreign)) {
                    removeForeign(p, state.sessionId());
                    plugin.messages().send(p, "items-aside", "{count}", String.valueOf(foreign.size()));
                    plugin.getLogger().warning(p.getName() + ": " + foreign.size()
                            + " non-practice item(s) moved to the aside folder at practice exit.");
                } else {
                    safeToRestore = false;
                    plugin.messages().send(p, "exit-aside-failed");
                }
            }
            if (safeToRestore) {
                restoreInventory(p, state);
                if (verifyBackup(p, state, false)) {
                    plugin.pending().retire(id);
                } else {
                    plugin.getLogger().severe("Backup for " + p.getName()
                            + " did not verify after practice exit; it is kept on disk for admin review.");
                }
            }
        }

        Location lobby = toLobby ? plugin.arenas().getLobby() : null;
        if (lobby != null) {
            practiceLobby.add(id);
            p.teleport(lobby);
            return;
        }
        practiceLobby.remove(id);
        if (toLobby) plugin.messages().send(p, "no-lobby");
        if (wasPracticing && state != null) {
            Location back = safeLocation(state.location());
            p.teleport(back != null ? back : nonPracticeSpawn());
        }
    }

    /**
     * Runs on join. A crash backup is applied only if the inventory and ender chest hold nothing
     * that would be overwritten. An interrupted restore is completed only if the live state already
     * matches the backup. Otherwise the backup is held for an admin.
     */
    public void handleJoin(Player p) {
        UUID id = p.getUniqueId();
        if (saved.containsKey(id)) return;
        PendingStateStore.Loaded loaded = plugin.pending().read(id);
        World practiceWorld = plugin.arenas().world();
        switch (loaded.status()) {
            case OK -> recoverOnJoin(p, loaded.state());
            case CORRUPT -> {
                plugin.pending().quarantine(id);
                plugin.messages().send(p, "backup-corrupt");
            }
            default -> {
                if (practiceWorld != null && p.getWorld() == practiceWorld) {
                    scheduleTeleport(p, strandedDestination(), null);
                }
            }
        }
    }

    private void recoverOnJoin(Player p, SavedState state) {
        UUID id = p.getUniqueId();
        if (plugin.pending().isApplying(id)) {
            if (!verifyBackup(p, state, state.enderChest() != null)) {
                plugin.messages().send(p, "backup-interrupted-hold");
                plugin.getLogger().severe("Interrupted restore for " + p.getName()
                        + " does not match its backup. Held for an admin; nothing was overwritten.");
                return;
            }
            plugin.pending().clearApplying(id);
            plugin.pending().retire(id);
            plugin.getLogger().info("Completed an interrupted restore for " + p.getName() + "; backup retired.");
        } else {
            if (!canApply(p, state)) {
                plugin.messages().send(p, "backup-held");
                plugin.getLogger().warning(p.getName() + " has a held backup. An admin must restore it "
                        + "after moving their Survival items out.");
                return;
            }
            if (!plugin.pending().markApplying(id)) return;
            if (!applyTransactional(p, state)) {
                plugin.pending().clearApplying(id);
                plugin.messages().send(p, "backup-held");
                return;
            }
            plugin.pending().clearApplying(id);
            plugin.pending().retire(id);
        }
        Location dest = safeLocation(state.location());
        scheduleTeleport(p, dest != null ? dest : nonPracticeSpawn(), "pending-recovered");
    }

    /**
     * True if the backup can be applied without overwriting anything that is not owned by its session.
     * Inventory: every stack must belong to the backup's session (or be empty).
     * Ender chest: must be empty, or already equal to the backup. If the backup did not record the
     * ender chest, it must be empty.
     */
    public boolean canApply(Player p, SavedState s) {
        if (PracticeItems.hasForeign(plugin, p.getInventory(), s.sessionId())) return false;
        ItemStack[] live = p.getEnderChest().getContents();
        if (s.enderChest() == null) return allEmpty(live);
        return allEmpty(live) || sameItems(live, s.enderChest());
    }

    /**
     * Applies a backup inside a transaction. A snapshot of the live state is taken first. If the
     * result does not verify, or an error occurs, the snapshot is restored and false is returned.
     */
    public boolean applyTransactional(Player p, SavedState s) {
        SavedState snapshot = captureCurrent(p);
        try {
            restoreInventory(p, s);
            if (s.enderChest() != null) setEnder(p, s.enderChest());
            if (verifyBackup(p, s, s.enderChest() != null)) return true;
            plugin.getLogger().severe("Restore for " + p.getName() + " did not verify; rolling back.");
        } catch (RuntimeException e) {
            plugin.getLogger().severe("Restore for " + p.getName() + " failed: " + e.getMessage() + "; rolling back.");
        }
        rollback(p, snapshot);
        return false;
    }

    private void rollback(Player p, SavedState snapshot) {
        try {
            restoreInventory(p, snapshot);
            setEnder(p, snapshot.enderChest());
        } catch (RuntimeException e) {
            plugin.getLogger().severe("ROLLBACK FAILED for " + p.getName() + ": " + e.getMessage()
                    + ". The backup remains on disk.");
        }
    }

    /** Checks that the player's live state matches a backup. */
    public boolean verifyBackup(Player p, SavedState s, boolean includeEnder) {
        PlayerInventory inv = p.getInventory();
        if (!sameItems(inv.getStorageContents(), s.contents())) return false;
        if (!sameItems(inv.getArmorContents(), s.armor())) return false;
        if (!sameItem(inv.getItemInOffHand(), s.offhand())) return false;
        if (p.getLevel() != s.level()) return false;
        if (p.getGameMode() != s.gameMode()) return false;
        if (p.getFoodLevel() != s.food()) return false;
        if (Math.abs(p.getHealth() - expectedHealth(p, s)) > 0.01) return false;
        if (p.getActivePotionEffects().size() != s.effects().size()) return false;
        if (includeEnder && s.enderChest() != null && !sameItems(p.getEnderChest().getContents(), s.enderChest())) {
            return false;
        }
        return true;
    }

    /** Items the player holds that do not belong to the session. Copies only; nothing is removed here. */
    public List<ItemStack> collectForeign(Player p, UUID session) {
        List<ItemStack> out = new ArrayList<>();
        PlayerInventory inv = p.getInventory();
        for (ItemStack item : inv.getStorageContents()) {
            if (!PracticeItems.isOwned(plugin, item, session)) out.add(item.clone());
        }
        for (ItemStack item : inv.getArmorContents()) {
            if (!PracticeItems.isOwned(plugin, item, session)) out.add(item.clone());
        }
        ItemStack off = inv.getItemInOffHand();
        if (!PracticeItems.isOwned(plugin, off, session)) out.add(off.clone());
        return out;
    }

    private void removeForeign(Player p, UUID session) {
        PlayerInventory inv = p.getInventory();
        ItemStack[] storage = inv.getStorageContents();
        for (int i = 0; i < storage.length; i++) {
            if (!PracticeItems.isOwned(plugin, storage[i], session)) storage[i] = null;
        }
        inv.setStorageContents(storage);
        ItemStack[] armor = inv.getArmorContents();
        for (int i = 0; i < armor.length; i++) {
            if (!PracticeItems.isOwned(plugin, armor[i], session)) armor[i] = null;
        }
        inv.setArmorContents(armor);
        if (!PracticeItems.isOwned(plugin, inv.getItemInOffHand(), session)) inv.setItemInOffHand(null);
    }

    private SavedState captureCurrent(Player p) {
        PlayerInventory inv = p.getInventory();
        return new SavedState(
                cloneAll(inv.getStorageContents()),
                cloneAll(inv.getArmorContents()),
                cloneItem(inv.getItemInOffHand()),
                cloneAll(p.getEnderChest().getContents()),
                p.getHealth(), p.getFoodLevel(), p.getSaturation(), p.getLocation(),
                p.getGameMode(), p.getLevel(), p.getExp(),
                new ArrayList<>(p.getActivePotionEffects()),
                null);
    }

    private static void setEnder(Player p, ItemStack[] items) {
        Inventory ender = p.getEnderChest();
        ender.setContents(items);
    }

    private static boolean allEmpty(ItemStack[] items) {
        for (ItemStack item : items) {
            if (!PracticeItems.isEmpty(item)) return false;
        }
        return true;
    }

    private static boolean sameItems(ItemStack[] a, ItemStack[] b) {
        if (a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            if (!sameItem(a[i], b[i])) return false;
        }
        return true;
    }

    private static boolean sameItem(ItemStack a, ItemStack b) {
        boolean aEmpty = PracticeItems.isEmpty(a);
        boolean bEmpty = PracticeItems.isEmpty(b);
        if (aEmpty || bEmpty) return aEmpty && bEmpty;
        return a.equals(b);
    }

    private static double maxHealth(Player p) {
        var attr = p.getAttribute(Attribute.MAX_HEALTH);
        return attr != null ? attr.getValue() : 20.0;
    }

    private static double expectedHealth(Player p, SavedState s) {
        return Math.max(1.0, Math.min(maxHealth(p), s.health()));
    }

    private void scheduleTeleport(Player p, Location destination, String messageKey) {
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            p.teleport(destination);
            if (messageKey != null) plugin.messages().send(p, messageKey);
        }, 2L);
    }

    private boolean isPracticeWorld(World world) {
        return world != null && world == plugin.arenas().world();
    }

    /**
     * Returns the location if it is safe to stand on: a loaded non-practice world, a valid height,
     * free space for the body, solid ground, and no lava, fire, or other damaging block. Otherwise null.
     */
    public Location safeLocation(Location loc) {
        if (loc == null || loc.getWorld() == null || isPracticeWorld(loc.getWorld())) return null;
        World world = loc.getWorld();
        if (loc.getY() < world.getMinHeight() + 1 || loc.getY() > world.getMaxHeight() - 3) return null;
        Block feet = loc.getBlock();
        Block head = feet.getRelative(BlockFace.UP);
        Block ground = feet.getRelative(BlockFace.DOWN);
        if (feet.getType().isSolid() || head.getType().isSolid()) return null;
        if (!ground.getType().isSolid()) return null;
        Set<Material> hazards = Set.of(Material.LAVA, Material.FIRE, Material.SOUL_FIRE,
                Material.MAGMA_BLOCK, Material.CACTUS, Material.SWEET_BERRY_BUSH);
        if (hazards.contains(feet.getType()) || hazards.contains(head.getType()) || hazards.contains(ground.getType())) {
            return null;
        }
        return loc;
    }

    private Location strandedDestination() {
        Location lobby = plugin.arenas().getLobby();
        if (lobby != null && !isPracticeWorld(lobby.getWorld())) return lobby;
        return nonPracticeSpawn();
    }

    public Location nonPracticeSpawn() {
        return Bukkit.getWorlds().stream()
                .filter(w -> !isPracticeWorld(w))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No non-practice world is loaded"))
                .getSpawnLocation();
    }

    /** Leaves whatever the player is doing. Returns false if they were not in practice. */
    public boolean leaveCurrent(Player p) {
        Session s = session(p);
        if (s == Session.QUEUE) {
            plugin.queues().leave(p);
            plugin.messages().send(p, "queue-left");
            return true;
        }
        if (s == Session.DUEL) {
            if (plugin.matches().matchOf(p.getUniqueId()) != null) {
                plugin.matches().forfeit(p.getUniqueId());
            } else {
                plugin.teamMatches().leave(p);
            }
            return true;
        }
        if (s == Session.FFA) {
            plugin.ffa().leave(p);
            plugin.messages().send(p, "ffa-left");
            return true;
        }
        if (s == Session.SPECTATOR) {
            plugin.matches().stopSpectating(p);
            return true;
        }
        return false;
    }

    private void restoreInventory(Player p, SavedState s) {
        PlayerInventory inv = p.getInventory();
        inv.clear();
        inv.setStorageContents(s.contents());
        inv.setArmorContents(s.armor());
        inv.setItemInOffHand(s.offhand());

        double max = maxHealth(p);
        p.setHealth(Math.max(1.0, Math.min(max, s.health())));
        p.setFoodLevel(s.food());
        p.setSaturation(s.saturation());
        p.setFireTicks(0);
        for (PotionEffect effect : new ArrayList<>(p.getActivePotionEffects())) {
            p.removePotionEffect(effect.getType());
        }
        for (PotionEffect effect : s.effects()) {
            p.addPotionEffect(effect);
        }
        p.setLevel(s.level());
        p.setExp(s.exp());
        p.setGameMode(s.gameMode());
    }

    private static ItemStack[] cloneAll(ItemStack[] items) {
        ItemStack[] out = new ItemStack[items.length];
        for (int i = 0; i < items.length; i++) out[i] = cloneItem(items[i]);
        return out;
    }

    private static ItemStack cloneItem(ItemStack item) {
        return item == null ? null : item.clone();
    }
}
