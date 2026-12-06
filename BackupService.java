package net.mangosmp.practice.backup;

import net.mangosmp.practice.MangoPractice;
import net.mangosmp.practice.practice.PendingStateStore;
import net.mangosmp.practice.practice.PendingStateStore.Loaded;
import net.mangosmp.practice.practice.PendingStateStore.Status;
import net.mangosmp.practice.practice.PracticeItems;
import net.mangosmp.practice.practice.PracticeManager.SavedState;
import net.mangosmp.practice.practice.PracticeManager.Session;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.io.File;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Admin backup tools. list, status, and inspect never change a file or a player.
 *
 * restore and retire:
 *  - need the backup permission node on every call, including the GUI path;
 *  - need a confirmation made by the same sender within CONFIRM_MS;
 *  - take a per-player lock, so the same player cannot be restored twice at once;
 *  - refuse offline players, players in practice, and anything that would overwrite a non-owned item;
 *  - write a journal marker before applying, and remove it only after the result is verified;
 *  - never delete: a verified backup is renamed to consumed-*.yml.
 */
public final class BackupService {

    public static final String VIEW = "mangopractice.backup.view";
    public static final String RESTORE = "mangopractice.backup.restore";
    public static final long CONFIRM_MS = 60_000L;

    private static final UUID CONSOLE_ID = new UUID(0L, 0L);
    private static final String CORRUPT_PREFIX = "corrupt-";
    private static final int UUID_LENGTH = 36;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(ZoneId.systemDefault());

    /** One backup on disk. Corrupt entries are unreadable files kept for manual recovery. */
    public record Entry(UUID id, String name, long savedAt, Status status, File file) {}

    private record Request(UUID actor, String action, long expiresAt) {}

    private final MangoPractice plugin;
    private final BackupLog log;
    private final BackupGui gui;
    private final Set<UUID> locks = new HashSet<>();
    private final Map<UUID, Request> requests = new HashMap<>();

    public BackupService(MangoPractice plugin) {
        this.plugin = plugin;
        this.log = new BackupLog(plugin);
        this.gui = new BackupGui(plugin, this);
    }

    public BackupGui gui() { return gui; }
    public BackupLog log() { return log; }

    /** Lists live backups first, then corrupt files. Reads files only. */
    public List<Entry> list() {
        List<Entry> out = new ArrayList<>();
        File[] files = plugin.pending().directory().listFiles();
        if (files == null) return out;
        for (File f : files) {
            String n = f.getName();
            if (!n.endsWith(".yml")) continue;
            if (n.startsWith(CORRUPT_PREFIX)) {
                if (n.length() >= CORRUPT_PREFIX.length() + UUID_LENGTH) {
                    try {
                        UUID id = UUID.fromString(n.substring(CORRUPT_PREFIX.length(), CORRUPT_PREFIX.length() + UUID_LENGTH));
                        out.add(new Entry(id, "(quarantined)", f.lastModified(), Status.CORRUPT, f));
                    } catch (IllegalArgumentException ignored) {
                        // Not one of ours.
                    }
                }
                continue;
            }
            if (n.startsWith("consumed-")) continue;
            try {
                UUID id = UUID.fromString(n.substring(0, n.length() - 4));
                Loaded loaded = plugin.pending().read(id);
                String name = loaded.name().isEmpty() ? id.toString() : loaded.name();
                long savedAt = loaded.savedAt() > 0 ? loaded.savedAt() : f.lastModified();
                out.add(new Entry(id, name, savedAt, loaded.status(), f));
            } catch (IllegalArgumentException ignored) {
                // Not one of ours.
            }
        }
        out.sort((a, b) -> {
            int c = Boolean.compare(a.status() == Status.CORRUPT, b.status() == Status.CORRUPT);
            return c != 0 ? c : Long.compare(b.savedAt(), a.savedAt());
        });
        return out;
    }

    /** Resolves an online player name, a stored backup name, or a UUID. Never contacts remote services. */
    public Optional<UUID> resolve(String input) {
        try {
            return Optional.of(UUID.fromString(input));
        } catch (IllegalArgumentException ignored) {
            // Not a UUID.
        }
        Player online = Bukkit.getPlayerExact(input);
        if (online != null) return Optional.of(online.getUniqueId());
        for (Entry e : list()) {
            if (e.status() != Status.CORRUPT && e.name().equalsIgnoreCase(input)) return Optional.of(e.id());
        }
        return Optional.empty();
    }

    /** Entry point for /mp backups and /mp backup. */
    public void handleCommand(CommandSender sender, String sub, String[] args) {
        if (sub.equals("backups")) {
            if (!requirePermission(sender, VIEW)) return;
            listCommand(sender);
            return;
        }
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        switch (action) {
            case "status" -> {
                if (requirePermission(sender, VIEW)) statusCommand(sender);
            }
            case "inspect" -> {
                if (!requirePermission(sender, VIEW)) return;
                if (args.length < 3) {
                    plugin.messages().send(sender, "backup-usage");
                    return;
                }
                inspect(sender, args[2]);
            }
            case "restore", "retire" -> {
                if (!requirePermission(sender, RESTORE)) return;
                if (args.length < 3) {
                    plugin.messages().send(sender, "backup-usage");
                    return;
                }
                boolean confirmed = args.length >= 4 && args[3].equalsIgnoreCase("confirm");
                Optional<UUID> id = resolve(args[2]);
                if (id.isEmpty()) {
                    plugin.messages().send(sender, "backup-not-found", "{player}", args[2]);
                    log.record(actorName(sender), action, null, args[2], "refused: no matching backup");
                    return;
                }
                if (action.equals("restore")) restore(sender, id.get(), confirmed);
                else retire(sender, id.get(), confirmed);
            }
            case "gui" -> {
                if (!(sender instanceof Player player)) {
                    plugin.messages().send(sender, "player-only");
                    return;
                }
                gui.openList(player);
            }
            default -> plugin.messages().send(sender, "backup-usage");
        }
    }

    private void listCommand(CommandSender sender) {
        List<Entry> entries = list();
        long ok = entries.stream().filter(e -> e.status() == Status.OK).count();
        long corrupt = entries.size() - ok;
        plugin.messages().send(sender, "backup-list-header", "{ok}", String.valueOf(ok), "{corrupt}", String.valueOf(corrupt));
        if (entries.isEmpty()) {
            plugin.messages().send(sender, "backup-list-empty");
            return;
        }
        for (Entry e : entries) {
            if (e.status() == Status.CORRUPT) {
                plugin.messages().send(sender, "backup-list-corrupt-line", "{file}", e.file().getName());
            } else {
                plugin.messages().send(sender, "backup-list-line",
                        "{name}", e.name(), "{time}", TIME.format(Instant.ofEpochMilli(e.savedAt())));
            }
        }
    }

    private void statusCommand(CommandSender sender) {
        List<Entry> entries = list();
        long ok = entries.stream().filter(e -> e.status() == Status.OK).count();
        long corrupt = entries.size() - ok;
        File dir = plugin.pending().directory();
        long bytes = 0;
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) bytes += f.length();
        Optional<Long> oldest = entries.stream().filter(e -> e.status() == Status.OK)
                .map(Entry::savedAt).min(Long::compare);
        String oldestText = oldest.map(t -> TIME.format(Instant.ofEpochMilli(t))).orElse("none");
        plugin.messages().sendList(sender, "backup-status-lines",
                "{ok}", String.valueOf(ok),
                "{corrupt}", String.valueOf(corrupt),
                "{bytes}", String.valueOf(bytes / 1024),
                "{free}", String.valueOf(dir.getUsableSpace() / (1024 * 1024)),
                "{writable}", dir.canWrite() ? "yes" : "NO",
                "{oldest}", oldestText,
                "{aside}", String.valueOf(plugin.pending().countAside()),
                "{folder}", dir.getPath(),
                "{log}", log.file().getPath());
        log.record(actorName(sender), "status", null, "-", "shown");
    }

    /** Read-only summary of one backup. Never applies it. */
    public void inspect(CommandSender sender, String input) {
        Optional<UUID> resolved = resolve(input);
        if (resolved.isEmpty()) {
            plugin.messages().send(sender, "backup-not-found", "{player}", input);
            log.record(actorName(sender), "inspect", null, input, "not found");
            return;
        }
        UUID id = resolved.get();
        Entry entry = list().stream().filter(e -> e.id().equals(id)).findFirst().orElse(null);
        if (entry == null) {
            plugin.messages().send(sender, "backup-not-found", "{player}", input);
            log.record(actorName(sender), "inspect", id, input, "not found");
            return;
        }
        if (entry.status() == Status.CORRUPT) {
            plugin.messages().send(sender, "backup-inspect-corrupt", "{file}", entry.file().getName());
            log.record(actorName(sender), "inspect", id, entry.name(), "corrupt, shown");
            return;
        }
        SavedState s = plugin.pending().read(id).state();
        int items = 0;
        for (var item : s.contents()) if (!PracticeItems.isEmpty(item)) items++;
        int armor = 0;
        for (var item : s.armor()) if (!PracticeItems.isEmpty(item)) armor++;
        int ender = 0;
        if (s.enderChest() != null) for (var item : s.enderChest()) if (!PracticeItems.isEmpty(item)) ender++;
        Location loc = s.location();
        String location = loc == null || loc.getWorld() == null ? "unknown"
                : String.format("%s %.0f, %.0f, %.0f", loc.getWorld().getName(), loc.getX(), loc.getY(), loc.getZ());
        Player online = Bukkit.getPlayer(id);
        String current = online == null ? "offline"
                : (plugin.practice().session(online) == Session.LOBBY ? "online, lobby" : "online, in practice");
        plugin.messages().sendList(sender, "backup-inspect-lines",
                "{name}", entry.name(),
                "{uuid}", id.toString(),
                "{time}", TIME.format(Instant.ofEpochMilli(entry.savedAt())),
                "{items}", String.valueOf(items),
                "{armor}", String.valueOf(armor),
                "{offhand}", PracticeItems.isEmpty(s.offhand()) ? "no" : "yes",
                "{health}", String.valueOf(Math.round(s.health())),
                "{food}", String.valueOf(s.food()),
                "{level}", String.valueOf(s.level()),
                "{gamemode}", s.gameMode().name(),
                "{effects}", String.valueOf(s.effects().size()),
                "{location}", location,
                "{ender}", s.enderChest() == null ? "not recorded" : String.valueOf(ender),
                "{current}", current);
        log.record(actorName(sender), "inspect", id, entry.name(), "shown");
    }

    /** Asks for confirmation. Stores the request for this sender and this action only. */
    public void requestConfirmation(CommandSender actor, UUID target, String action) {
        requests.put(target, new Request(actorId(actor), action, System.currentTimeMillis() + CONFIRM_MS));
    }

    /** True once, and only if the same sender asked for this action within CONFIRM_MS. */
    public boolean consumeConfirmation(CommandSender actor, UUID target, String action) {
        Request r = requests.remove(target);
        return r != null
                && r.action().equals(action)
                && r.actor().equals(actorId(actor))
                && System.currentTimeMillis() <= r.expiresAt();
    }

    /** Restores a backup onto an online player. */
    public void restore(CommandSender sender, UUID id, boolean confirmed) {
        String actor = actorName(sender);
        Entry entry = list().stream().filter(e -> e.id().equals(id)).findFirst().orElse(null);
        String name = entry == null ? id.toString() : entry.name();

        if (!sender.hasPermission(RESTORE)) {
            plugin.messages().send(sender, "no-permission");
            log.record(actor, "restore", id, name, "refused: no permission");
            return;
        }
        if (locks.contains(id)) {
            plugin.messages().send(sender, "backup-restore-busy", "{player}", name);
            log.record(actor, "restore", id, name, "refused: restore already running");
            return;
        }
        if (entry == null || entry.status() == Status.NONE) {
            plugin.messages().send(sender, "backup-refused-none", "{player}", name);
            log.record(actor, "restore", id, name, "refused: no backup");
            return;
        }
        if (entry.status() == Status.CORRUPT) {
            plugin.messages().send(sender, "backup-refused-corrupt", "{file}", entry.file().getName());
            log.record(actor, "restore", id, name, "refused: corrupt, protected for manual recovery");
            return;
        }
        Player target = Bukkit.getPlayer(id);
        if (target == null) {
            plugin.messages().send(sender, "backup-refused-offline", "{player}", name);
            log.record(actor, "restore", id, name, "refused: player offline");
            return;
        }
        if (plugin.practice().isInPractice(id)) {
            plugin.messages().send(sender, "backup-refused-practice", "{player}", name);
            log.record(actor, "restore", id, name, "refused: player in practice");
            return;
        }
        if (!confirmed) {
            requestConfirmation(sender, id, "restore");
            plugin.messages().send(sender, "backup-restore-confirm", "{player}", name);
            log.record(actor, "restore", id, name, "awaiting confirmation");
            return;
        }
        if (!consumeConfirmation(sender, id, "restore")) {
            plugin.messages().send(sender, "backup-restore-expired", "{player}", name);
            log.record(actor, "restore", id, name, "refused: confirmation missing or expired");
            return;
        }

        Loaded loaded = plugin.pending().read(id);
        if (loaded.status() != Status.OK) {
            plugin.messages().send(sender, "backup-refused-none", "{player}", name);
            log.record(actor, "restore", id, name, "refused: backup changed or missing");
            return;
        }
        SavedState state = loaded.state();
        if (!plugin.practice().canApply(target, state)) {
            plugin.messages().send(sender, "backup-refused-inventory", "{player}", name);
            log.record(actor, "restore", id, name, "refused: Survival items present, nothing overwritten");
            return;
        }

        locks.add(id);
        try {
            if (!plugin.pending().markApplying(id)) {
                log.record(actor, "restore", id, name, "refused: could not write restore journal");
                return;
            }
            log.record(actor, "restore", id, name, "started");
            if (!plugin.practice().applyTransactional(target, state)) {
                plugin.pending().clearApplying(id);
                plugin.messages().send(sender, "backup-verify-failed", "{player}", name);
                log.record(actor, "restore", id, name, "verification failed: rolled back, backup KEPT");
                return;
            }
            plugin.pending().clearApplying(id);
            if (!plugin.pending().retire(id)) {
                log.record(actor, "restore", id, name, "applied and verified but backup could not be retired; kept");
            }
            Location dest = plugin.practice().safeLocation(state.location());
            if (dest != null) target.teleport(dest);
            plugin.messages().send(sender, "backup-restored", "{player}", name);
            plugin.messages().send(target, "backup-restored-target");
            log.record(actor, "restore", id, name, "success: verified, backup retired");
        } catch (RuntimeException e) {
            plugin.getLogger().severe("Restore for " + name + " failed unexpectedly: " + e.getMessage());
            log.record(actor, "restore", id, name, "error: " + e.getMessage() + ", backup KEPT");
        } finally {
            locks.remove(id);
        }
    }

    /**
     * Records that a backup is already applied, but only when the player's live state matches it
     * exactly. Use this to close out a restore that finished but was not recorded.
     */
    public void retire(CommandSender sender, UUID id, boolean confirmed) {
        String actor = actorName(sender);
        Entry entry = list().stream().filter(e -> e.id().equals(id)).findFirst().orElse(null);
        String name = entry == null ? id.toString() : entry.name();

        if (entry == null || entry.status() != Status.OK) {
            plugin.messages().send(sender, "backup-refused-none", "{player}", name);
            log.record(actor, "retire", id, name, "refused: no live backup");
            return;
        }
        Player target = Bukkit.getPlayer(id);
        if (target == null) {
            plugin.messages().send(sender, "backup-refused-offline", "{player}", name);
            log.record(actor, "retire", id, name, "refused: player offline");
            return;
        }
        if (plugin.practice().isInPractice(id)) {
            plugin.messages().send(sender, "backup-refused-practice", "{player}", name);
            log.record(actor, "retire", id, name, "refused: player in practice");
            return;
        }
        if (!confirmed) {
            requestConfirmation(sender, id, "retire");
            plugin.messages().send(sender, "backup-retire-confirm", "{player}", name);
            log.record(actor, "retire", id, name, "awaiting confirmation");
            return;
        }
        if (!consumeConfirmation(sender, id, "retire")) {
            plugin.messages().send(sender, "backup-restore-expired", "{player}", name);
            log.record(actor, "retire", id, name, "refused: confirmation missing or expired");
            return;
        }
        SavedState state = plugin.pending().read(id).state();
        if (state == null || !plugin.practice().verifyBackup(target, state, state.enderChest() != null)) {
            plugin.messages().send(sender, "backup-retire-mismatch", "{player}", name);
            log.record(actor, "retire", id, name, "refused: live state does not match backup, nothing changed");
            return;
        }
        if (locks.contains(id)) {
            plugin.messages().send(sender, "backup-restore-busy", "{player}", name);
            log.record(actor, "retire", id, name, "refused: restore already running");
            return;
        }
        plugin.pending().clearApplying(id);
        if (plugin.pending().retire(id)) {
            plugin.messages().send(sender, "backup-retired", "{player}", name);
            log.record(actor, "retire", id, name, "success: live state matched, backup retired");
        } else {
            log.record(actor, "retire", id, name, "error: could not rename backup, kept");
        }
    }

    public boolean requirePermission(CommandSender sender, String node) {
        if (sender.hasPermission(node)) return true;
        plugin.messages().send(sender, "no-permission");
        return false;
    }

    private static UUID actorId(CommandSender sender) {
        return sender instanceof Player p ? p.getUniqueId() : CONSOLE_ID;
    }

    private static String actorName(CommandSender sender) {
        return sender instanceof Player p ? p.getName() : "CONSOLE";
    }
}
