# Living Villagers

Every Minecraft villager gets a persona, a family and a memory, automatically. No setup.

> **Live site:** https://persona-to-npcs.vercel.app · API health: https://persona-to-npcs.vercel.app/api/health

## Status

- **M1 (done):** automatic traits, family tracking from real breeding events, the relative-breeding block, zombie infection/curing that keeps identity, deaths, bell-based neighbours. Works with no AI and no web API.
- **M2 (done):** reactions and memory. Rules in the plugin decide instantly; the API (Next.js on Vercel) writes the line with OpenRouter, with template fallback.
- **M3 (done):** witnesses and gossip. Villagers who see a player hurt, kill, cure, defend or gift remember it and tell family and neighbours; stories weaken with each retelling and with time, never go more than `maxHops` from the witness, and wandering traders carry them between villages. Reputation (per villager + village + world, fading with distance and time) now drives reactions, and the AI line may mention only deeds the villager saw or heard.
- M4–M5: names/backstories and web pages, release.

## Web API (Next.js on Vercel)

`POST /api/react` (rules decide, the AI only writes the line) · `GET /api/health`.

AI key (optional; without one, villagers speak safe template lines):

| Variable | Where |
|---|---|
| `OPENROUTER_API_KEY` | Vercel → Project → Settings → Environment Variables (Production + Preview), and `.env.local` for local dev |
| `OPENROUTER_MODEL` (optional) | same; default is the best free NVIDIA Nemotron OpenRouter serves (`nvidia/nemotron-3.5-lightning:free` today) |

`GROQ_API_KEY` / `GROQ_MODEL` also work if no OpenRouter key is set. See `.env.example`.
After changing a variable on Vercel, redeploy. The Minecraft plugin never holds a key.

```
npm install
npm test && npm run build
npm run dev
```

## Plugin (Paper 1.21.4, Java 21)

```
cd plugin
gradle test build        # jar: plugin/build/libs/LivingVillagers-<version>.jar
```

Drop the jar into `plugins/`. World rules live in `plugins/LivingVillagers/config.yml`.

Commands (op): `/lv info`, `/lv family`, `/lv memory`, `/lv gossip` (what it knows) and `/lv rep`
(what it thinks of you) — look at a villager; `/lv stats`, `/lv check`, `/lv ping`, `/lv testapi`,
`/lv save`, `/lv reload`, `/lv selftest` (runs the real listeners on a throwaway family at spawn).

Where data lives:
- each villager's own record (traits, family links) in its PersistentDataContainer;
- the cross-villager registry in `<world>/livingvillagers/family.json`, so it travels with the world.
  If the file is lost, living villagers rebuild it from their own data;
- what each villager saw or heard, and players' witnessed deeds, in `<world>/livingvillagers/gossip.json`.
