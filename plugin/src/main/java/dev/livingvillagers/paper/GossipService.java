package dev.livingvillagers.paper;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.livingvillagers.core.Deed;
import dev.livingvillagers.core.FamilyRecord;
import dev.livingvillagers.core.GossipCodec;
import dev.livingvillagers.core.GossipNetwork;
import dev.livingvillagers.core.GossipRules;
import dev.livingvillagers.core.Rumor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.entity.WanderingTrader;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Witnesses and gossip in the live world. A deed is only ever known by villagers who saw it
 * (within witnessRange, with line of sight) or who later heard it from someone along family
 * and neighbour links, or from a wandering trader. Main thread only.
 */
final class GossipService {
    private final LivingVillagersPlugin p;
    private final FamilyStore store;
    GossipNetwork network;
    private final Random rng = new Random();
    private final Map<String, Long> lastExchange = new HashMap<>();
    int witnessed, deeds, told, traded;

    GossipService(LivingVillagersPlugin p, FamilyStore store) {
        this.p = p;
        this.store = store;
        GossipNetwork n;
        try {
            n = GossipCodec.read(store.readRaw());
        } catch (Exception e) {
            store.moveAside(e);
            n = new GossipNetwork();
        }
        network = n;
    }

    GossipRules rules() {
        return p.rules.gossip;
    }

    String file() {
        return store.file().toString();
    }

    /**
     * A player did something in front of villagers. Every villager close enough with a clear
     * view of the player (or of the victim) remembers it. Returns how many saw it.
     */
    int witness(Player pl, Deed deed, LivingEntity subject, Location where) {
        if (!p.rules.gossipEnabled) return 0;
        long now = System.currentTimeMillis();
        String subjectId = subject != null && LivingVillagersPlugin.isVillagerLike(subject) ? p.ensure(subject).id : "";
        double r = p.rules.witnessRange;
        int n = 0;
        for (Entity e : where.getWorld().getNearbyEntities(where, r, r, r, x -> x instanceof Villager)) {
            Villager v = (Villager) e;
            if (!v.isValid() || v.isDead() || e.equals(subject) && deed == Deed.KILLED_VILLAGER) continue;
            if (e.getLocation().distanceSquared(where) > r * r) continue;
            boolean sees = e.equals(subject) || v.hasLineOfSight(pl) || (subject != null && subject.isValid() && v.hasLineOfSight(subject));
            if (!sees) continue;
            FamilyRecord rec = p.ensure(v);
            if (rec.state != FamilyRecord.State.ALIVE) continue;
            if (network.witness(rec.id, pl.getUniqueId(), deed, subjectId, now, rules())) n++;
        }
        if (n > 0) {
            network.recordDeed(pl.getUniqueId(), deed, where.getWorld().getName(), where.getX(), where.getZ(), now);
            witnessed += n;
            deeds++;
            if (p.rules.debug) p.getLogger().info("Deed " + deed.id() + " seen by " + n + " villager(s)");
        }
        return n;
    }

    /** One gossip round: villagers talk to family and neighbours; traders swap stories. */
    void tick() {
        if (!p.rules.gossipEnabled) return;
        long now = System.currentTimeMillis();
        // The dead keep no stories.
        for (String holder : new ArrayList<>(network.allKnowledge().keySet())) {
            FamilyRecord r = p.graph.get(holder);
            if (r != null && r.state == FamilyRecord.State.DEAD) network.forget(holder);
        }
        told += network.tick(p.graph, rules(), now, rng);
        if (p.rules.tradersCarryGossip) tradersMeet(now);
    }

    private void tradersMeet(long now) {
        for (World w : Bukkit.getWorlds()) {
            for (WanderingTrader t : w.getEntitiesByClass(WanderingTrader.class)) {
                for (Entity e : t.getNearbyEntities(10, 6, 10)) {
                    if (!(e instanceof Villager v) || !v.isValid()) continue;
                    FamilyRecord rec = p.ensure(v);
                    if (rec.state != FamilyRecord.State.ALIVE) continue;
                    String k = t.getUniqueId() + ":" + rec.id;
                    Long last = lastExchange.get(k);
                    if (last != null && now - last < 5 * 60_000L) continue;
                    lastExchange.put(k, now);
                    traded += network.exchangeWithTrader(t.getUniqueId(), rec.id, rules(), now);
                }
            }
        }
        if (lastExchange.size() > 5000) lastExchange.clear();
    }

    /** The reputation this villager acts on: what it knows, what its village thinks, and the world's view. */
    int reputation(FamilyRecord rec, LivingEntity at, UUID player) {
        if (!p.rules.gossipEnabled) return 0;
        Location l = at.getLocation();
        return network.reputation(rec.id, rec.village, player, p.graph, l.getWorld().getName(), l.getX(), l.getZ(),
                System.currentTimeMillis(), rules());
    }

    /** The strongest few things this villager knows about the player, for the line writer. */
    List<Rumor> about(FamilyRecord rec, UUID player) {
        return network.aboutPlayer(rec.id, player, System.currentTimeMillis(), rules(), 5);
    }

    static JsonArray knowledgeJson(List<Rumor> rumors) {
        JsonArray a = new JsonArray();
        for (Rumor r : rumors) {
            JsonObject o = new JsonObject();
            o.addProperty("deed", r.deed().id());
            o.addProperty("how", r.saw() ? "saw" : "heard");
            o.addProperty("hops", r.hops());
            a.add(o);
        }
        return a;
    }

    void saveAsync() {
        network.prune(System.currentTimeMillis(), rules());
        String json = GossipCodec.write(network);
        Bukkit.getScheduler().runTaskAsynchronously(p, () -> store.write(json));
    }

    void saveNow() {
        store.write(GossipCodec.write(network));
    }

    String stats() {
        Map<String, Integer> s = network.stats();
        return s.get("stories") + " stories held by " + s.get("holders") + " (" + s.get("traders") + " traders), "
                + s.get("players") + " players with deeds; since start " + deeds + " deeds, " + witnessed
                + " witnesses, " + told + " retellings, " + traded + " via traders";
    }
}
