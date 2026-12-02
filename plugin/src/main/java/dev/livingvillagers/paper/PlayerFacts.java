package dev.livingvillagers.paper;

import com.destroystokyo.paper.entity.villager.Reputation;
import com.destroystokyo.paper.entity.villager.ReputationType;
import dev.livingvillagers.core.ReactionRules;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Statistic;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.UUID;

/**
 * Gameplay facts about a player, and nothing else. Name, skin, locale, IP and chat are never
 * read here, so they can't reach the rules or the API.
 */
final class PlayerFacts {
    private final NamespacedKey hitsKey;

    PlayerFacts(Plugin plugin) {
        hitsKey = new NamespacedKey(plugin, "villagers_hit");
    }

    void countHit(Player p) {
        Integer n = p.getPersistentDataContainer().get(hitsKey, PersistentDataType.INTEGER);
        p.getPersistentDataContainer().set(hitsKey, PersistentDataType.INTEGER, (n == null ? 0 : n) + 1);
    }

    ReactionRules.Player build(Player p, LivingEntity villager) {
        ItemStack held = p.getInventory().getItemInMainHand();
        Material m = held.getType();
        Integer hits = p.getPersistentDataContainer().get(hitsKey, PersistentDataType.INTEGER);
        @SuppressWarnings("deprecation") double max = p.getMaxHealth();
        int healthPct = (int) Math.round(Math.max(0, Math.min(100, p.getHealth() / Math.max(1, max) * 100)));
        return new ReactionRules.Player(
                p.getLevel(),
                healthPct,
                armorTier(p),
                isWeapon(m),
                m == Material.AIR ? null : m.getKey().getKey(),
                villager instanceof Villager v ? reputation(v, p.getUniqueId()) : 0,
                p.getStatistic(Statistic.KILL_ENTITY, EntityType.VILLAGER),
                hits == null ? 0 : hits);
    }

    /** 0 = no armour ... 5 = full netherite (average over the four slots). */
    static int armorTier(Player p) {
        int sum = 0;
        for (ItemStack piece : p.getInventory().getArmorContents()) {
            if (piece == null) continue;
            String n = piece.getType().name();
            if (n.startsWith("NETHERITE_")) sum += 5;
            else if (n.startsWith("DIAMOND_")) sum += 4;
            else if (n.startsWith("IRON_")) sum += 3;
            else if (n.startsWith("CHAINMAIL_") || n.startsWith("GOLDEN_") || n.equals("TURTLE_HELMET")) sum += 2;
            else if (n.startsWith("LEATHER_")) sum += 1;
        }
        return Math.round(sum / 4f);
    }

    static boolean isWeapon(Material m) {
        String n = m.name();
        return n.endsWith("_SWORD") || n.endsWith("_AXE") || n.equals("MACE") || n.equals("TRIDENT")
                || n.equals("BOW") || n.equals("CROSSBOW");
    }

    /** Vanilla villager gossip about this player, weighted like the game does, -100..100. */
    static int reputation(Villager v, UUID player) {
        Reputation r = v.getReputation(player);
        if (r == null) return 0;
        int score = 5 * r.getReputation(ReputationType.MAJOR_POSITIVE)
                + r.getReputation(ReputationType.MINOR_POSITIVE)
                + r.getReputation(ReputationType.TRADING)
                - r.getReputation(ReputationType.MINOR_NEGATIVE)
                - 5 * r.getReputation(ReputationType.MAJOR_NEGATIVE);
        return Math.max(-100, Math.min(100, score));
    }
}
