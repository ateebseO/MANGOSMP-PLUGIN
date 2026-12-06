package net.mangosmp.practice.listeners;

import net.mangosmp.practice.MangoPractice;
import net.mangosmp.practice.practice.PracticeManager.Session;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

/** Blocks prohibited commands and out-of-arena teleports while a player is in a match. */
public final class AntiAbuseListener implements Listener {

    private final MangoPractice plugin;

    public AntiAbuseListener(MangoPractice plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player p = event.getPlayer();
        if (plugin.practice().session(p) == Session.LOBBY) return;
        if (plugin.antiAbuse().isCommandAllowed(event.getMessage())) return;
        event.setCancelled(true);
        plugin.messages().send(p, "command-blocked");
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent event) {
        if (!plugin.antiAbuse().isEnabled()) return;
        Player p = event.getPlayer();
        Session session = plugin.practice().session(p);
        if (session == Session.LOBBY || session == Session.QUEUE) return;
        // Teleports made by this plugin (lobby, spawns, spectate) are always allowed.
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.PLUGIN) return;

        if (event.getCause() == PlayerTeleportEvent.TeleportCause.COMMAND) {
            event.setCancelled(true);
            plugin.messages().send(p, "teleport-blocked");
            return;
        }
        var arena = plugin.practice().arenaOf(p);
        if (arena.isEmpty() || !arena.get().contains(event.getTo())) {
            event.setCancelled(true);
            plugin.messages().send(p, "teleport-blocked");
        }
    }
}
