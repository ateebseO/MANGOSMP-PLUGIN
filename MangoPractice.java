package net.mangosmp.practice;

import net.mangosmp.practice.antiabuse.AntiAbuseManager;
import net.mangosmp.practice.arenas.ArenaManager;
import net.mangosmp.practice.backup.BackupService;
import net.mangosmp.practice.listeners.AntiAbuseListener;
import net.mangosmp.practice.practice.PendingStateStore;
import net.mangosmp.practice.commands.MpCommand;
import net.mangosmp.practice.duels.InviteManager;
import net.mangosmp.practice.duels.MatchManager;
import net.mangosmp.practice.duels.TeamMatchManager;
import net.mangosmp.practice.party.PartyManager;
import net.mangosmp.practice.ffa.FfaManager;
import net.mangosmp.practice.gui.MainMenuGui;
import net.mangosmp.practice.kits.KitManager;
import net.mangosmp.practice.listeners.CombatListener;
import net.mangosmp.practice.listeners.ConnectionListener;
import net.mangosmp.practice.listeners.ProtectionListener;
import net.mangosmp.practice.managers.MessageManager;
import net.mangosmp.practice.matchmaking.QueueManager;
import net.mangosmp.practice.modes.ModeManager;
import net.mangosmp.practice.practice.PracticeManager;
import net.mangosmp.practice.scoreboard.ScoreboardManager;
import net.mangosmp.practice.stats.StatsManager;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class MangoPractice extends JavaPlugin {

    private static MangoPractice instance;
    private MessageManager messages;
    private KitManager kits;
    private ModeManager modes;
    private ArenaManager arenas;
    private StatsManager stats;
    private PracticeManager practice;
    private MatchManager matches;
    private FfaManager ffa;
    private QueueManager queues;
    private InviteManager invites;
    private TeamMatchManager teamMatches;
    private PartyManager party;
    private PendingStateStore pending;
    private AntiAbuseManager antiAbuse;
    private BackupService backups;
    private ScoreboardManager scoreboards;
    private MainMenuGui mainMenu;

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();

        messages = new MessageManager(this);
        kits = new KitManager(this);
        modes = new ModeManager(this);
        arenas = new ArenaManager(this);
        stats = new StatsManager(this);
        pending = new PendingStateStore(this);
        antiAbuse = new AntiAbuseManager(this);
        backups = new BackupService(this);
        practice = new PracticeManager(this);
        matches = new MatchManager(this);
        ffa = new FfaManager(this);
        queues = new QueueManager(this);
        invites = new InviteManager(this);
        teamMatches = new TeamMatchManager(this);
        party = new PartyManager(this);
        scoreboards = new ScoreboardManager(this);
        mainMenu = new MainMenuGui(this);

        arenas.init();
        int pendingBackups = pending.countPending();
        if (pendingBackups > 0) {
            getLogger().warning(pendingBackups + " player(s) have unrecovered Survival backups in plugins/MangoPractice/pending/."
                    + " They will be restored when each player next joins.");
        }
        queues.start();
        scoreboards.start();

        var pm = getServer().getPluginManager();
        pm.registerEvents(mainMenu, this);
        pm.registerEvents(new CombatListener(this), this);
        pm.registerEvents(new ProtectionListener(this), this);
        pm.registerEvents(new ConnectionListener(this), this);
        pm.registerEvents(new AntiAbuseListener(this), this);
        pm.registerEvents(backups.gui(), this);

        // Players already online when the plugin loads (for example after /reload) need stats too.
        for (Player p : Bukkit.getOnlinePlayers()) stats.loadPlayer(p);

        MpCommand command = new MpCommand(this);
        PluginCommand pc = getCommand("mp");
        if (pc != null) {
            pc.setExecutor(command);
            pc.setTabCompleter(command);
        }

        if (!getConfig().getBoolean("setup-complete")) {
            getLogger().warning("Run /mp setup to finish installing MangoPractice.");
        }
        getLogger().info("MangoPractice enabled.");
    }

    @Override
    public void onDisable() {
        if (teamMatches != null) teamMatches.endAll();
        if (matches != null) matches.endAll();
        if (ffa != null) ffa.leaveAll();
        if (queues != null) queues.stop();
        if (scoreboards != null) scoreboards.stop();
        if (stats != null) stats.shutdown();
    }

    public void reloadAll() {
        reloadConfig();
        messages.reload();
        kits.reload();
        modes.reload();
        arenas.reload();
    }

    /** Sends the top 10 players for a category to the viewer. Results arrive on the main thread. */
    public void showTop(CommandSender viewer, StatsManager.Category category) {
        stats.top(category, 10, rows -> {
            if (viewer instanceof Player p && !p.isOnline()) return;
            if (rows.isEmpty()) {
                messages.send(viewer, "top-empty");
                return;
            }
            messages.send(viewer, "top-header", "{label}", category.label());
            int rank = 1;
            for (StatsManager.Row row : rows) {
                messages.send(viewer, "top-line",
                        "{rank}", String.valueOf(rank++),
                        "{name}", row.name(),
                        "{value}", String.valueOf(row.value()));
            }
        });
    }

    public static MangoPractice get() { return instance; }
    public MessageManager messages() { return messages; }
    public KitManager kits() { return kits; }
    public ModeManager modes() { return modes; }
    public ArenaManager arenas() { return arenas; }
    public StatsManager stats() { return stats; }
    public PracticeManager practice() { return practice; }
    public MatchManager matches() { return matches; }
    public FfaManager ffa() { return ffa; }
    public QueueManager queues() { return queues; }
    public InviteManager invites() { return invites; }
    public TeamMatchManager teamMatches() { return teamMatches; }
    public PartyManager party() { return party; }
    public PendingStateStore pending() { return pending; }
    public AntiAbuseManager antiAbuse() { return antiAbuse; }
    public BackupService backups() { return backups; }
    public ScoreboardManager scoreboards() { return scoreboards; }
    public MainMenuGui mainMenu() { return mainMenu; }
}
