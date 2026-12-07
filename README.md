# GTNH-Export

Server mod for GT New Horizons 2.8.4 and 2.9.0 (Minecraft 1.7.10). It writes everything the running server knows about recipes into files, so that tools outside the game can work with it: crafting and furnace recipes, all GregTech recipe maps, machines, materials, blocks and the Ore Dictionary.

Players do not need the mod. It adds no blocks or items and reads GregTech by reflection, so it also starts without it.

## Commands

For operators and the server console:

| Command | What it does |
|---|---|
| `/gtnhexport start` | full export |
| `/gtnhexport start probe` | trial run with the first 1,000 steps of each section |
| `/gtnhexport status` | progress, or the result of the last run |
| `/gtnhexport abbrechen` | cancel |
| `/gtnhexport speichermarke` | save the world and write down the exact time, for tools that read the world files |

## How it behaves on a live server

- It works in small steps with 10 ms per tick, writing happens in its own thread. Players can keep playing.
- A run that gets too slow, too long or too big stops by itself. The limits are in `config/gtnhexport.cfg`.
- Each section becomes one `.jsonl.gz` file, one entry per line. `meta.json` holds versions and checksums of mods and config. `fertig.json` is written last: a folder without it is not a valid export.
- What could not be exported is listed in `nicht_unterstuetzt.jsonl.gz` instead of being dropped silently.

## Build

Needs JDK 25.

```bash
./gradlew build
```

The jar is in `build/libs/`, take the one without `-dev` or `-sources`. Code comments and messages are in German.
