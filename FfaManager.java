package net.mangosmp.practice.ffa;

import net.mangosmp.practice.MangoPractice;
import net.mangosmp.practice.arenas.Arena;
import net.mangosmp.practice.modes.Mode;
import net.mangosmp.practice.practice.PracticeManager.Session;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerRespawnEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public final class FfaManager {

    /** Per-session FFA numbers, shown on the FFA scoreboard. Totals are saved to the stats database. */
    public static final class Stats {
        public int kills;
        public int deaths;
        public int streak;
        public int bestStreak;
    }

    private final MangoPractice plugin;
    private final Map<UUID, Stats> stats = new HashMap<>();
    private final Map<UUID, Mode> modes = new HashMap<>();

    public FfaManager(MangoPractice plugin) {
        this.plugin = plugin;
    }

    public void join(Player p, Mode mode) {
        if (plugin.practice().session(p) == Session.DUEL || plugin.practice().session(p) == Session.SPECTATOR) {
            plugin.messages().send(p, "in-match");
            return;
        }
        if (plugin.practice().session(p) != Session.FFA && !plugin.antiAbuse().canStartMatch(p)) return;
        if (!mode.ffa()) {
            plugin.messages().send(p, "mode-no-ffa");
            return;
        }
        if (!plugin.stats().isLoaded(p.getUniqueId())) {
            plugin.messages().send(p, "stats-loading");
            return;
        }
        Optional<Arena> arena = plugin.arenas().ffaArena();
        if (arena.isEmpty()) {
            plugin.messages().send(p, "no-arena");
            return;
        }

        plugin.queues().leave(p);
        if (!plugin.practice().backupAll(p)) return;
        plugin.practice().setSession(p, Session.FFA, arena.get());
        stats.putIfAbsent(p.getUniqueId(), new Stats());
        modes.put(p.getUniqueId(), mode);

        p.setGameMode(GameMode.SURVIVAL);
        applyKit(p, mode);
        p.teleport(randomSpawn(arena.get()));
        plugin.antiAbuse().markRespawn(p.getUniqueId());
        plugin.messages().send(p, "ffa-joined", "{mode}", mode.displayName());
    }

    public void leave(Player p) {
        if (!isInFfa(p.getUniqueId())) return;
        plugin.practice().enterLobby(p);
    }

    /** Clears FFA bookkeeping for a player without moving them. Called from the practice cleanup. */
    public void forget(UUID id) {
        stats.remove(id);
        modes.remove(id);
    }

    public boolean isInFfa(UUID id) {
        return stats.containsKey(id);
    }

    public Stats statsOf(UUID id) {
        return stats.get(id);
    }

    public Optional<Mode> modeOf(UUID id) {
        return Optional.ofNullable(modes.get(id));
    }

    public void onDeath(Player victim, Player killer) {
        Stats v = stats.get(victim.getUniqueId());
        if (v != null) {
            v.deaths++;
            v.streak = 0;
        }
        plugin.stats().recordDeath(victim.getUniqueId());

        if (killer == null || killer.getUniqueId().equals(victim.getUniqueId())) return;
        Stats k = stats.get(killer.getUniqueId());
        if (k == null) return;
        k.kills++;
        k.streak++;
        k.bestStreak = Math.max(k.bestStreak, k.streak);
        plugin.stats().recordKill(killer.getUniqueId());
        plugin.messages().send(killer, "ffa-kill", "{streak}", String.valueOf(k.streak), "{victim}", victim.getName());
    }

    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        if (!isInFfa(id)) return;
        Optional<Arena> arena = plugin.practice().arenaOf(player);
        if (arena.isEmpty()) return;

        event.setRespawnLocation(randomSpawn(arena.get()));
        plugin.antiAbuse().markRespawn(id);
        Mode mode = modes.get(id);
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            Player online = Bukkit.getPlayer(id);
            if (online == null || !isInFfa(id) || mode == null) return;
            applyKit(online, mode);
        });
    }

    public void leaveAll() {
        for (UUID id : new ArrayList<>(stats.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) plugin.practice().enterLobby(p);
        }
        stats.clear();
        modes.clear();
    }

    private void applyKit(Player p, Mode mode) {
        plugin.kits().get(mode.kitId()).ifPresentOrElse(
                kit -> plugin.kits().apply(p, kit),
                () -> plugin.messages().send(p, "no-kit"));
    }

    private static Location randomSpawn(Arena arena) {
        List<Location> spawns = arena.ffaSpawns();
        return spawns.get(ThreadLocalRandom.current().nextInt(spawns.size()));
    }
}
