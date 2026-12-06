package net.mangosmp.practice.duels;

import net.mangosmp.practice.MangoPractice;
import net.mangosmp.practice.arenas.Arena;
import net.mangosmp.practice.modes.Mode;
import net.mangosmp.practice.practice.PracticeManager.Session;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class TeamMatchManager {

    private final MangoPractice plugin;
    private final List<TeamMatch> active = new ArrayList<>();
    private final Map<UUID, TeamMatch> byPlayer = new HashMap<>();

    public TeamMatchManager(MangoPractice plugin) {
        this.plugin = plugin;
    }

    /** Starts a team match. Returns false if any player is unavailable or no arena is free. */
    public boolean start(Mode mode, List<UUID> first, List<UUID> second) {
        List<UUID> all = new ArrayList<>(first);
        all.addAll(second);

        for (UUID id : all) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) {
                notifyAll(all, "team-start-failed", "{reason}", "a player is offline");
                return false;
            }
            Session s = plugin.practice().session(p);
            if (s == Session.DUEL || s == Session.FFA || s == Session.SPECTATOR
                    || plugin.matches().matchOf(id) != null || byPlayer.containsKey(id)) {
                notifyAll(all, "team-start-failed", "{reason}", p.getName() + " is busy");
                return false;
            }
        }

        Optional<Arena> arena = plugin.arenas().acquire(Arena.Type.DUEL);
        if (arena.isEmpty()) {
            notifyAll(all, "no-arena");
            return false;
        }

        List<Player> online = new ArrayList<>();
        for (UUID id : all) online.add(Bukkit.getPlayer(id));
        if (!plugin.practice().backupAll(online.toArray(new Player[0]))) {
            notifyAll(all, "team-start-failed", "{reason}", "a backup could not be saved");
            return false;
        }
        for (UUID id : all) {
            plugin.queues().leave(Bukkit.getPlayer(id));
            plugin.invites().forget(id);
        }

        TeamMatch match = new TeamMatch(plugin, mode, arena.get(), first, second);
        active.add(match);
        for (UUID id : all) byPlayer.put(id, match);
        match.begin();
        return true;
    }

    public TeamMatch matchOf(UUID id) {
        return byPlayer.get(id);
    }

    public boolean sameTeam(UUID a, UUID b) {
        TeamMatch m = byPlayer.get(a);
        return m != null && m == byPlayer.get(b) && m.sameTeam(a, b);
    }

    public boolean countdownActive(UUID id) {
        TeamMatch m = byPlayer.get(id);
        return m != null && m.isCountdown();
    }

    public void onDeath(UUID id) {
        TeamMatch m = byPlayer.get(id);
        if (m != null) m.onDeath(id);
    }

    /** Voluntary leave. The player is sent to the lobby. */
    public void leave(Player p) {
        TeamMatch m = byPlayer.remove(p.getUniqueId());
        if (m == null) return;
        m.forfeit(p.getUniqueId());
        plugin.practice().enterLobby(p);
    }

    /** Disconnect. The caller restores the player's own state afterward. */
    public void disconnect(UUID id) {
        TeamMatch m = byPlayer.remove(id);
        if (m != null) m.forfeit(id);
    }

    void remove(TeamMatch match) {
        active.remove(match);
        for (UUID id : match.everyone()) byPlayer.remove(id);
    }

    public void endAll() {
        for (TeamMatch m : new ArrayList<>(active)) m.abort();
        active.clear();
        byPlayer.clear();
    }

    private void notifyAll(List<UUID> ids, String key, String... replacements) {
        for (UUID id : ids) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) plugin.messages().send(p, key, replacements);
        }
    }
}
