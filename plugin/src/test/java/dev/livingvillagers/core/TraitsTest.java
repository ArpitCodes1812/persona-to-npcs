package dev.livingvillagers.core;

import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TraitsTest {

    @Test
    void sameUuidSameTraits() {
        UUID u = UUID.fromString("0b6f3c2a-1d2e-4f5a-9b8c-7d6e5f4a3b2c");
        assertEquals(Traits.rollFor(u), Traits.rollFor(u));
    }

    @Test
    void traitsInRangeAndVaried() {
        Random rng = new Random(3);
        double min = 1, max = 0, sum = 0;
        int n = 5000;
        for (int i = 0; i < n; i++) {
            Traits t = Traits.rollFor(new UUID(rng.nextLong(), rng.nextLong()));
            for (double d : t.asArray()) {
                assertTrue(d >= 0 && d <= 1);
                min = Math.min(min, d);
                max = Math.max(max, d);
                sum += d;
            }
        }
        assertTrue(min < 0.1 && max > 0.9, "full range should be reachable");
        assertEquals(0.5, sum / (n * 4), 0.02, "traits should centre on 0.5");
    }

    @Test
    void inheritanceStaysInBounds() {
        Traits low = new Traits(0, 0, 0, 0), high = new Traits(1, 1, 1, 1);
        Random rng = new Random(9);
        for (int i = 0; i < 2000; i++) {
            UUID c = new UUID(rng.nextLong(), rng.nextLong());
            Traits t = Traits.inherit(low, low, c, 0.08);
            for (double d : t.asArray()) assertTrue(d >= 0 && d <= 0.08 + 1e-9);
            t = Traits.inherit(low, high, c, 0.08);
            for (double d : t.asArray()) assertTrue(Math.abs(d - 0.5) <= 0.08 + 1e-9);
        }
    }

    @Test
    void clampsNonsense() {
        Traits t = new Traits(-3, 7, Double.NaN, 0.4);
        assertArrayEquals(new double[]{0, 1, 0.5, 0.4}, t.asArray());
    }
}
