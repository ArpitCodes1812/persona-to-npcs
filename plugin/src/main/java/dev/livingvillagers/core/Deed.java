package dev.livingvillagers.core;

import java.util.Locale;

/**
 * Things a player can be seen doing. Only these travel as gossip, and only after a villager
 * really witnessed them. Values are how much the deed moves a villager's opinion (-100..100).
 */
public enum Deed {
    KILLED_VILLAGER(-60, "killed a villager"),
    HURT_CHILD(-40, "hurt a child"),
    HURT_VILLAGER(-20, "attacked a villager"),
    CURED_VILLAGER(40, "cured a zombie villager"),
    DEFENDED_VILLAGE(15, "fought off monsters near the village"),
    GIFT(8, "gave a villager a gift");

    public final int value;
    public final String words;

    Deed(int value, String words) {
        this.value = value;
        this.words = words;
    }

    /** The id used in JSON and by the API ("killed_villager"). */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Deed fromId(String id) {
        return valueOf(id.toUpperCase(Locale.ROOT));
    }
}
