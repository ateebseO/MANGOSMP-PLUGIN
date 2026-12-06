package net.mangosmp.practice.matchmaking;

import net.mangosmp.practice.MangoPractice;
import net.mangosmp.practice.modes.Mode;
import net.mangosmp.practice.practice.PracticeManager.Session;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Queues per mode. Unranked queues pair the first two players. Ranked queues pair players
 * whose Elo is within a window that widens the longer they wait.
 */
public final class QueueManager {

    private static final int BASE_RANKED_WINDOW = 100;
    private static final int WINDOW_GROWTH_PER_SECOND = 10;

    private record Entry(UUID id, long joinedAt, int rating) {}

    private final MangoPractice plugin;
    private final Map<String, List<Entry>> queues = new LinkedHashMap<>();
    private final Map<UUID, String> queueOf = new HashMap<>();
    private BukkitTask task;

    public QueueManager(MangoPractice plugin) {
        this.plugin = plugin;
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    public void stop() {
        if (task != null) task.cancel();
        task = null;
    }

    public boolean join(Player p, Mode mode, boolean ranked) {
        Session s = plugin.practice().session(p);
        if (s == Session.DUEL || s == Session.SPECTATOR) {
            plugin.messages().send(p, "in-match");
            return false;
        }
        if (s == Session.FFA) {
            plugin.messages().send(p, "leave-ffa-first");
            return false;
        }
        if (!mode.duel()) {
            plugin.messages().send(p, "mode-no-duel");
            return false;
        }
        if (ranked && !mode.ranked()) {
            plugin.messages().send(p, "mode-not-ranked");
            return false;
        }
        long cooldownLeft = plugin.antiAbuse().queueCooldownRemainingMs(p.getUniqueId());
        if (cooldownLeft > 0) {
            plugin.messages().send(p, "queue-cooldown", "{seconds}", String.valueOf((cooldownLeft + 999L) / 1000L));
            return false;
        }
        if (!plugin.stats().isLoaded(p.getUniqueId())) {
            plugin.messages().send(p, "stats-loading");
            return false;
        }

        leave(p);
        String key = key(mode.id(), ranked);
        int rating = plugin.stats().elo(p.getUniqueId());
        queues.computeIfAbsent(key, k -> new ArrayList<>())
                .add(new Entry(p.getUniqueId(), System.currentTimeMillis(), rating));
        queueOf.put(p.getUniqueId(), key);
        plugin.practice().setSession(p, Session.QUEUE);
        plugin.messages().send(p, "queue-joined",
                "{mode}", mode.displayName(),
                "{type}", ranked ? "ranked" : "unranked");
        return true;
    }

    /** Removes the player from any queue. Returns true if they were queued. */
    public boolean leave(Player p) {
        String key = queueOf.remove(p.getUniqueId());
        if (key == null) return false;
        List<Entry> list = queues.get(key);
        if (list != null) list.removeIf(e -> e.id().equals(p.getUniqueId()));
        if (plugin.practice().session(p) == Session.QUEUE) {
            plugin.practice().setSession(p, Session.LOBBY);
        }
        return true;
    }

    public boolean inQueue(UUID id) {
        return queueOf.containsKey(id);
    }

    /** The queue key for a player, in the form "modeId:ranked" or "modeId:unranked". */
    public Optional<String> queuedKey(UUID id) {
        return Optional.ofNullable(queueOf.get(id));
    }

    public int queuedCount(String modeId, boolean ranked) {
        List<Entry> list = queues.get(key(modeId, ranked));
        return list == null ? 0 : list.size();
    }

    private void tick() {
        long now = System.currentTimeMillis();
        for (Map.Entry<String, List<Entry>> queue : queues.entrySet()) {
            List<Entry> list = queue.getValue();
            list.removeIf(en -> {
                if (Bukkit.getPlayer(en.id()) == null) {
                    queueOf.remove(en.id());
                    return true;
                }
                return false;
            });

            String key = queue.getKey();
            boolean ranked = key.endsWith(":ranked");
            String modeId = key.substring(0, key.indexOf(':'));
            Optional<Mode> mode = plugin.modes().get(modeId);
            if (mode.isEmpty()) continue;

            boolean paired = true;
            while (paired && list.size() >= 2) {
                paired = false;
                Entry first = list.get(0);
                for (int i = 1; i < list.size(); i++) {
                    Entry other = list.get(i);
                    if (ranked) {
                        long waitedSeconds = (now - Math.min(first.joinedAt(), other.joinedAt())) / 1000L;
                        int window = BASE_RANKED_WINDOW + (int) (waitedSeconds * WINDOW_GROWTH_PER_SECOND);
                        if (Math.abs(first.rating() - other.rating()) > window) continue;
                    }

                    list.remove(i);
                    list.remove(0);
                    queueOf.remove(first.id());
                    queueOf.remove(other.id());

                    Player a = Bukkit.getPlayer(first.id());
                    Player b = Bukkit.getPlayer(other.id());
                    if (a != null && b != null) {
                        if (!plugin.matches().startDuel(a, b, mode.get(), ranked)) {
                            plugin.practice().setSession(a, Session.LOBBY);
                            plugin.practice().setSession(b, Session.LOBBY);
                        }
                    }
                    paired = true;
                    break;
                }
            }
        }
    }

    private static String key(String modeId, boolean ranked) {
        return modeId.toLowerCase() + (ranked ? ":ranked" : ":unranked");
    }
}
