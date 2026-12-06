package net.mangosmp.practice.duels;

import net.mangosmp.practice.MangoPractice;
import net.mangosmp.practice.arenas.Arena;
import net.mangosmp.practice.modes.Mode;
import net.mangosmp.practice.practice.PracticeManager.Session;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.util.UUID;

public final class Match {

    public enum State { COUNTDOWN, RUNNING, ENDED }

    private static final int COUNTDOWN_SECONDS = 5;

    private final MangoPractice plugin;
    private final Mode mode;
    private final Arena arena;
    private final boolean ranked;
    private final UUID[] players;
    private State state = State.COUNTDOWN;
    private long startedAt;
    private long endedAt;
    private BukkitTask countdownTask;

    Match(MangoPractice plugin, Mode mode, Arena arena, UUID first, UUID second, boolean ranked) {
        this.plugin = plugin;
        this.mode = mode;
        this.arena = arena;
        this.ranked = ranked;
        this.players = new UUID[]{first, second};
    }

    void begin(Player first, Player second) {
        Player[] ps = {first, second};
        for (int i = 0; i < ps.length; i++) {
            Player p = ps[i];
            plugin.practice().setSession(p, Session.DUEL, arena);
            p.setGameMode(GameMode.SURVIVAL);
            plugin.kits().get(mode.kitId()).ifPresentOrElse(
                    kit -> plugin.kits().apply(p, kit),
                    () -> plugin.messages().send(p, "no-kit"));
            p.teleport(arena.duelSpawn(i));
            plugin.messages().send(p, "match-start-info",
                    "{opponent}", nameOf(players[1 - i]),
                    "{mode}", mode.displayName());
        }
        startCountdown();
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
        for (UUID id : players) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) plugin.messages().send(p, key, replacements);
        }
    }

    private String nameOf(UUID id) {
        Player p = Bukkit.getPlayer(id);
        if (p != null) return p.getName();
        String name = Bukkit.getOfflinePlayer(id).getName();
        return name != null ? name : "Unknown";
    }

    public State state() { return state; }
    public boolean isCountdown() { return state == State.COUNTDOWN; }
    public boolean isRunning() { return state == State.RUNNING; }
    public Mode mode() { return mode; }
    public Arena arena() { return arena; }
    public boolean ranked() { return ranked; }
    public UUID[] players() { return players.clone(); }

    public UUID opponentOf(UUID id) {
        return players[0].equals(id) ? players[1] : players[0];
    }

    public long durationMillis() {
        if (startedAt == 0) return 0;
        long end = endedAt != 0 ? endedAt : System.currentTimeMillis();
        return end - startedAt;
    }

    void end() {
        state = State.ENDED;
        endedAt = System.currentTimeMillis();
        if (countdownTask != null) countdownTask.cancel();
    }
}
