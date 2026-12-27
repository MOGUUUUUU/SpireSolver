package sts1solver.search;

/** Lexicographic objective for routes from the same combat snapshot. */
public final class CombatObjective {
    private CombatObjective() {}

    /**
     * Negative means the first route is preferable. Loss is signed opening HP minus
     * final HP, so healing above the opening HP still improves the result.
     * A tie keeps the first route discovered. Neither escape nor a prefix is a win.
     */
    public static int compare(boolean won, boolean escaped, int loss, int potions, int turn,
                              boolean otherWon, boolean otherEscaped, int otherLoss,
                              int otherPotions, int otherTurn) {
        boolean victory = won && !escaped;
        boolean otherVictory = otherWon && !otherEscaped;
        if (victory != otherVictory) return victory ? -1 : 1;
        if (loss != otherLoss) return Integer.compare(loss, otherLoss);
        if (potions != otherPotions) return Integer.compare(potions, otherPotions);
        return Integer.compare(turn, otherTurn);
    }
}
