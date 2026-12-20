Soulblade - Fabric, Minecraft 1.21.11, Java 21

Energy belongs to the PLAYER. Kill things (with anything) to fill it; it also
trickles in over time. The Soulreaver Greatsword spends it (right click).

GET THE JAR (pick one)

A) GitHub, no installs:
   1. Make a new GitHub repo and upload everything in this folder (keep the .github folder).
   2. Open the repo's Actions tab, wait for the "build" run to finish.
   3. Open the run, download "Artifacts", and unzip it. soulblade-1.0.0.jar is the mod.
      (ignore the -sources jar)

B) Locally:
   1. Install JDK 21.
   2. Run   ./gradlew build     (Windows: gradlew.bat build)
   3. The jar is build/libs/soulblade-1.0.0.jar

INSTALL
   Put the jar in .minecraft/mods with Fabric Loader 0.20.1+ and Fabric API for 1.21.11.

TEST
   ./gradlew runClient
   /give @s soulblade:soul_greatsword
   Tweak numbers in src/main/java/com/soulblade/EnergyRules.java
