# AgriFinder checkpoint: M0 blocked, M1 partial (2026-12-30)

## Milestone 0: BLOCKED by the environment (not a code result)
- Sandbox: OpenJDK 21.0.13 (no javac launcher, no JDK 17), no network, no Gradle, no Forge/Minecraft jars.
- `./gradlew --no-daemon compileJava` -> exit 1
  `java.net.UnknownHostException: services.gradle.org` while downloading gradle-8.8-bin.zip.
  Gradle never started, so there are NO Gradle or Forge compiler results.
- `javac --release 17` (run as `java -m jdk.compiler/com.sun.tools.javac.Main`) -> exit 2,
  `release version 17 not supported`.
- Same with `-source 17 -target 17 -Xmaxerrs 9999` on all sources -> exit 1, 617 errors, 1 warning:
  427 cannot find symbol, 176 package does not exist, 13 does not override, 1 invalid method reference.
  After the M1 edits: exit 1, 438 / 177 / 13 / 1.
  These are consistent with the missing Forge/Minecraft classpath. The files parse, but
  this run cannot confirm or rule out API type errors.

## Milestone 1: fixes made by code reading, NOT compiled (see M1-changes.patch)
1. net/Network.java: `ctx` -> `ctx.get()` (Forge 47 passes Supplier<NetworkEvent.Context>). Expected compile error.
2. net/ServerHandlers.java: `Blocks.GLOW_BERRIES` -> CAVE_VINES, CAVE_VINES_PLANT. Expected compile error.
3. net/ServerHandlers.java: findNearestMapStructure given a HolderSet of the structure instead of a TagKey. Expected compile error.
4. AgriFinderMod.java: removed `EVENT_BUS.register(this)` (no @SubscribeEvent methods; expected load crash).
5. AgriFinderMod.java: added the missing creative tab.

Client files: unchanged. Resources: unchanged; JSON files parse, PNGs are 32x32 and 128x128.
Added: .github/workflows/build.yml (never run).
Not verified: compile, reobf, JAR, boot, item/G key opening the screen, anything in game.

## Found by reading, for Milestone 2 onward (NOT fixed)
- Nearby scan: the 1,000,000-block budget is spent from the far corner of the area, column by
  column, so at range 64 and above it can run out before reaching the player. Scan outward instead.
  Sources and teleport-nearby use the same scan.
- Biome teleport always reports found=false.
- Chest/archaeology source teleport treats a loot-table id as a structure id.
- Cancel is acknowledgement only; structure distance/direction are always unknown.
- Gold-ingot hard-coded entries are inaccurate; villager trades are a stub.

## To build
JDK 17 and internet needed. From this folder:
- Windows: `java -Dorg.gradle.appname=gradlew -classpath gradle\wrapper\gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain --no-daemon -Dorg.gradle.jvmargs=-Xmx3G build`
  (there is no gradlew.bat in the package)
- Linux/macOS: `bash gradlew --no-daemon -Dorg.gradle.jvmargs=-Xmx3G build`
- GitHub: put this folder's contents at the repository root and run the "build" workflow.
