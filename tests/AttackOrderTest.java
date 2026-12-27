package sts1solver.fast;

import java.util.Arrays;
import java.util.Random;

/** Exhaustively enumerate all affordable ordered plays on small hands. */
public final class AttackOrderTest {
    private final int[] damage, cost;
    private final int bash, eruption;
    private int best, length;

    private AttackOrderTest(int energy, int[] damage, int[] cost, int bash, int eruption) {
        this.damage = damage;
        this.cost = cost;
        this.bash = bash;
        this.eruption = eruption;
        enumerate(energy, 0, 0, 0, false, false);
        check(energy, damage, cost, bash, eruption, best, length);
    }

    private void enumerate(int energy, int used, int amount, int count, boolean vulnerable, boolean wrath) {
        if (amount > best || (amount == best && count < length)) {
            best = amount;
            length = count;
        }
        for (int i = 0; i < damage.length; i++) {
            int bit = 1 << i;
            if ((used & bit) != 0 || cost[i] > energy) continue;
            int hit = damage[i] * (wrath ? 2 : 1);
            if (vulnerable) hit += hit / 2;
            enumerate(energy - cost[i], used | bit, amount + hit, count + 1,
                    vulnerable || (bash & bit) != 0, wrath || (eruption & bit) != 0);
        }
    }

    private static void check(int energy, int[] damage, int[] cost, int bash, int eruption, int best, int length) {
        AttackOrder.Result result = AttackOrder.solve(energy, damage, cost, bash, eruption);
        if (result.damage != best || result.plays.length != length)
            throw new AssertionError("Expected " + best + "/" + length + " but got " + result.damage +
                    "/" + result.plays.length + " damage=" + Arrays.toString(damage) +
                    " cost=" + Arrays.toString(cost) + " flags=" + bash + "," + eruption);
        int seen = 0, actual = 0;
        for (int i : result.plays) {
            if (i < 0 || i >= damage.length || (seen & (1 << i)) != 0 || cost[i] > energy)
                throw new AssertionError("Illegal path " + Arrays.toString(result.plays));
            energy -= cost[i];
            double scaled = damage[i] * ((seen & bash) != 0 ? 1.5 : 1.0) * ((seen & eruption) != 0 ? 2 : 1);
            actual += (int)scaled;
            seen |= 1 << i;
        }
        if (actual != best) throw new AssertionError("Returned path deals " + actual + " instead of " + best);
    }

    private static void invalid(int energy, int[] damage, int[] cost, int bash, int eruption) {
        try {
            AttackOrder.solve(energy, damage, cost, bash, eruption);
            throw new AssertionError("Invalid input accepted");
        } catch (IllegalArgumentException expected) { /* expected */ }
    }

    public static void main(String[] args) {
        check(0, new int[0], new int[0], 0, 0, 0, 0);
        check(0, new int[]{0,0,0}, new int[]{0,0,0}, 0, 0, 0, 0);
        check(2, new int[]{3,6,3}, new int[]{1,2,1}, 0, 0, 6, 1);
        check(0, new int[]{1,3,3}, new int[]{0,0,0}, 1, 0, 9, 3);
        check(0, new int[]{1,3,3}, new int[]{0,0,0}, 1, 1, 19, 3);
        check(3, new int[]{8,9,7}, new int[]{1,1,1}, 1, 2, 46, 3);
        int[] big = new int[10], fees = new int[10];
        Arrays.fill(big, 50);
        Arrays.fill(fees, 3);
        check(50, big, fees, 1, 2, 1350, 10);
        check(3, big, fees, 0, 0, 50, 1);
        check(0, big, fees, 0, 0, 0, 0);
        invalid(-1, big, fees, 0, 0);
        invalid(51, big, fees, 0, 0);
        invalid(1, new int[11], new int[11], 0, 0);
        invalid(1, null, fees, 0, 0);
        invalid(1, big, new int[1], 0, 0);
        invalid(1, new int[]{51}, new int[]{1}, 0, 0);
        invalid(1, new int[]{5}, new int[]{4}, 0, 0);
        invalid(1, new int[]{5}, new int[]{1}, 2, 0);
        invalid(1, new int[]{5}, new int[]{1}, 0, -1);
        Random random = new Random(87723L);
        for (int trial = 0; trial < 5000; trial++) {
            int n = random.nextInt(8);
            int[] damage = new int[n], cost = new int[n];
            for (int i = 0; i < n; i++) {
                damage[i] = random.nextInt(51);
                cost[i] = random.nextInt(4);
            }
            new AttackOrderTest(random.nextInt(9), damage, cost, random.nextInt(1 << n), random.nextInt(1 << n));
        }
        System.out.println("AttackOrderTest OK: 5000 exhaustive comparisons and boundary checks");
    }
}
