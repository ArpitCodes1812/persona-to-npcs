package dev.livingvillagers.core;

/** The world rules that govern breeding (from config.yml). */
public record BreedingRules(
        boolean blockRelatives,
        boolean blockHalfSiblings,
        boolean blockGrandparents,
        boolean preferExistingPartners,
        double inheritanceVariation) {

    public static BreedingRules defaults() {
        return new BreedingRules(true, true, true, true, 0.08);
    }
}
