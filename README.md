# Living Villagers

Every Minecraft villager gets a persona, a family and a memory, automatically. No setup.

> Live site: _coming in M2_

## Status

- **M1 (done):** automatic traits, family tracking from real breeding events, the relative-breeding block, zombie infection/curing that keeps identity, deaths, bell-based neighbours. Works with no AI and no web API.
- M2–M5: reactions and memory, gossip, names/backstories, web pages, release.

## Plugin (Paper 1.21.4, Java 21)

```
cd plugin
gradle test build        # jar: plugin/build/libs/LivingVillagers-<version>.jar
```

Drop the jar into `plugins/`. World rules live in `plugins/LivingVillagers/config.yml`.

Commands (op): `/lv info` and `/lv family` (look at a villager), `/lv stats`, `/lv check`,
`/lv save`, `/lv reload`, `/lv selftest` (runs the real listeners on a throwaway family at spawn).

Where data lives:
- each villager's own record (traits, family links) in its PersistentDataContainer;
- the cross-villager registry in `<world>/livingvillagers/family.json`, so it travels with the world.
  If the file is lost, living villagers rebuild it from their own data.
