package sts1solver.search;

/** Optimistic bound for a minimum-potion incumbent, with no growth or revive.
 * Loss is signed relative to the root. A player already missing HP can
 * finish with negative loss, so clamp only to the actual maximum health.
 */
final class VictoryCut {
    private VictoryCut() {}
    static boolean dominated(int loss,int turn,int minLoss,int maxHeal,int wonLoss,int wonTurn) {
        if (maxHeal < 0 || wonTurn <= 0) return false;
        long bestPossible = Math.max((long)minLoss, (long)loss - maxHeal);
        // At equal settlement HP, an earlier turn cannot improve this
        // minimum-consumption incumbent. wonTurn only marks a real win.
        return bestPossible >= wonLoss;
    }
}
