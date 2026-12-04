package dev.livingvillagers.core;

import java.util.UUID;

/**
 * One villager's knowledge of one deed: seen with its own eyes (hops 0) or heard from someone
 * (hops = how many retellings away from the witness). Strength 0..100 is what it was when heard;
 * it fades from there with time.
 */
public record Rumor(UUID player, Deed deed, String subject, long occurredAt,
                    double strength, int hops, long heardAt) {

    /** Same deed, whoever told it. */
    public String key() {
        return player + "|" + deed.id() + "|" + subject + "|" + occurredAt;
    }

    public boolean saw() {
        return hops == 0;
    }

    /** Strength now, after time-fading. */
    public double strengthAt(long now, double halfLifeHours) {
        if (halfLifeHours <= 0 || now <= heardAt) return strength;
        double hours = (now - heardAt) / 3_600_000.0;
        return strength * Math.pow(0.5, hours / halfLifeHours);
    }

    /** The story as the next villager hears it: one step further from the truth, and weaker. */
    public Rumor retold(long now, GossipRules rules) {
        return new Rumor(player, deed, subject, occurredAt,
                strengthAt(now, rules.halfLifeHours()) * rules.retellFactor(), hops + 1, now);
    }
}
