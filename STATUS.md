# MangoPractice - Project Status

This file describes the source as it is in this ZIP. It does not describe intent.

## Verification status (read this first)
- Compiled against the real Paper 1.21.11 API jar (paper-api-1.21.11-R0.1-20251209.222426-2.jar): PARTIAL.
  - javac reports 15 errors. All 15 are missing dependency classes: Adventure (net.kyori.*) and
    BungeeCord chat (net.md_5.bungee.*). Paper's API jar does not bundle them; they must be on the classpath
    (Gradle resolves them automatically when the build runs).
  - Zero errors in the project's own code were reported. Because javac does not resolve types past the
    missing dependencies, deeper errors can still be hidden. A Gradle build is needed to confirm.
  - Fixed during this check: GameRule.DO_MOB_GRIEFING does not exist in 1.21.11; replaced with MOB_GRIEFING.
  - Fixed: scoreboard title no longer uses Adventure Component (uses the String overload of registerNewObjective).
  - Verified against the API jar: Material.MACE and Material.WIND_CHARGE exist; Material.SPEAR does NOT exist
    in 1.21.11, so Spear is not implemented; ChunkGenerator has no abstract methods, so the void generator is valid.
- A jar has NOT been produced. There is no build output.
- Run on a Paper server: NO.
- Any backup, restore, retire, or practice behaviour tested on a server: NO.
- Production-ready: NO.

## Implemented in source (untested)

### Practice and matches
- Setup, lobby spawn, config and messages (jar-bundled defaults fill in missing keys).
- Generated practice world "mangopractice" (void generator). Its name is hard-coded; the plugin never reads
  or writes the Survival world.
- Duel arenas (6) and one FFA arena, generated in code; reset after each match.
- Duels: countdown, timer, win/loss, Elo (ranked), invites, rematches, forfeits, disconnect handling.
- Queues: unranked, and ranked with a widening Elo window. Queue cooldown after leaving practice.
- FFA: kills, deaths, kill streaks, respawn with kit, spawn protection, spawn-zone anti-camping, combat tag on logout.
- Spectators for running duels.
- Parties: create, invite, accept, decline, leave, disband, kick, info, chat, party FFA, party split
  (team match), party vs party (equal size), party GUI. A party duel is a 1v1 /mp duel between members.
- Team match engine: dead players spectate; last team standing wins.
- Anti-abuse: one match at a time; command allow-list during practice; teleport checks; FFA combat tagging;
  friendly-fire blocks in team matches; crafting and item pickup blocked during practice.

### Survival backups and recovery
- Backup is written to disk before any practice item is handed out (plugins/MangoPractice/pending/<uuid>.yml).
  Stored: name, session ID, inventory, armor, offhand, ender chest (when recorded), health, food, saturation,
  XP level and progress, potion effects, location, game mode.
- Item ownership: every kit item is marked with the session ID of its backup. An item is owned only when
  its marker matches that session exactly. Items from the earlier marker format are recognised only for
  backups that have no session ID (created before session markers existed). Any other item is "foreign".
- Overwrite rule: a backup is applied only if nothing foreign is in the inventory, and the ender chest is
  either empty or already identical to the backup. Foreign items are never overwritten or deleted by the
  plugin.
- Transactional apply: a snapshot of the live state is taken first. If the result does not verify, or an
  error occurs, the snapshot is restored and the backup is kept.
- Retirement, not deletion: a verified backup is renamed to consumed-*.yml. No code path deletes a backup.
  The only file removed is the restore journal marker (<uuid>.applying), which is not a backup.
- Journal: a restore writes <uuid>.applying before applying. On join, an interrupted restore is completed
  only if the live state already matches the backup exactly; otherwise it is held for an admin.
- Exit with foreign items: items the player holds at practice exit that do not belong to their session are
  written to aside/aside-*.yml before the backup is restored. Nothing is deleted.
- Corrupt backups: unreadable files are renamed to corrupt-*.yml, never applied, and kept for manual recovery.
- Location: restored teleports only go to a checked location (non-practice world, valid height, free body
  space, solid ground, no hazard blocks). Otherwise the world spawn of a non-practice world is used.

### Admin backup tools
- /mp backups (list), /mp backup status, /mp backup inspect <player> (read-only), /mp backup gui.
- /mp backup restore <player> [confirm]: online, not in practice, confirmed, lock held, verified.
- /mp backup retire <player> [confirm]: records a backup as applied, only if the live state matches exactly.
- Permissions: mangopractice.backup.view (list, status, inspect) and mangopractice.backup.restore
  (restore, retire, and the restore GUI). The restore permission is checked again inside the service, so the
  GUI path cannot bypass it.
- Confirmation: a request is tied to the sender and expires after 60 seconds. Both the command and the GUI
  use it.
- Per-player restore lock: a second restore for the same player is refused while one is running.
- Action log: plugins/MangoPractice/logs/backup-actions.log records inspections, restore requests,
  refusals, and results.
- Admin panel on the main menu (permission-gated): backup manager, reload, backup status.

### Statistics, leaderboards, scoreboards
- SQLite statistics (wins, losses, kills, deaths, streaks, Elo, matches, playtime) with background writes.
- /mp top <wins|kills|elo|streak> and a Statistics menu. Per-mode statistics and per-mode leaderboards are NOT implemented.
- Scoreboards for lobby, unranked and ranked queue, unranked and ranked duel, FFA, and spectator. Text is in
  messages.yml. Team match scoreboards are NOT implemented.

## Not implemented
- 34 of the 37 requested game modes. Only Sword, Classic, and Mace exist.
- Dedicated arenas per mode (only the generic duel and FFA arenas).
- Spear: not implemented. Material.SPEAR does not exist in the Paper 1.21.11 API (verified).
- Daily rewards, cosmetics, custom duels, tournaments.
- Discord bot and account linking.
- Full admin GUI: kit editor, arena manager, mode manager, match manager, settings. Only backup tools and reload exist.
- Bot, Discord, and Minecraft-side tournament announcements.
- Cleanup of consumed-*.yml and aside-*.yml. They are kept indefinitely and need manual pruning.
- Per-mode statistics and leaderboards; team match statistics.

## Known risks and limits (unresolved)
1. Marker and item serialization: persistent-data markers and ItemStack/PotionEffect YAML serialization are
   assumed to round-trip on Paper 1.21.11. If they do not, backups are held (the safe failure), not lost.
2. Equality checks: verification compares items with equals(). If Paper normalises an item after
   restore, a correct restore is reported as failed and the backup is kept (safe failure, needs admin action).
3. Non-atomic apply: the transactional rollback runs in the same thread. If the server crashes between
   applying and the journal being cleared, the next join compares the live state with the backup. Partial
   states are held for an admin, not completed automatically.
4. Potion effects are verified by count, not by type, amplifier, or duration.
5. Ender chest: practice cannot open ender chests in the arenas (no chest blocks exist there), but this has
   not been tested. If a player's ender chest is changed while in practice, the backup is held, not applied.
6. Offline players: restore and retire refuse them. Name lookup covers only online players and stored backup
   names. UUIDs always work. There are no remote UUID lookups.
7. Teleport safety checks block types and bounds, not every hazard (for example, mobs or unloaded chunks).
8. The practice world name is fixed. A server that already has a non-practice world with that name will have
   it used as the practice world. Rename your Survival world if it is named "mangopractice".
9. Lobby location: if an admin sets the practice lobby inside the Survival world, practice players return
   there. That is the admin's choice, not a fault, but practice and Survival then share a location.
10. Old-format backups created before session markers use legacy item detection. This has not been tested.
11. Scoreboard calls were checked against the API signatures; behaviour on a server is untested.

## Test plan (not yet executed)
1. Build with `./gradlew build` on JDK 21. Fix any compile errors.
2. Start a Paper 1.21.11 test server with the jar and an existing survival world. Confirm the survival world is unchanged.
3. Enter a duel. Confirm backup file created; kit items carry the session marker; restart the server mid-duel;
   rejoin and confirm the inventory, armor, offhand, XP, effects, health, hunger, and game mode are restored
   and the backup is renamed to consumed-*.yml.
4. Place a Survival item in the inventory during practice; confirm it moves to aside/ at exit and is not deleted.
5. Run /mp backup restore for a held backup with and without Survival items; confirm refusal, confirmation,
   verification, rollback on failure, and the log.
6. Confirm /mp backup retire refuses when the live state does not match.
7. Confirm the GUI confirmation expires after 60 seconds, and that a non-permitted admin cannot restore.
8. Corrupt a pending file by hand; confirm it is renamed to corrupt-*.yml on join and never applied.
