# Building MangoPractice.jar

This ZIP does NOT include the Gradle wrapper (gradlew). Use a locally installed Gradle instead.

## Requirements
- JDK 21 (check with: java -version)
- Gradle 8.x installed (check with: gradle -v). Download: https://gradle.org/install/
- Internet access for the first build (Gradle downloads the Paper API and sqlite-jdbc)

## Build
1. Extract the ZIP and open a terminal inside the `MangoPractice` folder (the one containing build.gradle).
2. Run:
       gradle build
3. The jar is written to `build/libs/MangoPractice.jar`.
4. If the build fails, copy the full error output and send it back.

## Installing on Paper 1.21.11
1. Stop the server.
2. Copy MangoPractice.jar into the server's `plugins/` folder.
   Do NOT copy the .zip or the source files there. Only the compiled .jar works.
3. Start the server. Config files appear in `plugins/MangoPractice/`.
4. Run `/mp setup`, stand in the lobby, and run `/mp setspawn`.

The practice arenas are generated automatically on the separate `mangopractice` world.
Your Survival world is not read or changed by the plugin.
