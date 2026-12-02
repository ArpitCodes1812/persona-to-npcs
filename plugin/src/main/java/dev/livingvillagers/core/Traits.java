package dev.livingvillagers.core;

import java.util.Random;
import java.util.UUID;

/**
 * A villager's personality: four numbers in 0..1. They are random (seeded by the villager's
 * UUID) or inherited, and never encode any real-world identity group.
 */
public record Traits(double bravery, double friendliness, double greed, double temper) {

    public Traits {
        bravery = clamp(bravery);
        friendliness = clamp(friendliness);
        greed = clamp(greed);
        temper = clamp(temper);
    }

    /** Deterministic traits for a villager nobody bred: the same UUID always gives the same traits. */
    public static Traits rollFor(UUID id) {
        Random rng = rngFor(id);
        // Average of two uniform rolls: a soft bell curve, so extreme personalities are rarer.
        return new Traits(soft(rng), soft(rng), soft(rng), soft(rng));
    }

    /**
     * A baby's traits: the average of both parents plus a small random nudge in
     * [-variation, +variation], seeded by the baby's UUID, then clamped to 0..1.
     */
    public static Traits inherit(Traits a, Traits b, UUID child, double variation) {
        Random rng = rngFor(child);
        double v = Math.max(0, variation);
        return new Traits(
                mix(a.bravery, b.bravery, rng, v),
                mix(a.friendliness, b.friendliness, rng, v),
                mix(a.greed, b.greed, rng, v),
                mix(a.temper, b.temper, rng, v));
    }

    public double[] asArray() {
        return new double[]{bravery, friendliness, greed, temper};
    }

    public static Traits fromArray(double[] a) {
        return new Traits(a[0], a[1], a[2], a[3]);
    }

    private static double mix(double x, double y, Random rng, double variation) {
        return clamp((x + y) / 2 + (rng.nextDouble() * 2 - 1) * variation);
    }

    private static double soft(Random rng) {
        return round((rng.nextDouble() + rng.nextDouble()) / 2);
    }

    private static Random rngFor(UUID id) {
        return new Random(id.getMostSignificantBits() * 31 + id.getLeastSignificantBits());
    }

    static double clamp(double x) {
        if (Double.isNaN(x)) return 0.5;
        return Math.max(0, Math.min(1, x));
    }

    private static double round(double x) {
        return Math.round(x * 1000) / 1000.0;
    }
}
