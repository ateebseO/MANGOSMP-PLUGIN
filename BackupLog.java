package net.mangosmp.practice.backup;

import net.mangosmp.practice.MangoPractice;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.UUID;

/** Append-only record of every backup action: inspections, restore requests, refusals, and results. */
public final class BackupLog {

    private final MangoPractice plugin;
    private final File file;

    public BackupLog(MangoPractice plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "logs/backup-actions.log");
    }

    public File file() {
        return file;
    }

    public synchronized void record(String actor, String action, UUID target, String name, String result) {
        String line = Instant.now() + " | " + actor + " | " + action + " | " + target + " | " + name + " | " + result;
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            Files.writeString(file.toPath(), line + System.lineSeparator(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not write the backup log: " + e.getMessage());
        }
        plugin.getLogger().info("[backup] " + line);
    }
}
