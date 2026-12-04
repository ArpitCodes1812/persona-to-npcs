package dev.livingvillagers.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class GossipNetworkTest {
    static final long T0 = 1_800_000_000_000L;
    static final long HOUR = 3_600_000L;
    static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-00000000aaaa");
    static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-00000000bbbb");

    /** Everyone talks to every contact each tick, so reach is limited only by the rules. */
    static GossipRules rules() {
        GossipRules d = GossipRules.defaults();
        return new GossipRules(d.retellFactor(), d.maxHops(), d.minStrength(), d.halfLifeHours(), 10,
                d.worldRange(), d.maxRumors());
    }

    static FamilyRecord villager(FamilyGraph g, int n, String village) {
        UUID u = new UUID(0, n + 1);
        FamilyRecord r = g.ensureFounder(u, Traits.rollFor(u), T0);
        r.village = village;
        return r;
    }

    /** v0 is v1's parent, v1 is v2's parent, ... : a line where each villager has 1-2 contacts. */
    static List<FamilyRecord> chain(FamilyGraph g, int length) {
        List<FamilyRecord> out = new ArrayList<>();
        for (int i = 0; i < length; i++) {
            FamilyRecord r = villager(g, i, null);
            if (i > 0) {
                FamilyRecord prev = out.get(i - 1);
                r.parentA = prev.id;
                prev.children.add(r.id);
            }
            out.add(r);
        }
        return out;
    }

    @Test
    void storiesNeverTravelBeyondMaxHopsAndWeakenEachRetelling() {
        FamilyGraph g = new FamilyGraph();
        List<FamilyRecord> line = chain(g, 9);
        GossipNetwork n = new GossipNetwork();
        GossipRules rules = rules();
        n.witness(line.get(0).id, PLAYER, Deed.KILLED_VILLAGER, "x", T0, rules);

        Random rng = new Random(1);
        for (int t = 0; t < 30; t++) n.tick(g, rules, T0, rng); // same instant: no time fading

        for (int i = 0; i < line.size(); i++) {
            List<Rumor> k = n.knowledge(line.get(i).id);
            if (i <= rules.maxHops()) {
                assertEquals(1, k.size(), "villager " + i + " should have heard");
                assertEquals(i, k.get(0).hops(), "best version comes by the shortest path");
                assertEquals(100 * Math.pow(rules.retellFactor(), i), k.get(0).strength(), 1e-9);
            } else {
                assertTrue(k.isEmpty(), "villager " + i + " is beyond maxHops and must not know");
            }
        }
    }

    @Test
    void spreadsOneHopPerTick() {
        FamilyGraph g = new FamilyGraph();
        List<FamilyRecord> line = chain(g, 5);
        GossipNetwork n = new GossipNetwork();
        n.witness(line.get(0).id, PLAYER, Deed.HURT_VILLAGER, "x", T0, rules());
        n.tick(g, rules(), T0, new Random(1));
        assertFalse(n.knowledge(line.get(1).id).isEmpty());
        assertTrue(n.knowledge(line.get(2).id).isEmpty());
        n.tick(g, rules(), T0, new Random(1));
        assertFalse(n.knowledge(line.get(2).id).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 5})
    void reachIsConfigurable(int maxHops) {
        GossipRules d = rules();
        GossipRules r = new GossipRules(d.retellFactor(), maxHops, d.minStrength(), d.halfLifeHours(),
                d.contactsPerTick(), d.worldRange(), d.maxRumors());
        FamilyGraph g = new FamilyGraph();
        List<FamilyRecord> line = chain(g, 10);
        GossipNetwork n = new GossipNetwork();
        n.witness(line.get(0).id, PLAYER, Deed.CURED_VILLAGER, "x", T0, r);
        for (int t = 0; t < 20; t++) n.tick(g, r, T0, new Random(t));
        int reached = 0;
        for (FamilyRecord v : line) if (!n.knowledge(v.id).isEmpty()) reached++;
        // minStrength 15 also stops a story: 100*0.7^5 = 16.8 still passes, 0.7^6 would not.
        assertEquals(maxHops + 1, reached);
    }

    @Test
    void weakStoriesStopEvenWithinMaxHops() {
        GossipRules d = rules();
        GossipRules r = new GossipRules(0.3, 10, 15, d.halfLifeHours(), 10, d.worldRange(), d.maxRumors());
        FamilyGraph g = new FamilyGraph();
        List<FamilyRecord> line = chain(g, 6);
        GossipNetwork n = new GossipNetwork();
        n.witness(line.get(0).id, PLAYER, Deed.GIFT, "x", T0, r);
        for (int t = 0; t < 10; t++) n.tick(g, r, T0, new Random(t));
        // 100 -> 30 -> 9: the second retelling is below 15 and is never heard.
        assertFalse(n.knowledge(line.get(1).id).isEmpty());
        assertTrue(n.knowledge(line.get(2).id).isEmpty());
    }

    @Test
    void storiesFadeWithTimeAndAreForgotten() {
        GossipRules r = rules();
        GossipNetwork n = new GossipNetwork();
        n.witness("a", PLAYER, Deed.KILLED_VILLAGER, "x", T0, r);
        int now = n.opinion("a", PLAYER, T0, r);
        int later = n.opinion("a", PLAYER, T0 + (long) (r.halfLifeHours() * HOUR), r);
        int muchLater = n.opinion("a", PLAYER, T0 + (long) (r.halfLifeHours() * 4 * HOUR), r);
        assertEquals(-60, now);
        assertEquals(-30, later);
        assertTrue(muchLater > later && muchLater <= 0);
        assertEquals(50, n.knowledge("a").get(0).strengthAt(T0 + (long) (r.halfLifeHours() * HOUR), r.halfLifeHours()), 1e-9);

        // 100 -> below 15 takes log2(100/15) = 2.74 half-lives
        n.prune(T0 + (long) (r.halfLifeHours() * 3 * HOUR), r);
        assertTrue(n.knowledge("a").isEmpty());
        assertEquals(0, n.opinion("a", PLAYER, T0 + (long) (r.halfLifeHours() * 3 * HOUR), r));
    }

    @Test
    void reputationStaysWithinBoundsUnderSpam() {
        GossipRules r = rules();
        FamilyGraph g = new FamilyGraph();
        List<FamilyRecord> vs = new ArrayList<>();
        for (int i = 0; i < 6; i++) vs.add(villager(g, i, "w:0:64:0"));
        GossipNetwork n = new GossipNetwork();
        Random rng = new Random(3);
        for (int i = 0; i < 500; i++) {
            Deed d = i % 7 == 0 ? Deed.CURED_VILLAGER : Deed.KILLED_VILLAGER;
            long at = T0 + i * 1000L;
            n.witness(vs.get(i % vs.size()).id, PLAYER, d, "v" + i, at, r);
            n.recordDeed(PLAYER, d, "w", 0, 0, at);
            if (i % 20 == 0) n.tick(g, r, at, rng);
            for (FamilyRecord v : vs) {
                int rep = n.reputation(v.id, v.village, PLAYER, g, "w", 0, 0, at, r);
                assertTrue(rep >= -100 && rep <= 100, "reputation " + rep);
                int op = n.opinion(v.id, PLAYER, at, r);
                assertTrue(op >= -100 && op <= 100);
            }
        }
        assertEquals(-100, n.reputation(vs.get(0).id, vs.get(0).village, PLAYER, g, "w", 0, 0, T0 + 500_000, r));
        assertTrue(n.knowledge(vs.get(0).id).size() <= r.maxRumors());

        GossipNetwork good = new GossipNetwork();
        for (int i = 0; i < 500; i++) {
            good.witness("a", PLAYER, Deed.CURED_VILLAGER, "v" + i, T0 + i, r);
            good.recordDeed(PLAYER, Deed.CURED_VILLAGER, "w", 0, 0, T0 + i);
        }
        assertEquals(100, good.reputation("a", null, PLAYER, g, "w", 0, 0, T0 + 500, r));
    }

    @Test
    void theDeadNeitherTellNorHear() {
        FamilyGraph g = new FamilyGraph();
        List<FamilyRecord> line = chain(g, 3);
        GossipNetwork n = new GossipNetwork();
        n.witness(line.get(0).id, PLAYER, Deed.HURT_CHILD, "x", T0, rules());
        g.markDead(line.get(0).id, "player", PLAYER, T0);
        for (int t = 0; t < 5; t++) n.tick(g, rules(), T0, new Random(t));
        assertTrue(n.knowledge(line.get(1).id).isEmpty(), "a dead witness tells no one");

        FamilyGraph g2 = new FamilyGraph();
        List<FamilyRecord> l2 = chain(g2, 3);
        GossipNetwork n2 = new GossipNetwork();
        n2.witness(l2.get(0).id, PLAYER, Deed.HURT_CHILD, "x", T0, rules());
        g2.markDead(l2.get(1).id, "zombie", null, T0);
        for (int t = 0; t < 5; t++) n2.tick(g2, rules(), T0, new Random(t));
        assertTrue(n2.knowledge(l2.get(1).id).isEmpty(), "the dead hear nothing");
        assertTrue(n2.knowledge(l2.get(2).id).isEmpty(), "and so cannot pass it on");
    }

    @Test
    void strangersInOtherVillagesDontHear() {
        FamilyGraph g = new FamilyGraph();
        FamilyRecord a1 = villager(g, 1, "w:0:64:0"), a2 = villager(g, 2, "w:0:64:0");
        FamilyRecord b1 = villager(g, 3, "w:900:64:0"), b2 = villager(g, 4, "w:900:64:0");
        GossipNetwork n = new GossipNetwork();
        n.witness(a1.id, PLAYER, Deed.KILLED_VILLAGER, "x", T0, rules());
        for (int t = 0; t < 10; t++) n.tick(g, rules(), T0, new Random(t));
        assertFalse(n.knowledge(a2.id).isEmpty(), "neighbours at the same bell hear");
        assertTrue(n.knowledge(b1.id).isEmpty());
        assertTrue(n.knowledge(b2.id).isEmpty());
    }

    @Test
    void wanderingTradersCarryGossipBetweenVillages() {
        GossipRules r = rules();
        FamilyGraph g = new FamilyGraph();
        FamilyRecord a = villager(g, 1, "w:0:64:0");
        FamilyRecord b1 = villager(g, 3, "w:900:64:0"), b2 = villager(g, 4, "w:900:64:0");
        UUID trader = UUID.randomUUID();
        GossipNetwork n = new GossipNetwork();
        n.witness(a.id, PLAYER, Deed.KILLED_VILLAGER, "x", T0, r);

        assertTrue(n.exchangeWithTrader(trader, a.id, r, T0) > 0);
        assertEquals(1, n.knowledge(GossipNetwork.traderId(trader)).get(0).hops());
        n.exchangeWithTrader(trader, b1.id, r, T0 + HOUR);
        Rumor heard = n.knowledge(b1.id).get(0);
        assertEquals(2, heard.hops());
        assertTrue(heard.strength() < 100 * r.retellFactor());
        assertTrue(n.opinion(b1.id, PLAYER, T0 + HOUR, r) < 0);

        // b1 tells b2 (hop 3 = maxHops); b2 can tell no one further.
        for (int t = 0; t < 5; t++) n.tick(g, r, T0 + HOUR, new Random(t));
        assertEquals(3, n.knowledge(b2.id).get(0).hops());
        UUID trader2 = UUID.randomUUID();
        assertEquals(0, n.exchangeWithTrader(trader2, b2.id, r, T0 + HOUR), "hop 4 is never passed on");
    }

    @Test
    void villageAndWorldReputation() {
        GossipRules r = rules();
        FamilyGraph g = new FamilyGraph();
        FamilyRecord a = villager(g, 1, "w:0:64:0"), b = villager(g, 2, "w:0:64:0");
        GossipNetwork n = new GossipNetwork();
        n.witness(a.id, PLAYER, Deed.KILLED_VILLAGER, "x", T0, r);
        n.recordDeed(PLAYER, Deed.KILLED_VILLAGER, "w", 0, 0, T0);

        assertEquals(-30, n.villageOpinion(a.village, PLAYER, g, T0, r), "(-60 + 0) / 2");
        assertEquals(0, n.villageOpinion(a.village, OTHER, g, T0, r), "about someone else: nothing");

        int here = n.worldReputation(PLAYER, "w", 0, 0, T0, r);
        int far = n.worldReputation(PLAYER, "w", 1000, 0, T0, r);
        int otherWorld = n.worldReputation(PLAYER, "nether", 0, 0, T0, r);
        assertEquals(-30, here);
        assertTrue(far > here && far <= 0, "fades with distance: " + far);
        assertEquals(0, otherWorld);

        // b saw nothing, but its village and the world have opinions.
        int rb = n.reputation(b.id, b.village, PLAYER, g, "w", 0, 0, T0, r);
        assertEquals(Math.round(0 + 0.5 * -30 + 0.25 * -30), rb);
        assertEquals(0, n.reputation(b.id, b.village, OTHER, g, "w", 0, 0, T0, r));
    }

    @Test
    void sameDeedHeardTwiceKeepsTheStrongerVersion() {
        GossipRules r = rules();
        GossipNetwork n = new GossipNetwork();
        Rumor weak = new Rumor(PLAYER, Deed.GIFT, "s", T0, 40, 2, T0);
        Rumor strong = new Rumor(PLAYER, Deed.GIFT, "s", T0, 70, 1, T0);
        assertTrue(n.hear("a", weak, T0, r));
        assertTrue(n.hear("a", strong, T0, r));
        assertFalse(n.hear("a", weak, T0, r));
        assertEquals(1, n.knowledge("a").size());
        assertEquals(70, n.knowledge("a").get(0).strength());
    }

    @Test
    void codecRoundTrip() {
        GossipRules r = rules();
        GossipNetwork n = new GossipNetwork();
        n.witness("a", PLAYER, Deed.DEFENDED_VILLAGE, "", T0, r);
        n.hear("trader:" + UUID.randomUUID(), new Rumor(OTHER, Deed.HURT_CHILD, "kid", T0, 49.5, 1, T0 + 5), T0 + 5, r);
        n.recordDeed(PLAYER, Deed.DEFENDED_VILLAGE, "w", 12.5, -3, T0);
        GossipNetwork back = GossipCodec.read(GossipCodec.write(n));
        assertEquals(n.allKnowledge(), back.allKnowledge());
        assertEquals(n.allDeeds(), back.allDeeds());
        assertEquals(0, GossipCodec.read("").stats().get("holders"));
    }
}
