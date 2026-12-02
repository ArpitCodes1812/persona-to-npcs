package dev.livingvillagers.paper;

import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantInventory;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Turns a decided action into something the villager actually does. Main thread only. */
final class ActionApplier {
    private static final long REFUSE_MS = 60_000;
    private final LivingVillagersPlugin p;
    private final Map<String, Long> refusing = new ConcurrentHashMap<>();

    ActionApplier(LivingVillagersPlugin p) {
        this.p = p;
    }

    boolean isRefusing(Entity v, Player pl) {
        Long until = refusing.get(v.getUniqueId() + ":" + pl.getUniqueId());
        return until != null && until > System.currentTimeMillis();
    }

    /** Returns a short description for logs. */
    String apply(String action, Player pl, LivingEntity v) {
        return switch (action) {
            case "flee" -> flee(pl, v);
            case "refuse_trade" -> refuseTrade(pl, v);
            case "discount" -> discount(pl, v);
            case "call_guards" -> callGuards(pl, v);
            case "fight_back" -> fightBack(pl, v);
            case "give_item" -> giveItem(pl, v);
            default -> "none";
        };
    }

    /** Run to a point ~12 blocks directly away from the player. */
    private String flee(Player pl, LivingEntity v) {
        if (!(v instanceof Mob mob)) return "flee (can't move)";
        Vector away = v.getLocation().toVector().subtract(pl.getLocation().toVector()).setY(0);
        if (away.lengthSquared() < 0.01) away = new Vector(1, 0, 0);
        Location target = v.getLocation().add(away.normalize().multiply(12));
        target.setY(v.getWorld().getHighestBlockYAt(target) + 1);
        mob.getPathfinder().moveTo(target, 1.4);
        v.getWorld().playSound(v.getLocation(), Sound.ENTITY_VILLAGER_HURT, 1f, 1.3f);
        return "flee";
    }

    /** Close the trade screen and refuse to reopen it for a minute. */
    private String refuseTrade(Player pl, LivingEntity v) {
        refusing.put(v.getUniqueId() + ":" + pl.getUniqueId(), System.currentTimeMillis() + REFUSE_MS);
        if (pl.getOpenInventory().getTopInventory() instanceof MerchantInventory mi && mi.getHolder() == v) pl.closeInventory();
        if (v instanceof Villager vv) vv.shakeHead();
        v.getWorld().playSound(v.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
        return "refuse_trade";
    }

    /** Vanilla discount mechanic: Hero of the Village lowers this player's prices for 2 minutes. */
    private String discount(Player pl, LivingEntity v) {
        refusing.remove(v.getUniqueId() + ":" + pl.getUniqueId());
        pl.addPotionEffect(new PotionEffect(PotionEffectType.HERO_OF_THE_VILLAGE, 20 * 120, 0, false, false, true));
        v.getWorld().playSound(v.getLocation(), Sound.ENTITY_VILLAGER_YES, 1f, 1f);
        return "discount";
    }

    /** Nearby iron golems target the player. */
    private String callGuards(Player pl, LivingEntity v) {
        int called = 0;
        for (Entity e : v.getNearbyEntities(24, 8, 24)) {
            if (e instanceof IronGolem golem) {
                golem.setTarget(pl);
                called++;
            }
        }
        v.getWorld().playSound(v.getLocation(), Sound.ENTITY_VILLAGER_HURT, 1.5f, 0.8f);
        return "call_guards (" + called + " golems answered)";
    }

    /** Shove the player away, with a little damage (configurable, 0 = shove only). */
    private String fightBack(Player pl, LivingEntity v) {
        Vector push = pl.getLocation().toVector().subtract(v.getLocation().toVector()).setY(0);
        if (push.lengthSquared() < 0.01) push = new Vector(0, 0, 1);
        pl.setVelocity(push.normalize().multiply(0.9).setY(0.35));
        if (p.rules.fightBackDamage > 0) pl.damage(p.rules.fightBackDamage, v);
        v.swingMainHand();
        v.getWorld().playSound(v.getLocation(), Sound.ENTITY_VILLAGER_NO, 1.2f, 0.7f);
        return "fight_back";
    }

    /** Toss the configured gift item towards the player. */
    private String giveItem(Player pl, LivingEntity v) {
        Location from = v.getEyeLocation();
        var item = v.getWorld().dropItem(from, new ItemStack(p.rules.giftItem, 1));
        item.setVelocity(pl.getLocation().toVector().subtract(from.toVector()).normalize().multiply(0.3).setY(0.2));
        item.setThrower(v.getUniqueId());
        v.getWorld().playSound(v.getLocation(), Sound.ENTITY_VILLAGER_CELEBRATE, 1f, 1f);
        return "give_item";
    }
}
