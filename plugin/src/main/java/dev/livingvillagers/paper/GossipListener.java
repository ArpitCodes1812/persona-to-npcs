package dev.livingvillagers.paper;

import dev.livingvillagers.core.Deed;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.entity.ZombieVillager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTransformEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Good deeds villagers can see: curing a zombie villager, and fighting off monsters nearby. */
final class GossipListener implements Listener {
    private static final double DEFEND_RANGE = 24;
    private final LivingVillagersPlugin p;
    private final Map<UUID, Long> lastDefence = new HashMap<>();

    GossipListener(LivingVillagersPlugin p) {
        this.p = p;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCure(EntityTransformEvent ev) {
        if (ev.getTransformReason() != EntityTransformEvent.TransformReason.CURED) return;
        if (!(ev.getEntity() instanceof ZombieVillager z)) return;
        OfflinePlayer who = z.getConversionPlayer();
        Player pl = who == null ? null : who.getPlayer();
        if (pl == null) return;
        UUID cured = ev.getTransformedEntity().getUniqueId();
        Location where = z.getLocation();
        // Next tick the cured villager exists and has its old identity back; it saw who saved it.
        Bukkit.getScheduler().runTask(p, () -> safely(() -> {
            Entity e = Bukkit.getEntity(cured);
            if (e instanceof Villager v && pl.isOnline()) p.gossip.witness(pl, Deed.CURED_VILLAGER, v, where);
        }));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onMonsterKilled(EntityDeathEvent ev) {
        LivingEntity mob = ev.getEntity();
        if (!(mob instanceof Enemy) || LivingVillagersPlugin.isVillagerLike(mob)) return;
        Player pl = mob.getKiller();
        if (pl == null) return;
        safely(() -> {
            long now = System.currentTimeMillis();
            Long last = lastDefence.get(pl.getUniqueId());
            if (last != null && now - last < 60_000) return;
            boolean nearVillage = !mob.getWorld().getNearbyEntities(mob.getLocation(), DEFEND_RANGE, DEFEND_RANGE, DEFEND_RANGE,
                    e -> e instanceof Villager).isEmpty();
            if (!nearVillage) return;
            if (p.gossip.witness(pl, Deed.DEFENDED_VILLAGE, mob, mob.getLocation()) > 0) lastDefence.put(pl.getUniqueId(), now);
        });
    }

    private void safely(Runnable run) {
        try {
            run.run();
        } catch (Exception ex) {
            p.getLogger().warning("Living Villagers skipped a gossip event: " + ex);
        }
    }
}
