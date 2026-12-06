package net.mangosmp.practice.listeners;

import net.mangosmp.practice.MangoPractice;
import net.mangosmp.practice.duels.Match;
import net.mangosmp.practice.duels.TeamMatch;
import net.mangosmp.practice.practice.PracticeManager.Session;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

import java.util.UUID;

public final class CombatListener implements Listener {

    private final MangoPractice plugin;

    public CombatListener(MangoPractice plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        plugin.antiAbuse().clearTag(victim.getUniqueId());
        Session session = plugin.practice().session(victim);
        if (session == Session.DUEL || session == Session.FFA) {
            event.getDrops().clear();
            event.setDroppedExp(0);
            event.setKeepInventory(true);
            event.setKeepLevel(true);
        }
        if (session == Session.FFA) {
            plugin.ffa().onDeath(victim, victim.getKiller());
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        Session session = plugin.practice().session(player);
        if (session == Session.DUEL) {
            Match match = plugin.matches().matchOf(id);
            if (match != null) {
                event.setRespawnLocation(match.arena().duelSpawn(0));
                plugin.getServer().getScheduler().runTask(plugin, () -> plugin.matches().onDeath(id));
                return;
            }
            TeamMatch team = plugin.teamMatches().matchOf(id);
            if (team != null) {
                event.setRespawnLocation(team.arena().center());
                plugin.getServer().getScheduler().runTask(plugin, () -> plugin.teamMatches().onDeath(id));
            }
        } else if (session == Session.FFA) {
            plugin.ffa().onRespawn(event);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        // Combat logging: leaving an FFA fight while tagged counts as a death, and the attacker gets the kill.
        if (plugin.practice().session(player) == Session.FFA && plugin.antiAbuse().isTagged(id)) {
            Player attacker = plugin.antiAbuse().lastAttacker(id).map(u -> Bukkit.getPlayer(u)).orElse(null);
            plugin.ffa().onDeath(player, attacker);
            if (attacker != null) plugin.messages().send(attacker, "combat-logged", "{player}", player.getName());
        }
        // Order matters: the match result is recorded first (the opponent wins), then the leaving
        // player's own cleanup returns them to their Survival position, then stats are saved.
        plugin.matches().disconnect(id);
        plugin.teamMatches().disconnect(id);
        plugin.matches().removeSpectator(id);
        plugin.practice().leavePractice(player, false);
        plugin.party().removeOnQuit(id);
        plugin.stats().unload(id);
        plugin.scoreboards().forget(id);
    }
}
