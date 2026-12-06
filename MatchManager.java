package net.mangosmp.practice.duels;

import net.mangosmp.practice.MangoPractice;
import net.mangosmp.practice.arenas.Arena;
import net.mangosmp.practice.modes.Mode;
import net.mangosmp.practice.practice.PracticeManager.Session;
import net.mangosmp.practice.stats.StatsManager;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class MatchManager {

    public record LastDuel(UUID opponent, Mode mode) {}

    private final MangoPractice plugin;
    private final Map<UUID, Match> byPlayer = new HashMap<>();
    private final Map<UUID, Match> spectating = new HashMap<>();
    private final Map<UUID, LastDuel> last = new HashMap<>();
    private final java.util.List<Match> active = new ArrayList<>();

    public MatchManager(MangoPractice plugin) {
        this.plugin = plugin;
    }

    /** Starts a 1v1 duel in a free arena. Returns false if the duel could not be started. */
    public boolean startDuel(Player a, Player b, Mode mode, boolean ranked) {
        if (a.getUniqueId().equals(b.getUniqueId())) return false;
        if (!mode.duel()) return false;
        if (!plugin.antiAbuse().canStartMatch(a) || !plugin.antiAbuse().canStartMatch(b)) return false;
        if (byPlayer.containsKey(a.getUniqueId()) || byPlayer.containsKey(b.getUniqueId())) return false;
        if (spectating.containsKey(a.getUniqueId()) || spectating.containsKey(b.getUniqueId())) return false;
        if (plugin.practice().session(a) == Session.FFA || plugin.practice().session(b) == Session.FFA) return false;

        Optional<Arena> arena = plugin.arenas().acquire(Arena.Type.DUEL);
        if (arena.isEmpty()) {
            plugin.messages().send(a, "no-arena");
            plugin.messages().send(b, "no-arena");
            return false;
        }

        plugin.queues().leave(a);
        plugin.queues().leave(b);
        plugin.invites().forget(a.getUniqueId());
        plugin.invites().forget(b.getUniqueId());
        if (!plugin.practice().backupAll(a, b)) return false;

        Match match = new Match(plugin, mode, arena.get(), a.getUniqueId(), b.getUniqueId(), ranked);
        active.add(match);
        byPlayer.put(a.getUniqueId(), match);
        byPlayer.put(b.getUniqueId(), match);
        match.begin(a, b);
        return true;
    }

    /** Called when a player dies during a running duel. The opponent wins. */
    public void onDeath(UUID victim) {
        Match match = byPlayer.get(victim);
        if (match == null || !match.isRunning()) return;
        finish(match, match.opponentOf(victim), victim);
    }

    /** Called when a player leaves or disconnects during a duel. Counts as a loss. */
    public void forfeit(UUID id) {
        Match match = byPlayer.get(id);
        if (match == null) return;
        finish(match, match.opponentOf(id), id, false);
    }

    /**
     * Called when a player disconnects during a duel. The opponent wins. The leaving player is
     * not moved to the lobby here, because their own logout cleanup restores their Survival position.
     */
    public void disconnect(UUID id) {
        Match match = byPlayer.get(id);
        if (match == null) return;
        finish(match, match.opponentOf(id), id, true);
    }

    /** Removes a spectator from the spectator map without moving them. Used on disconnect. */
    public void removeSpectator(UUID id) {
        spectating.remove(id);
    }

    public void finish(Match match, UUID winner, UUID loser) {
        finish(match, winner, loser, false);
    }

    private void finish(Match match, UUID winner, UUID loser, boolean loserDisconnecting) {
        if (match.state() == Match.State.ENDED) return;
        match.end();
        active.remove(match);
        for (UUID id : match.players()) byPlayer.remove(id);
        last.put(winner, new LastDuel(loser, match.mode()));
        last.put(loser, new LastDuel(winner, match.mode()));

        String time = formatDuration(match.durationMillis());
        String winnerName = nameOf(winner);
        String loserName = nameOf(loser);
        Optional<StatsManager.EloChange> elo = plugin.stats().recordDuel(winner, loser, match.ranked());

        Player winnerPlayer = Bukkit.getPlayer(winner);
        Player loserPlayer = Bukkit.getPlayer(loser);
        if (winnerPlayer != null) {
            plugin.messages().send(winnerPlayer, "match-win", "{opponent}", loserName, "{time}", time);
            elo.ifPresent(c -> plugin.messages().send(winnerPlayer, "elo-change",
                    "{elo}", String.valueOf(c.winnerNew()), "{delta}", "+" + c.winnerDelta()));
        }
        if (loserPlayer != null) {
            plugin.messages().send(loserPlayer, "match-loss", "{opponent}", winnerName);
            elo.ifPresent(c -> plugin.messages().send(loserPlayer, "elo-change",
                    "{elo}", String.valueOf(c.loserNew()), "{delta}", String.valueOf(c.loserDelta())));
        }

        if (winnerPlayer != null) plugin.practice().enterLobby(winnerPlayer);
        if (loserPlayer != null && !loserDisconnecting) plugin.practice().enterLobby(loserPlayer);
        releaseSpectators(match);
        plugin.arenas().release(match.arena());
    }

    /** Ends every running duel. Used on plugin shutdown so players are not left in arenas. */
    public void endAll() {
        for (Match match : new ArrayList<>(active)) {
            match.end();
            for (UUID id : match.players()) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) plugin.practice().enterLobby(p);
            }
            releaseSpectators(match);
            plugin.arenas().release(match.arena());
        }
        active.clear();
        byPlayer.clear();
        spectating.clear();
    }

    /** Starts spectating a running duel. */
    public boolean spectate(Player spectator, UUID targetId) {
        Match match = byPlayer.get(targetId);
        if (match == null || !match.isRunning()) {
            plugin.messages().send(spectator, "spectate-none");
            return false;
        }
        Session s = plugin.practice().session(spectator);
        if (s == Session.DUEL || s == Session.FFA || s == Session.SPECTATOR || byPlayer.containsKey(spectator.getUniqueId())) {
            plugin.messages().send(spectator, "in-match");
            return false;
        }
        plugin.queues().leave(spectator);
        if (!plugin.practice().backupAll(spectator)) return false;
        plugin.practice().setSession(spectator, Session.SPECTATOR, match.arena());
        spectating.put(spectator.getUniqueId(), match);
        spectator.setGameMode(GameMode.SPECTATOR);
        spectator.teleport(match.arena().center());
        plugin.messages().send(spectator, "spectate-start", "{player}", nameOf(targetId));
        return true;
    }

    public void stopSpectating(Player spectator) {
        spectating.remove(spectator.getUniqueId());
        plugin.practice().enterLobby(spectator);
    }

    private void releaseSpectators(Match match) {
        for (Map.Entry<UUID, Match> entry : new ArrayList<>(spectating.entrySet())) {
            if (entry.getValue() != match) continue;
            spectating.remove(entry.getKey());
            Player p = Bukkit.getPlayer(entry.getKey());
            if (p != null) {
                plugin.messages().send(p, "spectate-ended");
                plugin.practice().enterLobby(p);
            }
        }
    }

    public Match matchOf(UUID id) {
        return byPlayer.get(id);
    }

    public Match spectatedMatch(UUID id) {
        return spectating.get(id);
    }

    public Optional<LastDuel> lastDuel(UUID id) {
        return Optional.ofNullable(last.get(id));
    }

    private static String formatDuration(long millis) {
        long seconds = Math.max(0, millis / 1000L);
        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }

    private static String nameOf(UUID id) {
        Player p = Bukkit.getPlayer(id);
        if (p != null) return p.getName();
        OfflinePlayer off = Bukkit.getOfflinePlayer(id);
        return off.getName() != null ? off.getName() : "Unknown";
    }
}
