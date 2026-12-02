package dev.livingvillagers.paper;

import dev.livingvillagers.core.BreedingRules;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.logging.Logger;

/** The world rules from config.yml, read once per load/reload. */
final class WorldRules {
    final BreedingRules breeding;
    final double partnerRange;
    final int blockedCooldownTicks;
    final int villageScanSeconds;
    final int saveSeconds;
    final boolean debug;

    // Reactions and memory
    final double drama;
    final double memoryHalfLifeHours;
    final int cooldownSeconds;
    final double hearingRadius;
    final double familyRange;
    final double fightBackDamage;
    final Material giftItem;

    // AI line writer
    final boolean aiEnabled;
    final String apiUrl;
    final int timeoutSeconds;
    final int maxAiCallsPerMinute;

    WorldRules(FileConfiguration c, Logger log) {
        breeding = new BreedingRules(
                c.getBoolean("breeding.blockRelatives", true),
                c.getBoolean("breeding.blockHalfSiblings", true),
                c.getBoolean("breeding.blockGrandparents", true),
                c.getBoolean("breeding.preferExistingPartners", true),
                clamp(c.getDouble("breeding.inheritanceVariation", 0.08), 0, 0.5));
        partnerRange = Math.max(0, c.getDouble("breeding.partnerRange", 64));
        blockedCooldownTicks = Math.max(0, c.getInt("breeding.cooldownAfterBlockSeconds", 300)) * 20;
        villageScanSeconds = Math.max(5, c.getInt("villages.scanSeconds", 30));
        saveSeconds = Math.max(30, c.getInt("storage.saveSeconds", 300));
        debug = c.getBoolean("debug", false);

        drama = clamp(c.getDouble("reactions.drama", 1.0), 0, 3);
        memoryHalfLifeHours = clamp(c.getDouble("reactions.memoryHalfLifeHours", 72), 0, 100000);
        cooldownSeconds = Math.max(0, c.getInt("reactions.cooldownSeconds", 4));
        hearingRadius = clamp(c.getDouble("reactions.hearingRadius", 16), 1, 128);
        familyRange = clamp(c.getDouble("reactions.familyRange", 24), 0, 128);
        fightBackDamage = clamp(c.getDouble("reactions.fightBackDamage", 1.0), 0, 10);
        Material gift = Material.matchMaterial(c.getString("reactions.giftItem", "BREAD"));
        if (gift == null || !gift.isItem()) {
            log.warning("reactions.giftItem is not an item; using BREAD");
            gift = Material.BREAD;
        }
        giftItem = gift;

        aiEnabled = c.getBoolean("ai.enabled", true);
        apiUrl = c.getString("ai.apiUrl", "https://persona-to-npcs.vercel.app").trim();
        timeoutSeconds = (int) clamp(c.getInt("ai.timeoutSeconds", 10), 1, 30);
        maxAiCallsPerMinute = Math.max(0, c.getInt("ai.maxCallsPerMinute", 30));
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
