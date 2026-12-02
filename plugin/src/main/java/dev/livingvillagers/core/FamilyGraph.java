package dev.livingvillagers.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Every villager's identity and family links in one world. Pure Java (no Bukkit), so the
 * plugin and the tests share it. Not thread-safe: the plugin only touches it on the main thread.
 */
public final class FamilyGraph {
    private final Map<String, FamilyRecord> byId = new LinkedHashMap<>();
    private final Map<UUID, String> idByEntity = new LinkedHashMap<>();

    // ---- lookups -------------------------------------------------------------------------

    public FamilyRecord get(String id) {
        return id == null ? null : byId.get(id);
    }

    public FamilyRecord byEntity(UUID entity) {
        return get(idByEntity.get(entity));
    }

    public Collection<FamilyRecord> all() {
        return byId.values();
    }

    public int size() {
        return byId.size();
    }

    // ---- creation ------------------------------------------------------------------------

    /** Record a villager that was not bred while we watched (world gen, spawn egg, old worlds). */
    public FamilyRecord ensureFounder(UUID entity, Traits traits, long now) {
        FamilyRecord existing = byEntity(entity);
        if (existing != null) return existing;
        FamilyRecord r = new FamilyRecord(entity.toString(), entity, traits);
        r.bornAt = now;
        put(r);
        return r;
    }

    /** Put back a record restored from a villager's own data (e.g. the registry file was lost). */
    public FamilyRecord adopt(FamilyRecord r) {
        FamilyRecord existing = get(r.id);
        if (existing != null) return existing;
        put(r);
        return r;
    }

    /**
     * A baby was born to two known parents. Links both ways (parents know the child, the
     * child knows its parents) and makes the parents partners.
     */
    public FamilyRecord registerBirth(UUID child, String parentA, String parentB, Traits traits, long now) {
        FamilyRecord a = require(parentA), b = require(parentB);
        FamilyRecord existing = byEntity(child);
        if (existing != null) return existing;
        FamilyRecord c = new FamilyRecord(child.toString(), child, traits);
        c.parentA = a.id;
        c.parentB = b.id;
        c.generation = Math.max(a.generation, b.generation) + 1;
        c.bornAt = now;
        put(c);
        a.children.add(c.id);
        b.children.add(c.id);
        setPartners(a, b);
        return c;
    }

    /** Make a and b each other's partner, ending any earlier partnership cleanly on both sides. */
    public void setPartners(FamilyRecord a, FamilyRecord b) {
        if (a == b || Objects.equals(a.partner, b.id)) return;
        leavePartner(a);
        leavePartner(b);
        a.partner = b.id;
        b.partner = a.id;
    }

    private void leavePartner(FamilyRecord r) {
        if (r.partner == null) return;
        FamilyRecord old = get(r.partner);
        if (old != null && Objects.equals(old.partner, r.id)) {
            old.partner = null;
            addOnce(old.formerPartners, r.id);
        }
        addOnce(r.formerPartners, r.partner);
        r.partner = null;
    }

    // ---- life events ---------------------------------------------------------------------

    public void markDead(String id, String cause, UUID killer, long now) {
        FamilyRecord r = get(id);
        if (r == null) return;
        r.state = FamilyRecord.State.DEAD;
        r.diedAt = now;
        r.deathCause = cause;
        r.killedBy = killer;
    }

    /** Zombie infection or curing: same villager, new entity UUID. */
    public void transform(String id, UUID newEntity, FamilyRecord.State newState) {
        FamilyRecord r = get(id);
        if (r == null) return;
        idByEntity.remove(r.entity);
        r.entity = newEntity;
        idByEntity.put(newEntity, r.id);
        // Infection kills the villager first, then converts it: undo that death.
        r.state = newState;
        r.diedAt = 0;
        r.deathCause = null;
        r.killedBy = null;
    }

    public void setVillage(String id, String village) {
        FamilyRecord r = get(id);
        if (r != null) r.village = village;
    }

    /** Remove a closed group of records entirely (used by /lv selftest to clean up after itself). */
    public void forget(Collection<String> ids) {
        Set<String> gone = new HashSet<>(ids);
        for (String id : gone) {
            FamilyRecord r = byId.remove(id);
            if (r != null) idByEntity.remove(r.entity);
        }
        for (FamilyRecord r : byId.values()) {
            r.children.removeAll(gone);
            r.formerPartners.removeAll(gone);
            if (gone.contains(r.partner)) r.partner = null;
            if (gone.contains(r.parentA)) r.parentA = null;
            if (gone.contains(r.parentB)) r.parentB = null;
        }
    }

    // ---- relationships -------------------------------------------------------------------

    public Relation relation(String x, String y) {
        if (Objects.equals(x, y)) return Relation.SELF;
        FamilyRecord a = get(x), b = get(y);
        if (a == null || b == null) return Relation.NONE;
        if (b.parents().contains(a.id) || a.parents().contains(b.id)) return Relation.PARENT_CHILD;
        Set<String> shared = new HashSet<>(a.parents());
        shared.retainAll(b.parents());
        if (shared.size() >= 2) return Relation.SIBLING;
        if (shared.size() == 1) return Relation.HALF_SIBLING;
        if (grandparents(a).contains(b.id) || grandparents(b).contains(a.id)) return Relation.GRANDPARENT;
        return Relation.NONE;
    }

    public Set<String> grandparents(FamilyRecord r) {
        Set<String> out = new HashSet<>();
        for (String p : r.parents()) {
            FamilyRecord pr = get(p);
            if (pr != null) out.addAll(pr.parents());
        }
        return out;
    }

    /** Full and half siblings (anyone sharing at least one parent). */
    public List<FamilyRecord> siblings(String id) {
        FamilyRecord r = get(id);
        List<FamilyRecord> out = new ArrayList<>();
        if (r == null) return out;
        Set<String> seen = new HashSet<>();
        for (String p : r.parents()) {
            FamilyRecord pr = get(p);
            if (pr == null) continue;
            for (String c : pr.children) {
                if (!c.equals(id) && seen.add(c) && get(c) != null) out.add(get(c));
            }
        }
        return out;
    }

    /** Living villagers who gather at the same bell. */
    public List<FamilyRecord> neighbours(String id) {
        FamilyRecord r = get(id);
        List<FamilyRecord> out = new ArrayList<>();
        if (r == null || r.village == null) return out;
        for (FamilyRecord o : byId.values()) {
            if (o != r && o.alive() && r.village.equals(o.village)) out.add(o);
        }
        return out;
    }

    /**
     * May these two have a baby? Rules first (no relatives), then partner loyalty.
     * {@code partnerAvailable} says whether a villager's current partner is alive and nearby;
     * a partner far away or dead doesn't block a new pairing.
     */
    public BreedDecision decide(String x, String y, BreedingRules rules, Predicate<String> partnerAvailable) {
        FamilyRecord a = get(x), b = get(y);
        if (a == null || b == null) return BreedDecision.allow();
        Relation rel = relation(x, y);
        if (rules.blockRelatives()) {
            switch (rel) {
                case SELF, PARENT_CHILD, SIBLING -> {
                    return BreedDecision.deny(rel.label());
                }
                case HALF_SIBLING -> {
                    if (rules.blockHalfSiblings()) return BreedDecision.deny(rel.label());
                }
                case GRANDPARENT -> {
                    if (rules.blockGrandparents()) return BreedDecision.deny(rel.label());
                }
                default -> { }
            }
        }
        if (rules.preferExistingPartners()) {
            if (otherPartner(a, b, partnerAvailable)) return BreedDecision.deny("loyal-to-partner");
            if (otherPartner(b, a, partnerAvailable)) return BreedDecision.deny("loyal-to-partner");
        }
        return BreedDecision.allow();
    }

    private boolean otherPartner(FamilyRecord r, FamilyRecord other, Predicate<String> partnerAvailable) {
        if (r.partner == null || r.partner.equals(other.id)) return false;
        FamilyRecord p = get(r.partner);
        return p != null && p.state == FamilyRecord.State.ALIVE && partnerAvailable.test(p.id);
    }

    // ---- integrity -----------------------------------------------------------------------

    /** Every link must point both ways. Returns a list of problems (empty = healthy). */
    public List<String> validate() {
        List<String> problems = new ArrayList<>();
        for (FamilyRecord r : byId.values()) {
            for (String p : r.parents()) {
                FamilyRecord pr = get(p);
                if (pr == null) problems.add(r.id + " has unknown parent " + p);
                else if (!pr.children.contains(r.id)) problems.add(p + " is missing child " + r.id);
            }
            if (r.parentA != null && r.parentA.equals(r.parentB)) problems.add(r.id + " has the same parent twice");
            for (String c : r.children) {
                FamilyRecord cr = get(c);
                if (cr == null) problems.add(r.id + " has unknown child " + c);
                else if (!cr.parents().contains(r.id)) problems.add(c + " does not list parent " + r.id);
            }
            if (r.partner != null) {
                FamilyRecord pr = get(r.partner);
                if (pr == null) problems.add(r.id + " has unknown partner " + r.partner);
                else if (!r.id.equals(pr.partner)) problems.add(r.id + " -> " + pr.id + " partner link is one-way");
            }
            if (!r.isFounder()) {
                int expected = 0;
                for (String p : r.parents()) {
                    FamilyRecord pr = get(p);
                    if (pr != null) expected = Math.max(expected, pr.generation + 1);
                }
                if (r.generation != expected) problems.add(r.id + " has generation " + r.generation + ", expected " + expected);
            }
            if (!r.id.equals(idByEntity.get(r.entity))) problems.add(r.id + " entity index is stale");
        }
        return problems;
    }

    // ---- internals -----------------------------------------------------------------------

    private void put(FamilyRecord r) {
        byId.put(r.id, r);
        idByEntity.put(r.entity, r.id);
    }

    private FamilyRecord require(String id) {
        FamilyRecord r = get(id);
        if (r == null) throw new IllegalArgumentException("unknown villager " + id);
        return r;
    }

    private static void addOnce(List<String> list, String v) {
        if (v != null && !list.contains(v)) list.add(v);
    }
}
