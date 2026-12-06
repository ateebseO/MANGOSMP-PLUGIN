package net.mangosmp.practice.listeners;

import net.mangosmp.practice.MangoPractice;
import net.mangosmp.practice.arenas.Arena;
import net.mangosmp.practice.practice.PracticeManager.Session;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;

import java.util.Optional;
import java.util.UUID;

/**
 * Only affects players who are in queue, a duel, FFA, or spectating. Players in the lobby,
 * and everyone else on the server, are not changed by these handlers.
 */
public final class ProtectionListener implements Listener {

    private final MangoPractice plugin;

    public ProtectionListener(MangoPractice plugin) {
        this.plugin = plugin;
    }

    private boolean inPractice(Player p) {
        return plugin.practice().session(p) != Session.LOBBY;
    }

    /** True while the player is in the pre-match countdown of a 1v1 or team match. */
    private boolean countdownFor(UUID id) {
        var match = plugin.matches().matchOf(id);
        if (match != null && match.isCountdown()) return true;
        return plugin.teamMatches().countdownActive(id);
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        if (inPractice(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        if (inPractice(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler
    public void onDropItem(PlayerDropItemEvent event) {
        if (inPractice(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player p && inPractice(p)) event.setCancelled(true);
    }

    @EventHandler
    public void onFood(FoodLevelChangeEvent event) {
        if (event.getEntity() instanceof Player p && inPractice(p)) event.setCancelled(true);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (plugin.practice().session(event.getPlayer()) == Session.SPECTATOR) event.setCancelled(true);
    }

    /** Spectators cannot open chests or other containers. Our own menus are unaffected. */
    @EventHandler
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player p && plugin.practice().session(p) == Session.SPECTATOR) {
            event.setCancelled(true);
        }
    }

    /** Practice players cannot move items into or out of containers outside their own inventory. */
    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player p) || !inPractice(p)) return;
        if (event.getInventory().getHolder() instanceof net.mangosmp.practice.gui.MainMenuGui.Holder) return;
        if (event.getClickedInventory() == null || event.getClickedInventory() == p.getInventory()) return;
        event.setCancelled(true);
    }

    @EventHandler
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player p) || !inPractice(p)) return;
        Session session = plugin.practice().session(p);
        if (session == Session.QUEUE || session == Session.SPECTATOR || p.getGameMode() == GameMode.SPECTATOR) {
            event.setCancelled(true);
            return;
        }
        if (session == Session.DUEL && countdownFor(p.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    /**
     * Player-versus-player rules. Practice players can only hurt players in their own arena,
     * never spectators, and never teammates. In FFA, protected players and players standing in
     * a spawn zone cannot be hurt, and players in a spawn zone cannot attack.
     */
    @EventHandler
    public void onDamageByEntity(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;
        Player attacker = attackerOf(event.getDamager());
        if (attacker == null) return;

        boolean victimIn = inPractice(victim);
        boolean attackerIn = inPractice(attacker);
        if (!victimIn && !attackerIn) return;
        if (!victimIn || !attackerIn) {
            event.setCancelled(true);
            return;
        }

        Session vs = plugin.practice().session(victim);
        Session as = plugin.practice().session(attacker);
        if (vs == Session.SPECTATOR || as == Session.SPECTATOR
                || victim.getGameMode() == GameMode.SPECTATOR || attacker.getGameMode() == GameMode.SPECTATOR
                || vs == Session.QUEUE || as == Session.QUEUE) {
            event.setCancelled(true);
            return;
        }

        Optional<Arena> victimArena = plugin.practice().arenaOf(victim);
        Optional<Arena> attackerArena = plugin.practice().arenaOf(attacker);
        if (victimArena.isEmpty() || attackerArena.isEmpty() || victimArena.get() != attackerArena.get()) {
            event.setCancelled(true);
            return;
        }

        if (plugin.teamMatches().sameTeam(attacker.getUniqueId(), victim.getUniqueId())) {
            event.setCancelled(true);
            return;
        }

        if (vs == Session.FFA && as == Session.FFA) {
            if (plugin.antiAbuse().isSpawnProtected(victim) || plugin.antiAbuse().inSpawnZone(attacker)) {
                event.setCancelled(true);
                plugin.messages().send(attacker, "attack-blocked");
                return;
            }
            plugin.antiAbuse().tag(victim.getUniqueId(), attacker.getUniqueId());
        }
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        Player p = event.getPlayer();
        if (!inPractice(p)) return;

        boolean moved = event.getFrom().getX() != event.getTo().getX()
                || event.getFrom().getZ() != event.getTo().getZ();
        if (moved && countdownFor(p.getUniqueId())) {
            Location locked = event.getFrom().clone();
            locked.setYaw(event.getTo().getYaw());
            locked.setPitch(event.getTo().getPitch());
            event.setTo(locked);
            return;
        }

        Optional<Arena> arena = plugin.practice().arenaOf(p);
        if (arena.isEmpty()) return;

        if (event.getTo().getY() < Arena.FLOOR_Y - 6) {
            if (plugin.practice().session(p) != Session.SPECTATOR && p.getGameMode() != GameMode.SPECTATOR) {
                p.setHealth(0.0);
            }
            return;
        }
        if (!arena.get().contains(event.getTo())) {
            event.setTo(event.getFrom());
        }
    }

    private static Player attackerOf(Entity damager) {
        if (damager instanceof Player p) return p;
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter) {
            return shooter;
        }
        return null;
    }
}
