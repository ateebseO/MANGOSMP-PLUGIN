package net.mangosmp.practice.antiabuse;

import net.mangosmp.practice.MangoPractice;
import net.mangosmp.practice.arenas.Arena;
import net.mangosmp.practice.practice.PracticeManager.Session;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Rules that keep matches fair: combat tagging for FFA logouts, FFA spawn protection and
 * spawn-camping prevention, one-match-at-a-time checks, queue cooldowns, and command filtering.
 * All values come from the anti-abuse section of config.yml.
 */
public final class AntiAbuseManager {

    private final MangoPractice plugin;
    private final boolean enabled;
    private final long combatTagMs;
    private final long spawnProtectionMs;
    private final double spawnZoneRadius;
    private final long queueCooldownMs;
    private final Set<String> allowedCommands = new HashSet<>();

    private final Map<UUID, Long> taggedUntil = new HashMap<>();
    private final Map<UUID, UUID> lastAttacker = new HashMap<>();
    private final Map<UUID, Long> protectedUntil = new HashMap<>();
    private final Map<UUID, Long> cooldownUntil = new HashMap<>();

    public AntiAbuseManager(MangoPractice plugin) {
        this.plugin = plugin;
        var cfg = plugin.getConfig();
        this.enabled = cfg.getBoolean("anti-abuse.enabled", true);
        this.combatTagMs = cfg.getLong("anti-abuse.combat-tag-seconds", 15L) * 1000L;
        this.spawnProtectionMs = cfg.getLong("anti-abuse.ffa-spawn-protection-seconds", 3L) * 1000L;
        this.spawnZoneRadius = cfg.getDouble("anti-abuse.ffa-spawn-zone-radius", 6.0);
        this.queueCooldownMs = cfg.getLong("anti-abuse.queue-cooldown-seconds", 3L) * 1000L;
        List<String> list = cfg.getStringList("anti-abuse.allowed-commands-in-matches");
        if (list.isEmpty()) list = List.of("mp", "practice", "msg", "tell", "r", "help");
        for (String c : list) allowedCommands.add(c.toLowerCase(Locale.ROOT));
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** Marks a player as recently attacked in FFA. Logging out while tagged counts as a death. */
    public void tag(UUID victim, UUID attacker) {
        if (!enabled) return;
        taggedUntil.put(victim, System.currentTimeMillis() + combatTagMs);
        lastAttacker.put(victim, attacker);
    }

    public boolean isTagged(UUID id) {
        Long until = taggedUntil.get(id);
        return enabled && until != null && until > System.currentTimeMillis();
    }

    public Optional<UUID> lastAttacker(UUID id) {
        if (!isTagged(id)) return Optional.empty();
        return Optional.ofNullable(lastAttacker.get(id));
    }

    public void clearTag(UUID id) {
        taggedUntil.remove(id);
        lastAttacker.remove(id);
    }

    /** Called on FFA spawn or respawn. The player cannot be damaged by players for a short time. */
    public void markRespawn(UUID id) {
        if (!enabled) return;
        protectedUntil.put(id, System.currentTimeMillis() + spawnProtectionMs);
    }

    /** True while the player is in the protection window or standing in an FFA spawn zone. */
    public boolean isSpawnProtected(Player p) {
        if (!enabled) return false;
        Long until = protectedUntil.get(p.getUniqueId());
        if (until != null && until > System.currentTimeMillis()) return true;
        return inSpawnZone(p);
    }

    /** True if the player is within the spawn zone radius of an FFA spawn point. */
    public boolean inSpawnZone(Player p) {
        if (!enabled) return false;
        Optional<Arena> arena = plugin.practice().arenaOf(p);
        if (arena.isEmpty() || arena.get().type() != Arena.Type.FFA) return false;
        Location loc = p.getLocation();
        for (Location spawn : arena.get().ffaSpawns()) {
            if (horizontalDistance(loc, spawn) <= spawnZoneRadius) return true;
        }
        return false;
    }

    /** Clears per-match protections and starts the queue cooldown when a player leaves practice. */
    public void onPracticeEnded(UUID id) {
        taggedUntil.remove(id);
        lastAttacker.remove(id);
        protectedUntil.remove(id);
        if (enabled && queueCooldownMs > 0) {
            cooldownUntil.put(id, System.currentTimeMillis() + queueCooldownMs);
        }
    }

    public long queueCooldownRemainingMs(UUID id) {
        Long until = cooldownUntil.get(id);
        if (until == null) return 0L;
        return Math.max(0L, until - System.currentTimeMillis());
    }

    /** Checks a raw chat command such as "/mp leave" against the allow list. */
    public boolean isCommandAllowed(String raw) {
        if (!enabled) return true;
        String cmd = raw.startsWith("/") ? raw.substring(1) : raw;
        String head = cmd.trim().split("\\s+")[0].toLowerCase(Locale.ROOT);
        int colon = head.indexOf(':');
        if (colon >= 0) head = head.substring(colon + 1);
        return allowedCommands.contains(head);
    }

    /**
     * One match at a time. Returns false and tells the player if they are already in a duel,
     * FFA, or spectating, or are part of a team match.
     */
    public boolean canStartMatch(Player p) {
        UUID id = p.getUniqueId();
        Session s = plugin.practice().session(p);
        boolean engaged = s == Session.DUEL || s == Session.FFA || s == Session.SPECTATOR
                || plugin.matches().matchOf(id) != null || plugin.teamMatches().matchOf(id) != null;
        if (engaged) {
            plugin.messages().send(p, "already-engaged");
            return false;
        }
        return true;
    }

    private static double horizontalDistance(Location a, Location b) {
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }
}
