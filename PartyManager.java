package net.mangosmp.practice.party;

import net.mangosmp.practice.MangoPractice;
import net.mangosmp.practice.modes.Mode;
import net.mangosmp.practice.practice.PracticeManager.Session;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Parties of up to party.max-size players (default 4). Party FFA puts every member into FFA.
 * Party split divides one party into two teams. Party vs party pits two equal-sized parties
 * against each other. A 1v1 "party duel" is simply /mp duel between two members.
 */
public final class PartyManager {

    private static final long INVITE_EXPIRY_MS = 60_000L;
    private static final long CHALLENGE_EXPIRY_MS = 60_000L;

    public record Invite(Party party, long expiresAt) {}
    public record Challenge(Party from, Mode mode, long expiresAt) {}

    private final MangoPractice plugin;
    private final Map<UUID, Party> parties = new HashMap<>();
    private final Map<UUID, Invite> invites = new HashMap<>();
    private final Map<UUID, Challenge> challenges = new HashMap<>();

    public PartyManager(MangoPractice plugin) {
        this.plugin = plugin;
    }

    public Optional<Party> partyOf(UUID id) {
        return Optional.ofNullable(parties.get(id));
    }

    public boolean isLeader(UUID id) {
        Party p = parties.get(id);
        return p != null && p.leader().equals(id);
    }

    private int maxSize() {
        return Math.max(2, plugin.getConfig().getInt("party.max-size", 4));
    }

    public void create(Player p) {
        if (parties.containsKey(p.getUniqueId())) {
            plugin.messages().send(p, "party-already");
            return;
        }
        if (isBusy(p)) {
            plugin.messages().send(p, "in-match");
            return;
        }
        parties.put(p.getUniqueId(), new Party(p.getUniqueId()));
        plugin.messages().send(p, "party-created");
    }

    public void invite(Player leader, Player target) {
        Party party = parties.get(leader.getUniqueId());
        if (party == null) {
            plugin.messages().send(leader, "party-none");
            return;
        }
        if (!party.leader().equals(leader.getUniqueId())) {
            plugin.messages().send(leader, "party-not-leader");
            return;
        }
        if (target.getUniqueId().equals(leader.getUniqueId())) {
            plugin.messages().send(leader, "party-self");
            return;
        }
        if (parties.containsKey(target.getUniqueId())) {
            plugin.messages().send(leader, "party-target-in-party", "{player}", target.getName());
            return;
        }
        if (party.size() >= maxSize()) {
            plugin.messages().send(leader, "party-full", "{max}", String.valueOf(maxSize()));
            return;
        }
        invites.put(target.getUniqueId(), new Invite(party, System.currentTimeMillis() + INVITE_EXPIRY_MS));
        plugin.messages().send(leader, "party-invited", "{player}", target.getName());
        plugin.messages().send(target, "party-invite-received", "{leader}", leader.getName());
    }

    public void accept(Player p) {
        Invite invite = invites.remove(p.getUniqueId());
        if (invite == null) {
            plugin.messages().send(p, "party-no-invite");
            return;
        }
        if (System.currentTimeMillis() > invite.expiresAt()) {
            plugin.messages().send(p, "party-invite-expired");
            return;
        }
        Party party = invite.party();
        if (parties.get(party.leader()) != party) {
            plugin.messages().send(p, "party-invite-expired");
            return;
        }
        if (parties.containsKey(p.getUniqueId())) {
            plugin.messages().send(p, "party-already");
            return;
        }
        if (party.size() >= maxSize()) {
            plugin.messages().send(p, "party-full", "{max}", String.valueOf(maxSize()));
            return;
        }
        party.add(p.getUniqueId());
        parties.put(p.getUniqueId(), party);
        broadcast(party, "party-joined", "{player}", p.getName());
        plugin.messages().send(p, "party-you-joined");
    }

    public void decline(Player p) {
        Invite invite = invites.remove(p.getUniqueId());
        if (invite == null) {
            plugin.messages().send(p, "party-no-invite");
            return;
        }
        plugin.messages().send(p, "party-declined");
        Player leader = Bukkit.getPlayer(invite.party().leader());
        if (leader != null) plugin.messages().send(leader, "party-declined-sender", "{player}", p.getName());
    }

    public void leave(Player p) {
        Party party = removeMember(p.getUniqueId());
        if (party == null) {
            plugin.messages().send(p, "party-none");
            return;
        }
        plugin.messages().send(p, "party-you-left");
        broadcast(party, "party-left", "{player}", p.getName());
    }

    /** Removes a disconnecting player from their party without messages. */
    public void removeOnQuit(UUID id) {
        invites.remove(id);
        challenges.remove(id);
        removeMember(id);
    }

    private Party removeMember(UUID id) {
        Party party = parties.remove(id);
        if (party == null) return null;
        party.remove(id);
        if (party.size() == 0) return party;
        if (party.leader().equals(id)) {
            // Leadership passes to the next member so the party keeps working.
            UUID next = party.memberList().get(0);
            party.setLeader(next);
            Player nextPlayer = Bukkit.getPlayer(next);
            if (nextPlayer != null) plugin.messages().send(nextPlayer, "party-new-leader");
        }
        return party;
    }

    public void disband(Player leader) {
        Party party = parties.get(leader.getUniqueId());
        if (party == null) {
            plugin.messages().send(leader, "party-none");
            return;
        }
        if (!party.leader().equals(leader.getUniqueId())) {
            plugin.messages().send(leader, "party-not-leader");
            return;
        }
        broadcast(party, "party-disbanded");
        for (UUID id : party.memberList()) parties.remove(id);
    }

    public void kick(Player leader, String name) {
        Party party = parties.get(leader.getUniqueId());
        if (party == null) {
            plugin.messages().send(leader, "party-none");
            return;
        }
        if (!party.leader().equals(leader.getUniqueId())) {
            plugin.messages().send(leader, "party-not-leader");
            return;
        }
        UUID target = null;
        for (UUID id : party.memberList()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.getName().equalsIgnoreCase(name)) target = id;
        }
        if (target == null || target.equals(leader.getUniqueId())) {
            plugin.messages().send(leader, "party-not-member", "{player}", name);
            return;
        }
        party.remove(target);
        parties.remove(target);
        Player kicked = Bukkit.getPlayer(target);
        if (kicked != null) plugin.messages().send(kicked, "party-you-kicked");
        broadcast(party, "party-kicked", "{player}", name);
    }

    public void chat(Player p, String message) {
        Party party = parties.get(p.getUniqueId());
        if (party == null) {
            plugin.messages().send(p, "party-none");
            return;
        }
        broadcast(party, "party-chat", "{player}", p.getName(), "{message}", message);
    }

    public void info(Player p) {
        Party party = parties.get(p.getUniqueId());
        if (party == null) {
            plugin.messages().send(p, "party-none");
            return;
        }
        StringBuilder names = new StringBuilder();
        for (UUID id : party.memberList()) {
            Player m = Bukkit.getPlayer(id);
            if (names.length() > 0) names.append(", ");
            names.append(m != null ? m.getName() : "offline");
        }
        Player leader = Bukkit.getPlayer(party.leader());
        plugin.messages().sendList(p, "party-info",
                "{leader}", leader != null ? leader.getName() : "offline",
                "{members}", names.toString(),
                "{size}", String.valueOf(party.size()),
                "{max}", String.valueOf(maxSize()));
    }

    /** Puts every online, free member into FFA with the given mode. */
    public void ffa(Player leader, Mode mode) {
        Party party = requireLeader(leader);
        if (party == null) return;
        if (!mode.ffa()) {
            plugin.messages().send(leader, "mode-no-ffa");
            return;
        }
        int joined = 0;
        for (UUID id : party.memberList()) {
            Player m = Bukkit.getPlayer(id);
            if (m == null) continue;
            if (isBusy(m)) {
                plugin.messages().send(leader, "party-member-busy", "{player}", m.getName());
                continue;
            }
            plugin.ffa().join(m, mode);
            joined++;
        }
        broadcast(party, "party-ffa-done", "{count}", String.valueOf(joined), "{mode}", mode.displayName());
    }

    /** Splits the party into two alternating teams and starts a team match. */
    public void split(Player leader, Mode mode) {
        Party party = requireLeader(leader);
        if (party == null) return;
        if (party.size() < 2) {
            plugin.messages().send(leader, "party-min-split");
            return;
        }
        if (!mode.duel()) {
            plugin.messages().send(leader, "mode-no-duel");
            return;
        }
        List<UUID> members = party.memberList();
        List<UUID> first = new ArrayList<>();
        List<UUID> second = new ArrayList<>();
        for (int i = 0; i < members.size(); i++) {
            if (i % 2 == 0) first.add(members.get(i));
            else second.add(members.get(i));
        }
        if (!allReady(party)) return;
        plugin.teamMatches().start(mode, first, second);
    }

    /** Challenges another party's leader to a team match of equal size. */
    public void versus(Player leader, Player targetLeader, Mode mode) {
        Party mine = requireLeader(leader);
        if (mine == null) return;
        Party theirs = parties.get(targetLeader.getUniqueId());
        if (theirs == null || !theirs.leader().equals(targetLeader.getUniqueId())) {
            plugin.messages().send(leader, "party-not-leader-of-target", "{player}", targetLeader.getName());
            return;
        }
        if (theirs == mine) {
            plugin.messages().send(leader, "party-self-versus");
            return;
        }
        if (mine.size() != theirs.size()) {
            plugin.messages().send(leader, "party-size-mismatch");
            return;
        }
        if (!mode.duel()) {
            plugin.messages().send(leader, "mode-no-duel");
            return;
        }
        if (!allReady(mine) || !allReady(theirs)) return;
        challenges.put(targetLeader.getUniqueId(), new Challenge(mine, mode, System.currentTimeMillis() + CHALLENGE_EXPIRY_MS));
        plugin.messages().send(leader, "party-challenge-sent", "{player}", targetLeader.getName(), "{mode}", mode.displayName());
        plugin.messages().send(targetLeader, "party-challenge-received",
                "{leader}", leader.getName(), "{mode}", mode.displayName());
    }

    public void respond(Player leader, boolean accept) {
        Challenge challenge = challenges.remove(leader.getUniqueId());
        if (challenge == null) {
            plugin.messages().send(leader, "party-challenge-none");
            return;
        }
        Party mine = requireLeader(leader);
        if (mine == null) return;
        Party from = challenge.from();
        if (parties.get(from.leader()) != from || System.currentTimeMillis() > challenge.expiresAt()) {
            plugin.messages().send(leader, "party-invite-expired");
            return;
        }
        if (!accept) {
            plugin.messages().send(leader, "party-challenge-declined");
            Player fromLeader = Bukkit.getPlayer(from.leader());
            if (fromLeader != null) plugin.messages().send(fromLeader, "party-challenge-declined");
            return;
        }
        if (mine.size() != from.size()) {
            plugin.messages().send(leader, "party-size-mismatch");
            return;
        }
        if (!allReady(mine) || !allReady(from)) return;
        plugin.teamMatches().start(challenge.mode(), from.memberList(), mine.memberList());
    }

    /** Checks that every member is online and free. Sends a message naming the first problem. */
    private boolean allReady(Party party) {
        for (UUID id : party.memberList()) {
            Player m = Bukkit.getPlayer(id);
            if (m == null) {
                sendToLeader(party, "party-member-offline", "{player}", "a member");
                return false;
            }
            if (isBusy(m) || plugin.teamMatches().matchOf(id) != null) {
                sendToLeader(party, "party-member-busy", "{player}", m.getName());
                return false;
            }
        }
        return true;
    }

    private void sendToLeader(Party party, String key, String... replacements) {
        Player leader = Bukkit.getPlayer(party.leader());
        if (leader != null) plugin.messages().send(leader, key, replacements);
    }

    private Party requireLeader(Player leader) {
        Party party = parties.get(leader.getUniqueId());
        if (party == null) {
            plugin.messages().send(leader, "party-none");
            return null;
        }
        if (!party.leader().equals(leader.getUniqueId())) {
            plugin.messages().send(leader, "party-not-leader");
            return null;
        }
        return party;
    }

    private void broadcast(Party party, String key, String... replacements) {
        for (UUID id : party.memberList()) {
            Player m = Bukkit.getPlayer(id);
            if (m != null) plugin.messages().send(m, key, replacements);
        }
    }

    private boolean isBusy(Player p) {
        Session s = plugin.practice().session(p);
        return s == Session.DUEL || s == Session.FFA || s == Session.SPECTATOR;
    }
}
