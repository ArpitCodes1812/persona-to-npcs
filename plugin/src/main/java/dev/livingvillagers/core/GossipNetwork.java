package dev.livingvillagers.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Who knows what about which player, and how it spreads. Pure Java, so it is tested without a
 * server. Stories start only with a real witness, travel only along family and neighbour
 * links (or with a wandering trader), weaken with every retelling and with time, and never go
 * further than {@link GossipRules#maxHops()} from the witness.
 *
 * Not thread-safe: the plugin only touches it on the main thread.
 */
public final class GossipNetwork {
    /** Knowledge per holder: a villager id, or "trader:&lt;uuid&gt;" for a wandering trader. */
    private final Map<String, List<Rumor>> known = new LinkedHashMap<>();
    /** Every witnessed deed per player, for world-wide reputation. */
    private final Map<UUID, List<WorldDeed>> deeds = new LinkedHashMap<>();

    public record WorldDeed(Deed deed, String world, double x, double z, long at) { }

    public static String traderId(UUID trader) {
        return "trader:" + trader;
    }

    public List<Rumor> knowledge(String holder) {
        return Collections.unmodifiableList(known.getOrDefault(holder, List.of()));
    }

    public Map<String, List<Rumor>> allKnowledge() {
        return Collections.unmodifiableMap(known);
    }

    public Map<UUID, List<WorldDeed>> allDeeds() {
        return Collections.unmodifiableMap(deeds);
    }

    // ---- learning ------------------------------------------------------------------------

    /** A villager saw it happen: full strength, zero retellings. */
    public boolean witness(String holder, UUID player, Deed deed, String subject, long now, GossipRules rules) {
        return hear(holder, new Rumor(player, deed, subject == null ? "" : subject, now, 100, 0, now), now, rules);
    }

    /** Record a deed for world-wide reputation (once per deed, wherever it happened). */
    public void recordDeed(UUID player, Deed deed, String world, double x, double z, long now) {
        List<WorldDeed> list = deeds.computeIfAbsent(player, k -> new ArrayList<>());
        list.add(new WorldDeed(deed, world, x, z, now));
        if (list.size() > 64) list.remove(0);
    }

    /**
     * Take in a story. Ignored if it has travelled too far, has faded below the minimum, or the
     * holder already knows it at least as well.
     */
    public boolean hear(String holder, Rumor r, long now, GossipRules rules) {
        if (r.hops() > rules.maxHops()) return false;
        if (r.strengthAt(now, rules.halfLifeHours()) < rules.minStrength()) return false;
        List<Rumor> list = known.computeIfAbsent(holder, k -> new ArrayList<>());
        String key = r.key();
        for (int i = 0; i < list.size(); i++) {
            Rumor old = list.get(i);
            if (!old.key().equals(key)) continue;
            if (old.strengthAt(now, rules.halfLifeHours()) >= r.strengthAt(now, rules.halfLifeHours())) return false;
            list.set(i, r);
            return true;
        }
        list.add(r);
        if (list.size() > rules.maxRumors()) {
            list.sort(Comparator.comparingDouble(x -> -x.strengthAt(now, rules.halfLifeHours())));
            list.subList(rules.maxRumors(), list.size()).clear();
        }
        return true;
    }

    // ---- spreading -----------------------------------------------------------------------

    /** Living relatives and neighbours: the people a villager talks to. */
    public static List<String> contacts(FamilyGraph g, String id) {
        FamilyRecord r = g.get(id);
        if (r == null) return List.of();
        Set<String> out = new LinkedHashSet<>(r.parents());
        out.addAll(r.children);
        if (r.partner != null) out.add(r.partner);
        g.siblings(id).forEach(s -> out.add(s.id));
        g.neighbours(id).forEach(n -> out.add(n.id));
        out.remove(id);
        out.removeIf(x -> {
            FamilyRecord o = g.get(x);
            return o == null || o.state != FamilyRecord.State.ALIVE;
        });
        return new ArrayList<>(out);
    }

    /**
     * One round of gossip. Each living villager tells its strongest stories to a few of its
     * contacts. Stories heard this round are only passed on next round, so the speed is
     * exactly one hop per tick. Returns how many stories changed hands.
     */
    public int tick(FamilyGraph g, GossipRules rules, long now, Random rng) {
        prune(now, rules);
        Map<String, List<Rumor>> snapshot = new LinkedHashMap<>();
        known.forEach((k, v) -> snapshot.put(k, List.copyOf(v)));
        int told = 0;
        for (Map.Entry<String, List<Rumor>> e : snapshot.entrySet()) {
            String teller = e.getKey();
            FamilyRecord tr = g.get(teller);
            if (tr == null || tr.state != FamilyRecord.State.ALIVE) continue; // traders and the dead don't gossip here
            List<String> cs = contacts(g, teller);
            if (cs.isEmpty()) continue;
            Collections.shuffle(cs, rng);
            List<Rumor> stories = strongest(e.getValue(), now, rules, 3);
            for (String c : cs.subList(0, Math.min(rules.contactsPerTick(), cs.size()))) {
                for (Rumor r : stories) if (hear(c, r.retold(now, rules), now, rules)) told++;
            }
        }
        return told;
    }

    /** A wandering trader meets a villager: each passes on what the other doesn't know. */
    public int exchangeWithTrader(UUID trader, String villager, GossipRules rules, long now) {
        String t = traderId(trader);
        List<Rumor> fromTrader = List.copyOf(known.getOrDefault(t, List.of()));
        List<Rumor> fromVillager = List.copyOf(known.getOrDefault(villager, List.of()));
        int n = 0;
        for (Rumor r : strongest(fromVillager, now, rules, 5)) if (hear(t, r.retold(now, rules), now, rules)) n++;
        for (Rumor r : strongest(fromTrader, now, rules, 5)) if (hear(villager, r.retold(now, rules), now, rules)) n++;
        return n;
    }

    private static List<Rumor> strongest(List<Rumor> list, long now, GossipRules rules, int n) {
        List<Rumor> copy = new ArrayList<>(list);
        copy.sort(Comparator.comparingDouble((Rumor x) -> -x.strengthAt(now, rules.halfLifeHours())).thenComparing(Rumor::key));
        return copy.subList(0, Math.min(n, copy.size()));
    }

    /** Forget stories that have faded below the minimum, and old world deeds. */
    public void prune(long now, GossipRules rules) {
        known.values().forEach(l -> l.removeIf(r -> r.strengthAt(now, rules.halfLifeHours()) < rules.minStrength()));
        known.values().removeIf(List::isEmpty);
        double maxAgeMs = rules.halfLifeHours() * 10 * 3_600_000.0; // under 0.1% left
        deeds.values().forEach(l -> l.removeIf(d -> now - d.at() > maxAgeMs));
        deeds.values().removeIf(List::isEmpty);
    }

    // ---- reputation ----------------------------------------------------------------------

    static int clamp100(double x) {
        return (int) Math.round(Math.max(-100, Math.min(100, x)));
    }

    /** What one villager thinks of a player from what it saw and heard, -100..100. */
    public int opinion(String holder, UUID player, long now, GossipRules rules) {
        double sum = 0;
        for (Rumor r : known.getOrDefault(holder, List.of())) {
            if (r.player().equals(player)) sum += r.deed().value * r.strengthAt(now, rules.halfLifeHours()) / 100;
        }
        return clamp100(sum);
    }

    /** A village's view: the average opinion of its living villagers (those who know nothing count as 0). */
    public int villageOpinion(String village, UUID player, FamilyGraph g, long now, GossipRules rules) {
        if (village == null) return 0;
        double sum = 0;
        int n = 0;
        for (FamilyRecord r : g.all()) {
            if (r.state == FamilyRecord.State.ALIVE && village.equals(r.village)) {
                sum += opinion(r.id, player, now, rules);
                n++;
            }
        }
        return n == 0 ? 0 : clamp100(sum / n);
    }

    /** World-wide reputation at a place: deeds count less the further away and longer ago they were. */
    public int worldReputation(UUID player, String world, double x, double z, long now, GossipRules rules) {
        double sum = 0;
        for (WorldDeed d : deeds.getOrDefault(player, List.of())) {
            if (!Objects.equals(d.world(), world)) continue;
            double dist = Math.hypot(d.x() - x, d.z() - z);
            double far = rules.worldRange() <= 0 ? 0 : Math.pow(0.5, dist / rules.worldRange());
            double hours = Math.max(0, now - d.at()) / 3_600_000.0;
            double old = rules.halfLifeHours() <= 0 ? 1 : Math.pow(0.5, hours / rules.halfLifeHours());
            sum += d.deed().value * 0.5 * far * old;
        }
        return clamp100(sum);
    }

    /** The reputation a villager acts on: its own view, plus its village's, plus the wider world's. */
    public int reputation(String holder, String village, UUID player, FamilyGraph g, String world, double x, double z,
                          long now, GossipRules rules) {
        return clamp100(opinion(holder, player, now, rules)
                + 0.5 * villageOpinion(village, player, g, now, rules)
                + 0.25 * worldReputation(player, world, x, z, now, rules));
    }

    /** The strongest few stories a villager knows about a player (for the line writer). */
    public List<Rumor> aboutPlayer(String holder, UUID player, long now, GossipRules rules, int n) {
        List<Rumor> mine = new ArrayList<>();
        for (Rumor r : known.getOrDefault(holder, List.of())) if (r.player().equals(player)) mine.add(r);
        return strongest(mine, now, rules, n);
    }

    /** Copy everything one holder knows to a new id (not needed for villagers: ids are stable). */
    public void forget(String holder) {
        known.remove(holder);
    }

    // ---- persistence helpers -------------------------------------------------------------

    public void put(String holder, List<Rumor> list) {
        known.put(holder, new ArrayList<>(list));
    }

    public void putDeeds(UUID player, List<WorldDeed> list) {
        deeds.put(player, new ArrayList<>(list));
    }

    /** Counts for /lv stats. */
    public Map<String, Integer> stats() {
        Map<String, Integer> m = new HashMap<>();
        int stories = 0, traders = 0;
        for (Map.Entry<String, List<Rumor>> e : known.entrySet()) {
            stories += e.getValue().size();
            if (e.getKey().startsWith("trader:")) traders++;
        }
        m.put("holders", known.size());
        m.put("stories", stories);
        m.put("traders", traders);
        m.put("players", deeds.size());
        return m;
    }
}
