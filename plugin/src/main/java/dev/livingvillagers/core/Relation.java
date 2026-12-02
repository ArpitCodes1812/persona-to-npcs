package dev.livingvillagers.core;

/** How two villagers are related by blood, from the closest tie down. */
public enum Relation {
    SELF, PARENT_CHILD, SIBLING, HALF_SIBLING, GRANDPARENT, NONE;

    public String label() {
        return name().toLowerCase().replace('_', '-');
    }
}
