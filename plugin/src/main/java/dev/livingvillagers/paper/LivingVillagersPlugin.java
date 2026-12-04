package dev.livingvillagers.paper;

import dev.livingvillagers.core.FamilyCodec;
import dev.livingvillagers.core.FamilyGraph;
import dev.livingvillagers.core.FamilyRecord;
import dev.livingvillagers.core.Traits;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Villager;
import org.bukkit.entity.ZombieVillager;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Living Villagers: every villager gets traits, a family and (later) a memory, automatically.
 * All world state lives in villagers' PersistentDataContainers plus a registry file in the
 * world folder. Nothing here blocks the main thread or needs the web API.
 */
public final class LivingVillagersPlugin extends JavaPlugin {
    WorldRules rules;
    ReactionService reactions;
    GossipService gossip;
    FamilyGraph graph;
    VillagerData data;
    private FamilyStore store;

    /** Babies announced by EntityBreedEvent, waiting for their spawn (child entity UUID -> birth). */
    final Map<UUID, Birth> pendingBirths = new HashMap<>();
    /** Entity UUIDs that just turned into another entity; their death events are ignored. */
    final Set<UUID> transformedAway = new LinkedHashSet<>();

    // Counters since start, for /lv stats.
    int founders, births, restored, deaths;
    final Map<String, Integer> blocked = new TreeMap<>();

    record Birth(String parentA, String parentB, Traits traits) { }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        rules = new WorldRules(getConfig(), getLogger());
        data = new VillagerData(this);
        World main = Bukkit.getWorlds().get(0);
        store = new FamilyStore(main.getWorldFolder().toPath(), getLogger());
        graph = store.load();
        getLogger().info("Loaded " + graph.size() + " villager records from " + store.file());

        gossip = new GossipService(this, new FamilyStore(main.getWorldFolder().toPath(), "gossip", getLogger()));
        reactions = new ReactionService(this);
        getServer().getPluginManager().registerEvents(new LifecycleListener(this), this);
        getServer().getPluginManager().registerEvents(new ReactionListener(this, reactions), this);
        getServer().getPluginManager().registerEvents(new GossipListener(this), this);
        LvCommand cmd = new LvCommand(this);
        PluginCommand pc = getCommand("lv");
        if (pc != null) {
            pc.setExecutor(cmd);
            pc.setTabCompleter(cmd);
        }

        // Villagers already loaded (existing worlds, /reload) get their persona now.
        int seen = 0;
        for (World w : Bukkit.getWorlds()) {
            for (Entity e : w.getEntities()) {
                if (isVillagerLike(e)) {
                    ensure((LivingEntity) e);
                    seen++;
                }
            }
        }
        getLogger().info("Ready: " + seen + " loaded villagers have personas (" + founders + " new). AI lines: "
                + (rules.aiEnabled ? rules.apiUrl : "off (template lines)"));
        scheduleTasks();
    }

    private void scheduleTasks() {
        Bukkit.getScheduler().cancelTasks(this);
        long scan = rules.villageScanSeconds * 20L;
        Bukkit.getScheduler().runTaskTimer(this, this::scanVillages, 100L, scan);
        long save = rules.saveSeconds * 20L;
        Bukkit.getScheduler().runTaskTimer(this, this::saveAsync, save, save);
        long talk = rules.gossipIntervalSeconds * 20L;
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            try {
                gossip.tick();
            } catch (Exception ex) {
                getLogger().warning("Gossip round skipped: " + ex);
            }
        }, talk, talk);
    }

    void reloadRules() {
        reloadConfig();
        rules = new WorldRules(getConfig(), getLogger());
        scheduleTasks();
    }

    @Override
    public void onDisable() {
        if (graph != null && store != null) store.write(FamilyCodec.write(graph));
        if (gossip != null) gossip.saveNow();
    }

    /** Snapshot on the main thread, write the file off-thread. */
    void saveAsync() {
        String json = FamilyCodec.write(graph);
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> store.write(json));
        gossip.saveAsync();
    }

    String storeFile() {
        return store.file().toString();
    }

    static boolean isVillagerLike(Entity e) {
        return e instanceof Villager || e instanceof ZombieVillager;
    }

    /**
     * The one place a villager gets its identity. Order: already known → a baby we were told
     * about → its own saved record (registry lost) → a brand-new founder with UUID-seeded traits.
     */
    FamilyRecord ensure(LivingEntity e) {
        UUID uuid = e.getUniqueId();
        long now = System.currentTimeMillis();
        FamilyRecord r = graph.byEntity(uuid);
        if (r != null) {
            if (data.id(e) == null) data.write(e, r);
            return r;
        }

        Birth b = pendingBirths.remove(uuid);
        if (b != null && graph.get(b.parentA()) != null && graph.get(b.parentB()) != null) {
            FamilyRecord a = graph.get(b.parentA()), p = graph.get(b.parentB());
            String oldA = a.partner, oldB = p.partner;
            r = graph.registerBirth(uuid, a.id, p.id, b.traits(), now);
            data.write(e, r);
            sync(a);
            sync(p);
            if (oldA != null) sync(graph.get(oldA));
            if (oldB != null) sync(graph.get(oldB));
            births++;
            getLogger().info("Birth: " + LvCommand.shortId(r.id) + " (gen " + r.generation + ") to "
                    + LvCommand.shortId(a.id) + " + " + LvCommand.shortId(p.id));
            return r;
        }

        FamilyRecord own = data.read(e);
        if (own != null) {
            FamilyRecord known = graph.get(own.id);
            if (known == null) {
                r = graph.adopt(own);
                if (!own.entity.equals(uuid)) graph.transform(own.id, uuid, stateOf(e));
                data.write(e, r);
                restored++;
                return r;
            }
            Entity holder = Bukkit.getEntity(known.entity);
            if (holder == null || !holder.isValid()) {
                // Same villager under a new UUID we missed (e.g. converted while we were off).
                graph.transform(known.id, uuid, stateOf(e));
                data.write(e, known);
                return known;
            }
            // Otherwise it's a copy of another villager: treat as a new person below.
        }

        r = graph.ensureFounder(uuid, Traits.rollFor(uuid), now);
        r.state = stateOf(e);
        data.write(e, r);
        founders++;
        if (rules.debug) getLogger().info("New villager " + LvCommand.shortId(r.id) + " " + r.traits);
        return r;
    }

    static FamilyRecord.State stateOf(Entity e) {
        return e instanceof ZombieVillager ? FamilyRecord.State.ZOMBIE : FamilyRecord.State.ALIVE;
    }

    /** Copy a record onto its entity, if that entity is loaded. */
    void sync(FamilyRecord r) {
        if (r == null) return;
        Entity e = Bukkit.getEntity(r.entity);
        if (e != null && e.isValid()) data.write(e, r);
    }

    /** Villagers that share a bell are neighbours. Reads vanilla's MEETING_POINT memory. */
    void scanVillages() {
        for (World w : Bukkit.getWorlds()) {
            for (Villager v : w.getEntitiesByClass(Villager.class)) {
                FamilyRecord r = ensure(v);
                org.bukkit.Location bell = v.getMemory(org.bukkit.entity.memory.MemoryKey.MEETING_POINT);
                String key = bell == null || bell.getWorld() == null ? null
                        : bell.getWorld().getName() + ":" + bell.getBlockX() + ":" + bell.getBlockY() + ":" + bell.getBlockZ();
                if (key != null && !key.equals(r.village)) {
                    graph.setVillage(r.id, key);
                    data.write(v, r);
                }
            }
        }
    }

    void countBlocked(String reason) {
        blocked.merge(reason, 1, Integer::sum);
    }
}
