package dev.livingvillagers.core;

/** World rules for witnesses and gossip (config.yml → gossip.*). */
public record GossipRules(
        /** Each retelling keeps this share of the story's strength (0..1). */
        double retellFactor,
        /** A story is never passed on more than this many times from the witness. */
        int maxHops,
        /** Stories weaker than this (0..100) are forgotten. */
        double minStrength,
        /** Stories lose half their strength every this many hours. */
        double halfLifeHours,
        /** Each tick, every villager tells this many of its contacts. */
        int contactsPerTick,
        /** World-wide reputation halves at this distance (blocks) from where a deed happened. */
        double worldRange,
        /** Most stories one villager keeps; the weakest are forgotten first. */
        int maxRumors) {

    public static GossipRules defaults() {
        return new GossipRules(0.7, 3, 15, 48, 2, 256, 24);
    }
}
