package net.mangosmp.practice.modes;

import org.bukkit.Material;

public record Mode(String id, String displayName, String kitId, Material icon,
                   boolean duel, boolean ffa, boolean ranked) {}
