package dev.livingvillagers.paper;

import dev.livingvillagers.core.Deed;
import dev.livingvillagers.core.FamilyRecord;
import io.papermc.paper.event.player.PlayerTradeEvent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Player actions toward villagers → reactions. Family members nearby react too: hurt a child
 * and its parents turn hostile; kill a villager and its family grieves and holds a grudge.
 */
final class ReactionListener implements Listener {
    private final LivingVillagersPlugin p;
    private final ReactionService r;

    ReactionListener(LivingVillagersPlugin p, ReactionService r) {
        this.p = p;
        this.r = r;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEntityEvent ev) {
        if (ev.getHand() != EquipmentSlot.HAND || !(ev.getRightClicked() instanceof Villager v)) return;
        Player pl = ev.getPlayer();
        safely(() -> {
            if (!r.throttled(v, pl, "interact", 8)) r.react(pl, v, "interact", null);
            // A villager who refuses you won't open the trade screen.
            if (r.actions.isRefusing(v, pl)) ev.setCancelled(true);
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTrade(PlayerTradeEvent ev) {
        if (!(ev.getVillager() instanceof Villager v)) return;
        Player pl = ev.getPlayer();
        safely(() -> {
            if (!r.throttled(v, pl, "trade", 20)) r.react(pl, v, "trade", null);
        });
    }

    /** A villager picks up food a player threw to it: a gift. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent ev) {
        if (!(ev.getEntity() instanceof Villager v)) return;
        Item item = ev.getItem();
        UUID thrower = item.getThrower();
        Player pl = thrower == null ? null : Bukkit.getPlayer(thrower);
        if (pl == null) return;
        safely(() -> {
            if (!r.throttled(v, pl, "gift_deed", 60)) p.gossip.witness(pl, Deed.GIFT, v, v.getLocation());
            if (!r.throttled(v, pl, "gift", 3)) r.react(pl, v, "gift", null);
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent ev) {
        if (!(ev.getEntity() instanceof Villager v)) return;
        Player pl = attacker(ev.getDamager());
        if (pl == null) return;
        safely(() -> {
            r.facts.countHit(pl);
            // A killing blow is handled as a death below, not as a hit.
            if (v.getHealth() - ev.getFinalDamage() <= 0) return;
            // Witnesses (the victim included) remember it; repeated blows count as one deed.
            if (!r.throttled(v, pl, "hit_deed", 30)) {
                p.gossip.witness(pl, v.isAdult() ? Deed.HURT_VILLAGER : Deed.HURT_CHILD, v, v.getLocation());
            }
            if (!r.throttled(v, pl, "hit", 1)) r.react(pl, v, "hit", null);
            FamilyRecord victim = p.ensure(v);
            for (Relative rel : relativesNear(victim, v)) {
                if (!r.throttled(rel.entity(), pl, "family_hurt", 3)) r.react(pl, rel.entity(), "family_hurt", rel.relation());
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(EntityDeathEvent ev) {
        if (!(ev.getEntity() instanceof Villager v)) return;
        Player pl = v.getKiller();
        if (pl == null) return;
        safely(() -> {
            FamilyRecord victim = p.graph.byEntity(v.getUniqueId());
            if (victim == null) return;
            p.gossip.witness(pl, Deed.KILLED_VILLAGER, v, v.getLocation());
            for (Relative rel : relativesNear(victim, v)) r.react(pl, rel.entity(), "family_killed", rel.relation());
        });
    }

    record Relative(LivingEntity entity, String relation) { }

    /**
     * Loaded relatives within familyRange of the victim, with what the victim is to them.
     * Only those close enough to see it react now; the rest hear later, through gossip.
     */
    List<Relative> relativesNear(FamilyRecord victim, LivingEntity where) {
        List<Relative> out = new ArrayList<>();
        double r2 = p.rules.familyRange * p.rules.familyRange;
        List<String> ids = new ArrayList<>(victim.parents());
        ids.addAll(victim.children);
        if (victim.partner != null) ids.add(victim.partner);
        p.graph.siblings(victim.id).forEach(s -> ids.add(s.id));
        for (String id : ids) {
            FamilyRecord rel = p.graph.get(id);
            if (rel == null || rel.state != FamilyRecord.State.ALIVE) continue;
            Entity e = Bukkit.getEntity(rel.entity);
            if (!(e instanceof Villager rv) || !rv.isValid() || !rv.getWorld().equals(where.getWorld())) continue;
            if (rv.getLocation().distanceSquared(where.getLocation()) > r2) continue;
            out.add(new Relative(rv, relationTo(rel, victim)));
        }
        return out;
    }

    /** What the victim is to the observer. */
    static String relationTo(FamilyRecord observer, FamilyRecord victim) {
        if (victim.parents().contains(observer.id)) return "child";
        if (observer.parents().contains(victim.id)) return "parent";
        if (Objects.equals(observer.partner, victim.id)) return "partner";
        return "sibling";
    }

    private static Player attacker(Entity damager) {
        if (damager instanceof Player pl) return pl;
        if (damager instanceof Projectile proj && proj.getShooter() instanceof Player pl) return pl;
        return null;
    }

    private void safely(Runnable run) {
        try {
            run.run();
        } catch (Exception ex) {
            p.getLogger().warning("Living Villagers skipped a reaction: " + ex);
            if (p.rules.debug) ex.printStackTrace();
        }
    }
}
