package sts1solver.search;

import sts1solver.fast.VictoryOrder;
import sts1solver.fast.vanilla.GrowthPolicy;

/** Lexicographic objective for routes from the same combat snapshot. */
public final class CombatObjective {
    private CombatObjective() {}
    private static GrowthPolicy growth=GrowthPolicy.DEFAULT;
    public static GrowthPolicy growth() { return growth; }
    public static void setGrowth(GrowthPolicy policy) { growth=policy; }
    private static VictoryOrder thiefOrder = VictoryOrder.HP_FIRST;
    public static VictoryOrder thiefOrder() { return thiefOrder; }
    public static void setGoldFirst(boolean enabled) {
        thiefOrder = enabled ? VictoryOrder.GOLD_FIRST : VictoryOrder.HP_FIRST;
    }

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
        return VictoryOrder.HP_FIRST.compare(loss, victory ? expectedHp : 0, potions, 0, turn,
                otherLoss, victory ? otherExpectedHp : 0, otherPotions, 0, otherTurn);
    }
}
