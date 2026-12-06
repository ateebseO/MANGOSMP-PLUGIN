package net.mangosmp.practice.stats;

/** In-memory copy of one player's statistics. Written to SQLite by StatsManager. */
public final class PlayerStats {
    public String name = "";
    public int elo = StatsManager.DEFAULT_ELO;
    public int wins;
    public int losses;
    public int matches;
    public int kills;
    public int deaths;
    public int killStreak;
    public int bestKillStreak;
    public int winStreak;
    public int bestWinStreak;
    public long playtimeMs;

    public PlayerStats copy() {
        PlayerStats c = new PlayerStats();
        c.name = name;
        c.elo = elo;
        c.wins = wins;
        c.losses = losses;
        c.matches = matches;
        c.kills = kills;
        c.deaths = deaths;
        c.killStreak = killStreak;
        c.bestKillStreak = bestKillStreak;
        c.winStreak = winStreak;
        c.bestWinStreak = bestWinStreak;
        c.playtimeMs = playtimeMs;
        return c;
    }
}
