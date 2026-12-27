package sts1solver.fast;

import java.util.Arrays;

/**
 * Exact finite-horizon kernel for one unarmored enemy and fixed, independent hands.
 * Every card costs one energy and deals either positive damage or positive block.
 * Energy, incoming damage and the hand on each turn must be independent of earlier
 * choices. The enemy acts only if alive; block resets between turns. No potions,
 * healing, extra triggers, draws, counters, debuffs, reshuffle effects or carry-over.
 *
 * Eligibility is a caller responsibility. A route computed with hypothetical future
 * hands is only a candidate until replayed in the real game.
 */
public final class FastCombat {
    public static final int MAX_HAND = 10, MAX_TURNS = 128, MAX_ENEMY_HP = 4096;
    private static final int STRIDE = MAX_HAND + 1;
    private static final Result NO_WIN = new Result(0, new int[0][]);
    private static final ThreadLocal<Workspace> WORK = ThreadLocal.withInitial(Workspace::new);

    private FastCombat() {}

    public static final class Result {
        /** False means no victory within the supplied turns under the model above. */
        public final boolean won;
        /** HP immediately after the lethal play, or zero when won is false. */
        public final int finalHp;
        /** One-based turn of victory, or zero when won is false. */
        public final int turns;
        /** Indices in each original hand, not positions after earlier cards have been played. */
        public final int[][] plays;

        private Result(int finalHp, int[][] plays) {
            this.won = finalHp > 0;
            this.finalHp = finalHp;
            this.turns = plays.length;
            this.plays = plays;
        }
    }

    /**
     * Maximize terminal HP, then minimize the turn of victory. All wins use zero
     * potions. Return no partial route when a longer horizon may be needed.
     *
     * For any fixed number of attacks, playing the strongest attacks and spending
     * the remaining energy on the best blocks weakly dominates every permutation.
     * Across turns, a prefix dealing at least as much damage with at least as much
     * remaining HP can imitate all continuations of a weaker prefix. It may even
     * win earlier. This reduces the frontier to at most enemyHp scalar entries.
     */
    public static Result solve(int hp, int enemyHp, int initialBlock, int[] energy,
                               int[] incoming, int[][] damage, int[][] block) {
        if (hp <= 0 || enemyHp <= 0 || enemyHp > MAX_ENEMY_HP || initialBlock < 0 ||
                energy == null || incoming == null || damage == null || block == null ||
                energy.length < 1 || energy.length > MAX_TURNS || incoming.length != energy.length ||
                damage.length != energy.length || block.length != energy.length)
            throw new IllegalArgumentException("Unsupported combat bounds or inconsistent turn counts");

        Workspace w = WORK.get();
        int possible = 0;
        for (int t = 0; t < energy.length; t++) {
            w.prepare(t, energy[t], incoming[t], t == 0 ? initialBlock : 0, damage[t], block[t], enemyHp);
            possible += w.hit[t * STRIDE + w.attackCount[t]];
        }
        if (possible < enemyHp) return NO_WIN;
        if (w.hit[w.attackCount[0]] >= enemyHp) {
            int k = 1;
            while (w.hit[k] < enemyHp) k++;
            return w.route(hp, 0, k, 0, enemyHp);
        }
        if (w.trace.length < energy.length * enemyHp) w.trace = new byte[energy.length * enemyHp];
        int[] prev = w.front, next = w.back;
        prev[0] = hp;
        int high = 0, bestHp = 0, winTurn = -1, winAttacks = 0, beforeKill = 0;
        for (int t = 0; t < energy.length; t++) {
            int base = t * STRIDE, maxAttacks = w.attackCount[t];
            possible -= w.hit[base + maxAttacks];
            int nextHigh = Math.min(enemyHp - 1, high + w.hit[base + maxAttacks]);
            Arrays.fill(next, 0, nextHigh + 1, 0);
            int strongerHp = 0, maxNextHp = 0;
            for (int dealt = high; dealt >= 0; dealt--) {
                int life = prev[dealt];
                if (life <= strongerHp || life <= bestHp) continue;
                strongerHp = life;
                if (dealt + w.hit[base + maxAttacks] >= enemyHp) {
                    // An immediate kill dominates every later win from this state.
                    int k = 1;
                    while (dealt + w.hit[base + k] < enemyHp) k++;
                    if (life == hp) return w.route(hp, t, k, dealt, enemyHp);
                    bestHp = life;
                    winTurn = t;
                    winAttacks = k;
                    beforeKill = dealt;
                    continue;
                }
                for (int k = 0; k <= maxAttacks; k++) {
                    int after = life - w.loss[base + k];
                    if (after <= bestHp) break; // More attacks cannot improve block.
                    int d = dealt + w.hit[base + k];
                    if (d + possible < enemyHp || next[d] >= after) continue;
                    next[d] = after;
                    w.trace[t * enemyHp + d] = (byte) k;
                    maxNextHp = Math.max(maxNextHp, after);
                }
            }
            if (maxNextHp <= bestHp) break;
            int[] swap = prev; prev = next; next = swap;
            high = nextHigh;
        }
        return winTurn < 0 ? NO_WIN : w.route(bestHp, winTurn, winAttacks, beforeKill, enemyHp);
    }

    /** Scratch storage is bounded and isolated by thread. Only the output path escapes. */
    private static final class Workspace {
        final int[] front = new int[MAX_ENEMY_HP], back = new int[MAX_ENEMY_HP];
        final int[] hit = new int[MAX_TURNS * STRIDE], loss = new int[MAX_TURNS * STRIDE];
        final int[] attackCount = new int[MAX_TURNS], guardCount = new int[MAX_TURNS * STRIDE];
        final int[] attacks = new int[MAX_TURNS * STRIDE], guards = new int[MAX_TURNS * STRIDE];
        final int[] uncovered = new int[STRIDE];
        byte[] trace = new byte[0];

        void prepare(int t, int energy, int incoming, int initialBlock, int[] damage, int[] block, int enemyHp) {
            if (energy < 0 || incoming < 0 || damage == null || block == null ||
                    damage.length > MAX_HAND || damage.length != block.length)
                throw new IllegalArgumentException("Invalid hand or resources at turn " + (t + 1));
            int base = t * STRIDE, na = 0, nb = 0;
            for (int i = 0; i < damage.length; i++) {
                if (damage[i] > 0 && block[i] == 0) insert(attacks, base, na++, damage, i);
                else if (block[i] > 0 && damage[i] == 0) insert(guards, base, nb++, block, i);
                else throw new IllegalArgumentException("Expected pure attack or block at turn " + (t + 1));
            }
            attackCount[t] = Math.min(energy, na);
            uncovered[0] = Math.max(0, incoming - initialBlock);
            int useful = 0;
            while (useful < nb && uncovered[useful] > 0) {
                uncovered[useful + 1] = Math.max(0, uncovered[useful] - block[guards[base + useful]]);
                useful++;
            }
            int total = 0;
            for (int k = 0; k <= attackCount[t]; k++) {
                if (k > 0) total += Math.min(enemyHp - total, damage[attacks[base + k - 1]]);
                hit[base + k] = total;
                guardCount[base + k] = Math.min(energy - k, useful);
                loss[base + k] = uncovered[guardCount[base + k]];
            }
        }

        private void insert(int[] out, int offset, int count, int[] values, int index) {
            int n = offset + count;
            while (n > offset && values[out[n - 1]] < values[index]) {
                out[n] = out[n - 1];
                n--;
            }
            out[n] = index;
        }

        Result route(int hp, int winTurn, int lethal, int dealt, int enemyHp) {
            int[][] path = new int[winTurn + 1][];
            for (int t = winTurn; t >= 0; t--) {
                int base = t * STRIDE;
                int na = t == winTurn ? lethal : trace[t * enemyHp + dealt];
                int nb = t == winTurn ? 0 : guardCount[base + na];
                int[] row = path[t] = new int[na + nb];
                System.arraycopy(attacks, base, row, 0, na);
                System.arraycopy(guards, base, row, na, nb);
                if (t != winTurn) dealt -= hit[base + na];
            }
            return new Result(hp, path);
        }
    }
}
