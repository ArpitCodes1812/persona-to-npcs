package dev.livingvillagers.core;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One villager's identity and family links. The {@code id} is stable for life: it survives
 * zombie infection and curing, which give the entity a new UUID ({@code entity}).
 * Links only ever come from real game events (breeding, bells, deaths).
 */
public final class FamilyRecord {
    public enum State { ALIVE, ZOMBIE, DEAD }

    public final String id;
    public UUID entity;
    public Traits traits;
    /** Parent ids; null for villagers that came from world generation or existed before the plugin. */
    public String parentA, parentB;
    public String partner;
    public final List<String> formerPartners = new ArrayList<>();
    public final List<String> children = new ArrayList<>();
    public int generation;
    public State state = State.ALIVE;
    public long bornAt;
    public long diedAt;
    /** e.g. "player", "zombie", "fall", "lava": the Bukkit damage cause, lower case. */
    public String deathCause;
    /** The player who killed this villager, if any (a gameplay UUID only, never a name). */
    public UUID killedBy;
    /** The bell this villager gathers at ("world:x:y:z"), or null. Same bell = neighbours. */
    public String village;

    public FamilyRecord(String id, UUID entity, Traits traits) {
        this.id = id;
        this.entity = entity;
        this.traits = traits;
    }

    public boolean alive() {
        return state != State.DEAD;
    }

    public boolean isFounder() {
        return parentA == null && parentB == null;
    }

    public List<String> parents() {
        List<String> p = new ArrayList<>(2);
        if (parentA != null) p.add(parentA);
        if (parentB != null) p.add(parentB);
        return p;
    }
}
