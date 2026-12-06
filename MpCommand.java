package net.mangosmp.practice.commands;

import net.mangosmp.practice.MangoPractice;
import net.mangosmp.practice.duels.MatchManager;
import net.mangosmp.practice.modes.Mode;
import net.mangosmp.practice.stats.PlayerStats;
import net.mangosmp.practice.stats.StatsManager;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

public final class MpCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBCOMMANDS = List.of(
            "play", "leave", "duel", "accept", "decline", "rematch", "ffa", "spectate", "lobby",
            "stats", "top", "menu", "party", "backups", "backup", "setup", "setspawn", "reload", "forceend", "help");
    private static final String ADMIN_PERMISSION = "mangopractice.admin";
    private static final String PLAY_PERMISSION = "mangopractice.play";

    private final MangoPractice plugin;

    public MpCommand(MangoPractice plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);

        switch (sub) {
            case "setup", "setspawn", "reload", "forceend" -> handleAdmin(sender, sub, args);
            case "help" -> plugin.messages().sendList(sender, "help");
            case "top" -> {
                if (args.length < 2) {
                    plugin.messages().send(sender, "usage-top");
                    return true;
                }
                Optional<StatsManager.Category> category = StatsManager.Category.parse(args[1]);
                if (category.isEmpty()) {
                    plugin.messages().send(sender, "usage-top");
                    return true;
                }
                if (sender instanceof Player player) {
                    plugin.showTop(player, category.get());
                } else {
                    plugin.showTop(sender, category.get());
                }
            }
            case "play", "leave", "duel", "accept", "decline", "rematch", "ffa", "spectate", "lobby", "stats", "menu", "party" -> {
                if (!(sender instanceof Player player)) {
                    plugin.messages().send(sender, "player-only");
                    return true;
                }
                if (!player.hasPermission(PLAY_PERMISSION)) {
                    plugin.messages().send(player, "no-permission");
                    return true;
                }
                handlePlayer(player, sub, args);
            }
            case "backups", "backup" -> plugin.backups().handleCommand(sender, sub, args);
            default -> plugin.messages().send(sender, "unknown-subcommand");
        }
        return true;
    }

    private void handleAdmin(CommandSender sender, String sub, String[] args) {
        if (!sender.hasPermission(ADMIN_PERMISSION)) {
            plugin.messages().send(sender, "no-permission");
            return;
        }
        switch (sub) {
            case "setup" -> runSetup(sender);
            case "setspawn" -> {
                if (!(sender instanceof Player player)) {
                    plugin.messages().send(sender, "player-only");
                    return;
                }
                plugin.arenas().setLobby(player.getLocation());
                plugin.messages().send(sender, "spawn-set");
            }
            case "reload" -> {
                plugin.reloadAll();
                plugin.messages().send(sender, "reloaded");
            }
            case "forceend" -> {
                if (args.length < 2) {
                    plugin.messages().send(sender, "usage-forceend");
                    return;
                }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) {
                    plugin.messages().send(sender, "player-not-found", "{player}", args[1]);
                    return;
                }
                if (plugin.matches().matchOf(target.getUniqueId()) == null) {
                    plugin.messages().send(sender, "forceend-none", "{player}", target.getName());
                    return;
                }
                plugin.matches().forfeit(target.getUniqueId());
                plugin.messages().send(sender, "forceend-done", "{player}", target.getName());
            }
            default -> { }
        }
    }

    private void handlePlayer(Player p, String sub, String[] args) {
        switch (sub) {
            case "play" -> plugin.mainMenu().openModes(p);
            case "menu" -> plugin.mainMenu().openMain(p);
            case "party" -> handleParty(p, args);
            case "lobby" -> plugin.practice().enterLobby(p);
            case "leave" -> {
                if (!plugin.practice().leaveCurrent(p)) plugin.messages().send(p, "not-in-practice");
            }
            case "stats" -> {
                Player target = p;
                if (args.length >= 2) {
                    target = Bukkit.getPlayer(args[1]);
                    if (target == null) {
                        plugin.messages().send(p, "stats-offline", "{player}", args[1]);
                        return;
                    }
                }
                showStats(p, target);
            }
            case "spectate" -> {
                if (args.length < 2) {
                    plugin.messages().send(p, "usage-spectate");
                    return;
                }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) {
                    plugin.messages().send(p, "player-not-found", "{player}", args[1]);
                    return;
                }
                plugin.matches().spectate(p, target.getUniqueId());
            }
            case "duel" -> {
                if (args.length < 3) {
                    plugin.messages().send(p, "usage-duel");
                    return;
                }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) {
                    plugin.messages().send(p, "player-not-found", "{player}", args[1]);
                    return;
                }
                Optional<Mode> mode = plugin.modes().get(args[2]);
                if (mode.isEmpty()) {
                    plugin.messages().send(p, "mode-not-found", "{mode}", args[2]);
                    return;
                }
                plugin.invites().send(p, target, mode.get());
            }
            case "accept" -> plugin.invites().accept(p);
            case "decline" -> plugin.invites().decline(p);
            case "rematch" -> {
                Optional<MatchManager.LastDuel> last = plugin.matches().lastDuel(p.getUniqueId());
                if (last.isEmpty()) {
                    plugin.messages().send(p, "rematch-none");
                    return;
                }
                Player opponent = Bukkit.getPlayer(last.get().opponent());
                if (opponent == null) {
                    plugin.messages().send(p, "opponent-offline");
                    return;
                }
                plugin.invites().send(p, opponent, last.get().mode());
            }
            case "ffa" -> {
                if (args.length < 2) {
                    plugin.messages().send(p, "usage-ffa");
                    return;
                }
                Optional<Mode> mode = plugin.modes().get(args[1]);
                if (mode.isEmpty()) {
                    plugin.messages().send(p, "mode-not-found", "{mode}", args[1]);
                    return;
                }
                plugin.ffa().join(p, mode.get());
            }
            default -> { }
        }
    }

    private void handleParty(Player p, String[] args) {
        String sub = args.length < 2 ? "" : args[1].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "create" -> plugin.party().create(p);
            case "invite" -> {
                if (args.length < 3) {
                    plugin.messages().send(p, "party-usage-invite");
                    return;
                }
                Player target = Bukkit.getPlayer(args[2]);
                if (target == null) {
                    plugin.messages().send(p, "player-not-found", "{player}", args[2]);
                    return;
                }
                plugin.party().invite(p, target);
            }
            case "accept" -> plugin.party().accept(p);
            case "decline" -> plugin.party().decline(p);
            case "leave" -> plugin.party().leave(p);
            case "disband" -> plugin.party().disband(p);
            case "info" -> plugin.party().info(p);
            case "kick" -> {
                if (args.length < 3) {
                    plugin.messages().send(p, "party-usage-kick");
                    return;
                }
                plugin.party().kick(p, args[2]);
            }
            case "chat" -> {
                if (args.length < 3) {
                    plugin.messages().send(p, "party-usage-chat");
                    return;
                }
                plugin.party().chat(p, String.join(" ", Arrays.copyOfRange(args, 2, args.length)));
            }
            case "ffa", "split" -> {
                if (args.length < 3) {
                    plugin.messages().send(p, "party-usage-mode", "{command}", sub);
                    return;
                }
                Optional<Mode> mode = plugin.modes().get(args[2]);
                if (mode.isEmpty()) {
                    plugin.messages().send(p, "mode-not-found", "{mode}", args[2]);
                    return;
                }
                if (sub.equals("ffa")) plugin.party().ffa(p, mode.get());
                else plugin.party().split(p, mode.get());
            }
            case "versus" -> {
                if (args.length < 4) {
                    plugin.messages().send(p, "party-usage-versus");
                    return;
                }
                Player targetLeader = Bukkit.getPlayer(args[2]);
                if (targetLeader == null) {
                    plugin.messages().send(p, "player-not-found", "{player}", args[2]);
                    return;
                }
                Optional<Mode> mode = plugin.modes().get(args[3]);
                if (mode.isEmpty()) {
                    plugin.messages().send(p, "mode-not-found", "{mode}", args[3]);
                    return;
                }
                plugin.party().versus(p, targetLeader, mode.get());
            }
            case "respond" -> {
                if (args.length < 3) {
                    plugin.messages().send(p, "party-usage-respond");
                    return;
                }
                plugin.party().respond(p, args[2].equalsIgnoreCase("yes"));
            }
            default -> plugin.messages().send(p, "party-usage");
        }
    }

    private void showStats(CommandSender viewer, Player target) {
        PlayerStats s = plugin.stats().cached(target.getUniqueId());
        if (s == null) {
            plugin.messages().send(viewer, "stats-loading");
            return;
        }
        plugin.messages().send(viewer, "stats-header", "{player}", target.getName());
        plugin.messages().sendList(viewer, "stats-lines",
                "{elo}", String.valueOf(s.elo),
                "{wins}", String.valueOf(s.wins),
                "{losses}", String.valueOf(s.losses),
                "{matches}", String.valueOf(s.matches),
                "{kills}", String.valueOf(s.kills),
                "{deaths}", String.valueOf(s.deaths),
                "{bestKillStreak}", String.valueOf(s.bestKillStreak),
                "{winStreak}", String.valueOf(s.winStreak),
                "{bestWinStreak}", String.valueOf(s.bestWinStreak),
                "{playtime}", formatPlaytime(s.playtimeMs));
    }

    private void runSetup(CommandSender sender) {
        plugin.saveDefaultConfig();
        for (String name : List.of("messages.yml", "kits.yml", "arenas.yml", "modes.yml")) {
            if (!new File(plugin.getDataFolder(), name).exists()) {
                plugin.saveResource(name, false);
            }
        }
        plugin.getConfig().set("setup-complete", true);
        plugin.saveConfig();
        plugin.reloadAll();
        plugin.messages().send(sender, "setup-complete");
    }

    static String formatPlaytime(long millis) {
        long minutes = millis / 60_000L;
        return (minutes / 60) + "h " + (minutes % 60) + "m";
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            return SUBCOMMANDS.stream().filter(s -> s.startsWith(prefix)).toList();
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        String current = args[args.length - 1].toLowerCase(Locale.ROOT);
        if ((sub.equals("duel") || sub.equals("spectate") || sub.equals("stats") || sub.equals("forceend"))
                && args.length == 2) {
            return Bukkit.getOnlinePlayers().stream().map(Player::getName)
                    .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(current)).toList();
        }
        if ((sub.equals("duel") && args.length == 3) || (sub.equals("ffa") && args.length == 2)) {
            return plugin.modes().all().stream().map(Mode::id).filter(id -> id.startsWith(current)).toList();
        }
        if (sub.equals("party")) {
            if (args.length == 2) {
                return List.of("create", "invite", "accept", "decline", "leave", "disband", "kick", "info",
                        "chat", "ffa", "split", "versus", "respond").stream()
                        .filter(s -> s.startsWith(current)).toList();
            }
            if (args.length == 3 && (args[1].equalsIgnoreCase("invite") || args[1].equalsIgnoreCase("kick")
                    || args[1].equalsIgnoreCase("versus"))) {
                return Bukkit.getOnlinePlayers().stream().map(Player::getName)
                        .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(current)).toList();
            }
            if (args.length == 3 && (args[1].equalsIgnoreCase("ffa") || args[1].equalsIgnoreCase("split"))) {
                return plugin.modes().all().stream().map(Mode::id).filter(id -> id.startsWith(current)).toList();
            }
            if (args.length == 4 && args[1].equalsIgnoreCase("versus")) {
                return plugin.modes().all().stream().map(Mode::id).filter(id -> id.startsWith(current)).toList();
            }
            if (args.length == 3 && args[1].equalsIgnoreCase("respond")) {
                return List.of("yes", "no").stream().filter(s -> s.startsWith(current)).toList();
            }
        }
        if (sub.equals("backup")) {
            if (args.length == 2) {
                return List.of("status", "inspect", "restore", "retire", "gui").stream()
                        .filter(s -> s.startsWith(current)).toList();
            }
            if (args.length == 3 && (args[1].equalsIgnoreCase("inspect") || args[1].equalsIgnoreCase("restore")
                    || args[1].equalsIgnoreCase("retire"))) {
                return plugin.backups().list().stream().map(e -> e.name())
                        .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(current)).toList();
            }
            if (args.length == 4 && (args[1].equalsIgnoreCase("restore") || args[1].equalsIgnoreCase("retire"))) {
                return List.of("confirm").stream().filter(s -> s.startsWith(current)).toList();
            }
        }
        if (sub.equals("top") && args.length == 2) {
            return List.of("wins", "kills", "elo", "streak").stream().filter(s -> s.startsWith(current)).toList();
        }
        return List.of();
    }
}
