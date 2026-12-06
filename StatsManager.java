package net.mangosmp.practice.stats;

import net.mangosmp.practice.MangoPractice;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Player statistics backed by SQLite (plugins/MangoPractice/stats.db).
 * Players are loaded into memory on join and written back in the background, so the
 * main thread never waits on the database. All SQL runs on one dedicated thread.
 */
public final class StatsManager {

    public static final int DEFAULT_ELO = 1000;
    private static final int K = 32;

    private static final String CREATE_TABLE = """
            CREATE TABLE IF NOT EXISTS players (
                uuid TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                elo INTEGER NOT NULL DEFAULT 1000,
                wins INTEGER NOT NULL DEFAULT 0,
                losses INTEGER NOT NULL DEFAULT 0,
                matches INTEGER NOT NULL DEFAULT 0,
                kills INTEGER NOT NULL DEFAULT 0,
                deaths INTEGER NOT NULL DEFAULT 0,
                best_kill_streak INTEGER NOT NULL DEFAULT 0,
                win_streak INTEGER NOT NULL DEFAULT 0,
                best_win_streak INTEGER NOT NULL DEFAULT 0,
                playtime_ms INTEGER NOT NULL DEFAULT 0
            )""";

    private static final String UPSERT = """
            INSERT INTO players (uuid, name, elo, wins, losses, matches, kills, deaths,
                                 best_kill_streak, win_streak, best_win_streak, playtime_ms)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(uuid) DO UPDATE SET
                name = excluded.name, elo = excluded.elo, wins = excluded.wins,
                losses = excluded.losses, matches = excluded.matches, kills = excluded.kills,
                deaths = excluded.deaths, best_kill_streak = excluded.best_kill_streak,
                win_streak = excluded.win_streak, best_win_streak = excluded.best_win_streak,
                playtime_ms = excluded.playtime_ms""";

    public enum Category {
        WINS("wins", "Top Wins"),
        KILLS("kills", "Top Kills"),
        ELO("elo", "Top Elo"),
        WIN_STREAK("best_win_streak", "Top Win Streaks");

        private final String column;
        private final String label;

        Category(String column, String label) {
            this.column = column;
            this.label = label;
        }

        public String column() { return column; }
        public String label() { return label; }

        public static Optional<Category> parse(String input) {
            String s = input.toLowerCase(Locale.ROOT);
            for (Category c : values()) {
                if (c.name().toLowerCase(Locale.ROOT).equals(s) || c.column.equals(s)) return Optional.of(c);
            }
            if (s.equals("streak")) return Optional.of(WIN_STREAK);
            return Optional.empty();
        }
    }

    public record Row(String name, int value) {}

    public record EloChange(int winnerOld, int winnerNew, int loserOld, int loserNew) {
        public int winnerDelta() { return winnerNew - winnerOld; }
        public int loserDelta() { return loserNew - loserOld; }
    }

    private final MangoPractice plugin;
    private final File dbFile;
    private final ExecutorService io;
    private final Map<UUID, PlayerStats> cache = new HashMap<>();
    private final Map<UUID, Long> joinedAt = new HashMap<>();
    private Connection connection;

    public StatsManager(MangoPractice plugin) {
        this.plugin = plugin;
        this.dbFile = new File(plugin.getDataFolder(), "stats.db");
        this.io = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "MangoPractice-DB");
            t.setDaemon(true);
            return t;
        });
        io.execute(this::open);
    }

    private void open() {
        try {
            plugin.getDataFolder().mkdirs();
            Class.forName("org.sqlite.JDBC");
            connection = DriverManager.getConnection("jdbc:sqlite:" + dbFile.getAbsolutePath());
            try (Statement st = connection.createStatement()) {
                st.execute("PRAGMA journal_mode=WAL");
                st.execute(CREATE_TABLE);
            }
        } catch (Exception e) {
            plugin.getLogger().severe("Could not open stats database: " + e.getMessage());
            connection = null;
        }
    }

    /** Loads a player's statistics in the background. Call from the main thread on join. */
    public void loadPlayer(Player p) {
        UUID id = p.getUniqueId();
        String name = p.getName();
        joinedAt.put(id, System.currentTimeMillis());
        io.execute(() -> {
            PlayerStats loaded = readRow(id);
            loaded.name = name;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (joinedAt.containsKey(id)) cache.put(id, loaded);
            });
        });
    }

    public boolean isLoaded(UUID id) {
        return cache.containsKey(id);
    }

    /** Returns the cached statistics for an online player, or null if not loaded. */
    public PlayerStats cached(UUID id) {
        return cache.get(id);
    }

    public int elo(UUID id) {
        PlayerStats s = cache.get(id);
        return s == null ? DEFAULT_ELO : s.elo;
    }

    /** Saves and unloads a player. Call on quit, after any final match result is recorded. */
    public void unload(UUID id) {
        Long joined = joinedAt.remove(id);
        PlayerStats s = cache.get(id);
        if (s == null) return;
        if (joined != null) s.playtimeMs += System.currentTimeMillis() - joined;
        save(id);
        cache.remove(id);
    }

    /** Records a finished duel. Returns Elo changes when the duel was ranked. */
    public Optional<EloChange> recordDuel(UUID winnerId, UUID loserId, boolean ranked) {
        PlayerStats w = cache.get(winnerId);
        PlayerStats l = cache.get(loserId);
        if (w == null || l == null) return Optional.empty();

        w.wins++;
        w.matches++;
        w.winStreak++;
        w.bestWinStreak = Math.max(w.bestWinStreak, w.winStreak);
        l.losses++;
        l.matches++;
        l.winStreak = 0;

        EloChange change = null;
        if (ranked) {
            int winnerOld = w.elo;
            int loserOld = l.elo;
            double expectedWinner = 1.0 / (1.0 + Math.pow(10, (loserOld - winnerOld) / 400.0));
            w.elo = winnerOld + (int) Math.round(K * (1.0 - expectedWinner));
            l.elo = loserOld + (int) Math.round(K * (0.0 - (1.0 - expectedWinner)));
            change = new EloChange(winnerOld, w.elo, loserOld, l.elo);
        }
        save(winnerId);
        save(loserId);
        return Optional.ofNullable(change);
    }

    public void recordKill(UUID killerId) {
        PlayerStats s = cache.get(killerId);
        if (s == null) return;
        s.kills++;
        s.killStreak++;
        s.bestKillStreak = Math.max(s.bestKillStreak, s.killStreak);
        save(killerId);
    }

    public void recordDeath(UUID victimId) {
        PlayerStats s = cache.get(victimId);
        if (s == null) return;
        s.deaths++;
        s.killStreak = 0;
        save(victimId);
    }

    /** Loads the top players for one category and delivers them on the main thread. */
    public void top(Category category, int limit, Consumer<List<Row>> callback) {
        String column = category.column();
        io.execute(() -> {
            List<Row> rows = new ArrayList<>();
            if (connection != null) {
                String sql = "SELECT name, " + column + " FROM players ORDER BY " + column + " DESC, name ASC LIMIT ?";
                try (PreparedStatement ps = connection.prepareStatement(sql)) {
                    ps.setInt(1, limit);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) rows.add(new Row(rs.getString(1), rs.getInt(2)));
                    }
                } catch (SQLException e) {
                    plugin.getLogger().warning("Leaderboard query failed: " + e.getMessage());
                }
            }
            Bukkit.getScheduler().runTask(plugin, () -> callback.accept(rows));
        });
    }

    /** Writes every loaded player and closes the database. Called on plugin disable. */
    public void shutdown() {
        for (UUID id : new ArrayList<>(cache.keySet())) unload(id);
        io.execute(() -> {
            try {
                if (connection != null) connection.close();
            } catch (SQLException ignored) {
                // Nothing else to do on shutdown.
            }
        });
        io.shutdown();
        try {
            io.awaitTermination(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void save(UUID id) {
        PlayerStats s = cache.get(id);
        if (s == null) return;
        PlayerStats copy = s.copy();
        io.execute(() -> writeRow(id, copy));
    }

    private PlayerStats readRow(UUID id) {
        PlayerStats s = new PlayerStats();
        if (connection == null) return s;
        String sql = "SELECT elo, wins, losses, matches, kills, deaths, best_kill_streak, win_streak, best_win_streak, playtime_ms "
                + "FROM players WHERE uuid = ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, id.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    s.elo = rs.getInt(1);
                    s.wins = rs.getInt(2);
                    s.losses = rs.getInt(3);
                    s.matches = rs.getInt(4);
                    s.kills = rs.getInt(5);
                    s.deaths = rs.getInt(6);
                    s.bestKillStreak = rs.getInt(7);
                    s.winStreak = rs.getInt(8);
                    s.bestWinStreak = rs.getInt(9);
                    s.playtimeMs = rs.getLong(10);
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().warning("Could not read stats for " + id + ": " + e.getMessage());
        }
        return s;
    }

    private void writeRow(UUID id, PlayerStats s) {
        if (connection == null) return;
        try (PreparedStatement ps = connection.prepareStatement(UPSERT)) {
            ps.setString(1, id.toString());
            ps.setString(2, s.name);
            ps.setInt(3, s.elo);
            ps.setInt(4, s.wins);
            ps.setInt(5, s.losses);
            ps.setInt(6, s.matches);
            ps.setInt(7, s.kills);
            ps.setInt(8, s.deaths);
            ps.setInt(9, s.bestKillStreak);
            ps.setInt(10, s.winStreak);
            ps.setInt(11, s.bestWinStreak);
            ps.setLong(12, s.playtimeMs);
            ps.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().warning("Could not save stats for " + id + ": " + e.getMessage());
        }
    }
}
