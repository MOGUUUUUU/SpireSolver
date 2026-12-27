package sts1solver.fast;

import java.util.Arrays;
import java.util.Locale;
import java.util.Random;

/** Deterministic differential suite. Add --bench for timing on a separate corpus. */
public final class FastCombatTest {
    private static final long SEED = 0x51a72026L;
    private static volatile long sink;

    private static class Fight {
        final int hp, target, shield;
        final int[] energy, incoming;
        final int[][] damage, block;
        Fight(int hp, int target, int shield, int[] energy, int[] incoming, int[][] damage, int[][] block) {
            this.hp = hp; this.target = target; this.shield = shield;
            this.energy = energy; this.incoming = incoming; this.damage = damage; this.block = block;
        }
        FastCombat.Result solve() {
            return FastCombat.solve(hp, target, shield, energy, incoming, damage, block);
        }
        @Override public String toString() {
            return "hp=" + hp + " target=" + target + " shield=" + shield + " energy=" + Arrays.toString(energy)
                    + " incoming=" + Arrays.toString(incoming) + " damage=" + Arrays.deepToString(damage)
                    + " block=" + Arrays.deepToString(block);
        }
    }

    /**
     * Independent DFS on card slots. It can end early, skip attacks, and play blocks
     * before the lethal card. Mode 0 enumerates all ordered plays. Mode 1 eliminates
     * permutations via increasing slot order. Mode 2 additionally remembers the
     * highest HP seen at each turn start for a fixed amount of enemy HP.
     */
    private static final class Oracle {
        private final Fight f;
        private final boolean subsets;
        private final int[] memo;
        int bestHp, bestTurn;
        long nodes;
        Oracle(Fight f, int mode) {
            this.f = f;
            this.subsets = mode != 0;
            this.memo = mode == 2 ? new int[f.energy.length * f.target] : null;
            explore(0, f.hp, f.target, f.shield, f.energy[0], 0, 0);
        }
        void explore(int t, int hp, int enemy, long guard, int energy, int mask, int first) {
            ++nodes;
            if (enemy <= 0) {
                if (hp > bestHp || (hp == bestHp && t + 1 < bestTurn)) {
                    bestHp = hp;
                    bestTurn = t + 1;
                }
                return;
            }
            if (memo != null && mask == 0) {
                int key = t * f.target + enemy - 1;
                if (memo[key] >= hp) return;
                memo[key] = hp;
            }
            if (t + 1 < f.energy.length) {
                int after = hp - (int)Math.max(0L, f.incoming[t] - guard);
                if (after > 0) explore(t + 1, after, enemy, 0, f.energy[t + 1], 0, 0);
            }
            if (energy == 0) return;
            for (int i = first; i < f.damage[t].length; i++) {
                if ((mask & (1 << i)) != 0) continue;
                explore(t, hp, enemy - f.damage[t][i], guard + f.block[t][i], energy - 1,
                        mask | (1 << i), subsets ? i + 1 : 0);
            }
        }
    }

    private static Fight generate(Random rng, boolean bench, boolean extended) {
        int n = bench ? 3 : extended ? 4 + rng.nextInt(10) : 1 + rng.nextInt(3);
        int[][] damage = new int[n][], block = new int[n][];
        int[] incoming = new int[n], energy = new int[n];
        for (int t = 0; t < n; t++) {
            int hand = bench ? 5 : extended ? rng.nextInt(8) : rng.nextInt(6);
            damage[t] = new int[hand];
            block[t] = new int[hand];
            for (int i = 0; i < hand; i++) {
                boolean attack = bench ? i < 2 || (i == 2 && rng.nextBoolean()) : rng.nextBoolean();
                if (attack) damage[t][i] = bench ? (rng.nextBoolean() ? 6 : 9) : 1 + rng.nextInt(12);
                else block[t][i] = bench ? (rng.nextBoolean() ? 5 : 8) : 1 + rng.nextInt(12);
            }
            energy[t] = bench ? 3 : extended ? rng.nextInt(6) : rng.nextInt(4);
            incoming[t] = rng.nextInt(20);
        }
        return new Fight(bench ? 50 : rng.nextInt(extended ? 100 : 30) + 1,
                bench ? 36 + rng.nextInt(15) : 1 + rng.nextInt(extended ? 128 : 32),
                rng.nextInt(8), energy, incoming, damage, block);
    }

    /** Replay the actual indices, independently of the path reconstruction logic. */
    private static void checkRoute(Fight f, FastCombat.Result result) {
        if (!result.won) {
            check(result.turns == 0 && result.plays.length == 0 && result.finalHp == 0, "No-win sentinel", f);
            return;
        }
        int hp = f.hp, enemy = f.target;
        check(result.turns <= f.energy.length && result.turns == result.plays.length, "Bad turn count", f);
        for (int t = 0; t < result.turns; t++) {
            long guard = t == 0 ? f.shield : 0;
            int mask = 0;
            int[] cards = result.plays[t];
            check(cards.length <= f.energy[t], "Excess energy", f);
            for (int i : cards) {
                check(i >= 0 && i < f.damage[t].length && (mask & (1 << i)) == 0, "Bad index", f);
                check(enemy > 0 && hp > 0, "Play after combat", f);
                mask |= 1 << i;
                enemy -= f.damage[t][i];
                guard += f.block[t][i];
            }
            if (t + 1 < result.turns) {
                check(enemy > 0, "Extra turn", f);
                hp -= (int)Math.max(0L, f.incoming[t] - guard);
                check(hp > 0, "Died before lethal", f);
            }
        }
        check(enemy <= 0 && hp == result.finalHp, "Bad terminal state", f);
    }

    private static void check(boolean condition, String reason, Fight f) {
        if (!condition) throw new AssertionError(reason + ": " + f);
    }

    private static void differential(Fight f) {
        Oracle expected = new Oracle(f, f.energy.length > 3 ? 2 : 0);
        FastCombat.Result actual = f.solve();
        if (actual.finalHp != expected.bestHp || actual.turns != expected.bestTurn
                || actual.won != (expected.bestHp > 0))
            throw new AssertionError("Expected HP/turn " + expected.bestHp + "/" + expected.bestTurn
                    + " got " + actual.finalHp + "/" + actual.turns + ": " + f);
        checkRoute(f, actual);
    }

    private static void invalid(Fight f) {
        try {
            f.solve();
            throw new AssertionError("Accepted invalid input: " + f);
        } catch (IllegalArgumentException expected) { /* rejected before entering the kernel */ }
    }

    private static void edges() {
        // Blocking first gains HP at the expense of an extra turn.
        differential(new Fight(8, 12, 1, new int[]{1, 1, 1}, new int[]{7, 0, 99},
            new int[][]{{6, 0}, {6}, {6}}, new int[][]{{0, 6}, {0}, {0}}));
        // An inherited shield can make the faster route optimal.
        differential(new Fight(1, 12, 7, new int[]{1, 1, 1}, new int[]{7, 0, 99},
            new int[][]{{6, 0}, {6}, {6}}, new int[][]{{0, 5}, {0}, {0}}));
        differential(new Fight(7, 14, 0, new int[]{1, 1}, new int[]{7, 0},
            new int[][]{{7}, {7}}, new int[][]{{0}, {0}}));
        differential(new Fight(1, 1, Integer.MAX_VALUE, new int[]{0, 2}, new int[]{Integer.MAX_VALUE, 1},
            new int[][]{{}, {Integer.MAX_VALUE, 2}}, new int[][]{{}, {0, 0}}));
        differential(new Fight(1, 4096, 0, new int[]{2, 2}, new int[]{Integer.MAX_VALUE, 0},
            new int[][]{{0, 0}, {4095, Integer.MAX_VALUE}},
            new int[][]{{Integer.MAX_VALUE, 6}, {0, 0}}));
        invalid(new Fight(1, 1, 0, new int[]{1}, new int[]{0}, new int[][]{{1}}, new int[][]{{1}}));
        invalid(new Fight(1, 1, 0, new int[]{1}, new int[]{0}, new int[][]{{0}}, new int[][]{{0}}));
        invalid(new Fight(1, 1, 0, new int[]{1}, new int[]{0}, new int[][]{{1}}, new int[][]{{}}));
        // A first-turn kill cannot hide an invalid later row.
        invalid(new Fight(1, 1, 0, new int[]{1, 1}, new int[]{0, 0},
            new int[][]{{1}, {-1}}, new int[][]{{0}, {0}}));

        int n = FastCombat.MAX_TURNS;
        int[][] dmg = new int[n][10], shield = new int[n][10];
        int[] energy = new int[n], incoming = new int[n];
        for (int t = 0; t < n; t++) {
            Arrays.fill(dmg[t], 4);
            energy[t] = 8;
        }
        Fight longFight = new Fight(1, 4096, 0, energy, incoming, dmg, shield);
        FastCombat.Result longResult = longFight.solve();
        check(longResult.turns == n && longResult.finalHp == 1, "Upper bound", longFight);
        checkRoute(longFight, longResult);
    }

    private static long batch(Fight[] corpus, int mode, int repeats) {
        long value = 0;
        long start = System.nanoTime();
        for (int k = 0; k < repeats; k++) {
            for (Fight f : corpus) {
                if (mode == 3) {
                    FastCombat.Result result = f.solve();
                    value += result.finalHp * 100L + result.turns;
                } else {
                    Oracle o = new Oracle(f, mode);
                    value += o.bestHp * 100L + o.bestTurn;
                }
            }
        }
        sink = value;
        return (System.nanoTime() - start) / (corpus.length * repeats);
    }

    private static void benchmark() {
        Random rng = new Random(SEED + 1);
        Fight[] corpus = new Fight[32];
        long[] nodes = new long[3];
        int wins = 0;
        for (int i = 0; i < corpus.length; i++) {
            Fight f = corpus[i] = generate(rng, true, false);
            FastCombat.Result result = f.solve();
            checkRoute(f, result);
            if (result.won) wins++;
            for (int m = 0; m < 3; m++) {
                Oracle o = new Oracle(f, m);
                check(o.bestHp == result.finalHp && o.bestTurn == result.turns, "Benchmark mismatch", f);
                nodes[m] += o.nodes;
            }
        }
        System.out.printf(Locale.ROOT, "Fixed hands, 3 turns x 5 cards, 3 energy; %d/%d wins. "
                + "Nodes per fight: ordered=%d, subsets=%d, memoized=%d.%n", wins, corpus.length,
                nodes[0] / corpus.length, nodes[1] / corpus.length, nodes[2] / corpus.length);
        int[] repeats = {1, 8, 16, 1024};
        String[] labels = {"Ordered DFS", "Subset DFS", "Memoized subset DFS", "FastCombat"};
        long[][] times = new long[4][9];
        for (int b = -3; b < times[0].length; b++) {
            for (int i = 0; i < 4; i++) {
                int m = (i + b + 4) % 4;
                long time = batch(corpus, m, repeats[m]);
                if (b >= 0) times[m][b] = time;
            }
        }
        for (int m = 0; m < 4; m++) {
            Arrays.sort(times[m]);
            System.out.printf(Locale.ROOT, "%s, 9 batch means ns/fight: median=%d min=%d max=%d%n",
                    labels[m], times[m][4], times[m][0], times[m][8]);
        }
        System.out.printf(Locale.ROOT, "Model only: %.1fx vs ordered DFS, %.1fx vs subset DFS, %.1fx vs memoized subset DFS. "
                + "Excludes game integration, state extraction and replay.%n",
                (double) times[0][4] / times[3][4], (double) times[1][4] / times[3][4],
                (double) times[2][4] / times[3][4]);
    }

    public static void main(String[] args) {
        edges();
        Random rng = new Random(SEED);
        for (int i = 0; i < 10000; i++) differential(generate(rng, false, false));
        for (int i = 0; i < 3000; i++) differential(generate(rng, false, true));
        System.out.println("FastCombatTest OK: 10000 ordered-DFS cases, 3000 longer memoized-DFS cases, boundary checks");
        if (args.length > 0 && "--bench".equals(args[0])) benchmark();
    }
}
