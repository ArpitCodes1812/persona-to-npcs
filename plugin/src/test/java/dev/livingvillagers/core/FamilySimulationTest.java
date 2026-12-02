package dev.livingvillagers.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs many generations of breeding in code. An independent "oracle" family tree (kept by the
 * test, not by FamilyGraph) checks that no relatives ever have a baby, every link points both
 * ways, generations add up, and inherited traits stay within bounds.
 */
class FamilySimulationTest {

    /** The test's own record of who is whose parent, independent of FamilyGraph. */
    private static final class Oracle {
        final Map<String, Set<String>> parents = new HashMap<>();

        boolean parentChild(String a, String b) {
            return parents.getOrDefault(a, Set.of()).contains(b) || parents.getOrDefault(b, Set.of()).contains(a);
        }

        int sharedParents(String a, String b) {
            Set<String> s = new HashSet<>(parents.getOrDefault(a, Set.of()));
            s.retainAll(parents.getOrDefault(b, Set.of()));
            return s.size();
        }

        boolean grandparent(String a, String b) {
            return grandparentsOf(a).contains(b) || grandparentsOf(b).contains(a);
        }

        private Set<String> grandparentsOf(String x) {
            Set<String> out = new HashSet<>();
            for (String p : parents.getOrDefault(x, Set.of())) out.addAll(parents.getOrDefault(p, Set.of()));
            return out;
        }

        boolean blockedByRules(String a, String b, BreedingRules r) {
            if (!r.blockRelatives()) return false;
            if (a.equals(b) || parentChild(a, b)) return true;
            int shared = sharedParents(a, b);
            if (shared >= 2) return true;
            if (shared == 1 && r.blockHalfSiblings()) return true;
            return r.blockGrandparents() && grandparent(a, b);
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 7, 42, 1234, 98765})
    void manyGenerationsNeverBreedRelatives(long seed) {
        Random rng = new Random(seed);
        BreedingRules rules = BreedingRules.defaults();
        FamilyGraph g = new FamilyGraph();
        Oracle oracle = new Oracle();
        List<String> living = new ArrayList<>();

        for (int i = 0; i < 24; i++) {
            UUID u = new UUID(rng.nextLong(), rng.nextLong());
            FamilyRecord r = g.ensureFounder(u, Traits.rollFor(u), 0);
            living.add(r.id);
        }

        int births = 0, blockedRelatives = 0, blockedLoyal = 0, attempts = 0, maxGen = 0;
        for (int step = 0; step < 6000 && living.size() >= 2; step++) {
            attempts++;
            String a = living.get(rng.nextInt(living.size()));
            // Half the time, deliberately pick a relative of a, to stress the block.
            String b = rng.nextBoolean() ? pickRelative(g, a, rng) : null;
            if (b == null || !living.contains(b)) b = living.get(rng.nextInt(living.size()));

            BreedDecision d = g.decide(a, b, rules, id -> rng.nextDouble() < 0.5);
            boolean shouldBlock = oracle.blockedByRules(a, b, rules);
            if (shouldBlock) {
                assertFalse(d.allowed(), "relatives " + a + " + " + b + " were allowed to breed");
                blockedRelatives++;
            } else if (!d.allowed()) {
                assertEquals("loyal-to-partner", d.reason(), "unrelated pair blocked for the wrong reason");
                blockedLoyal++;
            } else {
                FamilyRecord ra = g.get(a), rb = g.get(b);
                UUID cu = new UUID(rng.nextLong(), rng.nextLong());
                Traits t = Traits.inherit(ra.traits, rb.traits, cu, rules.inheritanceVariation());
                FamilyRecord c = g.registerBirth(cu, a, b, t, step);
                oracle.parents.put(c.id, Set.of(a, b));
                assertInheritance(c.traits, ra.traits, rb.traits, rules.inheritanceVariation());
                assertEquals(Math.max(ra.generation, rb.generation) + 1, c.generation);
                assertEquals(b, ra.partner);
                assertEquals(a, rb.partner);
                living.add(c.id);
                births++;
                maxGen = Math.max(maxGen, c.generation);
            }

            // Life goes on: some villagers die, some become zombies and get cured.
            if (rng.nextDouble() < 0.08 && living.size() > 12) {
                String dead = living.remove(rng.nextInt(living.size()));
                g.markDead(dead, "test", null, step);
            }
            if (rng.nextDouble() < 0.03) {
                String z = living.get(rng.nextInt(living.size()));
                FamilyRecord before = g.get(z);
                List<String> kids = List.copyOf(before.children);
                g.transform(z, UUID.randomUUID(), FamilyRecord.State.ZOMBIE);
                g.transform(z, UUID.randomUUID(), FamilyRecord.State.ALIVE);
                assertEquals(kids, g.get(z).children, "curing lost the family");
            }
            if (step % 500 == 0) assertEquals(List.of(), g.validate());
        }

        assertEquals(List.of(), g.validate(), "links must point both ways");
        assertTrue(births > 200, "simulation should produce many births, got " + births);
        assertTrue(maxGen >= 5, "simulation should reach several generations, got " + maxGen);
        assertTrue(blockedRelatives > 100, "should have exercised the relative block, got " + blockedRelatives);
        System.out.printf("seed %d: %d attempts, %d births, %d relative blocks, %d loyalty blocks, %d generations, %d villagers%n",
                seed, attempts, births, blockedRelatives, blockedLoyal, maxGen, g.size());

        // Round trip through the registry file format loses nothing.
        FamilyGraph back = FamilyCodec.read(FamilyCodec.write(g));
        assertEquals(FamilyCodec.write(g), FamilyCodec.write(back));
        assertEquals(List.of(), back.validate());
    }

    private static String pickRelative(FamilyGraph g, String id, Random rng) {
        FamilyRecord r = g.get(id);
        List<String> rel = new ArrayList<>(r.parents());
        rel.addAll(r.children);
        g.siblings(id).forEach(s -> rel.add(s.id));
        rel.addAll(g.grandparents(r));
        return rel.isEmpty() ? null : rel.get(rng.nextInt(rel.size()));
    }

    private static void assertInheritance(Traits c, Traits a, Traits b, double variation) {
        double[] ca = c.asArray(), aa = a.asArray(), ba = b.asArray();
        for (int i = 0; i < 4; i++) {
            assertTrue(ca[i] >= 0 && ca[i] <= 1, "trait out of 0..1");
            assertTrue(Math.abs(ca[i] - (aa[i] + ba[i]) / 2) <= variation + 1e-9, "trait drifted beyond variation");
        }
    }

    // ---- focused cases -------------------------------------------------------------------

    private static FamilyRecord founder(FamilyGraph g, int n) {
        UUID u = new UUID(0, n);
        return g.ensureFounder(u, Traits.rollFor(u), 0);
    }

    private static FamilyRecord child(FamilyGraph g, FamilyRecord a, FamilyRecord b, int n) {
        UUID u = new UUID(1, n);
        return g.registerBirth(u, a.id, b.id, Traits.inherit(a.traits, b.traits, u, 0.08), 0);
    }

    @Test
    void halfSiblingBlockIsConfigurable() {
        FamilyGraph g = new FamilyGraph();
        FamilyRecord p = founder(g, 1), q = founder(g, 2), r = founder(g, 3);
        FamilyRecord x = child(g, p, q, 1);
        FamilyRecord y = child(g, p, r, 2); // p re-partners with r
        assertEquals(Relation.HALF_SIBLING, g.relation(x.id, y.id));

        BreedingRules strict = BreedingRules.defaults();
        BreedingRules relaxed = new BreedingRules(true, false, true, false, 0.08);
        assertFalse(g.decide(x.id, y.id, strict, id -> false).allowed());
        assertTrue(g.decide(x.id, y.id, relaxed, id -> false).allowed());
    }

    @Test
    void repartneringKeepsLinksTwoWay() {
        FamilyGraph g = new FamilyGraph();
        FamilyRecord p = founder(g, 1), q = founder(g, 2), r = founder(g, 3);
        child(g, p, q, 1);
        child(g, p, r, 2);
        assertEquals(r.id, p.partner);
        assertEquals(p.id, r.partner);
        assertNull(q.partner, "old partner must be released");
        assertTrue(q.formerPartners.contains(p.id));
        assertTrue(p.formerPartners.contains(q.id));
        assertEquals(List.of(), g.validate());
    }

    @Test
    void loyaltyOnlyWhenPartnerIsAliveAndNearby() {
        FamilyGraph g = new FamilyGraph();
        FamilyRecord p = founder(g, 1), q = founder(g, 2), r = founder(g, 3);
        child(g, p, q, 1);
        BreedingRules rules = BreedingRules.defaults();
        assertEquals("loyal-to-partner", g.decide(p.id, r.id, rules, id -> true).reason());
        assertTrue(g.decide(p.id, r.id, rules, id -> false).allowed(), "far-away partner doesn't block");
        g.markDead(q.id, "test", null, 1);
        assertTrue(g.decide(p.id, r.id, rules, id -> true).allowed(), "dead partner doesn't block");
    }

    @Test
    void relativeBlockCanBeTurnedOff() {
        FamilyGraph g = new FamilyGraph();
        FamilyRecord p = founder(g, 1), q = founder(g, 2);
        FamilyRecord c = child(g, p, q, 1);
        BreedingRules off = new BreedingRules(false, false, false, false, 0.08);
        assertTrue(g.decide(p.id, c.id, off, id -> false).allowed());
        assertEquals("parent-child", g.decide(p.id, c.id, BreedingRules.defaults(), id -> false).reason());
    }

    @Test
    void zombieInfectionThenDeathEventDoesNotKill() {
        FamilyGraph g = new FamilyGraph();
        FamilyRecord p = founder(g, 1);
        g.markDead(p.id, "zombie", null, 5);       // vanilla kills the villager first...
        UUID z = UUID.randomUUID();
        g.transform(p.id, z, FamilyRecord.State.ZOMBIE); // ...then converts it
        assertEquals(FamilyRecord.State.ZOMBIE, g.get(p.id).state);
        assertSame(g.get(p.id), g.byEntity(z));
        assertNull(g.byEntity(new UUID(0, 1)), "old entity UUID no longer points at the villager");
    }

    @Test
    void neighboursShareABell() {
        FamilyGraph g = new FamilyGraph();
        FamilyRecord a = founder(g, 1), b = founder(g, 2), c = founder(g, 3);
        g.setVillage(a.id, "world:0:64:0");
        g.setVillage(b.id, "world:0:64:0");
        g.setVillage(c.id, "world:500:70:500");
        assertEquals(List.of(b), g.neighbours(a.id));
        g.markDead(b.id, "test", null, 1);
        assertEquals(List.of(), g.neighbours(a.id));
    }
}
