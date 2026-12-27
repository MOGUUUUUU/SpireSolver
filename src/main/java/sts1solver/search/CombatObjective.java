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
        return compare(won, escaped, loss, 0, potions, turn,
                otherWon, otherEscaped, otherLoss, 0, otherPotions, otherTurn);
    }

    /**
     * At equal adjusted loss keep the extra bottle, even if drinking ends the fight earlier.
     * Each additional SMART drink must therefore beat its estimate. Victory takes priority
     * over any estimate. Keep signed combat damage separate from this comparison.
     */
    public static int compare(boolean won, boolean escaped, int loss, int expectedHp, int potions, int turn,
                              boolean otherWon, boolean otherEscaped, int otherLoss, int otherExpectedHp,
                              int otherPotions, int otherTurn) {
        boolean victory = won && !escaped;
        boolean otherVictory = otherWon && !otherEscaped;
        if (victory != otherVictory) return victory ? -1 : 1;
        int cost = victory ? Long.compare((long) loss + expectedHp, (long) otherLoss + otherExpectedHp)
                : Integer.compare(loss, otherLoss);
        if (cost != 0) return cost;
        if (potions != otherPotions) return Integer.compare(potions, otherPotions);
        if (loss != otherLoss) return Integer.compare(loss, otherLoss);
        return Integer.compare(turn, otherTurn);
    }
}
