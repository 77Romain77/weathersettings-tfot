# Weather Settings TFOT

Original Forge 1.20.1 server-only weather controller for The Fortress of Thieves.
Version: **1.0.1**. Intended for Forge/Mohist. Clients do not install this mod.
No Cupboard dependency. This is a replacement, not a patch of the previous
Weather Settings mod.

## Installation

1. Stop the server and back up your existing config.
2. Remove `weathersettings-1.20.1-2.1.jar` (do not run both weather controllers).
3. Put the newly built `weathersettings-tfot-1.20.1-1.0.1.jar` in the server's
   `mods` directory. No change to clients is required.
4. Copy [config/weathersettings-tfot.json](config/weathersettings-tfot.json)
   to the server's `config` directory, or start the server once to generate the
   identical default file.
5. For Particle Rain, turn off its `Preserve dimension weather` workaround when
   testing this server controller. Keep biome/dimension visual and sound exclusions
   as desired. Other weather mods and per-player weather plugins should not override
   the same destinations.

## Default dimensions

| Dimension | Mode |
|---|---|
| `minecraft:overworld` | Weather source |
| `thefortressofthievesnew:equipage_islands` | Synchronized |
| `thefortressofthievesnew:quest_world` | Synchronized |
| `thefortressofthievesnew:zone_test` | Synchronized |
| `thefortressofthievesnew:spawn_tuto` | Forced clear |
| `thefortressofthievesnew:monde_des_morts` | Forced clear |
| `minecraft:the_nether`, `minecraft:the_end` | Forced clear if loaded |

Edit the ID lists to choose worlds; unlisted worlds remain unmanaged. Use
`"*"` in synchronizedDimensions to synchronize all other dimensions. CLEAR wins
over SYNC, and the source cannot be listed in CLEAR. Use exact dimension IDs,
not biome IDs. Each target copies the actual source rain and thunder intensity;
it does not run an independent weather timer. Destination game logic sees that
weather on the following server tick at the latest.

## Automatic events

Default config preserves TFOT's existing weights and durations (seconds):

| Event | Weight | Active | Clear after |
|---|---:|---:|---:|
| rain | 50 | 480 | 7200 |
| thunder | 35 | 480 | 7200 |
| calm_sea | 15 | 900 | 1800 |

Each duration is randomized between 75% and 125%. Only the source gets the
weather scheduling commands. Built-in rain/thunder/clear are applied directly
to that world using actual seconds converted to game ticks. Other commands run
once from the source with the selected duration in seconds appended, preserving
the configured OceanPhysics command convention. The server must already provide
that custom command. The scheduler uses elapsed real time, like the previous mod.

The scheduler takes control of the source's `doWeatherCycle` gamerule when
enabled. On restart/reload it preserves the current source weather and initializes
a new randomized deadline (does not persist the previous deadline). If the source
is clear, the first event starts after a randomized clear period. Manual vanilla
weather commands in the source are respected until the next scheduled transition.
If `enableWeatherSchedule` is false, this mod still synchronizes dimensions and
weather packets; the scheduler no longer changes weather automatically. The gamerule
may remain false from a previous installation: enable it manually if vanilla
random weather is wanted. Sleeping does not skip scheduled weather by default.

## Commands

Vanilla `/weather clear`, `/weather rain` and `/weather thunder` work from the
source and from any synchronized dimension. The actual vanilla command handler
targets the configured source in SYNC worlds, including when invoked through
`/minecraft:weather` or `/execute in ... run weather`. Permissions, optional
durations, and the automatic schedule are unchanged. Commands directly targeting
a CLEAR world are rejected without changing shared weather; UNMANAGED worlds
retain vanilla behavior. If a Bukkit plugin replaces `/weather`, use the
namespaced vanilla command `/minecraft:weather` instead.

- `/tfotweather status`: report modes, actual rain/thunder strengths, flags and
  scheduler phase/remaining time.
- `/tfotweather resync`: send current full weather to all managed players.
- `/tfotweather reload`: reload the config (permission 4); the current weather is
  retained, but the scheduler deadline is recreated. Invalid configurations are
  rejected without replacing the active controller.

The server sends the standard Minecraft weather packets at login, respawn and
dimension changes (and once more two server ticks later), including when a
Bukkit teleport bypasses Forge's dimension-change event. During stable weather
there is no continuous packet refresh. A server tick checks world state and player
presence; managed worlds send updates only when intensities change.

## Test on a staging server

- Check `/tfotweather status` for dimension classification.
- In the Overworld, use `/minecraft:weather rain`; wait until rain is visible.
- Visit the synchronized worlds, then spawn_tuto and monde_des_morts, then return.
- Disconnect/reconnect while it rains; the correct weather must be visible.
- Use `/weather clear`, `/weather rain`, and `/weather thunder` from each SYNC
  world and verify the source and all destinations follow. Confirm CLEAR worlds
  reject these commands without affecting the source, and test `/minecraft:weather`
  and `/execute in ... run minecraft:weather` as well. Try with a vanilla Forge
  client without Particle Rain.
- Verify that the OceanPhysics event still works when selected. The custom
  command's own behavior is outside this controller.
- Verify the custom dimension IDs when running on Mohist. The Forge build and
  automated configuration/scheduler tests do not substitute for a Mohist runtime test.

## Build

Java 25 for Gradle, Java 17 target bytecode, Forge 47.4.29.

```sh
./gradlew build --no-daemon --no-configuration-cache
```

GitHub Actions runs the build and uploads the reobfuscated JAR.
