package net.mangosmp.practice.scoreboard;

import net.mangosmp.practice.MangoPractice;
import net.mangosmp.practice.duels.Match;
import net.mangosmp.practice.managers.MessageManager;
import net.mangosmp.practice.modes.Mode;
import net.mangosmp.practice.practice.PracticeManager.Session;
import net.mangosmp.practice.stats.PlayerStats;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Shows a sidebar for players in practice. Boards are only shown to players who are in
 * the practice lobby, a queue, a duel, FFA, or spectating. Everyone else keeps their
 * own scoreboard. Line text lives in messages.yml under scoreboard.*.
 */
public final class ScoreboardManager {

    private static final String OBJECTIVE = "mangopractice";
    private static final int MAX_ENTRY = 40;

    private final MangoPractice plugin;
    private final Set<UUID> shown = new HashSet<>();
    private BukkitTask task;

    public ScoreboardManager(MangoPractice plugin) {
        this.plugin = plugin;
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    public void stop() {
        if (task != null) task.cancel();
        task = null;
    }

    public void forget(UUID id) {
        shown.remove(id);
    }

    private void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            try {
                List<String> lines = linesFor(p);
                if (lines == null) {
                    if (shown.remove(p.getUniqueId())) {
                        p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
                    }
                    continue;
                }
                shown.add(p.getUniqueId());
                p.setScoreboard(build(p, lines));
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Scoreboard update failed for " + p.getName() + ": " + e.getMessage());
            }
        }
    }

    private List<String> linesFor(Player p) {
        UUID id = p.getUniqueId();
        Session session = plugin.practice().session(p);
        Map<String, String> vars = baseVars(p);

        if (session == Session.LOBBY) {
            if (!plugin.practice().isInPracticeLobby(id)) return null;
            return render("scoreboard.lobby", vars);
        }
        if (session == Session.QUEUE) {
            Optional<String> key = plugin.queues().queuedKey(id);
            if (key.isEmpty()) return null;
            String[] parts = key.get().split(":");
            vars.put("{mode}", plugin.modes().get(parts[0]).map(Mode::displayName).orElse(parts[0]));
            vars.put("{queue}", parts[1].equals("ranked") ? "Ranked" : "Unranked");
            String boardKey = parts[1].equals("ranked") ? "scoreboard.ranked-queue" : "scoreboard.unranked-queue";
            return render(boardKey, vars);
        }
        if (session == Session.DUEL || session == Session.SPECTATOR) {
            Match match = session == Session.DUEL
                    ? plugin.matches().matchOf(id)
                    : plugin.matches().spectatedMatch(id);
            if (match == null) return null;
            vars.put("{mode}", match.mode().displayName());
            vars.put("{time}", formatTime(match.durationMillis()));
            UUID opponent = session == Session.DUEL ? match.opponentOf(id) : match.players()[0];
            vars.put("{opponent}", nameOf(opponent));
            PlayerStats self = plugin.stats().cached(id);
            if (session == Session.SPECTATOR) return render("scoreboard.spectator", vars);
            if (match.ranked()) return render("scoreboard.ranked-duel", vars);
            return render("scoreboard.duel", vars);
        }
        if (session == Session.FFA) {
            Optional<Mode> mode = plugin.ffa().modeOf(id);
            var stats = plugin.ffa().statsOf(id);
            if (mode.isEmpty() || stats == null) return null;
            vars.put("{mode}", mode.get().displayName());
            vars.put("{kills}", String.valueOf(stats.kills));
            vars.put("{deaths}", String.valueOf(stats.deaths));
            vars.put("{streak}", String.valueOf(stats.streak));
            return render("scoreboard.ffa", vars);
        }
        return null;
    }

    private Map<String, String> baseVars(Player p) {
        PlayerStats s = plugin.stats().cached(p.getUniqueId());
        Map<String, String> vars = new HashMap<>();
        vars.put("{online}", String.valueOf(Bukkit.getOnlinePlayers().size()));
        vars.put("{ping}", String.valueOf(p.getPing()));
        vars.put("{elo}", String.valueOf(s == null ? StatsDefaults.ELO : s.elo));
        vars.put("{wins}", String.valueOf(s == null ? 0 : s.wins));
        vars.put("{losses}", String.valueOf(s == null ? 0 : s.losses));
        vars.put("{kills}", String.valueOf(s == null ? 0 : s.kills));
        vars.put("{deaths}", String.valueOf(s == null ? 0 : s.deaths));
        vars.put("{streak}", String.valueOf(s == null ? 0 : s.winStreak));
        vars.put("{player}", p.getName());
        return vars;
    }

    private List<String> render(String key, Map<String, String> vars) {
        return plugin.messages().getList(key).stream()
                .map(line -> {
                    String out = line;
                    for (Map.Entry<String, String> e : vars.entrySet()) {
                        out = out.replace(e.getKey(), e.getValue());
                    }
                    return out;
                }).toList();
    }

    private Scoreboard build(Player p, List<String> lines) {
        Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
        String title = ChatColor.stripColor(plugin.messages().get("scoreboard.title"));
        Objective objective = board.registerNewObjective(OBJECTIVE, Criteria.DUMMY, title);
        objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        int score = lines.size();
        for (int i = 0; i < lines.size(); i++) {
            // Scoreboard entries must be unique, so each line gets a different number of reset codes.
            String colored = MessageManager.color(lines.get(i));
            String entry = colored + ChatColor.RESET.toString().repeat(i);
            if (entry.length() > MAX_ENTRY) {
                entry = ChatColor.stripColor(colored);
                entry = entry.substring(0, Math.min(entry.length(), MAX_ENTRY - 4)) + ChatColor.RESET.toString().repeat(i);
            }
            objective.getScore(entry).setScore(score--);
        }
        return board;
    }

    private static String formatTime(long millis) {
        long seconds = Math.max(0, millis / 1000L);
        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }

    private static String nameOf(UUID id) {
        Player p = Bukkit.getPlayer(id);
        return p != null ? p.getName() : "Unknown";
    }

    /** Default values used when a player's statistics are not loaded yet. */
    private static final class StatsDefaults {
        static final int ELO = 1000;
    }
}
