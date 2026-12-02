package dev.livingvillagers.paper;

import dev.livingvillagers.core.BreedDecision;
import dev.livingvillagers.core.FamilyRecord;
import dev.livingvillagers.core.Traits;
import org.bukkit.Bukkit;
import org.bukkit.Particle;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.entity.ZombieVillager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.world.EntitiesLoadEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Turns real game events into identity and family facts: chunk loads and spawns (personas),
 * breeding (parents, partners, inheritance, relative block), zombie infection and curing
 * (same identity, new entity), and deaths.
 */
final class LifecycleListener implements Listener {
    private final LivingVillagersPlugin p;
    /** Last time a blocked pair was logged, so villagers retrying don't flood the console. */
    private final Map<String, Long> lastBlockLog = new HashMap<>();

    LifecycleListener(LivingVillagersPlugin p) {
        this.p = p;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntitiesLoad(EntitiesLoadEvent ev) {
        for (Entity e : ev.getEntities()) {
            if (LivingVillagersPlugin.isVillagerLike(e)) safely(() -> p.ensure((LivingEntity) e));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent ev) {
        if (!LivingVillagersPlugin.isVillagerLike(ev.getEntity())) return;
        // Conversions are handled by onTransform, which keeps the old identity.
        switch (ev.getSpawnReason()) {
            case INFECTION, CURED -> { return; }
            default -> { }
        }
        safely(() -> p.ensure(ev.getEntity()));
    }

    /** Decide first: relatives (and, if configured, villagers with another partner nearby) may not breed. */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onBreedCheck(EntityBreedEvent ev) {
        if (!(ev.getMother() instanceof Villager m) || !(ev.getFather() instanceof Villager f)) return;
        safely(() -> {
            FamilyRecord a = p.ensure(m), b = p.ensure(f);
            BreedDecision d = p.graph.decide(a.id, b.id, p.rules.breeding, partnerId -> partnerNearby(partnerId, m));
            if (d.allowed()) return;
            ev.setCancelled(true);
            p.countBlocked(d.reason());
            // Vanilla's post-breeding cooldown, so the pair doesn't retry (and eat) every few seconds.
            if (p.rules.blockedCooldownTicks > 0) {
                m.setAge(p.rules.blockedCooldownTicks);
                f.setAge(p.rules.blockedCooldownTicks);
            }
            m.getWorld().spawnParticle(Particle.ANGRY_VILLAGER, m.getLocation().add(0, 2, 0), 3, 0.3, 0.3, 0.3);
            f.getWorld().spawnParticle(Particle.ANGRY_VILLAGER, f.getLocation().add(0, 2, 0), 3, 0.3, 0.3, 0.3);
            String pair = a.id.compareTo(b.id) < 0 ? a.id + b.id : b.id + a.id;
            long now = System.currentTimeMillis();
            Long last = lastBlockLog.get(pair);
            if (last == null || now - last > 300_000) {
                lastBlockLog.put(pair, now);
                p.getLogger().info("Blocked breeding " + LvCommand.shortId(a.id) + " + "
                        + LvCommand.shortId(b.id) + ": " + d.reason());
            }
        });
    }

    /** The baby will be born: remember its parents and inherited traits until it spawns. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreed(EntityBreedEvent ev) {
        if (!(ev.getMother() instanceof Villager m) || !(ev.getFather() instanceof Villager f)) return;
        if (!(ev.getEntity() instanceof Villager child)) return;
        safely(() -> {
            FamilyRecord a = p.ensure(m), b = p.ensure(f);
            UUID cid = child.getUniqueId();
            Traits t = Traits.inherit(a.traits, b.traits, cid, p.rules.breeding.inheritanceVariation());
            p.pendingBirths.put(cid, new LivingVillagersPlugin.Birth(a.id, b.id, t));
            // If another plugin cancels the spawn, forget the baby.
            Bukkit.getScheduler().runTaskLater(p, () -> p.pendingBirths.remove(cid), 2L);
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTransform(EntityTransformEvent ev) {
        Entity src = ev.getEntity();
        if (!LivingVillagersPlugin.isVillagerLike(src)) return;
        safely(() -> {
            FamilyRecord r = p.ensure((LivingEntity) src);
            Entity target = ev.getTransformedEntity();
            p.transformedAway.add(src.getUniqueId());
            Bukkit.getScheduler().runTaskLater(p, () -> p.transformedAway.remove(src.getUniqueId()), 2L);
            if (target instanceof Villager || target instanceof ZombieVillager) {
                FamilyRecord.State state = LivingVillagersPlugin.stateOf(target);
                p.graph.transform(r.id, target.getUniqueId(), state);
                p.data.write(target, r);
                p.reactions.memory.copy(src, target);
                p.getLogger().info("Villager " + LvCommand.shortId(r.id) + " is now "
                        + (state == FamilyRecord.State.ZOMBIE ? "a zombie villager" : "cured")
                        + " (" + ev.getTransformReason().name().toLowerCase() + "); identity and family kept");
            } else {
                // e.g. struck by lightning and turned into a witch: the villager is gone.
                p.graph.markDead(r.id, "became-" + target.getType().name().toLowerCase(), null, System.currentTimeMillis());
                p.deaths++;
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(EntityDeathEvent ev) {
        LivingEntity e = ev.getEntity();
        if (!LivingVillagersPlugin.isVillagerLike(e) || p.transformedAway.contains(e.getUniqueId())) return;
        safely(() -> {
            String id = p.data.id(e);
            FamilyRecord r = id != null ? p.graph.get(id) : p.graph.byEntity(e.getUniqueId());
            if (r == null || !r.entity.equals(e.getUniqueId())) return;
            EntityDamageEvent last = e.getLastDamageCause();
            String cause = last == null ? "unknown" : last.getCause().name().toLowerCase();
            Player killer = e.getKiller();
            p.graph.markDead(r.id, cause, killer == null ? null : killer.getUniqueId(), System.currentTimeMillis());
            p.deaths++;
            p.getLogger().info("Death: " + LvCommand.shortId(r.id) + " (" + cause
                    + (killer != null ? ", killed by a player" : "") + "), "
                    + r.children.size() + " children, partner " + (r.partner == null ? "none" : LvCommand.shortId(r.partner)));
        });
    }

    private boolean partnerNearby(String partnerId, Villager near) {
        FamilyRecord pr = p.graph.get(partnerId);
        if (pr == null) return false;
        Entity e = Bukkit.getEntity(pr.entity);
        return e instanceof Villager && e.isValid() && e.getWorld().equals(near.getWorld())
                && e.getLocation().distanceSquared(near.getLocation()) <= p.rules.partnerRange * p.rules.partnerRange;
    }

    /** Never let our bookkeeping break a game event. */
    private void safely(Runnable r) {
        try {
            r.run();
        } catch (Exception ex) {
            p.getLogger().warning("Living Villagers skipped an event: " + ex);
            if (p.rules.debug) ex.printStackTrace();
        }
    }
}
