package net.mangosmp.practice.duels;

import net.mangosmp.practice.MangoPractice;
import net.mangosmp.practice.modes.Mode;
import net.mangosmp.practice.practice.PracticeManager.Session;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class InviteManager {

    private static final long EXPIRY_MS = 30_000L;

    public record Invite(UUID from, Mode mode, long expiresAt) {}

    private final MangoPractice plugin;
    private final Map<UUID, Invite> invites = new HashMap<>();

    public InviteManager(MangoPractice plugin) {
        this.plugin = plugin;
    }

    public void send(Player from, Player target, Mode mode) {
        if (from.getUniqueId().equals(target.getUniqueId())) {
            plugin.messages().send(from, "self-duel");
            return;
        }
        if (!mode.duel()) {
            plugin.messages().send(from, "mode-no-duel");
            return;
        }
        if (isBusy(from)) {
            plugin.messages().send(from, "in-match");
            return;
        }
        if (isBusy(target)) {
            plugin.messages().send(from, "busy", "{player}", target.getName());
            return;
        }

        Invite invite = new Invite(from.getUniqueId(), mode, System.currentTimeMillis() + EXPIRY_MS);
        UUID targetId = target.getUniqueId();
        invites.put(targetId, invite);

        plugin.messages().send(from, "duel-sent", "{player}", target.getName(), "{mode}", mode.displayName());
        plugin.messages().send(target, "duel-received", "{player}", from.getName(), "{mode}", mode.displayName());

        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (invites.get(targetId) == invite) {
                invites.remove(targetId);
                Player t = Bukkit.getPlayer(targetId);
                if (t != null) plugin.messages().send(t, "invite-expired");
            }
        }, EXPIRY_MS / 50L);
    }

    public void accept(Player target) {
        Invite invite = invites.remove(target.getUniqueId());
        if (invite == null) {
            plugin.messages().send(target, "no-invite");
            return;
        }
        if (System.currentTimeMillis() > invite.expiresAt()) {
            plugin.messages().send(target, "invite-expired");
            return;
        }
        Player from = Bukkit.getPlayer(invite.from());
        if (from == null) {
            plugin.messages().send(target, "opponent-offline");
            return;
        }
        if (isBusy(from) || isBusy(target)) {
            plugin.messages().send(target, "in-match");
            return;
        }
        plugin.matches().startDuel(from, target, invite.mode(), false);
    }

    public void decline(Player target) {
        Invite invite = invites.remove(target.getUniqueId());
        if (invite == null) {
            plugin.messages().send(target, "no-invite");
            return;
        }
        plugin.messages().send(target, "duel-declined");
        Player from = Bukkit.getPlayer(invite.from());
        if (from != null) plugin.messages().send(from, "duel-declined-sender", "{player}", target.getName());
    }

    public void forget(UUID id) {
        invites.remove(id);
    }

    private boolean isBusy(Player p) {
        Session s = plugin.practice().session(p);
        return s == Session.DUEL || s == Session.FFA || s == Session.SPECTATOR;
    }
}
