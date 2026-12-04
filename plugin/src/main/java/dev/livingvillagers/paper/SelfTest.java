package dev.livingvillagers.paper;

import dev.livingvillagers.core.FamilyRecord;
import dev.livingvillagers.core.Relation;
import dev.livingvillagers.core.Traits;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Villager;
import org.bukkit.entity.ZombieVillager;
import org.bukkit.event.entity.EntityBreedEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * /lv selftest: runs the real listeners on a throwaway family at world spawn, so an admin
 * (or CI) can check from the console that births, the relative block, partner loyalty,
 * zombie infection/curing and deaths are wired correctly. Cleans up after itself.
 */
final class SelfTest {
    private final LivingVillagersPlugin p;
    private final CommandSender s;
    private final List<String> ids = new ArrayList<>();
    private int pass, fail;

    SelfTest(LivingVillagersPlugin p, CommandSender s) {
        this.p = p;
        this.s = s;
    }

    void run() {
        World w = Bukkit.getWorlds().get(0);
        Location base = w.getHighestBlockAt(w.getSpawnLocation()).getLocation().add(0.5, 1, 0.5);
        w.getChunkAt(base).load();
        say("Self-test at " + base.getBlockX() + "," + base.getBlockY() + "," + base.getBlockZ());

        Villager a = adult(base), b = adult(base.clone().add(1, 0, 0));
        FamilyRecord ra = rec(a), rb = rec(b);
        check("founders get UUID-seeded traits", ra.traits.equals(Traits.rollFor(a.getUniqueId())) && ra.isFounder());

        Villager c = breed(a, b);
        check("unrelated pair may breed", c != null);
        if (c == null) {
            finish();
            return;
        }
        FamilyRecord rc = rec(c);
        check("baby knows both parents", rc.parents().containsAll(List.of(ra.id, rb.id)));
        check("parents know the baby", ra.children.contains(rc.id) && rb.children.contains(rc.id));
        check("parents became partners", rb.id.equals(ra.partner) && ra.id.equals(rb.partner));
        check("baby is generation 1", rc.generation == 1);
        check("inherited traits within variation", withinVariation(rc.traits, ra.traits, rb.traits));
        check("baby's own data saved on the entity", rc.id.equals(p.data.id(c)));

        Villager d = breed(a, b);
        FamilyRecord rd = d == null ? null : rec(d);
        check("second baby is a sibling", rd != null && p.graph.relation(rc.id, rd.id) == Relation.SIBLING);
        c.setAdult();
        if (d != null) d.setAdult();

        check("siblings may not breed", d != null && breed(c, d) == null);
        check("parent and child may not breed", breed(a, c) == null);
        Villager e = adult(base.clone().add(0, 0, 1));
        check("villager stays loyal to a partner nearby", breed(a, e) == null);
        Villager f = breed(c, e);
        FamilyRecord rf = f == null ? null : rec(f);
        check("grandchild is generation 2", rf != null && rf.generation == 2);
        if (f != null) f.setAdult();
        check("grandparent and grandchild may not breed", f != null && breed(a, f) == null);

        gossipChecks(ra, rb, rf);

        // Zombie infection: same identity, new entity, family intact.
        ZombieVillager z = c.zombify();
        FamilyRecord afterZ = p.graph.get(rc.id);
        check("infection keeps identity",
                z != null && afterZ.entity.equals(z.getUniqueId()) && afterZ.state == FamilyRecord.State.ZOMBIE);
        check("infection keeps family", afterZ.parents().size() == 2 && afterZ.children.size() == 1);

        if (d != null) d.damage(1000);
        check("death is recorded", rd != null && rd.state == FamilyRecord.State.DEAD);

        if (z == null) {
            finish();
            return;
        }
        z.setConversionTime(5);
        Bukkit.getScheduler().runTaskLater(p, () -> {
            FamilyRecord cured = p.graph.get(rc.id);
            Entity now = Bukkit.getEntity(cured.entity);
            check("curing keeps identity", now instanceof Villager && cured.state == FamilyRecord.State.ALIVE
                    && rc.id.equals(p.data.id(now)));
            finish();
        }, 60L);
    }

    /**
     * Gossip over this real family, in a separate network so the world's own stories are
     * untouched: a's story reaches its partner b in one hop and grandchild f in two, weaker each
     * time, and b then meets the player with suspicion.
     */
    private void gossipChecks(FamilyRecord ra, FamilyRecord rb, FamilyRecord rf) {
        var d = p.rules.gossip;
        var rules = new dev.livingvillagers.core.GossipRules(d.retellFactor(), Math.max(2, d.maxHops()), d.minStrength(),
                d.halfLifeHours(), 50, d.worldRange(), d.maxRumors());
        var n = new dev.livingvillagers.core.GossipNetwork();
        java.util.UUID stranger = java.util.UUID.randomUUID();
        long now = System.currentTimeMillis();
        n.witness(ra.id, stranger, dev.livingvillagers.core.Deed.KILLED_VILLAGER, "", now, rules);
        n.tick(p.graph, rules, now, new java.util.Random(1));
        var b = n.knowledge(rb.id);
        check("gossip: partner hears a witness's story (1 retelling, weaker)",
                b.size() == 1 && b.get(0).hops() == 1 && b.get(0).strength() < 100);
        boolean early = rf == null || n.knowledge(rf.id).isEmpty();
        n.tick(p.graph, rules, now, new java.util.Random(2));
        var f = rf == null ? List.<dev.livingvillagers.core.Rumor>of() : n.knowledge(rf.id);
        check("gossip: grandchild hears it one round later, weaker still",
                early && f.size() == 1 && f.get(0).hops() == 2 && f.get(0).strength() < b.get(0).strength());
        int rep = n.reputation(rb.id, rb.village, stranger, p.graph, "w", 0, 0, now, rules);
        var in = new dev.livingvillagers.core.ReactionRules.Input(rb.id, rb.traits, false, "none",
                new dev.livingvillagers.core.ReactionRules.Player(0, 100, 0, false, null, rep, 0, 0),
                "interact", null, null, p.rules.drama, p.rules.memoryHalfLifeHours, now);
        check("gossip: hearsay makes a first meeting suspicious (reputation " + rep + ")",
                rep < 0 && rep >= -100 && "suspicious".equals(p.reactions.rules.decide(in).reaction()));
    }

    private void finish() {
        List<String> problems = p.graph.validate();
        check("registry links all point both ways", problems.isEmpty());
        problems.stream().limit(5).forEach(x -> say("  " + x));
        for (String id : ids) {
            FamilyRecord r = p.graph.get(id);
            if (r == null) continue;
            Entity e = Bukkit.getEntity(r.entity);
            if (e != null) e.remove();
        }
        p.graph.forget(ids);
        say("Self-test finished: " + pass + " passed, " + fail + " failed. Test villagers removed.");
    }

    private Villager adult(Location at) {
        Villager v = at.getWorld().spawn(at, Villager.class, x -> {
            x.setAdult();
            x.setAI(false);
        });
        ids.add(rec(v).id);
        return v;
    }

    /** Fires the same event vanilla fires; returns the baby, or null if our listener cancelled it. */
    private Villager breed(Villager mother, Villager father) {
        World w = mother.getWorld();
        Villager child = w.createEntity(mother.getLocation(), Villager.class);
        child.setBaby();
        child.setAI(false);
        EntityBreedEvent ev = new EntityBreedEvent(child, mother, father, null, null, 0);
        if (!ev.callEvent()) return null;
        Villager added = w.addEntity(child);
        ids.add(rec(added).id);
        return added;
    }

    private FamilyRecord rec(Entity e) {
        return p.ensure((Villager) e);
    }

    private boolean withinVariation(Traits c, Traits a, Traits b) {
        double v = p.rules.breeding.inheritanceVariation() + 1e-9;
        double[] ca = c.asArray(), aa = a.asArray(), ba = b.asArray();
        for (int i = 0; i < 4; i++) {
            if (Math.abs(ca[i] - (aa[i] + ba[i]) / 2) > v) return false;
        }
        return true;
    }

    private void check(String what, boolean ok) {
        if (ok) pass++;
        else fail++;
        say((ok ? "PASS " : "FAIL ") + what);
    }

    private void say(String text) {
        LvCommand.msg(s, "[selftest] " + text);
    }
}
