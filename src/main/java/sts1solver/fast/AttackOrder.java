package sts1solver.fast;

import java.util.Arrays;

/**
 * One-turn direct damage, with permanent-for-this-turn Vulnerable and Wrath.
 * Each card can be used at most once. A card sets its flags after doing damage.
 * Input indices are preserved so a proposed line can be checked by the game.
 */
public final class AttackOrder {
    private static final int MAX_CARDS = 10;
    private static final ThreadLocal<Workspace> WORK = ThreadLocal.withInitial(Workspace::new);
    private static final Result EMPTY = new Result(0, new int[0]);

    private AttackOrder() {}

    public static final class Result {
        public final int damage;
        /** Zero-based indices into the original arrays in play order. */
        public final int[] plays;

        private Result(int damage, int[] plays) {
            this.damage = damage;
            this.plays = plays;
        }
    }

    private static final class Workspace {
        final int[] best = new int[1 << MAX_CARDS];
        final byte[] spent = new byte[1 << MAX_CARDS];
        final byte[] last = new byte[1 << MAX_CARDS];
    }

    /**
     * Maximize damage, then minimize cards used. For a fixed used subset the
     * remaining cards, cost and both multipliers are identical in all orders.
     * Only the largest prefix damage can matter for any continuation.
     */
    public static Result solve(int energy, int[] damage, int[] cost, int bashMask, int eruptionMask) {
        if (energy < 0 || energy > 50 || damage == null || cost == null ||
                damage.length != cost.length || damage.length > MAX_CARDS)
            throw new IllegalArgumentException("Unsupported energy or inconsistent hand size");
        int states = 1 << damage.length;
        if (((bashMask | eruptionMask) & ~(states - 1)) != 0)
            throw new IllegalArgumentException("Flag refers to a card outside this hand");
        int available = 0;
        for (int i = 0; i < damage.length; i++) {
            if (damage[i] < 0 || damage[i] > 50 || cost[i] < 0 || cost[i] > 3)
                throw new IllegalArgumentException("Invalid damage or cost at index " + i);
            if (cost[i] <= energy && (damage[i] > 0 || ((bashMask | eruptionMask) & (1 << i)) != 0))
                available |= 1 << i;
        }
        if (available == 0) return EMPTY;
        Workspace w = WORK.get();
        Arrays.fill(w.best, 0, available + 1, -1);
        w.best[0] = 0;
        w.spent[0] = 0;
        int winner = 0;
        // Adding any card increases the numeric mask, a topological ordering.
        for (int used = 0; used <= available; used++) {
            int total = w.best[used];
            if (total < 0) continue;
            if (total > w.best[winner] || (total == w.best[winner] &&
                    Integer.bitCount(used) < Integer.bitCount(winner))) winner = used;
            int twiceMultiplier = ((used & bashMask) == 0 ? 2 : 3) * ((used & eruptionMask) == 0 ? 1 : 2);
            for (int rest = available ^ used; rest != 0; rest &= rest - 1) {
                int bit = rest & -rest;
                int idx = Integer.numberOfTrailingZeros(bit);
                int spent = w.spent[used] + cost[idx];
                if (spent > energy) continue;
                int next = used | bit;
                int value = total + damage[idx] * twiceMultiplier / 2;
                if (value > w.best[next]) {
                    w.best[next] = value;
                    w.spent[next] = (byte)spent;
                    w.last[next] = (byte)idx;
                }
            }
        }
        if (winner == 0) return EMPTY;
        int[] plays = new int[Integer.bitCount(winner)];
        int mask = winner;
        for (int i = plays.length - 1; i >= 0; i--) {
            int index = w.last[mask];
            plays[i] = index;
            mask ^= 1 << index;
        }
        return new Result(w.best[winner], plays);
    }
}
