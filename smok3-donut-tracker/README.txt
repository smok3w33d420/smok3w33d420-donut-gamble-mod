Smok3 Donut Tracker - made by smok3
Client-side Fabric mod for Minecraft 26.3 (Java 25).

EASIEST WAY TO GET THE JAR (no installs)
1. Make a free GitHub account, create a new repository, upload everything in this folder
   (including the hidden .github folder).
2. Open the Actions tab -> "build" -> wait for the green check.
3. Download the "smok3-donut-tracker-jar" artifact, unzip it, and use the jar that does NOT end in -sources.
4. Put that jar in .minecraft/mods with Fabric Loader + Fabric API for 26.3.

BUILD LOCALLY INSTEAD
1. Install JDK 25 and Gradle (current).
2. In this folder run:  gradle build  (needs Gradle 9.6.0; IntelliJ downloads it for you)
3. Jar is in build/libs/

USE (in game)
/smok help
/smok ah log <item> <price>      /smok ah avg <item>     /smok ah list
/smok ah flip <buy> <sell> [fee%]
/smok bet win|lose <amount>      /smok bet stats         /smok bet reset
GAMBLE TRACKER (you run the coinflip/bets)
/smok gamble bet <player> <amount> [mult]   then click [WIN x2] or [LOSS]
WIN shows a [PAY ...] button that fills your chat box with e.g. /pay Steve 200m - you press Enter.
/smok gamble list | stats | mult <n> | reset
/smok gamble auto on|off      auto-log chat lines like "Steve paid you $100m" as a pending bet (read-only, sends nothing)
/smok gamble payfmt full|short  pay button uses 200m style (default) or full digits

Amounts accept k / m / b (1.5m, 250k, 2b).

It only records numbers you type and does the math. It does not automate buying, selling or betting.
