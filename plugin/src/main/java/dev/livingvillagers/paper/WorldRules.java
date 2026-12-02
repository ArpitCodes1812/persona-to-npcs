package dev.livingvillagers.paper;

import dev.livingvillagers.core.BreedingRules;
import org.bukkit.configuration.file.FileConfiguration;

/** The world rules from config.yml, read once per load/reload. */
final class WorldRules {
    final BreedingRules breeding;
    final double partnerRange;
    final int blockedCooldownTicks;
    final int villageScanSeconds;
    final int saveSeconds;
    final boolean debug;

    WorldRules(FileConfiguration c) {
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
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
