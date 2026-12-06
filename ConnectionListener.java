package net.mangosmp.practice.listeners;

import net.mangosmp.practice.MangoPractice;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

public final class ConnectionListener implements Listener {

    private final MangoPractice plugin;

    public ConnectionListener(MangoPractice plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        plugin.stats().loadPlayer(event.getPlayer());
        // Restores inventory and location after a crash or restart mid-match.
        plugin.practice().handleJoin(event.getPlayer());
    }
}
