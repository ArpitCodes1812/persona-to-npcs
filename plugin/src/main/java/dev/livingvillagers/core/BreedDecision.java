package dev.livingvillagers.core;

/** Whether two villagers may have a baby, and why not. */
public record BreedDecision(boolean allowed, String reason) {
    public static BreedDecision allow() {
        return new BreedDecision(true, "ok");
    }

    public static BreedDecision deny(String reason) {
        return new BreedDecision(false, reason);
    }
}
