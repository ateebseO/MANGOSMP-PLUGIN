package net.mangosmp.practice.party;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class Party {

    private UUID leader;
    private final LinkedHashSet<UUID> members = new LinkedHashSet<>();

    public Party(UUID leader) {
        this.leader = leader;
        members.add(leader);
    }

    public UUID leader() { return leader; }
    public void setLeader(UUID leader) { this.leader = leader; }
    public int size() { return members.size(); }
    public boolean contains(UUID id) { return members.contains(id); }
    public boolean add(UUID id) { return members.add(id); }
    public boolean remove(UUID id) { return members.remove(id); }
    public Set<UUID> members() { return Collections.unmodifiableSet(members); }
    public List<UUID> memberList() { return new ArrayList<>(members); }
}
