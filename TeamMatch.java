package net.mangosmp.practice.duels;

import net.mangosmp.practice.MangoPractice;
import net.mangosmp.practice.arenas.Arena;
import net.mangosmp.practice.modes.Mode;
import net.mangosmp.practice.practice.PracticeManager.Session;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * A team match between two groups of players (party split or party vs party). A player who dies
 * becomes a spectator for the rest of the match. The last team with living players wins.
 */
public final class TeamMatch {

    public enum State { COUNTDOWN, RUNNING, ENDED }

    private static final int COUNTDOWN_SECONDS = 5;
    private static final int MAX_PER_TEAM = 4;

    private final MangoPractice plugin;
    private final Mode mode;
    private final Arena arena;
    private final List<List<UUID>> teams;
    private final List<UUID> everyone = new ArrayList<>();
    private final List<UUID> originalFirst;
    private final Set<UUID> alive = new HashSet<>();
    private final Set<UUID> departed = new HashSet<>();
    private State state = State.COUNTDOWN;
    private long startedAt;
    private long endedAt;
    private BukkitTask countdownTask;

    TeamMatch(MangoPractice plugin, Mode mode, Arena arena, List<UUID> first, List<UUID> second) {
        this.plugin = plugin;
        this.mode = mode;
        this.arena = arena;
        this.teams = List.of(new ArrayList<>(first), new ArrayList<>(second));
        this.originalFirst = new ArrayList<>(first);
        everyone.addAll(first);
        everyone.addAll(second);
    }

    void begin() {
        for (int t = 0; t < teams.size(); t++) {
            List<UUID> team = teams.get(t);
            for (int i = 0; i < team.size(); i++) {
                UUID id = team.get(i);
                Player p = Bukkit.getPlayer(id);
                if (p == null) continue;
                alive.add(id);
                plugin.practice().setSession(p, Session.DUEL, arena);
                p.setGameMode(GameMode.SURVIVAL);
                plugin.kits().get(mode.kitId()).ifPresentOrElse(
                        kit -> plugin.kits().apply(p, kit),
                        () -> plugin.messages().send(p, "no-kit"));
                p.teleport(spawn(t, i));
                plugin.messages().send(p, "team-start-info", "{mode}", mode.displayName(), "{size}", String.valueOf(team.size()));
            }
        }
        startCountdown();
    }

    private Location spawn(int team, int index) {
        double cx = arena.originX() + Arena.SIZE / 2.0;
        double cz = arena.originZ() + Arena.SIZE / 2.0;
        int slot = Math.min(index, MAX_PER_TEAM - 1);
        double x = team == 0 ? cx - 12 : cx + 12;
        double z = cz - 6 + slot * 4;
        float yaw = team == 0 ? -90f : 90f;
        return new Location(arena.world(), x, Arena.FLOOR_Y + 1, z, yaw, 0f);
    }

    private void startCountdown() {
        state = State.COUNTDOWN;
        countdownTask = new BukkitRunnable() {
            private int left = COUNTDOWN_SECONDS;

            @Override
            public void run() {
                if (state != State.COUNTDOWN) {
                    cancel();
                    return;
                }
                if (left > 0) {
                    broadcast("match-countdown", "{n}", String.valueOf(left));
                    left--;
                    return;
                }
                state = State.RUNNING;
                startedAt = System.currentTimeMillis();
                broadcast("match-start");
                cancel();
            }
        }.runTaskTimer(plugin, 0L, 20L);
    }

    private void broadcast(String key, String... replacements) {
        for (UUID id : everyone) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) plugin.messages().send(p, key, replacements);
        }
    }

    /** Called after a player's respawn. The player becomes a spectator for the rest of the match. */
    void onDeath(UUID victim) {
        if (state != State.RUNNING || !alive.remove(victim)) return;
        Player p = Bukkit.getPlayer(victim);
        if (p != null) {
            p.setGameMode(GameMode.SPECTATOR);
            p.teleport(arena.center());
            plugin.messages().send(p, "team-eliminated");
        }
        checkEnd();
    }

    /** Removes a player from the match. The caller is responsible for their cleanup. */
    void forfeit(UUID id) {
        if (state == State.ENDED || !everyone.contains(id)) return;
        departed.add(id);
        alive.remove(id);
        for (List<UUID> team : teams) team.remove(id);
        checkEnd();
    }

    private void checkEnd() {
        int aliveTeams = 0;
        int winner = -1;
        for (int t = 0; t < teams.size(); t++) {
            boolean any = false;
            for (UUID id : teams.get(t)) {
                if (alive.contains(id)) {
                    any = true;
                    break;
                }
            }
            if (any) {
                aliveTeams++;
                winner = t;
            }
        }
        if (aliveTeams <= 1) finish(aliveTeams == 1 ? winner : -1);
    }

    private void finish(int winner) {
        if (state == State.ENDED) return;
        state = State.ENDED;
        endedAt = System.currentTimeMillis();
        if (countdownTask != null) countdownTask.cancel();

        String time = formatDuration(durationMillis());
        for (UUID id : everyone) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || departed.contains(id)) continue;
            int team = teamIndexOf(id);
            if (winner == -1) plugin.messages().send(p, "team-draw");
            else if (team == winner) plugin.messages().send(p, "team-win", "{time}", time);
            else plugin.messages().send(p, "team-loss");
        }
        restoreAll();
        plugin.teamMatches().remove(this);
    }

    /** Ends the match without a result. Used on plugin shutdown. */
    void abort() {
        if (state == State.ENDED) return;
        state = State.ENDED;
        if (countdownTask != null) countdownTask.cancel();
        restoreAll();
    }

    private void restoreAll() {
        for (UUID id : everyone) {
            if (departed.contains(id)) continue;
            Player p = Bukkit.getPlayer(id);
            if (p != null) plugin.practice().enterLobby(p);
        }
        plugin.arenas().release(arena);
    }

    private int teamIndexOf(UUID id) {
        return originalFirst.contains(id) ? 0 : 1;
    }

    public boolean sameTeam(UUID a, UUID b) {
        return everyone.contains(a) && everyone.contains(b) && teamIndexOf(a) == teamIndexOf(b);
    }

    public State state() { return state; }
    public boolean isCountdown() { return state == State.COUNTDOWN; }
    public Mode mode() { return mode; }
    public Arena arena() { return arena; }
    public List<UUID> everyone() { return new ArrayList<>(everyone); }

    public long durationMillis() {
        if (startedAt == 0) return 0;
        long end = endedAt != 0 ? endedAt : System.currentTimeMillis();
        return end - startedAt;
    }

    private static String formatDuration(long millis) {
        long seconds = Math.max(0, millis / 1000L);
        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }
}
